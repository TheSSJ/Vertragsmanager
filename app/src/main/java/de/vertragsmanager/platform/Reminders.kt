package de.vertragsmanager.platform

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import de.vertragsmanager.MainActivity
import de.vertragsmanager.R
import de.vertragsmanager.VaultApplication
import de.vertragsmanager.domain.Contract
import de.vertragsmanager.domain.ContractMath
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object Reminders {
    const val ACTION = "de.vertragsmanager.DEADLINE"
    private const val CHANNEL = "deadlines"
    private val offsets = listOf(30L, 14L, 7L)

    fun schedule(context: Context, contracts: List<Contract>, now: Instant = Instant.now()) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 1, Intent(context, ReminderReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        manager.cancel(intent)
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val horizon = today.plusDays(offsets.max())
        val next = contracts.asSequence().flatMap { contract ->
            generateSequence(ContractMath.deadline(contract, today)) { deadline ->
                ContractMath.deadline(contract, deadline.lastNotice.plusDays(1))
            }.takeWhile { !it.lastNotice.isAfter(horizon) }.flatMap { deadline ->
                offsets.asSequence().map { deadline.lastNotice.minusDays(it).atTime(9, 0).atZone(zone).toInstant() }
            }.plus(
                // A deadline beyond the horizon still needs its first alarm scheduled.
                ContractMath.deadline(contract, horizon.plusDays(1))?.lastNotice
                    ?.minusDays(offsets.max())?.atTime(9, 0)?.atZone(zone)?.toInstant()?.let { sequenceOf(it) }
                    ?: emptySequence()
            )
        }.filter { it.isAfter(now) }.minOrNull() ?: return
        if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), intent)
                return
            } catch (_: SecurityException) {
                // The user can revoke the exact-alarm grant while the app is running.
            }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), intent)
    }

    fun notify(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Kündigungsfristen", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(1, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_vault).setContentTitle("Kündigungsfrist läuft bald ab")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setContentIntent(open).setAutoCancel(true).build())
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as VaultApplication
                if (intent.action == Reminders.ACTION) Reminders.notify(app)
                if (app.getDatabasePath(de.vertragsmanager.data.VaultDatabase.FILE).exists()) {
                    Reminders.schedule(app, app.vault.snapshot().contracts)
                }
            } catch (_: Exception) {
                // The next app start reconciles reminders if the vault was temporarily inaccessible.
            } finally {
                result.finish()
            }
        }
    }
}
