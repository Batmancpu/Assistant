package com.mangoloads.siri

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class FridayReminder(val id: String, val at: LocalDateTime, val label: String, val notified: Boolean = false) {
    fun epochMillis(zone: ZoneId) = at.atZone(zone).toInstant().toEpochMilli()
}

internal object ReminderInput {
    val formatter: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)

    fun parse(id: String, dateTime: String, label: String, zone: ZoneId): FridayReminder? {
        val text = label.trim()
        if (text.length !in 1..240 || text.any { it.isISOControl() && it != '\n' }) return null
        val at = try { LocalDateTime.parse(dateTime.trim(), formatter) } catch (_: RuntimeException) { return null }
        if (at.year !in 2000..2100 || zone.rules.getValidOffsets(at).size != 1) return null
        return FridayReminder(id, at, text)
    }
}

internal class ReminderStore(private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "reminders-v1.bin"))

    fun read(): List<FridayReminder> = synchronized(lock) { load() }

    fun save(reminder: FridayReminder): Boolean = synchronized(lock) {
        if (reminder.epochMillis(ZoneId.systemDefault()) <= System.currentTimeMillis()) return false
        val existing = load()
        val next = existing.filterNot { it.id == reminder.id } + reminder
        if (next.size > LIMIT) return false
        store(next)
        schedule(next)
        true
    }

    fun remove(id: String): FridayReminder? = synchronized(lock) {
        val existing = load()
        val target = existing.singleOrNull { it.id == id } ?: return null
        val next = existing.filterNot { it.id == id }
        store(next)
        schedule(next)
        target
    }

    fun reconcile() = synchronized(lock) {
        val existing = load()
        val zone = ZoneId.systemDefault()
        val due = existing.filter { !it.notified && it.epochMillis(zone) <= System.currentTimeMillis() }
        var current = existing
        if (due.isNotEmpty()) {
            if (try { notifyDue(due.size) } catch (e: Exception) { FridayTrace.exception(context, TraceSource.ACTION, e, 4L); false }) {
                current = existing.map { if (it in due) it.copy(notified = true) else it }
                store(current)
            } else { schedule(existing.filterNot { it in due }); return@synchronized }
        }
        schedule(current)
    }

    private fun load(): List<FridayReminder> {
        val input = try { file.openRead() } catch (_: FileNotFoundException) {
            check(!file.baseFile.exists())
            return emptyList()
        }
        val data = input.use { it.readNBytes(MAX_BYTES + 1) }
        require(data.size in 29..MAX_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        cipher.updateAAD(AAD)
        val plain = cipher.doFinal(data, 12, data.size - 12)
        return try {
            DataInputStream(ByteArrayInputStream(plain)).use { bytes ->
                check(bytes.readInt() == 1)
                val count = bytes.readInt()
                check(count in 0..LIMIT)
                List(count) {
                    val id = bytes.readUTF()
                    UUID.fromString(id)
                    val at = LocalDateTime.parse(bytes.readUTF())
                    val label = bytes.readUTF()
                    check(label.length in 1..240)
                    FridayReminder(id, at, label, bytes.readBoolean())
                }.also { result -> check(bytes.read() == -1 && result.map { it.id }.distinct().size == count) }
            }
        } finally { plain.fill(0) }
    }

    private fun store(reminders: List<FridayReminder>) {
        val encoded = ByteArrayOutputStream()
        DataOutputStream(encoded).use { bytes ->
            bytes.writeInt(1)
            bytes.writeInt(reminders.size)
            for (item in reminders) {
                bytes.writeUTF(item.id)
                bytes.writeUTF(item.at.toString())
                bytes.writeUTF(item.label)
                bytes.writeBoolean(item.notified)
            }
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(AAD)
        val plain = encoded.toByteArray()
        val encrypted = try { cipher.iv + cipher.doFinal(plain) } finally { plain.fill(0) }
        check(encrypted.size <= MAX_BYTES)
        val stream = file.startWrite()
        try { stream.write(encrypted); file.finishWrite(stream) }
        catch (failure: Exception) { file.failWrite(stream); throw failure }
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }

    private fun schedule(reminders: List<FridayReminder>) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val next = reminders.filterNot { it.notified }.minOfOrNull { it.epochMillis(ZoneId.systemDefault()) }
        val pending = PendingIntent.getBroadcast(context, 41, Intent(context, FridayReminderReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (next == null) { manager.cancel(pending); return }
        if (manager.canScheduleExactAlarms()) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
                return
            } catch (_: SecurityException) { }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
    }

    private fun notifyDue(count: Int): Boolean {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Friday reminders", NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = PendingIntent.getActivity(context, 42, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(43, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_friday_notification)
            .setContentTitle(if (count == 1) "Friday reminder due" else "$count Friday reminders due")
            .setContentText("Open Friday and unlock to see your reminder.")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open).build())
        return true
    }

    companion object {
        private const val ALIAS = "friday-reminders-v1"
        private const val CHANNEL = "friday-reminders"
        private const val LIMIT = 20
        private const val MAX_BYTES = 32768
        private val AAD = "Friday reminders v1".encodeToByteArray()
        private val lock = Any()
    }
}

class FridayReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        // Alarms and clock changes update encrypted reminder state without displaying content.
        val pending = goAsync()
        Thread({
            try { ReminderStore(context).reconcile() } catch (e: Exception) { FridayTrace.exception(context, TraceSource.ACTION, e, 4L) }
            finally { pending.finish() }
        }, "friday-reminders").start()
    }
}
