package space.csky.callmaster.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import space.csky.callmaster.MainActivity
import space.csky.callmaster.OpenWebActivity
import space.csky.callmaster.R

object Notifications {
    const val CH_EVENTS = "events"
    const val CH_PERMISSIONS = "permissions"
    const val CH_QUESTIONS = "questions"
    const val CH_SERVICE = "service"
    const val CH_MISC = "misc"

    const val ID_SERVICE = 1
    const val ID_STOPPED = 2

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val events = NotificationChannel(
            CH_EVENTS,
            context.getString(R.string.channel_events),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_events_desc)
            enableVibration(true)
        }
        val permissions = NotificationChannel(
            CH_PERMISSIONS,
            context.getString(R.string.channel_permissions),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_permissions_desc)
            enableVibration(true)
        }
        val questions = NotificationChannel(
            CH_QUESTIONS,
            context.getString(R.string.channel_questions),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_questions_desc)
            enableVibration(true)
        }
        val service = NotificationChannel(
            CH_SERVICE,
            context.getString(R.string.channel_service),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_service_desc)
            setShowBadge(false)
        }
        val misc = NotificationChannel(
            CH_MISC,
            context.getString(R.string.channel_misc),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.channel_misc_desc)
        }
        manager.createNotificationChannels(listOf(events, permissions, questions, service, misc))
    }

    fun eventNotificationId(sessionId: String): Int =
        10_000 + (sessionId.hashCode() and 0x3F_FFFF)

    fun permissionNotificationId(requestId: String): Int =
        20_000 + (requestId.hashCode() and 0x1F_FFFF)

    fun formNotificationId(formId: String): Int =
        30_000 + (formId.hashCode() and 0x1F_FFFF)

    fun serviceNotification(
        context: Context,
        endpointLabel: String,
        remaining: String?,
        durationMin: Int,
        forever: Boolean,
    ): Notification {
        val text = if (forever || remaining == null) {
            context.getString(R.string.notif_service_text_forever, endpointLabel)
        } else {
            context.getString(R.string.notif_service_text, endpointLabel, remaining)
        }
        val builder = NotificationCompat.Builder(context, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(context.getString(R.string.notif_service_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentIntent(context))
            .addAction(0, context.getString(R.string.action_stop), serviceAction(context, ConnectionService.ACTION_STOP, 1))

        if (!forever) {
            val extendMs = if (durationMin > 0) durationMin * 60_000L else 30 * 60_000L
            builder.addAction(
                0,
                context.getString(R.string.action_extend, durationMin.coerceAtLeast(1)),
                serviceAction(
                    context,
                    ConnectionService.ACTION_EXTEND,
                    2,
                    ConnectionService.EXTRA_ADD_MS to extendMs,
                ),
            )
        }
        return builder.build()
    }

    fun eventNotification(
        context: Context,
        title: String,
        text: String,
        subText: String?,
        silent: Boolean,
        onlyAlertOnce: Boolean,
    ): Notification {
        val builder = NotificationCompat.Builder(context, CH_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setSilent(silent)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(webIntent(context))
            .addAction(0, context.getString(R.string.action_open_web), webIntent(context))
            .setGroup(CH_EVENTS)
        if (!subText.isNullOrBlank()) {
            builder.setSubText(subText)
        }
        return builder.build()
    }

    fun permissionNotification(
        context: Context,
        sessionId: String,
        requestId: String,
        title: String,
        text: String,
        silent: Boolean,
    ): Notification {
        val builder = NotificationCompat.Builder(context, CH_PERMISSIONS)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setSilent(silent)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(webIntent(context))
            .addAction(
                0,
                context.getString(R.string.action_allow),
                replyAction(context, sessionId, requestId, "once", 0),
            )
            .addAction(
                0,
                context.getString(R.string.action_always),
                replyAction(context, sessionId, requestId, "always", 1),
            )
            .addAction(
                0,
                context.getString(R.string.action_reject),
                replyAction(context, sessionId, requestId, "reject", 2),
            )
        return builder.build()
    }

    fun questionNotification(
        context: Context,
        title: String,
        text: String,
        silent: Boolean,
    ): Notification {
        return NotificationCompat.Builder(context, CH_QUESTIONS)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setSilent(silent)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(webIntent(context))
            .addAction(0, context.getString(R.string.action_open_web), webIntent(context))
            .build()
    }

    fun stoppedNotification(context: Context, reason: String, resumeMin: Int): Notification {
        val durationMs = if (resumeMin > 0) resumeMin * 60_000L else 0L
        val builder = NotificationCompat.Builder(context, CH_MISC)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(context.getString(R.string.notif_stopped_title))
            .setContentText(reason)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(contentIntent(context))
            .addAction(
                0,
                context.getString(R.string.action_restart),
                serviceAction(
                    context,
                    ConnectionService.ACTION_START,
                    3,
                    ConnectionService.EXTRA_DURATION_MS to durationMs,
                ),
            )
        return builder.build()
    }

    private fun webIntent(context: Context): PendingIntent {
        val intent = Intent(context, OpenWebActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            4300,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun serviceAction(
        context: Context,
        action: String,
        requestCode: Int,
        vararg extras: Pair<String, Long>,
    ): PendingIntent {
        val intent = Intent(context, ConnectionService::class.java).setAction(action)
        extras.forEach { (key, value) -> intent.putExtra(key, value) }
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun replyAction(
        context: Context,
        sessionId: String,
        requestId: String,
        decision: String,
        index: Int,
    ): PendingIntent {
        val intent = Intent(context, ConnectionService::class.java).apply {
            action = ConnectionService.ACTION_REPLY
            putExtra(ConnectionService.EXTRA_SESSION_ID, sessionId)
            putExtra(ConnectionService.EXTRA_REQUEST_ID, requestId)
            putExtra(ConnectionService.EXTRA_DECISION, decision)
        }
        val requestCode = 100 + (requestId.hashCode() and 0xFFFF) * 4 + index
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
