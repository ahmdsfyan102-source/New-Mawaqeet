package com.example.ui.screens.sakinah

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.SakinahPermissionHelper
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.theme.*
import kotlinx.coroutines.delay

private data class InstalledAppInfo(val packageName: String, val label: String)

private fun loadLaunchableApps(pm: PackageManager, selfPackage: String): List<InstalledAppInfo> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return runCatching {
        pm.queryIntentActivities(intent, 0)
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == selfPackage) return@mapNotNull null
                val label = ri.loadLabel(pm).toString().ifBlank { pkg }
                InstalledAppInfo(pkg, label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }.getOrDefault(emptyList())
}

/**
 * Full Sakinah (Focus & Device Usage) module:
 * - 5-page auto-rotating summary carousel (10s interval, loops 5->1, manual swipe stops auto for session)
 * - 6 areas: Immediate Lock + Presets, Scheduled Lock (conflict detection), Geofences (7-day log),
 *   Daily Usage Limits (00:00 reset, locked once active), Statistics, and 12-card Sakinah Settings.
 * - Uses minimal launcher <queries> intent (Play policy compliant, no QUERY_ALL_PACKAGES).
 * - Clearly documents Android OS enforcement limitations honestly.
 */
@Composable
fun SakinahScreen(
    settings: AppSettingsEntity,
    appLists: List<SakinahAppListEntity>,
    presets: List<SakinahPresetEntity>,
    schedules: List<SakinahScheduleEntity>,
    sessions: List<SakinahActiveSessionEntity>,
    geofences: List<SakinahGeofenceEntity>,
    geofenceLogs: List<SakinahGeofenceLogEntity>,
    dailyLimits: List<SakinahDailyLimitEntity>,
    nowMillis: Long,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertAppEntry: (SakinahAppListEntity) -> Unit,
    onDeleteAppEntry: (SakinahAppListEntity) -> Unit,
    onUpsertPreset: (SakinahPresetEntity) -> Unit,
    onDeletePreset: (SakinahPresetEntity) -> Unit,
    onUpsertSchedule: (SakinahScheduleEntity) -> Unit,
    onDeleteSchedule: (SakinahScheduleEntity) -> Unit,
    onStartSession: (SakinahActiveSessionEntity) -> Unit,
    onStopSession: (Long, String) -> Unit,
    onUpsertGeofence: (SakinahGeofenceEntity) -> Unit,
    onDeleteGeofence: (SakinahGeofenceEntity) -> Unit,
    onUpsertDailyLimit: (SakinahDailyLimitEntity) -> Unit,
    onDeleteDailyLimit: (SakinahDailyLimitEntity) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val installedApps = remember(context) { loadLaunchableApps(context.packageManager, context.packageName) }

    var activeTab by remember { mutableIntStateOf(0) } // 0=Overview, 1=Immediate, 2=Schedule, 3=Geofence, 4=Limits, 5=Stats, 6=Settings
    val activeSessions = remember(sessions, nowMillis) {
        sessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }
    }
    val hasActiveStrict = activeSessions.any { it.mode == "STRICT" }

    var showStartDialog by remember { mutableStateOf(false) }
    var showPresetDialog by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var editingSchedule by remember { mutableStateOf<SakinahScheduleEntity?>(null) }
    var conflictWarning by remember { mutableStateOf<Pair<SakinahScheduleEntity, SakinahScheduleEntity>?>(null) }
    var showGeofenceDialog by remember { mutableStateOf(false) }
    var editingGeofence by remember { mutableStateOf<SakinahGeofenceEntity?>(null) }
    var showLimitDialog by remember { mutableStateOf(false) }
    var showAppPickerForScope by remember { mutableStateOf<String?>(null) }
    var showStrictInfoDialog by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var permStatus by remember { mutableStateOf(SakinahPermissionHelper.check(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permStatus = SakinahPermissionHelper.check(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    if (showSettingsSubPage(activeTab)) {
        SakinahSettingsPage(
            settings = settings,
            appLists = appLists,
            activeSessions = activeSessions,
            hasActiveStrict = hasActiveStrict,
            installedApps = installedApps,
            onBack = { activeTab = 0 },
            onUpdateSettings = onUpdateSettings,
            onUpsertAppEntry = onUpsertAppEntry,
            onDeleteAppEntry = onDeleteAppEntry
        )
        return
    }

    if (showAppPickerForScope != null) {
        val scopeKey = showAppPickerForScope!!
        val existingPkgs = appLists.filter { it.listScope == scopeKey }.map { it.packageName }.toSet()
        InstalledAppPickerDialog(
            apps = installedApps,
            initialSelected = existingPkgs,
            title = if (scopeKey == "GENERAL_ALLOWED") "التطبيقات المسموح بها" else "التطبيقات المراد تقييدها",
            onDismiss = { showAppPickerForScope = null },
            onSave = { picked ->
                appLists.filter { it.listScope == scopeKey && it.packageName !in picked.map { p -> p.packageName }.toSet() }
                    .forEach { onDeleteAppEntry(it) }
                picked.forEach { app ->
                    onUpsertAppEntry(SakinahAppListEntity(app.packageName, app.label, scopeKey, isAllowed = scopeKey.endsWith("ALLOWED")))
                }
                showAppPickerForScope = null
            }
        )
    }

    if (showStartDialog) {
        StartImmediateLockDialog(
            installedApps = installedApps,
            presets = presets,
            defaultPhrase = settings.sakinahBlockPhrase,
            defaultBlocked = appLists.filter { it.listScope == "GENERAL_BLOCKED" }.map { it.packageName }.toSet(),
            onDismiss = { showStartDialog = false },
            onStart = { title, durationMin, mode, scope, blocked, phrase ->
                val endMs = if (durationMin <= 0) null else System.currentTimeMillis() + durationMin * 60_000L
                onStartSession(
                    SakinahActiveSessionEntity(
                        title = title,
                        sourceType = "IMMEDIATE",
                        mode = mode,
                        restrictionScope = scope,
                        startEpochMillis = System.currentTimeMillis(),
                        endEpochMillis = endMs,
                        blockedPackagesCsv = blocked.joinToString(","),
                        customMessage = phrase
                    )
                )
                showStartDialog = false
            }
        )
    }

    if (showPresetDialog) {
        CreatePresetDialog(
            installedApps = installedApps,
            onDismiss = { showPresetDialog = false },
            onSave = { onUpsertPreset(it); showPresetDialog = false }
        )
    }

    if (showScheduleDialog || editingSchedule != null) {
        ScheduleEditorDialog(
            existing = editingSchedule,
            use24Hour = settings.use24Hour,
            onDismiss = { showScheduleDialog = false; editingSchedule = null },
            onSave = { candidate ->
                val conflict = schedules.firstOrNull { MawaqeetExtendedRepository.schedulesOverlap(candidate, it) }
                if (conflict != null) {
                    conflictWarning = candidate to conflict
                } else {
                    onUpsertSchedule(candidate)
                    showScheduleDialog = false
                    editingSchedule = null
                }
            }
        )
    }

    if (conflictWarning != null) {
        val (cand, existing) = conflictWarning!!
        AlertDialog(
            onDismissRequest = { conflictWarning = null },
            title = { Text("تعارض في الجداول الزمنية") },
            text = {
                Text("يتعارض الجدول «${cand.title}» مع الجدول «${existing.title}» في نفس اليوم والوقت. يجب حل التعارض قبل الحفظ.")
            },
            confirmButton = {
                Button(onClick = {
                    onUpsertSchedule(existing.copy(isPaused = true))
                    onUpsertSchedule(cand)
                    conflictWarning = null
                    showScheduleDialog = false
                    editingSchedule = null
                }) { Text("إيقاف القديم وحفظ الجديد") }
            },
            dismissButton = {
                TextButton(onClick = { conflictWarning = null }) { Text("العودة للتعديل") }
            }
        )
    }

    if (showGeofenceDialog || editingGeofence != null) {
        InteractiveGeoPickerDialog(
            existing = editingGeofence,
            defaultLat = settings.latitude,
            defaultLon = settings.longitude,
            onDismiss = { showGeofenceDialog = false; editingGeofence = null },
            onSave = {
                onUpsertGeofence(it)
                showGeofenceDialog = false
                editingGeofence = null
            }
        )
    }

    if (showLimitDialog) {
        DailyLimitEditorDialog(
            installedApps = installedApps,
            timeZoneId = settings.timeZoneId,
            onDismiss = { showLimitDialog = false },
            onSave = { onUpsertDailyLimit(it); showLimitDialog = false }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        // Honest Android platform status note
        item {
            if (!settings.sakinahEnabled) {
                SakinahCard(tintColor = tokens.goldContainer, borderColor = tokens.gold.copy(alpha = 0.5f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.PauseCircleOutline, contentDescription = null, tint = tokens.goldText)
                        Text("ميزة سكينة متوقفة حالياً من إعدادات سكينة.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // 5-page auto-rotating carousel (10s interval; manual swipe stops auto-rotation for this session)
        item {
            SakinahSummaryCarousel(
                activeSessions = activeSessions,
                schedules = schedules,
                geofences = geofences,
                dailyLimits = dailyLimits,
                nowMillis = nowMillis,
                timeZoneId = settings.timeZoneId,
                use24Hour = settings.use24Hour
            )
        }

        // Area Tabs
        item {
            val tabs = listOf(
                0 to "الكل",
                1 to "القفل الفوري",
                2 to "المجدول",
                3 to "الجغرافي",
                4 to "الحد اليومي",
                5 to "الإحصائيات",
                6 to "الإعدادات"
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(tabs) { (idx, label) ->
                    FilterChip(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        label = { Text(label) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_tab_$idx")
                    )
                }
            }
        }

        // Live permission readiness card if core monitoring permissions are missing
        if (!permStatus.usageAccessGranted || !permStatus.accessibilityGranted) {
            item {
                SakinahCard(tintColor = tokens.goldContainer, borderColor = tokens.gold.copy(alpha = 0.5f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("أذونات المراقبة الاختيارية لسكينة", style = MaterialTheme.typography.titleSmall, color = tokens.onGoldContainer)
                        Text(
                            buildString {
                                if (!permStatus.usageAccessGranted) append("• الوصول إلى بيانات الاستخدام غير مفعّل (مطلوب لحساب الحدود اليومية).\n")
                                if (!permStatus.accessibilityGranted) append("• خدمة إمكانية الوصول غير مفعّلة (تُستخدم فقط لمعرفة اسم التطبيق المفتوح لعرض شاشة التذكير، دون قراءة أي محتوى).")
                            }.trim(),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.onGoldContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!permStatus.usageAccessGranted) {
                                OutlinedButton(
                                    onClick = { SakinahPermissionHelper.openUsageAccessSettings(context) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) { Text("بيانات الاستخدام") }
                            }
                            if (!permStatus.accessibilityGranted) {
                                OutlinedButton(
                                    onClick = { SakinahPermissionHelper.openAccessibilitySettings(context) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) { Text("إمكانية الوصول") }
                            }
                        }
                    }
                }
            }
        }

        // Active sessions banner if any
        if (activeSessions.isNotEmpty() && (activeTab == 0 || activeTab == 1)) {
            items(activeSessions, key = { "active_${it.id}" }) { sess ->
                val remainingMs = sess.endEpochMillis?.let { (it - nowMillis).coerceAtLeast(0L) }
                SakinahCard(
                    tintColor = tokens.selectedContainer,
                    borderColor = tokens.gold,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            if (sess.mode == "STRICT") Icons.Rounded.Lock else Icons.Rounded.SelfImprovement,
                            contentDescription = null,
                            tint = tokens.goldText
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sess.title, style = MaterialTheme.typography.titleSmall, color = tokens.onSelectedContainer)
                            Text(
                                buildString {
                                    append(if (sess.restrictionScope == "FULL_PHONE") "قفل الهاتف بالكامل" else "تطبيقات محددة")
                                    append(" • ")
                                    append(if (sess.mode == "STRICT") "صارم" else "عادي")
                                    append(" • ")
                                    append(if (remainingMs != null) FormatUtils.formatCountdown(remainingMs) else "مفتوح المدة")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText
                            )
                        }
                        if (sess.mode != "STRICT") {
                            OutlinedButton(
                                onClick = { onStopSession(sess.id, "MANUAL_STOP") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("إيقاف") }
                        } else {
                            AssistChip(
                                onClick = { showStrictInfoDialog = true },
                                label = { Text("مقفل") },
                                leadingIcon = { Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
            }
        }

        // 1. Immediate Lock + Presets
        if (activeTab == 0 || activeTab == 1) {
            item {
                SakinahSectionHeader("القفل الفوري والجلسات الجاهزة", Icons.Rounded.LockClock) {
                    Button(
                        onClick = { showStartDialog = true },
                        enabled = settings.sakinahEnabled,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_start_immediate")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("بدء جلسة")
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { showAppPickerForScope = "GENERAL_BLOCKED" },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("المحظورة (${appLists.count { it.listScope == "GENERAL_BLOCKED" }})") }
                    OutlinedButton(
                        onClick = { showPresetDialog = true },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("+ قالب جاهز") }
                }
            }
            if (presets.isEmpty() && activeTab == 1) {
                item {
                    MawaqeetEmptyState(Icons.Rounded.Bookmarks, "لا توجد جلسات جاهزة", "احفظ جلسة تركيز متكررة لتشغيلها بنقرة واحدة.")
                }
            } else {
                items(presets, key = { "preset_${it.id}" }) { preset ->
                    SakinahCard(contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(accentColorByKey(preset.colorKey).resolve(tokens.isDark).copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.SelfImprovement, contentDescription = null, tint = tokens.accentTextOnCard(preset.colorKey))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(preset.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${if (preset.restrictionScope == "FULL_PHONE") "الهاتف بالكامل" else "تطبيقات محددة"} • ${if (preset.durationMinutes == 0) "مفتوح" else "${preset.durationMinutes} د"} • ${if (preset.mode == "STRICT") "صارم" else "عادي"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.secondaryText
                                )
                            }
                            Button(
                                onClick = {
                                    val endMs = if (preset.durationMinutes <= 0) null else System.currentTimeMillis() + preset.durationMinutes * 60_000L
                                    onStartSession(
                                        SakinahActiveSessionEntity(
                                            title = preset.name,
                                            sourceType = "IMMEDIATE",
                                            mode = preset.mode,
                                            restrictionScope = preset.restrictionScope,
                                            startEpochMillis = System.currentTimeMillis(),
                                            endEpochMillis = endMs,
                                            blockedPackagesCsv = preset.blockedPackagesCsv,
                                            allowedPackagesCsv = preset.allowedPackagesCsv,
                                            customMessage = preset.customMessage
                                        )
                                    )
                                },
                                enabled = settings.sakinahEnabled,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("تشغيل") }
                            IconButton(onClick = { onDeletePreset(preset) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف القالب")
                            }
                        }
                    }
                }
            }
        }

        // 2. Scheduled Lock
        if (activeTab == 0 || activeTab == 2) {
            item {
                SakinahSectionHeader("الجداول التلقائية", Icons.Rounded.Schedule) {
                    FilledTonalButton(
                        onClick = { editingSchedule = null; showScheduleDialog = true },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("+ جدول") }
                }
            }
            if (schedules.isEmpty()) {
                item {
                    MawaqeetEmptyState(Icons.Rounded.EventRepeat, "لا توجد جداول مجدولة", "أضف أوقات تركيز تلقائية مع كشف التعارضات قبل الحفظ.")
                }
            } else {
                items(schedules, key = { "sched_${it.id}" }) { sch ->
                    val sH = sch.startMinutesOfDay / 60
                    val sM = sch.startMinutesOfDay % 60
                    val eH = sch.endMinutesOfDay / 60
                    val eM = sch.endMinutesOfDay % 60
                    SakinahCard(onClick = { editingSchedule = sch }, contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sch.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${FormatUtils.formatHourMinute(sH, sM, settings.use24Hour)} - ${FormatUtils.formatHourMinute(eH, eM, settings.use24Hour)} • ${if (sch.mode == "STRICT") "صارم" else "عادي"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.secondaryText
                                )
                                if (sch.isPaused) {
                                    Text("متوقف مؤقتاً", style = MaterialTheme.typography.labelSmall, color = tokens.goldText)
                                }
                            }
                            Switch(
                                checked = !sch.isPaused,
                                onCheckedChange = { onUpsertSchedule(sch.copy(isPaused = !it)) }
                            )
                            IconButton(onClick = { onDeleteSchedule(sch) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الجدول")
                            }
                        }
                    }
                }
            }
        }

        // 3. Geofences
        if (activeTab == 0 || activeTab == 3) {
            item {
                SakinahSectionHeader("النطاقات الجغرافية", Icons.Rounded.LocationOn) {
                    FilledTonalButton(
                        onClick = { showGeofenceDialog = true },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("+ موقع") }
                }
            }
            if (geofences.isEmpty()) {
                item {
                    MawaqeetEmptyState(Icons.Rounded.MyLocation, "لا توجد نطاقات جغرافية", "حدد موقعاً كالمسجد أو الجامعة لتفعيل سكينة عند الدخول أو الخروج.")
                }
            } else {
                items(geofences, key = { "geo_${it.id}" }) { gf ->
                    val statusLabel = when {
                        gf.lastConfirmedInside -> "داخل النطاق"
                        gf.lastFixMillis != null && gf.pendingState == "UNKNOWN" -> "خارج النطاق"
                        else -> "قيد التحديد"
                    }
                    SakinahCard(
                        onClick = { editingGeofence = gf },
                        contentPadding = 12.dp,
                        modifier = Modifier.testTag("sakinah_geofence_card_${gf.id}")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(gf.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${WebMercatorMath.formatRadiusAr(gf.radiusMeters)} • ${if (gf.triggerType == "ENTER") "عند الدخول" else "عند الخروج"} • $statusLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.secondaryText
                                )
                                if (gf.addressLabel.isNotBlank()) {
                                    Text(
                                        gf.addressLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.goldText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { editingGeofence = gf },
                                modifier = Modifier.testTag("sakinah_geofence_edit_${gf.id}")
                            ) {
                                Icon(Icons.Rounded.EditLocationAlt, contentDescription = "تعديل الموقع على الخريطة", tint = tokens.goldText)
                            }
                            Switch(checked = gf.isEnabled, onCheckedChange = { onUpsertGeofence(gf.copy(isEnabled = it)) })
                            IconButton(onClick = { onDeleteGeofence(gf) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف النطاق")
                            }
                        }
                    }
                }
            }
            if (activeTab == 3 && geofenceLogs.isNotEmpty()) {
                item {
                    Text("سجل آخر 7 أيام", style = MaterialTheme.typography.titleSmall, color = tokens.goldText)
                }
                items(geofenceLogs.take(20), key = { "glog_${it.id}" }) { log ->
                    SakinahCard(contentPadding = 10.dp) {
                        Text("${log.geofenceName} — ${log.eventType}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text(FormatUtils.formatDateShortAr(log.timestampMillis, settings.timeZoneId), style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                }
            }
        }

        // 4. Daily Usage Limits
        if (activeTab == 0 || activeTab == 4) {
            item {
                SakinahSectionHeader("الحد اليومي للاستخدام", Icons.Rounded.HourglassBottom) {
                    FilledTonalButton(
                        onClick = { showLimitDialog = true },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("+ حد يومي") }
                }
            }
            item {
                Text(
                    "يُعاد تصفير الحدود تلقائياً الساعة 00:00 حسب المنطقة الزمنية. القواعد الفعّالة تُقفل حتى منتصف الليل.",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
            }
            if (dailyLimits.isEmpty()) {
                item {
                    MawaqeetEmptyState(Icons.Rounded.DataUsage, "لا توجد حدود يومية", "أضف حداً للاستخدام اليومي العام للهاتف أو لتطبيق محدد.")
                }
            } else {
                items(dailyLimits, key = { "lim_${it.targetKey}" }) { lim ->
                    val pct = (lim.usedMinutesToday.toFloat() / lim.limitMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                    SakinahCard(contentPadding = 12.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(lim.displayLabel, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${lim.usedMinutesToday} / ${lim.limitMinutes} دقيقة" + if (lim.isLockedToday) " • مقفل حتى 00:00" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (lim.isLockedToday) tokens.warningColor else tokens.secondaryText
                                    )
                                }
                                Switch(
                                    checked = lim.isEnabled,
                                    enabled = !lim.isLockedToday,
                                    onCheckedChange = { onUpsertDailyLimit(lim.copy(isEnabled = it)) }
                                )
                                IconButton(
                                    enabled = !lim.isLockedToday,
                                    onClick = { onDeleteDailyLimit(lim) }
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الحد اليومي")
                                }
                            }
                            LinearProgressIndicator(
                                progress = { pct },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                color = if (pct >= 1f) tokens.errorColor else tokens.gold
                            )
                        }
                    }
                }
            }
        }

        // 5. Statistics
        if (activeTab == 0 || activeTab == 5) {
            item {
                SakinahSectionHeader("إحصائيات سكينة", Icons.Rounded.BarChart) {}
            }
            item {
                val totalSessions = sessions.size
                val completedSessions = sessions.count { !it.isActive && it.endReason != "MANUAL_STOP" }
                val totalMinutes = sessions.sumOf { s ->
                    val end = s.endEpochMillis ?: nowMillis
                    ((end - s.startEpochMillis) / 60_000L).coerceAtLeast(0L)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SakinahCard(modifier = Modifier.weight(1f), contentPadding = 12.dp) {
                        Text(FormatUtils.ltr("$totalSessions"), style = MaterialTheme.typography.headlineSmall, color = tokens.goldText)
                        Text("إجمالي الجلسات", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    SakinahCard(modifier = Modifier.weight(1f), contentPadding = 12.dp) {
                        Text(FormatUtils.ltr("$completedSessions"), style = MaterialTheme.typography.headlineSmall, color = tokens.successColor)
                        Text("جلسات مكتملة", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    SakinahCard(modifier = Modifier.weight(1f), contentPadding = 12.dp) {
                        Text(FormatUtils.ltr("${totalMinutes}د"), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                        Text("زمن التركيز", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                }
            }
        }

        // Honest Android platform limitation disclosure
        item {
            SakinahCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = tokens.infoColor, modifier = Modifier.size(18.dp))
                    Text(
                        "ملاحظة تقنية: يعتمد التطبيق على واجهات أندرويد القياسية دون صلاحيات نظام جذرية؛ لذلك لا يمكن فرض منع مطلق على مستوى النظام أو قفل شاشات الإعدادات بالكامل دون إذن إمكانية الوصول أو بيانات الاستخدام.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                }
            }
        }
    }

    if (showStrictInfoDialog) {
        AlertDialog(
            onDismissRequest = { showStrictInfoDialog = false },
            title = { Text("الوضع الصارم نشط") },
            text = {
                Text("يمنع الوضع الصارم إيقاف الجلسة يدوياً من داخل التطبيق حتى ينتهي الوقت المحدد تلقائياً. لا يمنع التطبيق الوصول لإعدادات أندرويد أو إلغاء التثبيت.")
            },
            confirmButton = {
                TextButton(onClick = { showStrictInfoDialog = false }) { Text("حسناً") }
            }
        )
    }
}

private fun showSettingsSubPage(tab: Int) = tab == 6

@Composable
private fun SakinahSectionHeader(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, trailing: @Composable () -> Unit) {
    val tokens = LocalMawaqeetTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(20.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun SakinahSummaryCarousel(
    activeSessions: List<SakinahActiveSessionEntity>,
    schedules: List<SakinahScheduleEntity>,
    geofences: List<SakinahGeofenceEntity>,
    dailyLimits: List<SakinahDailyLimitEntity>,
    nowMillis: Long,
    timeZoneId: String,
    use24Hour: Boolean
) {
    val tokens = LocalMawaqeetTokens.current
    val pagerState = rememberPagerState(pageCount = { 5 })
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()
    var autoRotateEnabled by remember { mutableStateOf(true) }

    // Manual swipe permanently stops auto-rotation for this session
    LaunchedEffect(isDragged) {
        if (isDragged) autoRotateEnabled = false
    }
    LaunchedEffect(autoRotateEnabled) {
        while (autoRotateEnabled) {
            delay(10_000L)
            if (!autoRotateEnabled) break
            val next = (pagerState.currentPage + 1) % 5
            pagerState.animateScrollToPage(next)
        }
    }

    val activeSchedulesCount = schedules.count { !it.isPaused }
    val firstActive = activeSessions.firstOrNull()
    val nextSchedule = schedules.firstOrNull { !it.isPaused }
    val activeGeos = geofences.count { it.isEnabled }
    val totalFocusMins = activeSessions.sumOf { s -> ((nowMillis - s.startEpochMillis) / 60_000L).coerceAtLeast(0L) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
            SakinahCard(
                tintColor = if (page == 0 && firstActive != null) tokens.selectedContainer else null,
                borderColor = tokens.gold.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                when (page) {
                    0 -> {
                        Text("الحالة الحالية للقفل", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                        Text(
                            if (firstActive != null) "${firstActive.title} — نشط الآن" else "لا توجد جلسة تركيز نشطة",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            if (firstActive != null) "الوضع: ${if (firstActive.mode == "STRICT") "صارم" else "عادي"}" else "ابدأ جلسة فورية أو فعّل جدولاً تلقائياً.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.secondaryText
                        )
                    }
                    1 -> {
                        Text("الجداول المفعّلة", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                        Text("$activeSchedulesCount جداول نشطة", style = MaterialTheme.typography.titleMedium)
                        Text("مجموع الجداول المسجلة: ${schedules.size}", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                    }
                    2 -> {
                        Text("مدة التركيز الجارية", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                        Text(FormatUtils.ltr("$totalFocusMins دقيقة"), style = MaterialTheme.typography.titleMedium)
                        Text("متجدد تلقائياً أثناء الجلسات النشطة", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                    }
                    3 -> {
                        Text("الجدول القادم", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                        Text(nextSchedule?.title ?: "لا يوجد جدول قادم", style = MaterialTheme.typography.titleMedium)
                        Text(
                            nextSchedule?.let {
                                FormatUtils.formatHourMinute(it.startMinutesOfDay / 60, it.startMinutesOfDay % 60, use24Hour)
                            } ?: "أضف جدولاً لتنظيم أوقاتك",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.secondaryText
                        )
                    }
                    else -> {
                        Text("النطاقات والحدود اليومية", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                        Text("$activeGeos نطاقات • ${dailyLimits.count { it.isEnabled }} حدود يومية", style = MaterialTheme.typography.titleMedium)
                        Text("سجل النطاقات محفوظ لآخر 7 أيام", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(5) { idx ->
                val active = pagerState.currentPage == idx
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .height(6.dp)
                        .width(if (active) 20.dp else 6.dp)
                        .clip(CircleShape)
                        .background(if (active) tokens.gold else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                )
            }
            if (!autoRotateEnabled) {
                Spacer(Modifier.width(8.dp))
                Text("إيقاف تلقائي", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
            }
        }
    }
}

@Composable
private fun InstalledAppPickerDialog(
    apps: List<InstalledAppInfo>,
    initialSelected: Set<String>,
    title: String,
    onDismiss: () -> Unit,
    onSave: (List<InstalledAppInfo>) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>().apply { addAll(initialSelected) } }
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps
        else apps.filter { it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MawaqeetSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "بحث في التطبيقات المثبّتة...",
                    modifier = Modifier.fillMaxWidth()
                )
                if (filtered.isEmpty()) {
                    Text("لا توجد تطبيقات مطابقة.", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                        items(filtered, key = { it.packageName }) { app ->
                            val isChecked = app.packageName in selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        if (isChecked) selected.remove(app.packageName) else selected.add(app.packageName)
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = isChecked, onCheckedChange = { c ->
                                    if (c) { if (!selected.contains(app.packageName)) selected.add(app.packageName) }
                                    else selected.remove(app.packageName)
                                })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(apps.filter { it.packageName in selected }) }) {
                Text("حفظ (${selected.size})")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun StartImmediateLockDialog(
    installedApps: List<InstalledAppInfo>,
    presets: List<SakinahPresetEntity>,
    defaultPhrase: String,
    defaultBlocked: Set<String>,
    onDismiss: () -> Unit,
    onStart: (String, Int, String, String, Set<String>, String) -> Unit
) {
    var title by remember { mutableStateOf("جلسة تركيز") }
    var duration by remember { mutableIntStateOf(30) }
    var customMin by remember { mutableStateOf("30") }
    var mode by remember { mutableStateOf("NORMAL") }
    var scope by remember { mutableStateOf("FULL_PHONE") }
    var phrase by remember { mutableStateOf(defaultPhrase) }
    var showCustom by remember { mutableStateOf(false) }

    val durations = listOf(15 to "15 د", 30 to "30 د", 45 to "45 د", 60 to "1 س", 120 to "2 س", 180 to "3 س", 300 to "5 س", 0 to "مفتوح")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("بدء جلسة قفل فوري") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("اسم الجلسة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("نطاق التقييد", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = scope == "FULL_PHONE",
                        onClick = { scope = "FULL_PHONE" },
                        label = { Text("الهاتف بالكامل") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = scope == "SELECTED_APPS",
                        onClick = { scope = "SELECTED_APPS" },
                        label = { Text("تطبيقات محددة") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
                if (scope == "FULL_PHONE") {
                    Text(
                        "يقيد الاستخدام العادي للهاتف ويعيد شاشة سكينة عند العودة للرئيسية أو فتح أي تطبيق غير مستثنى، مع بقاء مكالمات الطوارئ متاحة دائماً.",
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalMawaqeetTokens.current.goldText
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(durations) { (min, lbl) ->
                        FilterChip(selected = !showCustom && duration == min, onClick = { showCustom = false; duration = min }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                    item {
                        FilterChip(selected = showCustom, onClick = { showCustom = true }, label = { Text("مخصص") }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                if (showCustom) {
                    OutlinedTextField(value = customMin, onValueChange = { customMin = it.filter(Char::isDigit) }, label = { Text("عدد الدقائق") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = mode == "NORMAL", onClick = { mode = "NORMAL" }, label = { Text("عادي") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = mode == "STRICT", onClick = { mode = "STRICT" }, label = { Text("صارم") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                OutlinedTextField(value = phrase, onValueChange = { phrase = it }, label = { Text("رسالة التذكير") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                if (scope == "SELECTED_APPS") {
                    Text("التطبيقات المحظورة الحالية: ${defaultBlocked.size} (من أصل ${installedApps.size})", style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val mins = if (showCustom) customMin.toIntOrNull() ?: 30 else duration
                onStart(title.ifBlank { "جلسة تركيز" }, mins, mode, scope, defaultBlocked, phrase)
            }) { Text("بدء") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun CreatePresetDialog(
    installedApps: List<InstalledAppInfo>,
    onDismiss: () -> Unit,
    onSave: (SakinahPresetEntity) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("45") }
    var mode by remember { mutableStateOf("NORMAL") }
    var scope by remember { mutableStateOf("FULL_PHONE") }
    var msg by remember { mutableStateOf("وقتك أمانة — استمر في تركيزك") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إنشاء جلسة جاهزة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = duration, onValueChange = { duration = it.filter(Char::isDigit) }, label = { Text("المدة بالدقائق (0 = مفتوح)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = scope == "FULL_PHONE", onClick = { scope = "FULL_PHONE" }, label = { Text("الهاتف بالكامل") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = scope == "SELECTED_APPS", onClick = { scope = "SELECTED_APPS" }, label = { Text("تطبيقات محددة") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = mode == "NORMAL", onClick = { mode = "NORMAL" }, label = { Text("عادي") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = mode == "STRICT", onClick = { mode = "STRICT" }, label = { Text("صارم") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                OutlinedTextField(value = msg, onValueChange = { msg = it }, label = { Text("رسالة الجلسة") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = { onSave(SakinahPresetEntity(name = name.trim(), durationMinutes = duration.toIntOrNull() ?: 30, mode = mode, restrictionScope = scope, customMessage = msg)) }
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun ScheduleEditorDialog(
    existing: SakinahScheduleEntity?,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
    onSave: (SakinahScheduleEntity) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var startHour by remember { mutableIntStateOf((existing?.startMinutesOfDay ?: 540) / 60) }
    var endHour by remember { mutableIntStateOf((existing?.endMinutesOfDay ?: 660) / 60) }
    var mode by remember { mutableStateOf(existing?.mode ?: "NORMAL") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة جدول تلقائي" else "تعديل الجدول") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("اسم الجدول") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("من ${FormatUtils.formatHourMinute(startHour, 0, use24Hour)}", modifier = Modifier.weight(1f))
                    IconButton(onClick = { startHour = (startHour + 23) % 24 }) { Icon(Icons.Rounded.Remove, contentDescription = "إنقاص البداية") }
                    IconButton(onClick = { startHour = (startHour + 1) % 24 }) { Icon(Icons.Rounded.Add, contentDescription = "زيادة البداية") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("إلى ${FormatUtils.formatHourMinute(endHour, 0, use24Hour)}", modifier = Modifier.weight(1f))
                    IconButton(onClick = { endHour = (endHour + 23) % 24 }) { Icon(Icons.Rounded.Remove, contentDescription = "إنقاص النهاية") }
                    IconButton(onClick = { endHour = (endHour + 1) % 24 }) { Icon(Icons.Rounded.Add, contentDescription = "زيادة النهاية") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = mode == "NORMAL", onClick = { mode = "NORMAL" }, label = { Text("عادي") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = mode == "STRICT", onClick = { mode = "STRICT" }, label = { Text("صارم") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
            }
        },
        confirmButton = {
            Button(
                enabled = title.isNotBlank() && endHour > startHour,
                onClick = {
                    val base = existing ?: SakinahScheduleEntity(title = title.trim(), startMinutesOfDay = startHour * 60, endMinutesOfDay = endHour * 60)
                    onSave(base.copy(title = title.trim(), startMinutesOfDay = startHour * 60, endMinutesOfDay = endHour * 60, mode = mode))
                }
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun DailyLimitEditorDialog(
    installedApps: List<InstalledAppInfo>,
    timeZoneId: String,
    onDismiss: () -> Unit,
    onSave: (SakinahDailyLimitEntity) -> Unit
) {
    var generalMode by remember { mutableStateOf(true) }
    var selectedApp by remember { mutableStateOf(installedApps.firstOrNull()) }
    var minutes by remember { mutableStateOf("120") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة حد استخدام يومي") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = generalMode, onClick = { generalMode = true }, label = { Text("عام للهاتف") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = !generalMode, onClick = { generalMode = false }, label = { Text("تطبيق محدد") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                if (!generalMode && installedApps.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(installedApps.take(30)) { app ->
                            FilterChip(selected = selectedApp?.packageName == app.packageName, onClick = { selectedApp = app }, label = { Text(app.label, maxLines = 1) }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                    }
                }
                OutlinedTextField(value = minutes, onValueChange = { minutes = it.filter(Char::isDigit) }, label = { Text("الحد اليومي (بالدقائق)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = generalMode || selectedApp != null,
                onClick = {
                    val tKey = if (generalMode) "GENERAL_PHONE" else selectedApp!!.packageName
                    val lbl = if (generalMode) "الاستخدام العام للهاتف" else selectedApp!!.label
                    onSave(
                        SakinahDailyLimitEntity(
                            targetKey = tKey,
                            displayLabel = lbl,
                            limitMinutes = (minutes.toIntOrNull() ?: 60).coerceAtLeast(5),
                            lastResetDateIso = MawaqeetRepository.todayIso(timeZoneId)
                        )
                    )
                }
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
