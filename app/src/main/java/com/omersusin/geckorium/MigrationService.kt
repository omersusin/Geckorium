package com.omersusin.geckorium

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.omersusin.geckorium.transfer.WorkNotifications
import com.omersusin.geckorium.transfer.WorkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while a profile is being written and shows progress.
 *
 * The service never owns the work. It watches the coordinator and stops itself
 * when nothing is active. Nobody else may call `stopService`: stopping between
 * `startForegroundService` and `startForeground` crashes the app with
 * "Context.startForegroundService() did not then call Service.startForeground()".
 */
class MigrationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val transfers = graph.transfers
        if (intent?.action == ACTION_CANCEL) transfers.cancel()
        // Go foreground first, always, even when the work has ended meanwhile.
        val foreground = enterForeground(WorkNotifications.progress(this, transfers.state.value))
        if (!foreground || transfers.state.value !is WorkState.Active) {
            leave()
            return START_NOT_STICKY
        }
        if (watcher == null) {
            watcher = scope.launch {
                transfers.state.collect { state ->
                    if (state is WorkState.Active) {
                        WorkNotifications.update(this@MigrationService, state)
                        delay(NOTIFICATION_INTERVAL_MS)
                    } else {
                        leave()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun leave() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun enterForeground(notification: Notification): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                WorkNotifications.PROGRESS_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(WorkNotifications.PROGRESS_ID, notification)
        }
        true
    } catch (e: Exception) {
        // A refused notification must not abort the transfer. The wake lock and
        // the root process keep it moving.
        Log.w("Geckorium", "Foreground start refused: ${e.javaClass.simpleName}")
        false
    }

    companion object {
        const val ACTION_CANCEL = "com.omersusin.geckorium.action.CANCEL_WORK"
        private const val NOTIFICATION_INTERVAL_MS = 700L

        fun start(context: Context) {
            val app = context.applicationContext
            runCatching {
                ContextCompat.startForegroundService(app, Intent(app, MigrationService::class.java))
            }
        }
    }
}
