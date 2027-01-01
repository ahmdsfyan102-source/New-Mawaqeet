package com.example.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.*
import com.example.platform.*
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.PermissionExplanationDialog
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.screens.sakinah.AppIconBadge
import com.example.ui.screens.sakinah.SakinahAppPickerDialog
import com.example.ui.screens.sakinah.loadLaunchableAppsWithIcons
import com.example.ui.theme.LocalMawaqeetTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Centralized Sakinah settings sub-pages hosted inside the main MAWAQEET Settings hub.
 * Reuses the exact same Room entities (AppSettingsEntity, SakinahAppListEntity,
 * SakinahActiveSessionEntity, SakinahBlockedWebsiteEntity) with zero duplicate storage.
 */
@Composable
internal fun SakinahGeneralSettingsSubPage(
    settings: AppSettingsEntity,
    activeSessions: List<SakinahActiveSessionEntity>,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var lockName by remember(settings.sakinahLockName) { mutableStateOf(settings.sakinahLockName) }
    var phrase by remember(settings.sakinahBlockPhrase) { mutableStateOf(settings.sakinahBlockPhrase) }
    var completionMsg by remember(settings.sakinahCompletionMessage) { mutableStateOf(settings.sakinahCompletionMessage) }
    var feedbackMsg by remember { mutableStateOf<String?>(null) }

    SettingsSectionList {
        item { SubPageHeader("الإعدادات العامة لسكينة", onBack) }

        if (feedbackMsg != null) {
            item {
                MawaqeetCard(tintColor = tokens.goldContainer, borderColor = tokens.gold.copy(alpha = 0.5f)) {
                    Text(feedbackMsg!!, style = MaterialTheme.typography.bodySmall, color = tokens.onGoldContainer)
                }
            }
        }

        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, tint = tokens.goldText)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تفعيل سكينة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            if (activeSessions.isNotEmpty()) "لا يمكن إيقاف سكينة أثناء وجود جلسة قفل نشطة."
                            else "تشغيل أو إيقاف نظام التركيز بالكامل.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.sakinahEnabled,
                        onCheckedChange = { enable ->
                            if (!enable && activeSessions.isNotEmpty()) {
                                feedbackMsg = "يُمنع إيقاف سكينة أثناء وجود جلسة قفل نشطة."
                            } else {
                                feedbackMsg = null
                                onUpdateSettings { it.copy(sakinahEnabled = enable) }
                            }
                        },
                        modifier = Modifier.testTag("settings_sakinah_master_switch")
                    )
                }
            }
        }

        item {
            MawaqeetCard {
                Text("أسلوب عرض الجلسات والقفل", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("نمط عرض الجلسات داخل سكينة", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    listOf("CARDS" to "بطاقات", "MINIMAL" to "مبسّط", "LIST" to "قائمة").forEach { (key, label) ->
                        FilterChip(
                            selected = settings.sakinahSessionDisplayStyle == key,
                            onClick = { onUpdateSettings { it.copy(sakinahSessionDisplayStyle = key) } },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("نمط عرض شاشة الحظر", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    listOf("FULLSCREEN" to "ملء الشاشة", "POPUP" to "نافذة منبثقة").forEach { (key, label) ->
                        FilterChip(
                            selected = settings.sakinahBlockDisplayStyle == key,
                            onClick = { onUpdateSettings { it.copy(sakinahBlockDisplayStyle = key) } },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }

        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("نصوص شاشة القفل وإشعار الإتمام", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = lockName,
                        onValueChange = { lockName = it },
                        label = { Text("اسم القفل") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = phrase,
                        onValueChange = { phrase = it },
                        label = { Text("الجملة المعروضة أثناء القفل") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = completionMsg,
                        onValueChange = { completionMsg = it },
                        label = { Text("رسالة انتهاء القفل") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    sakinahLockName = lockName.trim().ifBlank { "جلسة سكينة" },
                                    sakinahBlockPhrase = phrase.trim().ifBlank { "توقف قليلاً وركّز على ما ينفعك" },
                                    sakinahCompletionMessage = completionMsg.trim().ifBlank {
                                        "أحسنت، لقد التزمت بالمدة التي حددتها لنفسك. يمكنك الآن متابعة يومك."
                                    }
                                )
                            }
                            feedbackMsg = "تم حفظ نصوص شاشة القفل."
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("حفظ النصوص") }
                }
            }
        }
    }
}

@Composable
internal fun SakinahBehaviorSettingsSubPage(
    settings: AppSettingsEntity,
    hasActiveStrict: Boolean,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var pinInput by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    SettingsSectionList {
        item { SubPageHeader("سلوك القفل", onBack) }

        if (statusMsg != null) {
            item {
                MawaqeetCard(tintColor = tokens.goldContainer) {
                    Text(statusMsg!!, style = MaterialTheme.typography.bodySmall, color = tokens.onGoldContainer)
                }
            }
        }

        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("سياسة التطبيق الواحد المرئي", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "تسمح بفتح تطبيق مسموح به واحد فقط في كل مرة؛ فتح تطبيقين معاً أو نافذة عائمة يُعد مخالفة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText
                            )
                        }
                        Switch(
                            checked = settings.sakinahSingleAppPolicyEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahSingleAppPolicyEnabled = it) } }
                        )
                    }
                    HorizontalDivider(color = tokens.cardBorderColor)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("قفل الشاشة تلقائياً عند بدء جلسة جديدة", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "يقفل الهاتف فوراً عند بدء قفل يدوي أو سريع أو مجدول باستخدام إمكانية الوصول للحفاظ على البصمة والوجه (أندرويد 9+).",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText
                            )
                        }
                        Switch(
                            checked = settings.sakinahAutoLockDeviceOnStart,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahAutoLockDeviceOnStart = it) } },
                            modifier = Modifier.testTag("settings_sakinah_auto_lock_switch")
                        )
                    }
                    HorizontalDivider(color = tokens.cardBorderColor)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("قفل الشاشة عند المخالفة المتعددة", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "يحاول إغلاق النافذة المخالفة أولاً ثم قفل الجهاز عبر إمكانية الوصول (أو مسؤول الجهاز كخيار احتياطي) مرة واحدة دون تكرار لا نهائي.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText
                            )
                        }
                        Switch(
                            checked = settings.sakinahMultiWindowLockEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahMultiWindowLockEnabled = it) } }
                        )
                    }
                }
            }
        }

        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الوضع الصارم ورمز الطوارئ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        if (hasActiveStrict) "يوجد حالياً وضع صارم نشط؛ الإيقاف اليدوي معطّل حتى انتهاء الوقت."
                        else "يمنع الوضع الصارم إيقاف الجلسة يدوياً من داخل التطبيق حتى ينتهي الوقت المحدد.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.secondaryText
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter(Char::isDigit).take(8) },
                        label = { Text("رمز PIN للطوارئ (4-8 أرقام، اختياري)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = pinInput.length >= 4,
                            onClick = {
                                val salt = LocalCrypto.generateSaltBase64()
                                val hash = LocalCrypto.hashPassword(pinInput, salt)
                                onUpdateSettings { it.copy(sakinahEmergencyPinHash = "$salt:$hash") }
                                pinInput = ""
                                statusMsg = "تم حفظ رمز الطوارئ محلياً."
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("حفظ رمز الطوارئ") }
                        if (!settings.sakinahEmergencyPinHash.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = {
                                    onUpdateSettings { it.copy(sakinahEmergencyPinHash = null) }
                                    statusMsg = "تمت إزالة رمز الطوارئ."
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("إزالة الرمز") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SakinahBlockingSettingsSubPage(
    appLists: List<SakinahAppListEntity>,
    blockedWebsites: List<SakinahBlockedWebsiteEntity>,
    onUpsertAppEntry: (SakinahAppListEntity) -> Unit,
    onDeleteAppEntry: (SakinahAppListEntity) -> Unit,
    onOpenSakinahModule: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var installedApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var showAllowedPicker by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        installedApps = withContext(Dispatchers.IO) {
            loadLaunchableAppsWithIcons(context.packageManager, context.packageName)
                .map { InstalledAppInfo(it.packageName, it.label, it.icon) }
        }
    }

    val allowedEntries = remember(appLists) { appLists.filter { it.listScope == "GENERAL_ALLOWED" } }
    val blockedEntries = remember(appLists) { appLists.filter { it.listScope == "GLOBAL_BLOCKED" || it.listScope == "BLOCKED" } }
    val appsByPkg = remember(installedApps) { installedApps.associateBy { it.packageName } }

    if (showAllowedPicker) {
        SakinahAppPickerDialog(
            apps = installedApps.map { com.example.ui.screens.sakinah.InstalledAppEntry(it.packageName, it.label, it.icon) },
            initialSelected = allowedEntries.map { it.packageName }.toSet(),
            title = "التطبيقات المسموح بها أثناء القفل",
            onDismiss = { showAllowedPicker = false },
            onSave = { picked ->
                val pickedPkgs = picked.map { it.packageName }.toSet()
                allowedEntries.filter { it.packageName !in pickedPkgs }.forEach { onDeleteAppEntry(it) }
                picked.forEach { app ->
                    onUpsertAppEntry(SakinahAppListEntity(app.packageName, app.label, "GENERAL_ALLOWED", isAllowed = true))
                }
                showAllowedPicker = false
            }
        )
    }

    SettingsSectionList {
        item { SubPageHeader("التطبيقات والمواقع المحظورة", onBack) }

        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ملخص قواعد الحظر الحالية", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "التطبيقات المسموح بها: ${allowedEntries.size} • التطبيقات المحظورة: ${blockedEntries.size} • المواقع المحظورة: ${blockedWebsites.count { it.isEnabled }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.secondaryText
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onOpenSakinahModule,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_open_sakinah_blocking_btn")
                    ) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إدارة قوائم الحظر والمواقع داخل سكينة")
                    }
                }
            }
        }

        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("التطبيقات المسموح بها أثناء القفل (${allowedEntries.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        FilledTonalButton(
                            onClick = { showAllowedPicker = true },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("إدارة") }
                    }
                    if (allowedEntries.isEmpty()) {
                        Text(
                            "تبقى مكالمات الطوارئ ولوحة المفاتيح وإعدادات النظام متاحة دائماً للسلامة.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    } else {
                        allowedEntries.forEach { entry ->
                            val info = appsByPkg[entry.packageName]
                            val label = info?.label ?: entry.appLabel.ifBlank { entry.packageName }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AppIconBadge(icon = info?.icon, label = label, size = 32.dp)
                                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                IconButton(onClick = { onDeleteAppEntry(entry) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "إزالة التطبيق")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: android.graphics.drawable.Drawable?
)

@Composable
internal fun SakinahSoundsSettingsSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current

    SettingsSectionList {
        item { SubPageHeader("أصوات وإشعارات سكينة", onBack) }

        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("إشعار الوقت المتبقي (العدّاد التنازلي)", style = MaterialTheme.typography.titleSmall)
                            Text("يعرض (HH:MM:SS) أثناء القفل دون التأثير على خدمة الحماية الأساسية.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                        Switch(
                            checked = settings.sakinahCountdownNotifEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahCountdownNotifEnabled = it) } }
                        )
                    }
                    HorizontalDivider(color = tokens.cardBorderColor)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("صوت بدء القفل", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(SakinahSoundEffects.startLabel(settings.sakinahStartSoundKey), style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                        IconButton(onClick = { SakinahSoundEffects.playStartPreview(context, settings.sakinahStartSoundKey) }) {
                            Icon(Icons.Rounded.PlayCircle, contentDescription = "معاينة صوت البدء", tint = tokens.goldText)
                        }
                        Switch(
                            checked = settings.sakinahStartSoundEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahStartSoundEnabled = it) } }
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SakinahSoundEffects.startPresets, key = { "s_st_${it.key}" }) { preset ->
                            FilterChip(
                                selected = settings.sakinahStartSoundKey == preset.key,
                                onClick = {
                                    onUpdateSettings { s -> s.copy(sakinahStartSoundKey = preset.key) }
                                    if (preset.key != SakinahSoundEffects.KEY_SILENT) {
                                        SakinahSoundEffects.playStartPreview(context, preset.key)
                                    }
                                },
                                label = { Text(preset.labelAr, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = tokens.cardBorderColor)

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("صوت انتهاء القفل", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(SakinahSoundEffects.completeLabel(settings.sakinahCompleteSoundKey), style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                        IconButton(onClick = { SakinahSoundEffects.playCompletePreview(context, settings.sakinahCompleteSoundKey) }) {
                            Icon(Icons.Rounded.PlayCircle, contentDescription = "معاينة صوت الانتهاء", tint = tokens.goldText)
                        }
                        Switch(
                            checked = settings.sakinahCompleteSoundEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahCompleteSoundEnabled = it) } }
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SakinahSoundEffects.completePresets, key = { "s_cp_${it.key}" }) { preset ->
                            FilterChip(
                                selected = settings.sakinahCompleteSoundKey == preset.key,
                                onClick = {
                                    onUpdateSettings { s -> s.copy(sakinahCompleteSoundKey = preset.key) }
                                    if (preset.key != SakinahSoundEffects.KEY_SILENT) {
                                        SakinahSoundEffects.playCompletePreview(context, preset.key)
                                    }
                                },
                                label = { Text(preset.labelAr, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = tokens.cardBorderColor)

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("الاهتزاز الخفيف عند تحريك محدد الوقت", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.sakinahHapticEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahHapticEnabled = it) } }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SakinahPermissionsSettingsSubPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permStatus by remember { mutableStateOf(SakinahPermissionHelper.check(context)) }
    var deviceAdminActive by remember { mutableStateOf(SakinahDeviceAdminReceiver.isActive(context)) }
    var alarmStatus by remember { mutableStateOf(ReminderScheduler(context).checkPermissions()) }
    var activeDialog by remember { mutableStateOf<PermissionId?>(null) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permStatus = SakinahPermissionHelper.check(context)
                deviceAdminActive = SakinahDeviceAdminReceiver.isActive(context)
                alarmStatus = ReminderScheduler(context).checkPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (activeDialog != null) {
        PermissionExplanationDialog(
            permissionId = activeDialog!!,
            onDismiss = {
                activeDialog = null
                permStatus = SakinahPermissionHelper.check(context)
                deviceAdminActive = SakinahDeviceAdminReceiver.isActive(context)
            },
            onResultVerified = {
                permStatus = SakinahPermissionHelper.check(context)
                deviceAdminActive = SakinahDeviceAdminReceiver.isActive(context)
            }
        )
    }

    SettingsSectionList {
        item { SubPageHeader("أذونات وحماية سكينة", onBack) }

        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusLine("إمكانية الوصول (Accessibility)", permStatus.accessibilityGranted)
                    StatusLine("بيانات الاستخدام (Usage Access)", permStatus.usageAccessGranted)
                    StatusLine("الظهور فوق التطبيقات (Overlay)", permStatus.overlayGranted)
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        StatusLine("الإشعارات", alarmStatus.notificationsGranted)
                    }
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        StatusLine("التنبيهات الدقيقة (Exact Alarms)", alarmStatus.exactAlarmsGranted)
                    }
                    StatusLine("مسؤول الجهاز (قفل الشاشة الاختياري)", deviceAdminActive)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "تستخدم سكينة واجهات أندرويد الرسمية فقط، ولا تقرأ كلمات المرور أو الرسائل، ولا ترفع أي بيانات إلى الإنترنت.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { activeDialog = PermissionId.ACCESSIBILITY }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("إمكانية الوصول") }
                        OutlinedButton(onClick = { activeDialog = PermissionId.USAGE_ACCESS }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("الاستخدام") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { activeDialog = PermissionId.OVERLAY }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("النوافذ") }
                        OutlinedButton(onClick = { activeDialog = PermissionId.DEVICE_ADMIN }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("مسؤول الجهاز") }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmStatus.exactAlarmsGranted) {
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text("فتح إذن التنبيهات الدقيقة") }
                    }
                    OutlinedButton(
                        onClick = { SakinahPermissionHelper.openBatteryOptimizationSettings(context) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("فتح إعدادات استثناء البطارية") }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, granted: Boolean) {
    val tokens = LocalMawaqeetTokens.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = if (granted) tokens.successColor else tokens.warningColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(
            if (granted) "مفعّلة" else "غير مفعّلة",
            style = MaterialTheme.typography.labelSmall,
            color = if (granted) tokens.successColor else tokens.warningColor,
            fontWeight = FontWeight.SemiBold
        )
    }
}
