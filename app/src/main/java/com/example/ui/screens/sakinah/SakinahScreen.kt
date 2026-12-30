package com.example.ui.screens.sakinah

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.*
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.PermissionExplanationDialog
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.LocalMawaqeetTokens
import com.example.ui.theme.accentColorByKey

internal const val TAB_QUICK = 1
internal const val TAB_SCHEDULE = 2
internal const val TAB_LIMITS = 3
internal const val TAB_BLOCKING = 4
internal const val TAB_SETTINGS = 5

/**
 * Redesigned MAWAQEET Sakinah Module with 5-section RTL navigation:
 * 1. القفل السريع (Quick Lock — Dual adjacent circular duration selector + Pre-Lock Confirmation)
 * 2. القفل المجدول (Scheduled Lock — Reuses CircularTimePickerDialog, automatic execution)
 * 3. حد الاستخدام (Daily Usage Limits — preserved with 00:00 reset)
 * 4. قفل التطبيقات والمواقع (Combined App & Website Blocking with real app icons)
 * 5. الإعدادات (Dedicated Sakinah Settings)
 */
@Composable
fun SakinahScreen(
    settings: AppSettingsEntity,
    appLists: List<SakinahAppListEntity>,
    presets: List<SakinahPresetEntity>,
    schedules: List<SakinahScheduleEntity>,
    sessions: List<SakinahActiveSessionEntity>,
    blockedWebsites: List<SakinahBlockedWebsiteEntity>,
    authorityState: SakinahAuthorityState,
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
    onUpsertBlockedWebsite: (SakinahBlockedWebsiteEntity) -> Unit,
    onDeleteBlockedWebsite: (SakinahBlockedWebsiteEntity) -> Unit,
    onToggleBlockedWebsite: (Long, Boolean) -> Unit,
    onUpsertDailyLimit: (SakinahDailyLimitEntity) -> Unit,
    onDeleteDailyLimit: (SakinahDailyLimitEntity) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val installedApps = remember(context) {
        loadLaunchableAppsWithIcons(context.packageManager, context.packageName)
    }
    val installedAppsByPkg = remember(installedApps) { installedApps.associateBy { it.packageName } }

    var activeTab by remember { mutableIntStateOf(TAB_QUICK) }
    var blockingSubTab by remember { mutableIntStateOf(0) } // 0 = Apps, 1 = Websites

    // Quick Lock state (distinct dual adjacent circular wheels)
    var quickHours by remember { mutableIntStateOf(1) }
    var quickMinutes by remember { mutableIntStateOf(30) }
    var quickScope by remember { mutableStateOf(SakinahUsageMonitor.SCOPE_FULL_PHONE) }
    var quickMode by remember { mutableStateOf("NORMAL") }
    var quickEnableApps by remember { mutableStateOf(true) }
    var quickEnableWebsites by remember { mutableStateOf(false) }
    var showPreLockConfirm by remember { mutableStateOf(false) }

    // Dialog states
    var showPresetDialog by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var editingSchedule by remember { mutableStateOf<SakinahScheduleEntity?>(null) }
    var conflictWarning by remember { mutableStateOf<Pair<SakinahScheduleEntity, SakinahScheduleEntity>?>(null) }
    var showWebsiteDialog by remember { mutableStateOf(false) }
    var editingWebsite by remember { mutableStateOf<SakinahBlockedWebsiteEntity?>(null) }
    var showLimitDialog by remember { mutableStateOf(false) }
    var showBlockedAppPicker by remember { mutableStateOf(false) }
    var showStrictInfoDialog by remember { mutableStateOf(false) }
    var activePermDialog by remember { mutableStateOf<PermissionId?>(null) }
    var revokedNotices by remember { mutableStateOf<List<RevokedPermissionNotice>>(emptyList()) }

    val activeSessions = remember(sessions, authorityState, nowMillis) {
        if (authorityState.isInitialized) authorityState.liveSessions
        else sessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }
    }
    val hasActiveStrict = activeSessions.any { it.mode == "STRICT" }
    val blockedAppEntries = remember(appLists) { appLists.filter { it.listScope == "GENERAL_BLOCKED" } }
    val activeBlockedPackages = remember(blockedAppEntries) { blockedAppEntries.filter { !it.isAllowed }.map { it.packageName }.toSet() }
    val allowedPackages = remember(appLists) { appLists.filter { it.listScope == "GENERAL_ALLOWED" }.map { it.packageName }.toSet() }
    val enabledDomains = remember(blockedWebsites) { blockedWebsites.filter { it.isEnabled }.map { it.normalizedDomain }.toSet() }

    val lifecycleOwner = LocalLifecycleOwner.current
    var permStatus by remember { mutableStateOf(SakinahPermissionHelper.check(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permStatus = SakinahPermissionHelper.check(context)
                val newRevoked = PermissionManager.detectAndRecordRevocations(context)
                if (newRevoked.isNotEmpty()) revokedNotices = newRevoked
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    if (activeTab == TAB_SETTINGS) {
        SakinahSettingsPage(
            settings = settings,
            appLists = appLists,
            activeSessions = activeSessions,
            hasActiveStrict = hasActiveStrict,
            installedApps = installedApps,
            onBack = { activeTab = TAB_QUICK },
            onUpdateSettings = onUpdateSettings,
            onUpsertAppEntry = onUpsertAppEntry,
            onDeleteAppEntry = onDeleteAppEntry
        )
        return
    }

    if (activePermDialog != null) {
        PermissionExplanationDialog(
            permissionId = activePermDialog!!,
            onDismiss = {
                activePermDialog = null
                permStatus = SakinahPermissionHelper.check(context)
            },
            onResultVerified = {
                permStatus = SakinahPermissionHelper.check(context)
                revokedNotices = PermissionManager.detectAndRecordRevocations(context)
            }
        )
    }

    if (showBlockedAppPicker) {
        SakinahAppPickerDialog(
            apps = installedApps,
            initialSelected = blockedAppEntries.map { it.packageName }.toSet(),
            title = "اختيار التطبيقات المحظورة",
            onDismiss = { showBlockedAppPicker = false },
            onSave = { picked ->
                val pickedPkgs = picked.map { it.packageName }.toSet()
                blockedAppEntries.filter { it.packageName !in pickedPkgs }.forEach { onDeleteAppEntry(it) }
                picked.forEach { app ->
                    val existing = blockedAppEntries.firstOrNull { it.packageName == app.packageName }
                    onUpsertAppEntry(
                        existing?.copy(appLabel = app.label)
                            ?: SakinahAppListEntity(app.packageName, app.label, "GENERAL_BLOCKED", isAllowed = false)
                    )
                }
                showBlockedAppPicker = false
            }
        )
    }

    // Pre-Lock Confirmation Dialog (Mandatory for Quick Lock!)
    if (showPreLockConfirm) {
        val totalMins = DurationDialMath.totalMinutes(quickHours, quickMinutes)
        val expectedEndStr = DurationDialMath.formatExpectedEndTime(
            nowMillis = nowMillis,
            hours = quickHours,
            minutes = quickMinutes,
            timeZoneId = settings.timeZoneId,
            use24Hour = settings.use24Hour
        )
        val scopeLabel = when {
            quickScope == SakinahUsageMonitor.SCOPE_FULL_PHONE && quickEnableWebsites -> "قفل الهاتف بالكامل + المواقع"
            quickScope == SakinahUsageMonitor.SCOPE_FULL_PHONE -> "قفل الهاتف بالكامل"
            quickEnableApps && quickEnableWebsites -> "تطبيقات محددة + المواقع"
            quickEnableWebsites -> "قفل المواقع فقط"
            else -> "تطبيقات محددة"
        }
        AlertDialog(
            onDismissRequest = { showPreLockConfirm = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = tokens.goldText,
                    modifier = Modifier.size(30.dp)
                )
            },
            title = { Text("تأكيد بدء القفل", textAlign = TextAlign.Center) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "راجع تفاصيل الجلسة قبل التفعيل:",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.secondaryText
                    )
                    SakinahCard(tintColor = tokens.goldContainer, contentPadding = 12.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "المدة: ${DurationDialMath.formatDurationSummaryAr(quickHours, quickMinutes)}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = tokens.onGoldContainer
                            )
                            Text(
                                "ينتهي في: $expectedEndStr",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.onGoldContainer
                            )
                            Text(
                                "$scopeLabel • ${if (quickMode == "STRICT") "وضع صارم" else "وضع عادي"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.onGoldContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                    if (!permStatus.accessibilityGranted) {
                        Text(
                            "تنبيه: خدمة إمكانية الوصول غير مفعّلة — يُوصى بتفعيلها لفرض سياسة التطبيق الواحد المرئي وحظر التطبيقات والمواقع.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.warningColor
                        )
                    }
                    if (quickMode == "STRICT") {
                        Text(
                            "في الوضع الصارم لا يمكن إيقاف الجلسة يدوياً من داخل التطبيق حتى ينتهي الوقت المحدد.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.warningColor
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = totalMins > 0,
                    onClick = {
                        val now = System.currentTimeMillis()
                        val endMs = now + totalMins * 60_000L
                        val session = SakinahActiveSessionEntity(
                            title = settings.sakinahLockName.ifBlank { "جلسة سكينة" },
                            sourceType = "IMMEDIATE",
                            mode = quickMode,
                            restrictionScope = quickScope,
                            startEpochMillis = now,
                            endEpochMillis = endMs,
                            scheduledDurationMs = totalMins * 60_000L,
                            blockedPackagesCsv = if (quickScope == SakinahUsageMonitor.SCOPE_FULL_PHONE || quickEnableApps) activeBlockedPackages.joinToString(",") else "",
                            allowedPackagesCsv = allowedPackages.joinToString(","),
                            blockedDomainsCsv = if (quickEnableWebsites) enabledDomains.joinToString(",") else "",
                            enableAppBlocking = quickScope == SakinahUsageMonitor.SCOPE_FULL_PHONE || quickEnableApps,
                            enableWebsiteBlocking = quickEnableWebsites,
                            customMessage = settings.sakinahBlockPhrase
                        )
                        onStartSession(session)
                        showPreLockConfirm = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_confirm_lock_btn")
                ) { Text("تأكيد القفل") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPreLockConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_cancel_lock_btn")
                ) { Text("إلغاء") }
            }
        )
    }

    if (showPresetDialog) {
        CreatePresetDialog(
            onDismiss = { showPresetDialog = false },
            onSave = { onUpsertPreset(it); showPresetDialog = false }
        )
    }

    if (showScheduleDialog || editingSchedule != null) {
        SakinahScheduleEditorDialog(
            existing = editingSchedule,
            use24Hour = settings.use24Hour,
            defaultPhrase = settings.sakinahBlockPhrase,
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
            text = { Text("يتعارض الجدول «${cand.title}» مع الجدول «${existing.title}» في نفس اليوم والوقت.") },
            confirmButton = {
                Button(onClick = {
                    onUpsertSchedule(existing.copy(isPaused = true))
                    onUpsertSchedule(cand)
                    conflictWarning = null
                    showScheduleDialog = false
                    editingSchedule = null
                }) { Text("إيقاف القديم وحفظ الجديد") }
            },
            dismissButton = { TextButton(onClick = { conflictWarning = null }) { Text("العودة للتعديل") } }
        )
    }

    if (showWebsiteDialog || editingWebsite != null) {
        BlockedWebsiteEditorDialog(
            existing = editingWebsite,
            existingDomains = blockedWebsites,
            onDismiss = { showWebsiteDialog = false; editingWebsite = null },
            onSave = { onUpsertBlockedWebsite(it); showWebsiteDialog = false; editingWebsite = null }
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

    if (showStrictInfoDialog) {
        AlertDialog(
            onDismissRequest = { showStrictInfoDialog = false },
            title = { Text("الوضع الصارم نشط") },
            text = { Text("يمنع الوضع الصارم إيقاف الجلسة يدوياً من داخل التطبيق حتى ينتهي الوقت المحدد تلقائياً.") },
            confirmButton = { TextButton(onClick = { showStrictInfoDialog = false }) { Text("حسناً") } }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 16.dp)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        // Official unmodified MAWAQEET Logo Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.mawaqeet_logo),
                    contentDescription = "شعار مواقيت",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, tokens.gold.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "سكينة",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        if (activeSessions.isNotEmpty()) "جلسة قفل نشطة الآن" else "التركيز الهادئ وتنظيم استخدام الهاتف",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activeSessions.isNotEmpty()) tokens.goldText else tokens.secondaryText
                    )
                }
                if (activeSessions.isNotEmpty()) {
                    FilledTonalIconButton(
                        onClick = {
                            val primary = activeSessions.first()
                            val decision = SakinahBlockDecision(
                                shouldBlock = true,
                                title = primary.title,
                                message = primary.customMessage,
                                strict = primary.mode == "STRICT",
                                fullPhone = primary.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE,
                                reasonType = primary.sourceType,
                                endEpochMillis = primary.endEpochMillis,
                                sessionId = primary.id
                            )
                            runCatching { context.startActivity(SakinahBlockActivity.createIntent(context, decision)) }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = "فتح شاشة القفل النشطة", tint = tokens.goldText)
                    }
                }
            }
        }

        // 5-Section RTL Navigation
        item {
            val tabs = listOf(
                TAB_QUICK to "القفل السريع",
                TAB_SCHEDULE to "القفل المجدول",
                TAB_LIMITS to "حد الاستخدام",
                TAB_BLOCKING to "قفل التطبيقات والمواقع",
                TAB_SETTINGS to "الإعدادات"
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

        // Missing/Revoked permissions banner
        if (revokedNotices.isNotEmpty() || !permStatus.accessibilityGranted || !permStatus.usageAccessGranted) {
            item {
                SakinahCard(tintColor = tokens.goldContainer, borderColor = tokens.gold.copy(alpha = 0.5f), contentPadding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (revokedNotices.isNotEmpty()) "تم سحب بعض صلاحيات سكينة" else "أذونات المراقبة",
                            style = MaterialTheme.typography.titleSmall,
                            color = tokens.onGoldContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!permStatus.accessibilityGranted) {
                                OutlinedButton(
                                    onClick = { activePermDialog = PermissionId.ACCESSIBILITY },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) { Text("إمكانية الوصول") }
                            }
                            if (!permStatus.usageAccessGranted) {
                                OutlinedButton(
                                    onClick = { activePermDialog = PermissionId.USAGE_ACCESS },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) { Text("الاستخدام") }
                            }
                        }
                    }
                }
            }
        }

        // Live active session card
        if (activeSessions.isNotEmpty() && (activeTab == TAB_QUICK || activeTab == TAB_BLOCKING)) {
            items(activeSessions, key = { "live_${it.id}" }) { sess ->
                val remMs = if (authorityState.primarySession?.id == sess.id && authorityState.effectiveRemainingMillis != null) {
                    authorityState.effectiveRemainingMillis
                } else {
                    sess.endEpochMillis?.let { (it - nowMillis).coerceAtLeast(0L) }
                }
                SakinahCard(tintColor = tokens.selectedContainer, borderColor = tokens.gold, contentPadding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(if (sess.mode == "STRICT") Icons.Rounded.Lock else Icons.Rounded.Shield, contentDescription = null, tint = tokens.goldText)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sess.title, style = MaterialTheme.typography.titleSmall, color = tokens.onSelectedContainer)
                            Text(
                                "${if (sess.mode == "STRICT") "صارم" else "عادي"} • ${if (remMs != null) FormatUtils.formatCountdown(remMs) else "مفتوح"}",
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
                            AssistChip(onClick = { showStrictInfoDialog = true }, label = { Text("مقفل") })
                        }
                    }
                }
            }
        }

        // 1. QUICK LOCK TAB
        if (activeTab == TAB_QUICK) {
            item {
                SakinahDurationSelector(
                    hours = quickHours,
                    minutes = quickMinutes,
                    hapticEnabled = settings.sakinahHapticEnabled,
                    onHoursChange = { quickHours = it },
                    onMinutesChange = { quickMinutes = it }
                )
            }

            item {
                val totalMins = DurationDialMath.totalMinutes(quickHours, quickMinutes)
                val endLabel = if (totalMins > 0) {
                    DurationDialMath.formatExpectedEndTime(nowMillis, quickHours, quickMinutes, settings.timeZoneId, settings.use24Hour)
                } else "—"
                val canPressLock = settings.sakinahEnabled && totalMins > 0 &&
                    (quickScope == SakinahUsageMonitor.SCOPE_FULL_PHONE || quickEnableApps || quickEnableWebsites)

                SakinahCard(contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("وقت الانتهاء المتوقع", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                                Text(endLabel, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = tokens.goldText)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("الحالة", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                                Text(
                                    if (activeSessions.isNotEmpty()) "قفل نشط" else "جاهز",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (activeSessions.isNotEmpty()) tokens.goldText else tokens.successColor
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = quickScope == SakinahUsageMonitor.SCOPE_FULL_PHONE,
                                onClick = { quickScope = SakinahUsageMonitor.SCOPE_FULL_PHONE },
                                label = { Text("الهاتف بالكامل") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                            FilterChip(
                                selected = quickScope == SakinahUsageMonitor.SCOPE_SELECTED_APPS,
                                onClick = { quickScope = SakinahUsageMonitor.SCOPE_SELECTED_APPS },
                                label = { Text("تطبيقات ومواقع") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }

                        if (quickScope == SakinahUsageMonitor.SCOPE_SELECTED_APPS) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = quickEnableApps,
                                    onClick = { quickEnableApps = !quickEnableApps },
                                    label = { Text("التطبيقات (${activeBlockedPackages.size})") },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                )
                                FilterChip(
                                    selected = quickEnableWebsites,
                                    onClick = { quickEnableWebsites = !quickEnableWebsites },
                                    label = { Text("المواقع (${enabledDomains.size})") },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                )
                            }
                        } else {
                            FilterChip(
                                selected = quickEnableWebsites,
                                onClick = { quickEnableWebsites = !quickEnableWebsites },
                                label = { Text("يشمل قفل المواقع الإلكترونية (${enabledDomains.size})") },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = quickMode == "NORMAL",
                                onClick = { quickMode = "NORMAL" },
                                label = { Text("عادي") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                            FilterChip(
                                selected = quickMode == "STRICT",
                                onClick = { quickMode = "STRICT" },
                                label = { Text("صارم") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }

                        Button(
                            onClick = { showPreLockConfirm = true },
                            enabled = canPressLock,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().height(54.dp).testTag("sakinah_quick_lock_button")
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("قفل", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        }
                    }
                }
            }

            item {
                SakinahSectionHeader("القوالب الجاهزة", Icons.Rounded.Bookmarks) {
                    TextButton(onClick = { showPresetDialog = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("+ قالب")
                    }
                }
            }
            if (presets.isEmpty()) {
                item {
                    MawaqeetEmptyState(Icons.Rounded.Bookmarks, "لا توجد قوالب محفوظة", "احفظ مدد تركيز متكررة لتطبيقها بسرعة.")
                }
            } else {
                items(presets, key = { "preset_${it.id}" }) { preset ->
                    SakinahCard(contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(accentColorByKey(preset.colorKey).resolve(tokens.isDark).copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Shield, contentDescription = null, tint = tokens.accentTextOnCard(preset.colorKey))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(preset.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${DurationDialMath.formatDurationSummaryAr(preset.durationMinutes / 60, preset.durationMinutes % 60)} • ${if (preset.mode == "STRICT") "صارم" else "عادي"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.secondaryText
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    quickHours = (preset.durationMinutes / 60).coerceIn(0, 23)
                                    quickMinutes = (preset.durationMinutes % 60).coerceIn(0, 59)
                                    quickMode = preset.mode
                                    quickScope = preset.restrictionScope
                                    quickEnableApps = preset.enableAppBlocking
                                    quickEnableWebsites = preset.enableWebsiteBlocking
                                    showPreLockConfirm = true
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("اختيار") }
                            IconButton(onClick = { onDeletePreset(preset) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف القالب")
                            }
                        }
                    }
                }
            }
        }

        // 2. SCHEDULED LOCK TAB (CircularTimePickerDialog + Automatic Execution)
        if (activeTab == TAB_SCHEDULE) {
            scheduledLockSection(
                schedules = schedules,
                use24Hour = settings.use24Hour,
                onAddClick = { editingSchedule = null; showScheduleDialog = true },
                onEditClick = { editingSchedule = it },
                onToggleEnabled = { sch, enabled -> onUpsertSchedule(sch.copy(isPaused = !enabled)) },
                onDeleteClick = onDeleteSchedule
            )
        }

        // 3. DAILY USAGE LIMITS TAB (preserved intact)
        if (activeTab == TAB_LIMITS) {
            item {
                SakinahSectionHeader("حد الاستخدام اليومي", Icons.Rounded.HourglassBottom) {
                    FilledTonalButton(onClick = { showLimitDialog = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("+ حد يومي")
                    }
                }
            }
            item {
                Text(
                    "يُعاد تصفير الحدود تلقائياً الساعة 00:00 حسب المنطقة الزمنية (${settings.timeZoneId}).",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
            }
            if (dailyLimits.isEmpty()) {
                item {
                    MawaqeetEmptyState(Icons.Rounded.DataUsage, "لا توجد حدود يومية", "أضف حداً للاستخدام اليومي العام أو لتطبيق محدد.")
                }
            } else {
                items(dailyLimits, key = { "lim_${it.targetKey}" }) { lim ->
                    val pct = (lim.usedMinutesToday.toFloat() / lim.limitMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val icon = installedAppsByPkg[lim.targetKey]?.icon
                    SakinahCard(contentPadding = 12.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (lim.targetKey != "GENERAL_PHONE") {
                                    AppIconBadge(icon = icon, label = lim.displayLabel, size = 34.dp)
                                }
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
                                IconButton(enabled = !lim.isLockedToday, onClick = { onDeleteDailyLimit(lim) }) {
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

        // 4. COMBINED APP & WEBSITE BLOCKING TAB
        if (activeTab == TAB_BLOCKING) {
            combinedBlockingSection(
                subTab = blockingSubTab,
                onSubTabChange = { blockingSubTab = it },
                blockedAppEntries = blockedAppEntries,
                installedAppsByPkg = installedAppsByPkg,
                blockedWebsites = blockedWebsites,
                accessibilityEnabled = permStatus.accessibilityGranted,
                overlayEnabled = permStatus.overlayGranted,
                onOpenAddAppsPicker = { showBlockedAppPicker = true },
                onToggleAppRuleEnabled = { entry, enabled -> onUpsertAppEntry(entry.copy(isAllowed = !enabled)) },
                onDeleteAppRule = onDeleteAppEntry,
                onAddWebsiteClick = { editingWebsite = null; showWebsiteDialog = true },
                onEditWebsiteClick = { editingWebsite = it },
                onToggleWebsiteEnabled = { site, enabled -> onToggleBlockedWebsite(site.id, enabled) },
                onDeleteWebsiteClick = onDeleteBlockedWebsite
            )
        }
    }
}

@Composable
internal fun SakinahSectionHeader(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    trailing: @Composable () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(20.dp))
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun CreatePresetDialog(
    onDismiss: () -> Unit,
    onSave: (SakinahPresetEntity) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("45") }
    var mode by remember { mutableStateOf("NORMAL") }
    var scope by remember { mutableStateOf(SakinahUsageMonitor.SCOPE_FULL_PHONE) }
    var enableApps by remember { mutableStateOf(true) }
    var enableWebsites by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إنشاء قالب جاهز") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم القالب") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = duration, onValueChange = { duration = it.filter(Char::isDigit) }, label = { Text("المدة بالدقائق") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = scope == SakinahUsageMonitor.SCOPE_FULL_PHONE, onClick = { scope = SakinahUsageMonitor.SCOPE_FULL_PHONE }, label = { Text("الهاتف بالكامل") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = scope == SakinahUsageMonitor.SCOPE_SELECTED_APPS, onClick = { scope = SakinahUsageMonitor.SCOPE_SELECTED_APPS }, label = { Text("مخصص") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = mode == "NORMAL", onClick = { mode = "NORMAL" }, label = { Text("عادي") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = mode == "STRICT", onClick = { mode = "STRICT" }, label = { Text("صارم") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                FilterChip(selected = enableWebsites, onClick = { enableWebsites = !enableWebsites }, label = { Text("يشمل قفل المواقع") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && (duration.toIntOrNull() ?: 0) > 0,
                onClick = {
                    onSave(
                        SakinahPresetEntity(
                            name = name.trim(),
                            durationMinutes = (duration.toIntOrNull() ?: 30).coerceIn(1, 1440),
                            mode = mode,
                            restrictionScope = scope,
                            enableAppBlocking = scope == SakinahUsageMonitor.SCOPE_FULL_PHONE || enableApps,
                            enableWebsiteBlocking = enableWebsites
                        )
                    )
                }
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun DailyLimitEditorDialog(
    installedApps: List<InstalledAppEntry>,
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
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = generalMode, onClick = { generalMode = true }, label = { Text("عام للهاتف") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = !generalMode, onClick = { generalMode = false }, label = { Text("تطبيق محدد") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                if (!generalMode && installedApps.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(installedApps.take(40)) { app ->
                            FilterChip(
                                selected = selectedApp?.packageName == app.packageName,
                                onClick = { selectedApp = app },
                                leadingIcon = { AppIconBadge(icon = app.icon, label = app.label, size = 22.dp) },
                                label = { Text(app.label, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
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
