package com.mangoloads.siri

import android.content.Context
import android.media.*
import android.os.*
import kotlin.math.abs

internal object CheckAudioPolicy {
    val quickPhrases = listOf("Hey Friday pause", "Hey Friday play")
    fun includesWakeDetector(stage: Int) = stage == 2 || stage == 4
}

internal data class CheckAudioSampleResult(
    val usableFrames: Boolean,
    val wakeDetected: Boolean?,
    val intentMatched: Boolean?
)

internal data class QuickCheckScore(val samples: Int, val wakeHits: Int, val commandMatches: Int) {
    val complete: Boolean get() = samples == CheckAudioPolicy.quickPhrases.size
    val passed: Boolean get() = complete && wakeHits == samples && commandMatches == samples
}

internal fun scoreQuickCheck(results: List<CheckAudioSampleResult>) = QuickCheckScore(
    samples = results.size,
    wakeHits = results.count { it.usableFrames && it.wakeDetected == true },
    commandMatches = results.count { it.usableFrames && it.intentMatched == true }
)

/** Bounded dry run. Audio and text never cross this live worker's boundary. */
internal class CheckAudio(private val c: Context, private val live: () -> Boolean,
    private val prompt: (String) -> Unit, private val log: (String) -> Unit) {
    private val files = WakeModelFiles(c)
    private val audio = requireNotNull(c.getSystemService(AudioManager::class.java))
    private fun now() = SystemClock.elapsedRealtime()
    private fun guard() { check(live() && WakeLifecycle.awake(c) && FridayPower(c).enabled &&
        requireNotNull(c.getSystemService(PowerManager::class.java)).currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) }

    fun run(stage: Int, phrasesOverride: List<String>? = null,
            onSample: (CheckAudioSampleResult) -> Unit = {}) {
        val start = now()
        var lease: MicrophoneLease? = null
        while (lease == null && now()-start < 2400) {
            guard()
            lease = MicrophoneLease.acquire(c, CapturePath.GUIDED_CHECK)
            if (lease == null) Thread.sleep(40)
        }
        if (lease == null) { log("lease busy"); return }
        lease.use { activeLease ->
            if (!activeLease.receiptCurrent()) { log("session receipt expired"); return }
            log("leaseMs=${now()-start}")
            if (stage == 0) {
                for ((name,vault) in listOf("speech" to files.asr, "wake" to files.wake)) {
                    guard()
                    val t = now()
                    val file = vault.installed()
                    val ok = file != null && vault.verifyWhile(file) { guard(); true }
                    log("$name present=${file!=null} verified=$ok verifyMs=${now()-t}")
                    if (ok && file != null) try {
                        guard()
                        val test = if (name=="speech") StreamingSpeech(file).use { AcousticControl.check(c, TraceSource.TRAINING,it,emptyList()) }
                            else StreamingKeyword(file).use { AcousticControl.check(c, TraceSource.TRAINING,null,listOf(it)) }
                        log("$name synthetic=$test")
                    } catch (e: Exception) { log("$name control unavailable") }
                      catch (e: LinkageError) { log("$name native unavailable") }
                }
                return
            }
            val wake = CheckAudioPolicy.includesWakeDetector(stage)
            val speech = if(stage >= 3) {
                val f = files.asr.installed()
                if(f==null || !files.asr.verifyWhile(f) { guard(); true }) { log("speech unavailable"); return }
                StreamingSpeech(f)
            } else null
            speech.use { engine ->
                val detectors = mutableListOf<StreamingKeyword>()
                var personal: PersonalWakeDetector? = null
                try {
                    if(wake) {
                        val f = files.wake.installed()
                        if(f==null || !files.wake.verifyWhile(f) { guard(); true }) { log("wake unavailable"); return }
                        for (level in WakeThresholds.candidates) { guard(); detectors.add(StreamingKeyword(f,level)) }
                        personal = PersonalWakeStore(c).load()?.let { PersonalWakeDetector(it) }
                    }
                    log("setupMs=${now()-start} personal=${personal!=null} pssKiB=${Debug.getPss()}")
                    val phrases = phrasesOverride ?: when(stage) {
                        1 -> listOf("Stay quiet", "Testing one two three")
                        2 -> listOf("Hey Friday", "Hey Friday", "Hey Friday open settings", "Friday", "Every day", "My flight is on Friday")
                        3 -> listOf("Open settings", "Can you open WhatsApp", "Pause", "Play", "Increase the brightness", "Increase the volume by twenty five percent", "Set a timer for five minutes", "Cancel that")
                        else -> listOf("Hey Friday open settings","Hey Friday increase the brightness by ten percent")
                    }
                    for ((i,phrase) in phrases.withIndex()) {
                        guard()
                        if(i>0) { engine?.nextUtterance(); engine?.clearTraceCounters(); detectors.forEach { it.nextUtterance() }; personal?.reset() }
                        val hint = if(wake && i==1) " (softly)" else ""
                        prompt("Get ready · ${i+1}/${phrases.size}\n$phrase$hint")
                        Thread.sleep(850)
                        guard()
                        log("sample=$i expected=$phrase")
                        onSample(capture(phrase+hint,engine,detectors,personal,activeLease,
                            if(stage==1) 2800 else if(phrase.length>25) 6000 else 3900))
                    }
                } finally { detectors.forEach { it.close() }; personal?.close() }
            }
        }
    }

    private fun capture(phrase: String, engine: StreamingSpeech?, detectors: List<StreamingKeyword>,
                        personal: PersonalWakeDetector?, lease: MicrophoneLease, limit: Int): CheckAudioSampleResult {
        val t = now()
        if(audio.mode!=AudioManager.MODE_NORMAL || audio.activeRecordingConfigurations.isNotEmpty()) {
            log("competing recorder or call"); return CheckAudioSampleResult(false, null, null)
        }
        val mono=AudioFormat.CHANNEL_IN_MONO
        val pcm=AudioFormat.ENCODING_PCM_16BIT
        val size=AudioRecord.getMinBufferSize(16000,mono,pcm)
        check(size>0)
        val r=AudioRecord(MediaRecorder.AudioSource.MIC,16000,mono,pcm,maxOf(size,16000))
        val buf=ShortArray(320)
        val frame=FloatArray(320)
        val signal=CaptureSignal()
        val hits=LongArray(detectors.size){-1}
        var personalAt=-1L
        var first=-1L
        var parsed=-1L
        var endpoint=-1L
        var lastLoud=-1L
        var peak=0
        var frames=0
        var empty=0
        var partial=0
        var used=0
        var decode=0L
        val gate=SemanticEndpointer()
        try {
            guard()
            r.startRecording()
            check(r.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            val begin=now()
            log("micMs=${begin-t} hz=${r.sampleRate} route=${r.routedDevice?.type} bufferFrames=${r.bufferSizeInFrames}")
            prompt(if(phrase=="Stay quiet") phrase else "Speak now\n$phrase")
            while(now()-begin<limit && lease.isCurrent()) {
                guard()
                if(audio.mode!=AudioManager.MODE_NORMAL || r.activeRecordingConfiguration?.isClientSilenced==true ||
                    audio.activeRecordingConfigurations.size>1) { log("interrupted or silenced"); return CheckAudioSampleResult(frames>0, null, null) }
                val n=r.read(buf,used,320-used,AudioRecord.READ_NON_BLOCKING)
                if(n<0) { log("readError=$n"); return CheckAudioSampleResult(frames>0, null, null) }
                if(n==0) { empty++; Thread.sleep(6); continue }
                used+=n
                if(used<320) { partial++; continue }
                used=0
                signal.observe(buf)
                val elapsed=now()-begin
                Pcm16FrameConverter.convert(buf, frame)
                for(j in buf.indices) {
                    val v=abs(buf[j].toInt())
                    peak=maxOf(peak,v)
                    if(v>650) lastLoud=elapsed
                }
                val before=SystemClock.elapsedRealtimeNanos()
                detectors.forEachIndexed { index,d ->
                    if(hits[index]<0 && d.accept(frame,frames*320L)!=null) hits[index]=elapsed
                }
                if(personalAt<0 && personal?.accept(frame)==true) personalAt=elapsed
                frames++
                if(engine!=null) {
                    engine.accept(frame)
                    gate.frame(frame)
                    if(frames%5==0) {
                        val raw=engine.text()
                        val body=WakeTrialCommand.fullCommand(raw) ?: raw
                        if(first<0 && raw.isNotBlank()) first=elapsed
                        if(parsed<0 && NativeCommandParser.parse(body)!=null) parsed=elapsed
                        gate.prepare(body,100)
                        if(endpoint<0 && gate.mayFinish(engine.endpoint())) endpoint=elapsed
                    }
                }
                decode+=SystemClock.elapsedRealtimeNanos()-before
                if(endpoint>=0 && elapsed>endpoint+200) break
            }
            log("captureMs=${now()-begin} peak=$peak signalSamplesRmsDcZeroClipCross=${signal.values().joinToString()} empty=$empty partial=$partial decodeMs=${decode/1000000} lastLoudMs=$lastLoud")
        } finally {
            runCatching { r.stop() }
            r.release()
            buf.fill(0); frame.fill(0f)
        }
        if (!lease.isCurrent()) return CheckAudioSampleResult(frames>0, null, null)
        guard()
        if(detectors.isNotEmpty()) log("hitMs20_25_30=${hits.joinToString()} personalMs=$personalAt")
        if(engine!=null) {
            val raw=engine.text()
            val expected=WakeTrialCommand.fullCommand(phrase) ?: phrase
            val body=WakeTrialCommand.fullCommand(raw) ?: raw
            val cmd=NativeCommandParser.parse(body)
            val gold=NativeCommandParser.parse(expected)
            val words=raw.lowercase().split(' ').filter { it.isNotBlank() }
            val ref=phrase.lowercase().split(' ')
            log("firstTextMs=$first firstIntentMs=$parsed endpointMs=$endpoint exact=${raw.equals(phrase,true)} words=${words.size} edits=${distance(words,ref)} wakePrefix=${WakeTrialCommand.fullCommand(raw)!=null} parsed=${cmd!=null} intentMatch=${gold!=null && cmd==gold} stable=${gate.stableFinal(body,engine.endpoint())!=null} asr=${engine.traceValues().joinToString()}")
            return CheckAudioSampleResult(frames>0,
                if (detectors.isEmpty()) null else hits.any { it >= 0 } || personalAt >= 0,
                gold != null && cmd == gold)
        }
        return CheckAudioSampleResult(frames>0, if (detectors.isEmpty()) null else hits.any { it >= 0 } || personalAt >= 0, null)
    }
    private fun distance(a:List<String>, b:List<String>): Int {
        var row=IntArray(b.size+1){it}
        for((i,w) in a.withIndex()) {
            val next=IntArray(row.size)
            next[0]=i+1
            for(j in b.indices) next[j+1]=minOf(next[j]+1,row[j+1]+1,row[j]+if(w==b[j]) 0 else 1)
            row=next
        }
        return row.last()
    }
}
