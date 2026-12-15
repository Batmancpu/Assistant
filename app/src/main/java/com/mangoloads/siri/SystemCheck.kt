package com.mangoloads.siri

import android.app.*
import android.content.*
import android.media.AudioManager
import android.os.*
import android.provider.Settings
import android.view.View
import android.widget.*

internal class SystemCheck(private val a: Activity, private val registry: PermissionRegistry,
    private val allow: (FridayCapability)->Unit, private val blocked: ()->Boolean,
    private val enableWake: ()->Boolean, private val listen: ()->Unit) {
    private val store=a.getSharedPreferences("check-v1", Context.MODE_PRIVATE)
    private val prefs=a.getSharedPreferences("friday-controls",Context.MODE_PRIVATE)
    private val power=FridayPower(a)
    private var step=store.getInt("index",0).coerceIn(0,10)
    private var dialog: AlertDialog?=null
    private lateinit var box: LinearLayout
    private lateinit var message: TextView
    private var last=""
    private var quick=false
    private var keyboardEditor:EditText?=null
    @Volatile private var cancelled=false
    @Volatile var busy=false
        private set
    private var document=""
    init {
        if(store.getInt("journal-schema",0)<CheckLogFormat.SCHEMA) {
            store.edit().remove("log").putInt("journal-schema",CheckLogFormat.SCHEMA).apply()
        }
    }
    private val pages=listOf("Offline engines","Microphone","Hey Friday","Commands without wake","Continuous speech",
        "Language coverage","Real controls","Hands-free movie control","Keyboard handoff","Lock and unlock","Report")
    private fun now()=SystemClock.elapsedRealtime()
    @Synchronized private fun record(line:String) {
        val elapsed=(now()-runStart()).coerceAtLeast(0)
        val entry=CheckLogPolicy.reduce(line,step,elapsed)
        val old=CheckLogFormat.sanitize(store.getString("log","").orEmpty())
        store.edit().putInt("journal-schema",CheckLogFormat.SCHEMA)
            .putString("log",CheckLogFormat.append(old,entry)).apply()
    }
    private fun runStart():Long {
        val saved=store.getLong("run-start",-1L)
        if(saved in 0..now()) return saved
        val current=now()
        store.edit().putLong("run-start",current).apply()
        return current
    }
    private fun beginRun(mode:Int, fresh:Boolean) {
        if(fresh || store.getInt("mode", -1)!=mode) {
            store.edit().putInt("journal-schema",CheckLogFormat.SCHEMA).putInt("mode",mode)
                .remove("log").remove("run-start").apply()
        }
    }
    private fun note(text:String) {
        last=text
        message.text=text
    }
    private fun label(s:String)=TextView(a).apply { text=s; textSize=17f; setPadding(20,12,20,12); box.addView(this) }
    private fun button(s:String, action:()->Unit) {
        box.addView(Button(a).apply {
            text=s; isAllCaps=false
            setOnClickListener {
                if(!WakeLifecycle.awake(a)) return@setOnClickListener
                try { action() } catch(e:Exception) { record("unavailable=${e.javaClass.simpleName}"); note("Unavailable. Retry or skip this step.") }
            }
        })
    }
    fun show() {
        if(dialog?.isShowing==true || !WakeLifecycle.awake(a)) return
        beginRun(0,false)
        quick=false
        box=LinearLayout(a).apply { orientation=LinearLayout.VERTICAL }
        // Build the transient editor before the dialog window is attached. This lets Android
        // classify the dialog as IME-compatible on first display instead of a dead tap target.
        if(step==8) render(preparing=true)
        dialog=AlertDialog.Builder(a).setTitle("Friday system check").setView(ScrollView(a).apply { addView(box) })
            .setOnDismissListener { keyboardEditor?.setText(""); keyboardEditor=null; cancelled=true; dialog=null }.show()
        if(step==8) {
            dialog?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            keyboardEditor?.let(::focusKeyboardCheck)
        }
        record("opened")
        render()
    }
    fun showQuick() {
        if(dialog?.isShowing==true || !WakeLifecycle.awake(a)) return
        beginRun(1,true)
        quick=true
        box=LinearLayout(a).apply { orientation=LinearLayout.VERTICAL }
        dialog=AlertDialog.Builder(a).setTitle("Friday · Quick check").setView(ScrollView(a).apply { addView(box) })
            .setOnDismissListener { keyboardEditor?.setText(""); keyboardEditor=null; cancelled=true; quick=false; dialog=null }.show()
        record("quick opened")
        render()
    }
    fun interrupt() { cancelled=true; if(dialog?.isShowing==true) record("paused busy=$busy") }
    fun close() { interrupt(); dialog?.dismiss() }
    fun refresh() {
        if(dialog?.isShowing==true && !busy && WakeLifecycle.awake(a)) {
            record("resume running=${WakeLifecycle.running(a)} granted=${registry.snapshot().states}")
            if(!quick && step==8 && keyboardEditor!=null) {
                focusKeyboardCheck(requireNotNull(keyboardEditor))
                return
            }
            render()
        }
    }
    private fun focusKeyboardCheck(editor:EditText) {
        keyboardEditor=editor
        editor.requestFocus()
        dialog?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        editor.post {
            if(dialog?.isShowing==true && !a.isDestroyed && WakeLifecycle.awake(a)) {
                editor.requestFocus()
                if(Build.VERSION.SDK_INT>=30) {
                    dialog?.window?.decorView?.windowInsetsController?.show(android.view.WindowInsets.Type.ime())
                } else {
                    (a.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                        ?.showSoftInput(editor,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
    }
    private fun advance(verdict:String) {
        record(verdict)
        step=(step+1).coerceAtMost(10)
        store.edit().putInt("index",step).apply()
        last=""
        render()
    }
    private fun permission(cap:FridayCapability) {
        val state=registry.snapshot().states[cap]
        if(state!=AccessState.GRANTED) button("Allow ${cap.title} · ${state?.label}") { record("request=$cap"); allow(cap) }
    }
    private fun render(preparing:Boolean=false) {
        if(dialog?.isShowing!=true && !preparing) return
        if(quick || step!=8) { keyboardEditor?.setText(""); keyboardEditor=null }
        if(dialog?.isShowing==true) {
            if(!quick && step==8) dialog?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else dialog?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        if(!quick && step==8) dialog?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else dialog?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        box.removeAllViews()
        if(quick) dialog?.setTitle("Friday · Quick check") else dialog?.setTitle("Friday · ${step+1}/11 · ${pages[step]}")
        message=label(last).apply { accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE }
        if(busy) { button("Stop this check") { cancelled=true; note("Stopping…") }; return }
        if(quick) {
            label("Short, optional check. At voice prompts, say the full Hey Friday phrase. Recognition is measured without running the spoken command; no audio or transcript is saved. Media buttons submit a request only, so verify whether the player actually changed.")
            label("Friday ${if(power.enabled) "on" else "off"} · ${WakeRuntimeReport(a).readSummary()}")
            label("Microphone ${registry.snapshot().states[FridayCapability.MICROPHONE]?.label ?: "unknown"} · assistant ${registry.snapshot().states[FridayCapability.ASSISTANT]?.label ?: "unknown"} · thermal ${a.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: "unknown"}")
            if(registry.snapshot().states[FridayCapability.MICROPHONE]!=AccessState.GRANTED)
                button("Allow microphone") { allow(FridayCapability.MICROPHONE) }
            button("Check offline models") { runAudio(0) }
            button("Test two spoken commands") { runAudio(4) }
            button("Request media pause") { action("pause") }
            button("Request media play") { action("play") }
            permission(FridayCapability.WRITE_SETTINGS)
            button("Copy this report") { export(false) }
            button("Save report as .txt") { export(true) }
            button("Delete saved diagnostics") { deleteSaved() }
            button("Open detailed system check") { beginRun(0,true); quick=false; last=""; render() }
            button("Close") { dialog?.dismiss() }
            return
        }
        if(step<10 && registry.snapshot().states[FridayCapability.MICROPHONE]==AccessState.SETTINGS_REQUIRED) button("Open app permissions") { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+a.packageName))) }
        if(!power.enabled && step<10) button("Turn Friday on") { power.setEnabled(true); render() }
        when(step) {
            in 0..4 -> {
                label(listOf("About 4 minutes. Run each check or skip it. Only test metrics are kept. No audio or transcript is saved.",
                    "Wait for Speak now. First stay quiet, then read the prompt.",
                    "Read each prompt once, including the phrases that should not wake Friday.",
                    "Say each command directly. No wake phrase required. Actions are simulated here.",
                    "Say each entire sentence in one go. This checks the wake prefix and command together without executing.")[step])
                if(step>0) permission(FridayCapability.MICROPHONE)
                if(step==0) label("If the offline models are still preparing, retry in a few seconds.")
                button(if(last.isEmpty()) "Run check" else "Run again") { runAudio() }
            }
            5 -> {
                label("Automatic parser and routing checks. Nothing will execute.")
                button("Check commands") {
                    val t=now()
                    var good=0
                    for (amount in 1..100) for (target in listOf("volume","brightness")) {
                        val cmd=NativeCommandParser.parse("increase the $target by $amount percent") as? NativeCommand.Device
                        if(cmd!=null && cmd.amount==amount && WakeBackgroundTask.from(cmd)?.native()==cmd) good++
                    }
                    val rejected=listOf("don't pause","increase volume by","play and pause","increase volume by 101 percent").count { NativeCommandParser.parse(it)==null }
                    record("roundTrip=$good/200 reject=$rejected/4 ms=${now()-t}")
                    note("$good/200 adjustments matched. $rejected/4 invalid commands rejected.")
                }
            }
            6 -> {
                label("Try any control directly, even if speech failed. Return here after opening an app. Brightness needs manual mode. Volume and brightness are restored after the check if unchanged.")
                permission(FridayCapability.MICROPHONE)
                button("Listen directly · say Open Settings") {
                    if(!registry.snapshot().granted(FridayCapability.MICROPHONE)) allow(FridayCapability.MICROPHONE)
                    else if(blocked() || !power.enabled) note("Busy or off. Retry when ready.")
                    else {
                        record("manual entry"); dialog?.dismiss(); listen()
                    }
                }
                label("After the voice test, return to Run Friday system check to continue here.")
                permission(FridayCapability.WRITE_SETTINGS)
                permission(FridayCapability.NOTIFICATIONS)
                permission(FridayCapability.EXACT_ALARMS)
                button("Open Settings") { action("open settings") }
                button("Open WhatsApp") { action("open whatsapp") }
                button("Test brightness +10%") { action("increase brightness by ten percent") }
                button("Test volume −20%") { action("decrease volume by twenty percent") }
                button("Schedule and cancel a test timer") { action("timer for one minute") }
            }
            7 -> {
                label("Enable wake and direct controls, then play a movie. Say “Hey Friday, pause” then “Hey Friday, play”. Return here. Direct controls stay enabled until switched off.")
                label(WakeRuntimeReport(a).readSummary())
                permission(FridayCapability.MICROPHONE)
                permission(FridayCapability.NOTIFICATIONS)
                permission(FridayCapability.MEDIA)
                permission(FridayCapability.ASSISTANT)
                button("Enable hands-free listening") {
                    val accepted = enableWake()
                    note(if (accepted) "Start requested. Waiting for confirmed microphone readiness." else "Wake did not start. Read the current status above and fix the listed requirement.")
                    record("wakeStartRequested=${accepted.bit()}")
                }
                val expanded=prefs.getBoolean("expanded-wake-direct",false) && prefs.getBoolean("direct-local-timers",true)
                button(if(expanded) "Disable direct device controls" else "Enable direct timers, brightness and device controls") {
                    val editor=prefs.edit().putBoolean("expanded-wake-direct",!expanded)
                    if(!expanded) editor.putBoolean("direct-local-timers",true)
                    editor.apply()
                    record("direct=${!expanded}"); render()
                }
                button("Test pause directly") { action("pause") }
                button("Test play directly") { action("play") }
            }
            8 -> {
                label("With wake enabled, tap below. Dictate “testing” with brrBoard, stop dictation, then try “Hey Friday”. Text here is discarded.")
                val editor=EditText(a).apply {
                    hint="Tap for keyboard"; isSaveEnabled=false
                    imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                    contentDescription="Transient keyboard microphone test. Text is discarded."
                }
                box.addView(editor)
                focusKeyboardCheck(editor)
            }
            9 -> {
                label("With wake enabled, lock for ten seconds. Check the mic indicator disappears. Unlock and try “Hey Friday”.")
                permission(FridayCapability.ASSISTANT)
                label("Wake requested: ${WakeLifecycle.wanted(a)} · service running: ${WakeLifecycle.running(a)}")
            }
            10 -> label("Copy or save one report. It includes technical events and test results, without speech, app lists or contact data.")
        }
        if(step<10) {
            if(step>=6) {
                button("Worked · next") { advance("user=worked") }
                button("Failed or partly worked · next") { advance("user=problem") }
            } else if(last.isNotEmpty()) button("Next") { advance("continue") }
            button("Skip this step") { advance("skip") }
            button("Finish early and export") { record("early"); step=10; render() }
        }
        if(step>0) button("Previous") { record("back"); step--; store.edit().putInt("index",step).apply(); last=""; render() }
        if(step==10) {
            button("Copy complete report") { export(false) }
            button("Save report as .txt") { export(true) }
            button("Delete saved diagnostics") { deleteSaved() }
            button("New check…") {
                AlertDialog.Builder(a).setMessage("Replace the previous check results?").setPositiveButton("Start over") { _,_ ->
                    step=0; store.edit().clear().apply(); beginRun(0,true); record("opened"); last=""; render()
                }.setNegativeButton("Cancel",null).show()
            }
        }
        button("Close and keep progress") { dialog?.dismiss() }
        box.post { (box.parent as? ScrollView)?.scrollTo(0,0) }
    }

    private fun runAudio(stageOverride:Int?=null) {
        val stage=stageOverride ?: step
        if(blocked() || !power.enabled) { note("Friday is off or preparing models. Retry shortly, or skip."); render(); return }
        if(stage>0 && !registry.snapshot().granted(FridayCapability.MICROPHONE)) {
            note("Allow microphone access, then tap Run again."); allow(FridayCapability.MICROPHONE); return
        }
        val quickSpeechCheck=quick && stage==4
        WakeLifecycle.suspend(a)
        record("begin stage=$stage quick=$quick")
        cancelled=false; busy=true; last="Preparing…"; render()
        Thread({
            val cpu=SystemClock.currentThreadTimeMillis()
            val start=now()
            var result="Recorded. Continue to the next check."
            val samples=mutableListOf<CheckAudioSampleResult>()
            try {
                val quickPhrases = if(quickSpeechCheck) CheckAudioPolicy.quickPhrases else null
                CheckAudio(a,{ !cancelled },{ text -> a.runOnUiThread { if(!cancelled && busy) note(text) } },
                    { line -> record(line)
                        if(line.contains("unavailable") || line.contains("busy") || line.contains("silenced") || line.contains("competing") || line.contains("=false") && stage==0)
                            result="Some checks were unavailable. Details saved. Retry or continue."
                    }).run(stage, quickPhrases) { samples.add(it) }
                if(quickSpeechCheck) {
                    val score=scoreQuickCheck(samples)
                    result=when {
                        !score.complete -> "Check incomplete (${score.samples}/2). Friday did not confirm both samples. Retry when the microphone is available."
                        score.passed -> "Wake phrase and both spoken commands matched (2/2). No command was executed."
                        else -> "Could not confirm both wake phrases and commands (wake ${score.wakeHits}/2, commands ${score.commandMatches}/2). Retry in a quiet area."
                    }
                }
            } catch(e:Exception) {
                record("interrupted=${e.javaClass.simpleName}"); result="Interrupted or unavailable. Retry or continue."
            } catch(e:LinkageError) { record("nativeError"); result="Engine unavailable. Continue." }
            finally {
                record("end elapsedMs=${now()-start} workerCpuMs=${SystemClock.currentThreadTimeMillis()-cpu} pssKiB=${Debug.getPss()} nativeBytes=${Debug.getNativeHeapAllocatedSize()}")
                a.runOnUiThread {
                    busy=false
                    if(!a.isDestroyed && WakeLifecycle.awake(a)) {
                        last=if(cancelled) "Stopped. Retry or continue." else result
                        render()
                        if(a.hasWindowFocus() || dialog?.window?.decorView?.hasWindowFocus()==true) WakeLifecycle.resume(a)
                    }
                }
            }
        },if(quick) "friday-quick-check" else "friday-system-check").start()
    }
    private fun action(phrase:String) {
        if(blocked() || !power.enabled || !WakeLifecycle.awake(a)) { note("Friday is busy or off"); return }
        val t=now()
        val cmd=NativeCommandParser.parse(phrase) ?: return note("Parser rejected the test")
        val result=when(cmd) {
            is NativeCommand.Timer -> {
                val id=java.util.UUID.randomUUID().toString()
                val timers=TimerStore(a)
                if(!registry.snapshot().granted(FridayCapability.EXACT_ALARMS) || !registry.snapshot().granted(FridayCapability.NOTIFICATIONS)) "Allow precise alerts and notifications"
                else if(timers.create(id,60000L).state != TimerMutationState.UPDATED) "Scheduling failed or uncertain · check timers before retrying"
                else if(timers.change(id,TimerChange.CANCEL,0).state == TimerMutationState.UPDATED) "Scheduled and cancelled" else "Cancel failed or uncertain · check timers"
            }
            is NativeCommand.Device -> {
                val m=requireNotNull(a.getSystemService(AudioManager::class.java))
                val stream=AudioManager.STREAM_MUSIC
                val brightness=Settings.System.SCREEN_BRIGHTNESS
                val old=Settings.System.getInt(a.contentResolver,brightness,-1)
                val vol=m.getStreamVolume(stream)
                val outcome=HardwareActions(a).request(cmd)
                record("request=$phrase ms=${now()-t} state=${outcome.state} result=${outcome.detail}")
                when {
                    outcome.state==DeviceActionState.VERIFIED && old in 0..255 && Settings.System.getInt(a.contentResolver,brightness,-1)==
                        (((old*100+127)/255+10).coerceIn(10,100)*255/100) -> {
                        val restored=Settings.System.putInt(a.contentResolver,brightness,old) && Settings.System.getInt(a.contentResolver,brightness,-1)==old
                        "${outcome.detail} · restored=$restored"
                    }
                    outcome.state==DeviceActionState.VERIFIED && outcome.observedValue==m.getStreamVolume(stream) -> {
                        m.setStreamVolume(stream,vol,0)
                        "${outcome.detail} · restored=${m.getStreamVolume(stream)==vol}"
                    }
                    else -> outcome.detail
                }
            }
            else -> NativeControls(a).request(cmd).detail
        }
        record("action=$phrase result=$result ms=${now()-t}")
        note("$result · ${now()-t} ms")
    }
    private fun deleteSaved() {
        AlertDialog.Builder(a).setTitle("Delete saved diagnostics?")
            .setMessage("This clears saved system-check progress, technical events and pending reports. It does not change permissions, timers or models.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete") { _,_ ->
                store.edit().clear().apply(); document=""; step=0; last="Deleting saved diagnostics…"; render()
                FridayTrace.clear(a) { ok -> a.runOnUiThread {
                    if(dialog?.isShowing==true) { last=if(ok) "Saved diagnostics deleted." else "Some diagnostic history could not be cleared. Retry deletion."; render() }
                } }
            }.show()
    }
    private fun export(file:Boolean) {
        val pm=requireNotNull(a.getSystemService(PowerManager::class.java))
        val audio=requireNotNull(a.getSystemService(AudioManager::class.java))
        val info=ActivityManager.MemoryInfo()
        requireNotNull(a.getSystemService(ActivityManager::class.java)).getMemoryInfo(info)
        val modelFiles=WakeModelFiles(a)
        val snapshot=buildString {
            appendLine("FRIDAY_CHECK_V2 schema=${CheckLogFormat.SCHEMA} version=${a.packageManager.getPackageInfo(a.packageName,0).versionName} sdk=${Build.VERSION.SDK_INT} abi=${Build.SUPPORTED_ABIS.firstOrNull()} elapsedMs=${now()}")
            appendLine("asrRevision=${modelFiles.asr.installed()?.name ?: "unavailable"} wakeRevision=${modelFiles.wake.installed()?.name ?: "unavailable"}")
            appendLine("cores=${Runtime.getRuntime().availableProcessors()} availableMiB=${info.availMem/1048576} lowMemory=${info.lowMemory} thermal=${pm.currentThermalStatus} saver=${pm.isPowerSaveMode} exempt=${pm.isIgnoringBatteryOptimizations(a.packageName)} restricted=${a.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted}")
            appendLine("audioMode=${audio.mode} muted=${audio.isMicrophoneMute} activeRecorders=${audio.activeRecordingConfigurations.size} pssKiB=${Debug.getPss()} nativeBytes=${Debug.getNativeHeapAllocatedSize()}")
            appendLine(registry.snapshot())
            appendLine("power=${power.enabled} wakeWanted=${WakeLifecycle.wanted(a)} threshold=${WakeCalibrationStore(a).threshold()} profileDirect=${prefs.getBoolean("personal-wake-direct",false)} expanded=${prefs.getBoolean("expanded-wake-direct",false)} direct=${prefs.getBoolean("direct-local-timers",true)}")
            appendLine(WakeRuntimeReport(a).readSummary())
            appendLine(HandsFreeTrial.summary(a))
            appendLine("schema|elapsedMs|stage|eventCode|a|b|c|d")
            appendLine("eventCodes="+CheckEvent.entries.joinToString(",") { "${it.code}:${it.name}" })
            appendLine(CheckLogFormat.sanitize(store.getString("log","").orEmpty()))
        }
        val body=snapshot
        val bytes=body.toByteArray(Charsets.UTF_8)
        if(bytes.size>CheckReportFormat.MAX_BYTES) { note("Report exceeds the safe export limit. Delete old check data and retry."); return }
        val report=CheckReportFormat.create(body)
        try {
            if(file) {
                document=report
                store.edit().putString("pending-report",report).apply()
                a.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type="text/plain"; putExtra(Intent.EXTRA_TITLE,"Friday-check.txt")
                }, 6501)
            } else {
                val clip=ClipData.newPlainText("Friday check",report)
                clip.description.extras=PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true) }
                requireNotNull(a.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
                note("Copied ${report.length} characters. Clipboard contents may be visible to other apps.")
            }
        } catch(e:Exception) { note("Export unavailable. Try the other method.") }
    }
    fun save(uri:android.net.Uri?) {
        val body=document.ifEmpty { store.getString("pending-report","").orEmpty() }
        if(uri==null) { document=""; store.edit().remove("pending-report").apply(); if(dialog?.isShowing==true) note("Save cancelled. The report remains available to copy or save again."); return }
        if(body.isEmpty()) { if(dialog?.isShowing==true) note("No pending report. Generate it again."); return }
        if(!CheckReportFormat.verifies(body)) { if(dialog?.isShowing==true) note("Saved report failed its integrity check. Generate a new report."); return }
        Thread {
            val expected=body.toByteArray(Charsets.UTF_8)
            val ok=runCatching {
                requireNotNull(a.contentResolver.openOutputStream(uri,"wt")).use { it.write(expected); it.flush() }
                val written=requireNotNull(a.contentResolver.openInputStream(uri)).use { it.readNBytes(expected.size+1) }
                written.contentEquals(expected) && CheckReportFormat.verifies(String(written,Charsets.UTF_8))
            }.getOrDefault(false)
            a.runOnUiThread {
                if(ok) { document=""; store.edit().remove("pending-report").apply() }
                if(dialog?.isShowing==true) note(if(ok) "Saved and verified Friday-check.txt (${expected.size} bytes)." else "Save could not be verified. Retry or copy the report.")
            }
        }.start()
    }
}
