package hu.civilosszefogas.ugykezelo.notifications

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import hu.civilosszefogas.ugykezelo.CivilApp
import hu.civilosszefogas.ugykezelo.MainActivity
import hu.civilosszefogas.ugykezelo.R
import hu.civilosszefogas.ugykezelo.domain.*
import kotlinx.coroutines.*
import java.time.*

object Reminders {
    private const val CHANNEL = "civil_deadlines"
    fun schedule(context: Context, s: AppSettings) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(context, 70, Intent(context, ReminderReceiver::class.java).setAction("civil.REMIND"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.cancel(pending)
        if (!s.reminders) { context.getSystemService(NotificationManager::class.java).cancel(70); return }
        var next = LocalDate.now().atTime(s.reminderHour, 0).atZone(ZoneId.systemDefault())
        if (!next.isAfter(ZonedDateTime.now())) next = next.plusDays(1)
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pending)
    }
    fun due(s: Snapshot, today: LocalDate = LocalDate.now()): List<CaseRecord> = s.records.filter {
        !s.settings.isClosed(it) && it.deadline.isNotBlank() && it.deadline <= today.plusDays(s.settings.reminderDays.toLong()).toString() &&
            (s.settings.currentMemberId.isBlank() || s.settings.currentMemberId in it.memberIds)
    }
    fun notify(context: Context, s: Snapshot, test: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Határidős emlékeztetők", NotificationManager.IMPORTANCE_DEFAULT))
        val count = due(s).size
        if (!test && count == 0) { manager.cancel(70); return }
        val pending = PendingIntent.getActivity(context, 70, Intent(context, MainActivity::class.java).putExtra("deadlines", true), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(70, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (test) "Próbaértesítés" else "Határidős feladatok")
            .setContentText(if (test) "Az emlékeztetők megjelenhetnek ezen a telefonon." else "$count bejegyzés határideje lejárt vagy közeleg. Nyisd meg az alkalmazást.")
            .setContentIntent(pending).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (context.applicationContext as CivilApp).repository
                withTimeout(8000) {
                    repo.load()
                    val s = repo.snapshot.value
                    if (intent.action == "civil.REMIND" && s.settings.reminders) Reminders.notify(context, s)
                    Reminders.schedule(context, s.settings)
                }
            } catch (_: Exception) { /* Data and lock settings remain unchanged. */ }
            finally { pending.finish() }
        }
    }
}
