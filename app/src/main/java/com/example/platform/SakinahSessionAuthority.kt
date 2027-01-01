package com.example.platform

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.R
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.SakinahActiveSessionEntity
import com.example.data.local.SakinahBlockedWebsiteEntity
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SessionTimeEvaluation(
    val isExpired: Boolean,
    val remainingMillis: Long?, // null = open-ended
    val effectiveNowWallMs: Long,
    val clockTamperDetected: Boolean,
    val crossedReboot: Boolean
)

/**
 * Authoritative, UI-independent state snapshot published by [SakinahSessionAuthority].
 * Closing, minimizing, or killing SakinahBlockActivity NEVER changes this state.
 */
data class SakinahAuthorityState(
    val isInitialized: Boolean = false,
    val primarySession: SakinahActiveSessionEntity? = null,
    val liveSessions: List<SakinahActiveSessionEntity> = emptyList(),
    val effectiveRemainingMillis: Long? = null,
    val restoredAfterReboot: Boolean = false,
    val clockTamperDetected: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val overlayPermissionGranted: Boolean = false,
    val lastReconcileReason: String = "",
    val lastReconcileAtMs: Long = 0L,
    val lastBlockedDomain: String? = null,
    val lastBlockedPackage: String? = null
) {
    val hasActiveSession: Boolean get() = primarySession != null
    val isFullPhoneActive: Boolean
        get() = liveSessions.any { it.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE }
}

/**
 * Single authoritative, UI-independent manager for all Sakinah locking sessions.
 *
 * Guarantees:
 * - Persisted in Room (and mirrored to Direct-Boot device-protected storage for LOCKED_BOOT_COMPLETED).
 * - Survives Activity destruction, closing SakinahBlockActivity, process death, and device reboot.
 * - Preserves original scheduled end time; NEVER restarts session duration from zero.
 * - Never restores sessions whose scheduled end time has already passed.
 * - Detects wall-clock forward/backward tampering via monotonic elapsedRealtime anchors within a boot
 *   and caps backward-shifted durations across reboots.
 */
object SakinahSessionAuthority {

    private const val CLOCK_DRIFT_TOLERANCE_MS = 60_000L

    private val mutex = Mutex()
    private val _state = MutableStateFlow(SakinahAuthorityState())
    val state: StateFlow<SakinahAuthorityState> = _state.asStateFlow()

    fun readBootCount(context: Context): Int = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)

    /**
     * Pure clock-tamper-safe evaluator for a single session.
     *
     * Same boot (`bootCount` matches and monotonic anchor valid):
     * - Uses `wallClockAnchorMs + (nowElapsedMs - elapsedRealtimeAnchorMs)` so jumping the
     *   device clock forward or backward CANNOT bypass or extend the active session.
     *
     * Across reboot (`bootCount` changed or missing):
     * - Preserves original `endEpochMillis` against real wall clock `nowWallMs`.
     * - Detects backward clock shift relative to `wallClockAnchorMs`/`startEpochMillis` and caps
     *   remaining duration to `scheduledDurationMs` so users cannot prolong sessions indefinitely.
     */
    fun evaluateSessionTime(
        session: SakinahActiveSessionEntity,
        nowWallMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): SessionTimeEvaluation {
        val endMs = session.endEpochMillis
            ?: return SessionTimeEvaluation(
                isExpired = false,
                remainingMillis = null,
                effectiveNowWallMs = nowWallMs,
                clockTamperDetected = false,
                crossedReboot = session.bootCount >= 0 && currentBootCount >= 0 && session.bootCount != currentBootCount
            )

        val hasSameBootAnchor = session.bootCount >= 0 &&
            currentBootCount >= 0 &&
            session.bootCount == currentBootCount &&
            session.elapsedRealtimeAnchorMs > 0L &&
            session.wallClockAnchorMs > 0L &&
            nowElapsedMs >= session.elapsedRealtimeAnchorMs

        if (hasSameBootAnchor) {
            val elapsedSinceAnchor = nowElapsedMs - session.elapsedRealtimeAnchorMs
            val expectedWallNow = session.wallClockAnchorMs + elapsedSinceAnchor
            val driftMs = abs(nowWallMs - expectedWallNow)
            val tampered = driftMs > CLOCK_DRIFT_TOLERANCE_MS || session.clockTamperDetected
            val remaining = (endMs - expectedWallNow).coerceAtLeast(0L)
            return SessionTimeEvaluation(
                isExpired = expectedWallNow >= endMs,
                remainingMillis = remaining,
                effectiveNowWallMs = expectedWallNow,
                clockTamperDetected = tampered,
                crossedReboot = false
            )
        }

        val crossedReboot = session.bootCount >= 0 &&
            currentBootCount >= 0 &&
            session.bootCount != currentBootCount

        // Check for suspicious backward clock jump after reboot
        val referenceWall = maxOf(session.startEpochMillis, session.wallClockAnchorMs)
        val jumpedBackward = referenceWall > 0L && (nowWallMs + CLOCK_DRIFT_TOLERANCE_MS) < referenceWall
        val rawRemaining = endMs - nowWallMs
        val maxAllowedDuration = session.scheduledDurationMs
            ?: (endMs - session.startEpochMillis).takeIf { it > 0L }

        val effectiveRemaining = if (jumpedBackward && maxAllowedDuration != null) {
            rawRemaining.coerceIn(0L, maxAllowedDuration)
        } else {
            rawRemaining.coerceAtLeast(0L)
        }

        val tampered = jumpedBackward || session.clockTamperDetected
        return SessionTimeEvaluation(
            isExpired = rawRemaining <= 0L,
            remainingMillis = effectiveRemaining,
            effectiveNowWallMs = nowWallMs,
            clockTamperDetected = tampered,
            crossedReboot = crossedReboot
        )
    }

    /**
     * Reconciles all active sessions in Room against current wall clock, monotonic clock,
     * and boot count. Safe to call on app start, process recreation, reboot, TIME_SET,
     * Accessibility connect, or guard tick.
     */
    suspend fun reconcile(
        context: Context,
        reason: String,
        isAfterReboot: Boolean = false,
        nowWallOverrideMs: Long? = null,
        nowElapsedOverrideMs: Long? = null,
        bootCountOverride: Int? = null
    ): SakinahAuthorityState = mutex.withLock {
        val app = context.applicationContext as? MawaqeetApp ?: return@withLock _state.value
        val db = app.container.database
        return@withLock reconcileWithDatabase(
            context = context.applicationContext,
            db = db,
            reason = reason,
            isAfterReboot = isAfterReboot,
            nowWallMs = nowWallOverrideMs ?: System.currentTimeMillis(),
            nowElapsedMs = nowElapsedOverrideMs ?: SystemClock.elapsedRealtime(),
            currentBootCount = bootCountOverride ?: readBootCount(context.applicationContext)
        )
    }

    /** Testable internal reconciliation using an explicit [MawaqeetDatabase] and clocks. */
    suspend fun reconcileWithDatabase(
        context: Context,
        db: MawaqeetDatabase,
        reason: String,
        isAfterReboot: Boolean,
        nowWallMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): SakinahAuthorityState {
        val dao = db.sakinahDao()
        val effectiveIsAfterReboot = isAfterReboot || SakinahDirectBootStore.readMirror(context).pendingRebootReconcile
        val activeRows = dao.getActiveSessionsOnce()
        val live = mutableListOf<SakinahActiveSessionEntity>()
        var anyRebootRestored = false
        var anyClockTamper = false
        var primaryRemaining: Long? = null

        for (sess in activeRows) {
            val eval = evaluateSessionTime(sess, nowWallMs, nowElapsedMs, currentBootCount)
            if (eval.isExpired) {
                val endReason = if (effectiveIsAfterReboot || eval.crossedReboot) "REBOOT_EXPIRED" else "COMPLETED"
                dao.finishSession(sess.id, endReason, eval.effectiveNowWallMs)
                if (!sess.completionSoundPlayed) {
                    dao.markCompletionSoundPlayed(sess.id)
                    val s = runCatching { db.settingsDao().getSettingsOnce() }.getOrNull()
                    if (s != null) {
                        SakinahSoundEffects.playSessionComplete(
                            context = context,
                            enabled = s.sakinahCompleteSoundEnabled,
                            key = s.sakinahCompleteSoundKey
                        )
                    }
                }
                if (!sess.completionNotificationSent) {
                    dao.markCompletionNotificationSent(sess.id)
                    runCatching { notifySessionCompleted(context, db, sess, endReason) }
                        .onFailure { Log.e("SakinahAuthority", "Failed posting completion notification for session=${sess.id}", it) }
                }
                continue
            }

            val restoredFlag = sess.restoredAfterReboot || effectiveIsAfterReboot || eval.crossedReboot
            val tamperFlag = sess.clockTamperDetected || eval.clockTamperDetected
            val shouldUpdateAnchor = eval.crossedReboot ||
                sess.bootCount < 0 ||
                sess.elapsedRealtimeAnchorMs <= 0L ||
                sess.wallClockAnchorMs <= 0L ||
                restoredFlag != sess.restoredAfterReboot ||
                tamperFlag != sess.clockTamperDetected

            val normalized = sess.copy(
                wallClockAnchorMs = if (eval.crossedReboot || sess.wallClockAnchorMs <= 0L) nowWallMs else sess.wallClockAnchorMs,
                elapsedRealtimeAnchorMs = if (eval.crossedReboot || sess.elapsedRealtimeAnchorMs <= 0L) nowElapsedMs else sess.elapsedRealtimeAnchorMs,
                bootCount = if (currentBootCount >= 0 && (eval.crossedReboot || sess.bootCount < 0)) currentBootCount else sess.bootCount,
                restoredAfterReboot = restoredFlag,
                clockTamperDetected = tamperFlag
            )

            if (shouldUpdateAnchor) {
                dao.updateSessionRecoveryFlags(
                    id = normalized.id,
                    wallClockAnchorMs = normalized.wallClockAnchorMs,
                    elapsedRealtimeAnchorMs = normalized.elapsedRealtimeAnchorMs,
                    bootCount = normalized.bootCount,
                    restoredAfterReboot = normalized.restoredAfterReboot,
                    clockTamperDetected = normalized.clockTamperDetected
                )
            }

            if (restoredFlag) anyRebootRestored = true
            if (tamperFlag) anyClockTamper = true
            live.add(normalized)
        }

        val primary = live.sortedWith(
            compareByDescending<SakinahActiveSessionEntity> { it.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE }
                .thenByDescending { it.mode == "STRICT" }
                .thenBy { it.endEpochMillis ?: Long.MAX_VALUE }
        ).firstOrNull()

        if (primary != null) {
            primaryRemaining = evaluateSessionTime(primary, nowWallMs, nowElapsedMs, currentBootCount).remainingMillis
            SakinahDirectBootStore.writeActiveMirror(
                context = context,
                sessionId = primary.id,
                title = primary.title,
                mode = primary.mode,
                startEpochMillis = primary.startEpochMillis,
                endEpochMillis = primary.endEpochMillis ?: 0L,
                scheduledDurationMs = primary.scheduledDurationMs ?: 0L,
                bootCount = primary.bootCount
            )
            SakinahDirectBootStore.clearPendingReconcile(context)
        } else {
            SakinahDirectBootStore.clearMirror(context)
        }

        val snapshot = SakinahAuthorityState(
            isInitialized = true,
            primarySession = primary,
            liveSessions = live,
            effectiveRemainingMillis = primaryRemaining,
            restoredAfterReboot = anyRebootRestored,
            clockTamperDetected = anyClockTamper,
            accessibilityConnected = SakinahAccessibilityService.instance != null,
            overlayPermissionGranted = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false),
            lastReconcileReason = reason,
            lastReconcileAtMs = nowWallMs,
            lastBlockedDomain = _state.value.lastBlockedDomain,
            lastBlockedPackage = _state.value.lastBlockedPackage
        )
        _state.value = snapshot

        if (primary == null) {
            SakinahOverlayEnforcer.dismiss()
            SakinahMultiWindowLockGuard.reset(context)
            SakinahGuardService.stop(context)
        } else {
            SakinahGuardService.ensureRunning(context)
        }
        return snapshot
    }

    /**
     * Starts a new locking session through the single authority, capturing wall-clock,
     * monotonic elapsedRealtime, and bootCount anchors plus Direct-Boot mirror.
     */
    suspend fun startSession(
        context: Context,
        session: SakinahActiveSessionEntity,
        nowWallMs: Long = System.currentTimeMillis(),
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Long = mutex.withLock {
        val app = context.applicationContext as MawaqeetApp
        val db = app.container.database
        val bootCount = readBootCount(context.applicationContext)
        val durationMs = session.endEpochMillis?.let { (it - session.startEpochMillis).coerceAtLeast(0L) }
        val anchored = session.copy(
            isActive = true,
            scheduledDurationMs = session.scheduledDurationMs ?: durationMs,
            wallClockAnchorMs = nowWallMs,
            elapsedRealtimeAnchorMs = nowElapsedMs,
            bootCount = bootCount,
            restoredAfterReboot = false,
            clockTamperDetected = false
        )
        val id = db.sakinahDao().upsertSession(anchored)
        val settings = runCatching { db.settingsDao().getSettingsOnce() }.getOrNull()
        if (settings != null && !anchored.startSoundPlayed) {
            db.sakinahDao().markStartSoundPlayed(id)
            SakinahSoundEffects.playSessionStart(
                context = context.applicationContext,
                enabled = settings.sakinahStartSoundEnabled,
                key = settings.sakinahStartSoundKey
            )
        }
        reconcileWithDatabase(
            context = context.applicationContext,
            db = db,
            reason = "SESSION_STARTED",
            isAfterReboot = false,
            nowWallMs = nowWallMs,
            nowElapsedMs = nowElapsedMs,
            currentBootCount = bootCount
        )
        // Lock the physical screen once for this NEW session (prefers biometric-safe Accessibility action on API 28+).
        // Unlocking later will NOT re-lock because the guard records this session ID before locking.
        val isFullPhone = anchored.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE
        val autoLockEnabled = settings?.sakinahAutoLockDeviceOnStart ?: true
        SakinahDeviceLockCoordinator.lockOnceForNewSession(
            context = context.applicationContext,
            sessionId = id,
            autoLockEnabled = autoLockEnabled,
            isFullPhoneSession = isFullPhone,
            allowDeviceAdminFallback = false
        )
        id
    }

    /** Synchronously updates in-memory authority + launch transition window before starting an allowed app. */
    fun preAuthorizeSingleVisibleApp(sessionId: Long, packageName: String?) {
        val current = _state.value
        val updatedLive = current.liveSessions.map { s ->
            if (s.id == sessionId) s.copy(activeAuthorizedPackage = packageName) else s
        }
        val updatedPrimary = if (current.primarySession?.id == sessionId) {
            current.primarySession.copy(activeAuthorizedPackage = packageName)
        } else current.primarySession
        _state.value = current.copy(liveSessions = updatedLive, primarySession = updatedPrimary)
        SakinahUsageMonitor.recordAuthorizedLaunch(sessionId, packageName)
    }

    /** Authorizes a single visible package selected by the user from «التطبيقات المسموح بها». */
    suspend fun authorizeSingleVisibleApp(context: Context, sessionId: Long, packageName: String?) = mutex.withLock {
        preAuthorizeSingleVisibleApp(sessionId, packageName)
        val app = context.applicationContext as? MawaqeetApp ?: return@withLock
        val db = app.container.database
        db.sakinahDao().updateActiveAuthorizedPackage(sessionId, packageName)
        reconcileWithDatabase(
            context = context.applicationContext,
            db = db,
            reason = "AUTHORIZED_APP_CHANGED",
            isAfterReboot = false,
            nowWallMs = System.currentTimeMillis(),
            nowElapsedMs = SystemClock.elapsedRealtime(),
            currentBootCount = readBootCount(context.applicationContext)
        )
    }

    /** Clears single authorized visible app (called on violation so user must re-select after unlock). */
    suspend fun clearAuthorizedVisibleApp(context: Context, sessionId: Long) {
        authorizeSingleVisibleApp(context, sessionId, null)
    }

    /** Persists that the green checkmark completion animation was shown once for this session. */
    suspend fun markCompletionAnimationShown(context: Context, sessionId: Long) {
        val app = context.applicationContext as? MawaqeetApp ?: return
        runCatching { app.container.database.sakinahDao().markCompletionAnimationShown(sessionId) }
    }

    /**
     * Explicitly stops a session (manual stop for normal mode, or verified Emergency PIN override).
     * Never called by Activity onStop/onDestroy/finish().
     */
    suspend fun stopSession(context: Context, sessionId: Long, reason: String) = mutex.withLock {
        val app = context.applicationContext as? MawaqeetApp ?: return@withLock
        val db = app.container.database
        SakinahUsageMonitor.clearAuthorizedLaunchTransition()
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        db.sakinahDao().finishSession(sessionId, reason, nowWall)
        reconcileWithDatabase(
            context = context.applicationContext,
            db = db,
            reason = reason,
            isAfterReboot = false,
            nowWallMs = nowWall,
            nowElapsedMs = nowElapsed,
            currentBootCount = readBootCount(context.applicationContext)
        )
    }

    fun recordLastBlockEvent(blockedPackage: String?, blockedDomain: String?) {
        _state.value = _state.value.copy(
            lastBlockedPackage = blockedPackage,
            lastBlockedDomain = blockedDomain
        )
    }

    /** Utility for building a website-blocking decision against the current Room DB state. */
    suspend fun evaluateCurrentWebsite(
        context: Context,
        browserPkg: String,
        candidateHost: String
    ): SakinahBlockDecision {
        val app = context.applicationContext as? MawaqeetApp ?: return SakinahBlockDecision(false)
        val db = app.container.database
        val settings = db.settingsDao().getSettingsOnce() ?: return SakinahBlockDecision(false)
        val auth = reconcile(context, "WEBSITE_CHECK")
        if (auth.liveSessions.none { it.enableWebsiteBlocking }) return SakinahBlockDecision(false)
        val websites: List<SakinahBlockedWebsiteEntity> = db.sakinahDao().getEnabledBlockedWebsitesOnce()
        val decision = SakinahUsageMonitor.evaluateWebsite(
            browserPkg = browserPkg,
            browserHost = candidateHost,
            settings = settings,
            activeSessions = auth.liveSessions,
            blockedWebsites = websites,
            nowMillis = auth.lastReconcileAtMs
        )
        if (decision.shouldBlock) {
            recordLastBlockEvent(browserPkg, decision.blockedDomain)
        }
        return decision
    }

    private suspend fun notifySessionCompleted(
        context: Context,
        db: MawaqeetDatabase,
        session: SakinahActiveSessionEntity,
        endReason: String
    ) {
        val appContext = context.applicationContext
        val settings = db.settingsDao().getSettingsOnce() ?: return
        val groups = runCatching { db.systemMetaDao().observeNotificationGroups().first() }.getOrDefault(emptyList())
        val sakinahGroup = groups.firstOrNull { it.groupKey == "SAKINAH" }
        if (ReminderReceiver.shouldSuppressDisplay(settings, sakinahGroup, "SAKINAH")) {
            Log.i("SakinahAuthority", "Suppressed completion notification for session=${session.id} due to user settings/quiet hours")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w("SakinahAuthority", "POST_NOTIFICATIONS denied; cannot post completion notification for session=${session.id}")
            return
        }

        ReminderScheduler(appContext).ensureNotificationChannels()
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            action = "com.mawaqeet.app.ACTION_OPEN_SAKINAH_${session.id}"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "sakinah")
        }
        val notifId = 7800 + (session.id.toInt() and 0xFFF)
        val openPi = PendingIntent.getActivity(
            appContext,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (settings.hideSensitiveNotifContent) {
            "انتهت مدة القفل بنجاح"
        } else {
            "انتهت مدة القفل بنجاح"
        }
        val defaultNeutralBody = settings.sakinahCompletionMessage.ifBlank {
            "أحسنت، لقد التزمت بالمدة التي حددتها لنفسك. يمكنك الآن متابعة يومك."
        }
        val body = when {
            settings.hideSensitiveNotifContent -> "افتح التطبيق للاطلاع على التفاصيل"
            endReason == "REBOOT_EXPIRED" -> "انتهت مدة القفل أثناء إعادة التشغيل وأُعيد فتح الهاتف بنجاح."
            else -> defaultNeutralBody
        }
        val largeIcon = NotificationIconHelper.roundedLargeIcon(appContext)
        val notification = NotificationCompat.Builder(appContext, NotificationChannels.SAKINAH)
            .setSmallIcon(R.drawable.ic_notif_sakinah)
            .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .apply {
                if (settings.hideSensitiveNotifContent) {
                    setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                }
            }
            .build()

        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, notification)
        Log.i("SakinahAuthority", "Posted completion notification id=$notifId for session=${session.id} reason=$endReason")
    }
}
