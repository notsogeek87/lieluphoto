package com.hinnka.mycamera.phantom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.hinnka.mycamera.MainActivity
import com.hinnka.mycamera.R
import com.hinnka.mycamera.data.ContentRepository
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Binding from :phantom keeps the single MediaStore observer in MyCameraApplication
// alive and restores the main process after a sticky restart. Only it reads DataStore.
class PhantomProcessingService : Service() {
    private val scope = MainScope()
    private val binder = Binder()

    override fun onBind(intent: Intent): IBinder {
        scope.launch {
            if (!PhantomMonitorService.enabled(applicationContext)) {
                PhantomMonitorService.sync(applicationContext, false)
            }
        }
        return binder
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

class PhantomMonitorService : Service() {
    private var bound = false
    private val processing = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) = Unit // Android reconnects automatically.
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        val title = getString(R.string.ghost_mode)
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ghost_solid)
            .setContentTitle(title)
            .setContentText(getString(R.string.phantom_samsung))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            startForeground(7312, notification)
            running = true
        } catch (e: IllegalStateException) {
            Log.w(CHANNEL, "Foreground start restricted", e)
            stopSelf()
        } catch (e: SecurityException) {
            Log.w(CHANNEL, "Foreground permission unavailable", e)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) return START_NOT_STICKY
        if (!bound) {
            bound = bindService(Intent(this, PhantomProcessingService::class.java), processing, BIND_AUTO_CREATE)
            if (!bound) {
                Log.w(CHANNEL, "Cannot bind photo processing")
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        if (bound) unbindService(processing)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "phantom_monitor"
        internal var running = false
            private set

        suspend fun enabled(context: Context): Boolean =
            ContentRepository.getInstance(context).userPreferencesRepository.userPreferences.first().phantomMode

        fun sync(context: Context, active: Boolean) {
            if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) return
            val intent = Intent(context, PhantomMonitorService::class.java)
            if (!active) {
                context.stopService(intent)
            } else {
                try {
                    context.startForegroundService(intent)
                } catch (e: IllegalStateException) {
                    Log.w(CHANNEL, "Retry when the app returns to foreground", e)
                } catch (e: SecurityException) {
                    Log.w(CHANNEL, "Cannot start Phantom monitor", e)
                }
            }
        }
    }
}

class PhantomBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) return
        val pending = goAsync()
        val app = context.applicationContext
        MainScope().launch {
            try {
                if (PhantomMonitorService.enabled(app)) PhantomMonitorService.sync(app, true)
            } finally {
                pending.finish()
            }
        }
    }
}
