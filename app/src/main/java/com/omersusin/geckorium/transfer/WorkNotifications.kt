package com.omersusin.geckorium.transfer

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.omersusin.geckorium.MainActivity
import com.omersusin.geckorium.MigrationService
import com.omersusin.geckorium.R
import com.omersusin.geckorium.ui.kit.CategoryLook
import com.omersusin.geckorium.ui.run.RunText

/**
 * All notifications of the app.
 *
 * - Progress: silent, ongoing, with a Cancel action. Android 16 shows it as a
 *   Live Update with one segment per category and a chip in the status bar.
 * - Result: only when the app is not on screen.
 */
object WorkNotifications {

    const val PROGRESS_ID = 4101
    private const val RESULT_ID = 4102
    private const val CHANNEL_PROGRESS = "profile_transfer"
    private const val CHANNEL_RESULT = "transfer_result"

    fun progress(context: Context, state: WorkState): Notification {
        ensureChannels(context)
        return if (Build.VERSION.SDK_INT >= 36) liveUpdate(context, state)
        else classic(context, state)
    }

    fun update(context: Context, state: WorkState.Active) = post(context, PROGRESS_ID, progress(context, state))

    fun postResult(context: Context, state: WorkState) {
        ensureChannels(context)
        val (title, text) = when (state) {
            is WorkState.Transferred -> RunText.headline(context, state) to route(context, state.request)
            is WorkState.Restored -> RunText.headline(context, state) to state.targetLabel
            else -> return
        }
        post(
            context, RESULT_ID,
            NotificationCompat.Builder(context, CHANNEL_RESULT)
                .setSmallIcon(R.drawable.ic_stat_gecko)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openApp(context))
                .setAutoCancel(true)
                .setColor(ContextCompat.getColor(context, R.color.md_primary))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .build()
        )
    }

    fun cancelResult(context: Context) = NotificationManagerCompat.from(context).cancel(RESULT_ID)

    private fun classic(context: Context, state: WorkState): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_gecko)
            .setContentTitle(title(context, state))
            .setContentText(text(context, state))
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setColor(ContextCompat.getColor(context, R.color.md_primary))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (state is WorkState.Active) {
            builder.setProgress(100, state.percent.coerceAtLeast(0), state.percent < 0)
                .setWhen(state.startedAt)
                .setUsesChronometer(true)
        }
        if (state is WorkState.Transferring && !state.cancelling) {
            builder.addAction(0, context.getString(R.string.action_cancel), cancelIntent(context))
        }
        return builder.build()
    }

    @RequiresApi(36)
    private fun liveUpdate(context: Context, state: WorkState): Notification {
        val percent = (state as? WorkState.Active)?.percent ?: 0
        val builder = Notification.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_gecko)
            .setContentTitle(title(context, state))
            .setContentText(text(context, state))
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setColor(ContextCompat.getColor(context, R.color.md_primary))
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            // The builder method for this only exists in later minor releases.
            .addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
        val style = Notification.ProgressStyle()
            .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_stat_gecko))
        if (percent < 0) {
            style.setProgressIndeterminate(true)
        } else {
            val rows = (state as? WorkState.Transferring)?.tallies.orEmpty()
            style.setProgressSegments(
                if (rows.isEmpty()) listOf(Notification.ProgressStyle.Segment(100))
                else rows.mapIndexed { i, row ->
                    val length = 100 / rows.size + if (i < 100 % rows.size) 1 else 0
                    Notification.ProgressStyle.Segment(length)
                        .setColor(CategoryLook.of(row.category).tone.accent(context))
                }
            )
            style.setProgress(percent)
            builder.setShortCriticalText("$percent%")
        }
        builder.setStyle(style)
        if (state is WorkState.Active) builder.setWhen(state.startedAt).setShowWhen(true)
        if (state is WorkState.Transferring && !state.cancelling) {
            builder.addAction(
                Notification.Action.Builder(
                    null as Icon?, context.getString(R.string.action_cancel), cancelIntent(context)
                ).build()
            )
        }
        return builder.build()
    }

    private fun title(context: Context, state: WorkState): String = when (state) {
        is WorkState.Transferring -> route(context, state.request)
        is WorkState.Restoring -> RunText.now(context, state)
        else -> context.getString(R.string.app_name)
    }

    private fun text(context: Context, state: WorkState): String = when (state) {
        is WorkState.Transferring -> RunText.now(context, state)
        else -> context.getString(R.string.notif_keep_closed)
    }

    private fun route(context: Context, request: TransferRequest) =
        context.getString(R.string.route_a_to_b, request.source.label, request.target.label)

    private fun openApp(context: Context) = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_SHOW_WORK)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun cancelIntent(context: Context) = PendingIntent.getService(
        context, 1,
        Intent(context, MigrationService::class.java).setAction(MigrationService.ACTION_CANCEL),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun post(context: Context, id: Int, notification: Notification) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (allowed) runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    private fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(
                    CHANNEL_PROGRESS,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.notification_channel_description)
                    setShowBadge(false)
                },
                NotificationChannel(
                    CHANNEL_RESULT,
                    context.getString(R.string.notif_channel_result),
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        )
    }
}
