package space.csky.callmaster.service

import android.app.Notification
import android.app.NotificationManager
import android.os.PowerManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import space.csky.callmaster.R
import space.csky.callmaster.data.Endpoint
import space.csky.callmaster.data.Prefs
import space.csky.callmaster.data.ServiceState
import space.csky.callmaster.data.SettingsStore
import space.csky.callmaster.data.isQuietAt
import space.csky.callmaster.net.EventStream
import space.csky.callmaster.net.OpencodeClient
import space.csky.callmaster.net.OpencodeException
import space.csky.callmaster.net.SseFrame
import space.csky.callmaster.util.formatDuration
import space.csky.callmaster.util.minutesOfDayNow
import java.util.Locale

class ConnectionService : Service() {

    companion object {
        const val ACTION_START = "space.csky.callmaster.action.START"
        const val ACTION_STOP = "space.csky.callmaster.action.STOP"
        const val ACTION_EXTEND = "space.csky.callmaster.action.EXTEND"
        const val ACTION_REPLY = "space.csky.callmaster.action.REPLY"

        const val EXTRA_DURATION_MS = "duration_ms"
        const val EXTRA_ADD_MS = "add_ms"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_REQUEST_ID = "request_id"
        const val EXTRA_DECISION = "decision"

        private val SSE_TYPES = listOf(
            "session.step.started",
            "session.step.ended",
            "session.step.failed",
            "session.idle",
            "session.execution.succeeded",
            "session.execution.failed",
            "permission.asked",
            "permission.replied",
            "form.created",
            "form.replied",
            "form.cancelled",
            "session.created",
            "session.renamed",
        )

        fun start(context: Context, durationMin: Int) {
            val intent = Intent(context, ConnectionService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_DURATION_MS, if (durationMin <= 0) 0L else durationMin * 60_000L)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ConnectionService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var monitorJob: Job? = null
    private var stream: EventStream? = null
    private var client: OpencodeClient? = null
    private var endpoint: Endpoint? = null

    private var prefs = Prefs()
    private var forever = true
    private var activeUntil = 0L
    private var startedAt = 0L
    private var lastEventAt = 0L
    private var idleTimeoutMs = 0L
    private var extendOnEvent = true
    private var lastStatusMinute = Int.MIN_VALUE

    private val sessionTitles = mutableMapOf<String, String>()
    private val stepStarted = mutableMapOf<String, Long>()
    private val lastNotificationAt = mutableMapOf<String, Long>()
    private val lastTurnAt = mutableMapOf<String, Long>()
    private val lastSnippet = mutableMapOf<String, String>()

    @Volatile
    private var finishing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> begin(intent.getLongExtra(EXTRA_DURATION_MS, 0L))
            ACTION_STOP -> stopMonitoring(getString(R.string.stop_reason_manual), notify = false)
            ACTION_EXTEND -> extend(intent.getLongExtra(EXTRA_ADD_MS, 0L))
            ACTION_REPLY -> {
                val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
                val requestId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
                val decision = intent.getStringExtra(EXTRA_DECISION).orEmpty()
                if (sessionId.isNotBlank() && requestId.isNotBlank() && decision.isNotBlank()) {
                    replyPermission(sessionId, requestId, decision)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun begin(durationMs: Long) {
        if (monitorJob?.isActive == true) {
            extend(durationMs)
            return
        }
        finishing = false
        startedAt = SystemClock.elapsedRealtime()
        lastEventAt = startedAt
        forever = durationMs <= 0
        activeUntil = if (forever) 0L else startedAt + durationMs
        lastStatusMinute = Int.MIN_VALUE
        ServiceState.reset(ServiceState.Phase.CONNECTING)
        ServiceState.update {
            it.copy(
                phase = ServiceState.Phase.CONNECTING,
                activeUntil = if (forever) null else activeUntil,
            )
        }
        val initialText = if (forever) null else formatDuration(this, durationMs)
        startForegroundCompat(
            Notifications.serviceNotification(this, "opencode", initialText, 30, forever),
        )
        monitorJob = scope.launch { monitor() }
    }

    private suspend fun monitor() {
        val store = SettingsStore(this)
        prefs = runCatching { store.prefsValue() }.getOrDefault(Prefs())
        val active = runCatching { store.activeEndpointValue() }.getOrNull()
        if (active == null) {
            finish(getString(R.string.main_no_endpoint), notify = false)
            return
        }
        endpoint = active
        idleTimeoutMs = prefs.idleTimeoutMin * 60_000L
        extendOnEvent = prefs.extendOnEvent
        val opencode = OpencodeClient(active.baseUrl, active.token)
        client = opencode

        ServiceState.update {
            it.copy(
                phase = ServiceState.Phase.LISTENING,
                endpointLabel = active.label,
                activeUntil = if (forever) null else activeUntil,
            )
        }
        updateServiceNotification()
        ServiceState.addLog("monitoring", active.authority)

        runCatching { opencode.info() }.onSuccess { info ->
            ServiceState.update { it.copy(serverVersion = info.version) }
            if (active.name.isBlank() && info.hostname.isNotBlank()) {
                runCatching { store.saveEndpoint(active.copy(name = info.hostname)) }
            }
        }
        runCatching { opencode.sessions() }.onSuccess { list ->
            list.forEach { sessionTitles[it.id] = it.displayTitle }
        }

        val ticker = scope.launch { tickerLoop() }
        val eventStream = EventStream(opencode, SSE_TYPES)
        stream = eventStream
        try {
            eventStream.run(
                onOpen = {
                    ServiceState.update { it.copy(connected = true, error = null) }
                    ServiceState.addLog("connection", getString(R.string.main_connected))
                },
                onFrame = { frame -> handleFrame(frame) },
                onFailure = { error ->
                    ServiceState.update { it.copy(connected = false) }
                    ServiceState.addLog(
                        "connection",
                        error.message ?: error.javaClass.simpleName,
                        error = true,
                    )
                },
            )
        } catch (e: OpencodeException) {
            if (e.kind == OpencodeException.Kind.AUTH) {
                finish(getString(R.string.err_auth), notify = true)
            } else {
                finish(e.message ?: getString(R.string.err_network), notify = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            finish(e.message ?: getString(R.string.err_unknown), notify = true)
        } finally {
            ticker.cancel()
            stream = null
        }
    }

    private suspend fun tickerLoop() {
        while (currentCoroutineContext().isActive) {
            delay(1_000)
            val now = SystemClock.elapsedRealtime()
            if (!forever && now >= activeUntil) {
                stopMonitoring(getString(R.string.stop_reason_timeout), notify = true)
                return
            }
            if (idleTimeoutMs > 0) {
                val base = if (extendOnEvent) lastEventAt else startedAt
                if (now - base >= idleTimeoutMs) {
                    stopMonitoring(getString(R.string.stop_reason_idle), notify = true)
                    return
                }
            }
            val remainingMinute = if (forever) -1 else ((activeUntil - now) / 60_000L).toInt()
            if (remainingMinute != lastStatusMinute) {
                lastStatusMinute = remainingMinute
                updateServiceNotification()
            }
        }
    }

    private fun extend(addMs: Long) {
        if (monitorJob?.isActive != true || forever) return
        val delta = if (addMs > 0) addMs else prefs.defaultDurationMin * 60_000L
        if (delta <= 0) return
        activeUntil += delta
        ServiceState.update { it.copy(activeUntil = activeUntil) }
        updateServiceNotification()
        ServiceState.addLog("monitoring", "+${formatDuration(this, delta)}")
    }

    private fun stopMonitoring(reason: String, notify: Boolean) {
        if (finishing) return
        finishing = true
        stream?.cancel()
        client = null
        monitorJob?.cancel()
        monitorJob = null
        ServiceState.update {
            it.copy(
                phase = ServiceState.Phase.IDLE,
                connected = false,
                stopReason = reason,
            )
        }
        if (notify) {
            getSystemService(NotificationManager::class.java)
                ?.notify(Notifications.ID_STOPPED, Notifications.stoppedNotification(this, reason, prefs.defaultDurationMin))
        }
        stopForegroundCompat()
        stopSelf()
    }

    private fun finish(reason: String, notify: Boolean) = stopMonitoring(reason, notify)

    private fun handleFrame(frame: SseFrame) {
        val now = SystemClock.elapsedRealtime()
        lastEventAt = now
        ServiceState.update { it.copy(connected = true) }
        val data = frame.data.optJSONObject("data") ?: JSONObject()
        when (frame.type) {
            "server.connected" -> Unit

            "session.created" -> {
                val id = data.optString("sessionID")
                if (id.isNotBlank()) {
                    val fallback = data.optJSONObject("location")
                        ?.optString("directory")
                        ?.trimEnd('/')
                        ?.substringAfterLast('/')
                        .orEmpty()
                    sessionTitles[id] = data.optString("title").ifBlank {
                        sessionTitles[id] ?: fallback.ifBlank { "opencode" }
                    }
                }
            }

            "session.renamed" -> {
                val id = data.optString("sessionID")
                val title = data.optString("title")
                if (id.isNotBlank() && title.isNotBlank()) sessionTitles[id] = title
            }

            "session.step.started" -> {
                val key = stepKey(data.optString("sessionID"), data.optString("assistantMessageID"))
                if (key != "/") stepStarted[key] = now
            }

            "session.step.ended" -> handleStepEnded(data, now)

            "session.step.failed" -> {
                val message = data.optJSONObject("error")?.optString("message")
                    ?.takeIf { it.isNotBlank() } ?: "step failed"
                ServiceState.addLog("session.step.failed", message, error = true)
            }

            "session.execution.failed" -> handleFailure(data)

            "session.execution.succeeded" -> handleTurnFinished(data, frame.type)

            "session.idle" -> handleTurnFinished(data, frame.type)

            "permission.asked" -> handlePermissionAsked(data)

            "permission.replied" -> handlePermissionReplied(data)

            "form.created" -> handleFormCreated(data)

            "form.replied", "form.cancelled" -> handleFormSettled(data, frame.type)
        }
    }

    private fun handleStepEnded(data: JSONObject, now: Long) {
        val sessionId = data.optString("sessionID")
        val messageId = data.optString("assistantMessageID")
        val started = stepStarted.remove(stepKey(sessionId, messageId))
        val durationMs = if (started != null) now - started else 0L
        val title = sessionTitles[sessionId] ?: "opencode"
        ServiceState.addLog(
            "session.step.ended",
            if (durationMs > 0) "$title · ${formatDuration(this, durationMs)}" else title,
        )

        // Steps are not user-facing notifications: remember the last answer text so the
        // "waiting for you" notification can show it without another round trip later.
        if (prefs.hideText) return
        val opencode = client ?: return
        scope.launch {
            val text = withTimeoutOrNull(1_500) {
                runCatching { opencode.messageText(sessionId, messageId) }.getOrNull()
            }
            if (!text.isNullOrBlank()) {
                lastSnippet[sessionId] = text.replace('\n', ' ').trim().take(240)
            }
        }
    }

    private fun handleTurnFinished(data: JSONObject, type: String) {
        val sessionId = data.optString("sessionID")
        if (sessionId.isBlank()) return
        val title = sessionTitles[sessionId] ?: "opencode"
        val snippet = lastSnippet.remove(sessionId)
        val plainText = if (!snippet.isNullOrBlank()) {
            snippet
        } else {
            getString(R.string.notif_idle_text, title)
        }
        ServiceState.addLog(type, plainText.take(240))
        if (!shouldNotify()) return
        val now = SystemClock.elapsedRealtime()
        val previous = lastTurnAt[sessionId] ?: 0L
        if (now - previous < 5_000L) return
        lastTurnAt[sessionId] = now
        val text = if (prefs.hideText) getString(R.string.notif_hidden_text) else plainText
        val last = lastNotificationAt[sessionId] ?: 0L
        lastNotificationAt[sessionId] = now
        notify(
            Notifications.eventNotificationId(sessionId),
            Notifications.eventNotification(
                this,
                getString(R.string.notif_idle_title),
                text,
                null,
                silent = isQuietNow(),
                onlyAlertOnce = now - last < 3_000L,
            ),
        )
    }

    private fun handleFailure(data: JSONObject) {
        val sessionId = data.optString("sessionID")
        val title = sessionTitles[sessionId] ?: "opencode"
        val message = data.optJSONObject("error")
            ?.optString("message")
            ?.takeIf { it.isNotBlank() }
            ?: data.optString("error").takeIf { it.isNotBlank() }
            ?: getString(R.string.notif_failed_unknown)
        ServiceState.addLog("session.execution.failed", message, error = true)
        if (!shouldNotify()) return
        val text = if (prefs.hideText) {
            getString(R.string.notif_hidden_text)
        } else {
            getString(R.string.notif_failed_text, title, message)
        }
        notify(
            Notifications.eventNotificationId(sessionId),
            Notifications.eventNotification(
                this,
                getString(R.string.notif_failed_title),
                text,
                null,
                silent = isQuietNow(),
                onlyAlertOnce = false,
            ),
        )
    }

    private fun handlePermissionAsked(data: JSONObject) {
        val sessionId = data.optString("sessionID")
        val requestId = data.optString("id").ifBlank { return }
        val action = data.optString("action").ifBlank { "tool" }
        val resources = data.optJSONArray("resources").joinStrings(", ")
        val text = if (resources.isBlank()) {
            getString(R.string.notif_perm_text_none, action)
        } else {
            getString(R.string.notif_perm_text, action, resources)
        }
        ServiceState.addLog("permission.asked", text)
        if (!shouldNotify()) return
        val body = if (prefs.hideText) getString(R.string.notif_hidden_text) else text
        notify(
            Notifications.permissionNotificationId(requestId),
            Notifications.permissionNotification(
                this,
                sessionId,
                requestId,
                getString(R.string.notif_perm_title),
                body,
                silent = isQuietNow(),
            ),
        )
    }

    private fun handlePermissionReplied(data: JSONObject) {
        val requestId = data.optString("requestID")
        if (requestId.isBlank()) return
        getSystemService(NotificationManager::class.java)
            ?.cancel(Notifications.permissionNotificationId(requestId))
        val reply = data.optString("reply")
        ServiceState.addLog("permission.replied", reply)
    }

    private fun replyPermission(sessionId: String, requestId: String, decision: String) {
        scope.launch {
            val opencode = client ?: run {
                val active = runCatching {
                    SettingsStore(this@ConnectionService).activeEndpointValue()
                }.getOrNull() ?: return@launch
                OpencodeClient(active.baseUrl, active.token)
            }
            val ok = runCatching { opencode.replyPermission(sessionId, requestId, decision) }
                .getOrDefault(false)
            val decisionLabel = when (decision) {
                "once" -> getString(R.string.decision_once)
                "always" -> getString(R.string.decision_always)
                else -> getString(R.string.decision_reject)
            }
            if (ok) {
                getSystemService(NotificationManager::class.java)
                    ?.cancel(Notifications.permissionNotificationId(requestId))
                ServiceState.addLog("permission.replied", decisionLabel)
            } else {
                ServiceState.addLog("permission.replied", getString(R.string.err_network), error = true)
            }
            if (ServiceState.state.value.phase == ServiceState.Phase.IDLE) {
                stopSelf()
            }
        }
    }

    private fun handleFormCreated(data: JSONObject) {
        val form = data.optJSONObject("form") ?: return
        val formId = form.optString("id")
        val title = form.optString("title").ifBlank { getString(R.string.notif_question_title) }
        val fields = form.optJSONArray("fields")
        val fieldTitles = (0 until (fields?.length() ?: 0)).mapNotNull { index ->
            fields?.optJSONObject(index)?.optString("title")?.takeIf { it.isNotBlank() }
        }
        val plainText = if (fieldTitles.isEmpty()) {
            title
        } else {
            getString(R.string.notif_question_text, title, fieldTitles.joinToString(", "))
        }
        ServiceState.addLog("form.created", plainText.take(240))
        if (formId.isBlank() || !shouldNotify()) return
        val text = if (prefs.hideText) getString(R.string.notif_hidden_text) else plainText
        notify(
            Notifications.formNotificationId(formId),
            Notifications.questionNotification(
                this,
                getString(R.string.notif_question_title),
                text,
                silent = isQuietNow(),
            ),
        )
    }

    private fun handleFormSettled(data: JSONObject, type: String) {
        val formId = data.optString("id")
        if (formId.isNotBlank()) {
            getSystemService(NotificationManager::class.java)
                ?.cancel(Notifications.formNotificationId(formId))
        }
        ServiceState.addLog(type, data.optString("sessionID"))
    }

    private fun shouldNotify(): Boolean {
        val manager = NotificationManagerCompat.from(this)
        if (!manager.areNotificationsEnabled()) return false
        if (!prefs.onlyScreenOff) return true
        val power = getSystemService(PowerManager::class.java)
        return power?.isInteractive == false
    }

    private fun isQuietNow(): Boolean = isQuietAt(prefs, minutesOfDayNow())

    private fun notify(id: Int, notification: Notification) {
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(id, notification)
        }
    }

    private fun updateServiceNotification() {
        val label = endpoint?.label ?: "opencode"
        val remaining = if (forever) {
            null
        } else {
            formatDuration(this, (activeUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        }
        val notification = Notifications.serviceNotification(
            this,
            label,
            remaining,
            prefs.defaultDurationMin,
            forever,
        )
        notify(Notifications.ID_SERVICE, notification)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                Notifications.ID_SERVICE,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(Notifications.ID_SERVICE, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        stream?.cancel()
        stream = null
        monitorJob?.cancel()
        monitorJob = null
        scope.cancel()
        ServiceState.update {
            it.copy(phase = ServiceState.Phase.IDLE, connected = false)
        }
        super.onDestroy()
    }

    private fun stepKey(sessionId: String, messageId: String): String = "$sessionId/$messageId"
}

private fun JSONArray?.joinStrings(separator: String): String {
    if (this == null || length() == 0) return ""
    return (0 until length()).mapNotNull { optString(it).takeIf { value -> value.isNotBlank() } }
        .joinToString(separator)
}
