package fi.vladi.rentpdf.calendar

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
import androidx.core.content.ContextCompat
import fi.vladi.rentpdf.MainActivity
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.ui.Labels
import fi.vladi.rentpdf.ui.localizedContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.ZonedDateTime

object Reminders {
    private const val ACTION="fi.vladi.rentpdf.REMINDER"
    private const val CHANNEL="rentpdf_calendar"
    private fun pending(context:Context)=PendingIntent.getBroadcast(context,10,Intent(context,ReminderReceiver::class.java).setAction(ACTION),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun allowed(c:Context)=Build.VERSION.SDK_INT<33 || ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
    fun schedule(context:Context,enabled:Boolean){
        val manager=context.getSystemService(AlarmManager::class.java)
        manager.cancel(pending(context))
        if(!enabled)return
        val now=ZonedDateTime.now()
        var next=now.toLocalDate().atTime(9,0).atZone(now.zone)
        if(!next.isAfter(now))next=next.plusDays(1)
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next.toInstant().toEpochMilli(),pending(context))
    }
    @android.annotation.SuppressLint("MissingPermission") // allowed() checks runtime permission before posting.
    suspend fun receive(c:Context,action:String?){
        val settings=SettingsRepository(c).values.first()
        if(!settings.remindersEnabled){schedule(c,false);return}
        schedule(c,true)
        if(action!=ACTION||!allowed(c))return
        val dao=RentDatabase.get(c).dao()
        val entries=agenda(dao.properties().first(),dao.inspections().first(),dao.repairDates().first(),dao.keyDates().first(),dao.events().first())
            .filter{it.date==DateOnly.today()&&it.manual?.done!=true}
        if(entries.isEmpty())return
        val l=Labels(localizedContext(c,settings.language))
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,l.s(R.string.calendar),NotificationManager.IMPORTANCE_DEFAULT))
        val launch=PendingIntent.getActivity(c,11,Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Do not display addresses, names or inspection contents on the lock screen.
        val notification=NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_rentpdf)
            .setContentTitle(l.s(R.string.app_name)).setContentText(l.s(R.string.calendar_reminder_count,entries.size))
            .setAutoCancel(true).setContentIntent(launch).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        manager.notify(11,notification)
    }
}
class ReminderReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val pending=goAsync()
        CoroutineScope(Dispatchers.IO+SupervisorJob()).launch{
            try{Reminders.receive(context.applicationContext,intent.action)}catch(_:Exception){}finally{pending.finish()}
        }
    }
}
