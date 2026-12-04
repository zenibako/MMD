package com.mudita.mmd.samples.hermes

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Requests as Android notifications, in their own "Hermes" row of the Kompakt's Notification
 * Inbox. Tapping one opens the Requests screen (buttons for every waiting request, without
 * opening the chat); where the system draws notification buttons (the pull-down shade), Deny /
 * Approve once or a question's choices answer it directly. Answers go from the app with its
 * stored key; nothing sensitive is in the notification.
 */
object RequestNotifications {
    const val CHANNEL = "requests"
    const val ACTION_OPEN_REQUESTS = "com.mudita.mmd.samples.hermes.OPEN_REQUESTS"
    private const val POSTED = "notifiedRequests"

    /** The chat open on screen, whose requests show inline and need no notification. */
    @Volatile var openChat: Pair<String, String>? = null

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Requests waiting on you", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Approvals and questions from Hermes turns"
                },
            )
        }
    }

    /** The notification id for a prompt. */
    fun idFor(promptId: String): Int = ("req:" + promptId).hashCode()

    /**
     * Shows a notification for each of [requests] not yet shown (except the open chat's), and
     * clears ones whose request is no longer waiting. Safe to call after every scan.
     */
    fun sync(context: Context, requests: List<WaitingRequest>) {
        ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val prefs = context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
        val posted = prefs.getStringSet(POSTED, emptySet()).orEmpty()
        val settings = SettingsStore.load(context)
        val shown = requests.filterNot { openChat == (it.profileSlug to it.sessionId) }
        val current = shown.map { it.promptId }.toSet()
        (posted - current).forEach { nm.cancel(idFor(it)) }
        shown.filter { it.promptId !in posted }.forEach { r ->
            val name = ProfileNames.label(settings.baseUrl, settings.profile(r.profileSlug))
            nm.notify(idFor(r.promptId), build(context, r, name))
        }
        prefs.edit().putStringSet(POSTED, current).apply()
    }

    /** Replaces the notification for [promptId] with a short note that goes away by itself. */
    fun settle(context: Context, promptId: String, line: String) {
        ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.notify(
            idFor(promptId),
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_mudita)
                .setContentTitle("Hermes")
                .setContentText(line)
                .setContentIntent(openRequests(context))
                .setAutoCancel(true)
                .setTimeoutAfter(8_000)
                .build(),
        )
        val prefs = context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(POSTED, prefs.getStringSet(POSTED, emptySet()).orEmpty() - promptId).apply()
    }

    private fun openRequests(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_REQUESTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun build(context: Context, r: WaitingRequest, profileName: String): Notification {
        val b = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_mudita)
            .setContentTitle(requestTitle(r, profileName))
            .setContentText(requestText(r))
            .setStyle(Notification.BigTextStyle().bigText(requestText(r) + "\n" + r.sessionTitle))
            .setSubText(r.sessionTitle)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(openRequests(context))
            .setAutoCancel(false)
        val buttons = r.approval?.let { a -> listOf("deny") + quickApproveChoices(a).take(2) }
            ?: r.question?.takeIf { !it.multiSelect }?.choices?.take(3).orEmpty()
        buttons.forEachIndexed { i, answer ->
            val label = if (r.approval != null) (if (answer == "deny") "Deny" else approveChoiceLabel(answer)) else answer
            b.addAction(Notification.Action.Builder(null, label, actionIntent(context, r, answer, i)).build())
        }
        return b.build()
    }

    private fun actionIntent(context: Context, r: WaitingRequest, answer: String, index: Int): PendingIntent {
        val i = Intent(context, RequestActionReceiver::class.java)
            .setAction("answer:" + r.promptId + ":" + index)
            .putExtra("profile", r.profileSlug)
            .putExtra("session", r.sessionId)
            .putExtra("title", r.sessionTitle)
            .putExtra("prompt", r.promptId)
            .putExtra("generation", r.approval?.generation ?: r.question?.target?.generation ?: 0L)
            .putExtra("kind", if (r.approval != null) "approval" else "clarify")
            .putExtra("tool", r.approval?.tool.orEmpty())
            .putExtra("answer", answer)
        return PendingIntent.getBroadcast(context, idFor(r.promptId) + index, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

/** Rebuilds the request a notification button names, from the intent's extras. */
fun requestFromExtras(intent: Intent): WaitingRequest? {
    val profile = intent.getStringExtra("profile") ?: return null
    val session = intent.getStringExtra("session") ?: return null
    val prompt = intent.getStringExtra("prompt") ?: return null
    val generation = intent.getLongExtra("generation", 0L)
    val title = intent.getStringExtra("title").orEmpty()
    return if (intent.getStringExtra("kind") == "clarify") {
        WaitingRequest(profile, session, title, question = Clarification(ClarifyTarget(session, prompt, generation), "", emptyList(), false))
    } else {
        WaitingRequest(
            profile, session, title,
            approval = ApprovalRequest(
                runId = "", requestId = prompt, generation = generation,
                tool = intent.getStringExtra("tool").orEmpty().ifEmpty { "Command" }, summary = "",
                choices = listOf("once", "deny"), sessionId = session,
            ),
        )
    }
}

/** Answers a request from a notification button. */
class RequestActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val r = requestFromExtras(intent) ?: return
        val answer = intent.getStringExtra("answer") ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val outcome = runCatching { answerRequest(context, r, answer) }.getOrElse { ApprovalOutcome.Failed(it.javaClass.simpleName) }
                val line = if (r.approval != null) {
                    approvalOutcomeLine(outcome, r.approval.tool)
                } else {
                    answeredLine(r, outcome).replace("Answer sent.", "Answered: $answer")
                }
                RequestNotifications.settle(context, r.promptId, line)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * After you send from the phone, keeps checking for requests every minute for a while (Android
 * gives an app no live background connection), so an approval that comes up after you've put the
 * phone down still reaches the Notification Inbox. Inexact alarms: no extra permission.
 */
object RequestWatch {
    const val WATCH_MS = 20 * 60 * 1000L
    const val INTERVAL_MS = 60 * 1000L
    private const val UNTIL = "requestWatchUntil"

    /** Watches until [WATCH_MS] from now (extends a running watch). */
    fun start(context: Context) {
        context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE).edit()
            .putLong(UNTIL, System.currentTimeMillis() + WATCH_MS).apply()
        schedule(context)
    }

    fun watching(context: Context, now: Long = System.currentTimeMillis()): Boolean =
        now < context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE).getLong(UNTIL, 0L)

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context, 7, Intent(context, RequestWatchReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + INTERVAL_MS, pi)
    }
}

/** One watch tick: scan, notify, and schedule the next while the watch lasts. */
class RequestWatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!RequestWatch.watching(context)) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val found = runCatching { scanRequests(SettingsStore.load(context)) }.getOrElse {
                    Log.i("Hermes", "Request watch scan failed (${it.javaClass.simpleName})")
                    null
                }
                found?.let { RequestNotifications.sync(context, it) }
            } finally {
                if (RequestWatch.watching(context)) RequestWatch.schedule(context)
                pending.finish()
            }
        }
    }
}
