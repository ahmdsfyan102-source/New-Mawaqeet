package com.example.ui.screens.sakinah

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.*
import com.example.platform.LocalCrypto
import com.example.platform.PermissionId
import com.example.platform.SakinahDeviceAdminReceiver
import com.example.platform.SakinahPermissionHelper
import com.example.platform.SakinahSoundEffects
import com.example.ui.components.PermissionExplanationDialog
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Dedicated Sakinah Settings sub-page:
 * - Stop-Sakinah guard (blocked while any active session exists)
 * - Separate start & completion sound toggles, preset pickers, and live preview buttons
 * - Optional countdown notification toggle («إظهار إشعار الوقت المتبقي») distinct from OS foreground service
 * - Customizable lock name, displayed sentence, and neutral completion message
 * - Allowed apps manager with real icons + names & Single Visible Application Policy toggle
 * - Multi-window close-then-lock toggle, Emergency PIN, live permissions & honest OS disclosures
 */
@Composable
internal fun SakinahSettingsPage(
    settings: AppSettingsEntity,
    appLists: List<SakinahAppListEntity>,
    activeSessions: List<SakinahActiveSessionEntity>,
    hasActiveStrict: Boolean,
    installedApps: List<InstalledAppEntry>,
    onBack: () -> Unit,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertAppEntry: (SakinahAppListEntity) -> Unit,
    onDeleteAppEntry: (SakinahAppListEntity) -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current

    var lockName by remember(settings.sakinahLockName) { mutableStateOf(settings.sakinahLockName) }
    var phrase by remember(settings.sakinahBlockPhrase) { mutableStateOf(settings.sakinahBlockPhrase) }
    var completionMsg by remember(settings.sakinahCompletionMessage) { mutableStateOf(settings.sakinahCompletionMessage) }
    var pinInput by remember { mutableStateOf("") }
    var guardMsg by remember { mutableStateOf<String?>(null) }
    var showAllowedPicker by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var permStatus by remember { mutableStateOf(SakinahPermissionHelper.check(context)) }
    var deviceAdminActive by remember { mutableStateOf(SakinahDeviceAdminReceiver.isActive(context)) }
    var activePermDialog by remember { mutableStateOf<PermissionId?>(null) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permStatus = SakinahPermissionHelper.check(context)
                deviceAdminActive = SakinahDeviceAdminReceiver.isActive(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val allowedEntries = remember(appLists) { appLists.filter { it.listScope == "GENERAL_ALLOWED" } }
    val appsByPkg = remember(installedApps) { installedApps.associateBy { it.packageName } }

    if (showAllowedPicker) {
        SakinahAppPickerDialog(
            apps = installedApps,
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

    if (activePermDialog != null) {
        PermissionExplanationDialog(
            permissionId = activePermDialog!!,
            onDismiss = {
                activePermDialog = null
                permStatus = SakinahPermissionHelper.check(context)
                deviceAdminActive = SakinahDeviceAdminReceiver.isActive(context)
            },
            onResultVerified = {
                permStatus = SakinahPermissionHelper.check(context)
                deviceAdminActive = SakinahDeviceAdminReceiver.isActive(context)
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 16.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                }
                Text("إعدادات سكينة", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            }
        }

        if (guardMsg != null) {
            item {
                SakinahCard(tintColor = tokens.goldContainer, borderColor = tokens.gold.copy(alpha = 0.5f)) {
                    Text(guardMsg!!, style = MaterialTheme.typography.bodySmall, color = tokens.onGoldContainer)
                }
            }
        }

        // 1. Master Sakinah Toggle (blocked while active session exists)
        item {
            SakinahCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, tint = tokens.goldText)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تفعيل سكينة", style = MaterialTheme.typography.titleSmall)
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
                                guardMsg = "يُمنع إيقاف سكينة أثناء وجود جلسة قفل نشطة."
                            } else {
                                guardMsg = null
                                onUpdateSettings { it.copy(sakinahEnabled = enable) }
                            }
                        }
                    )
                }
            }
        }

        // 2. Countdown Notification Toggle (separate from mandatory OS foreground service)
        item {
            SakinahCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Timer, contentDescription = null, tint = tokens.goldText)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("إظهار إشعار الوقت المتبقي", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "يعرض عداداً تنازلياً (HH:MM:SS) في شريط الإشعارات يتحدث كل ثانية أثناء القفل.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText
                            )
                        }
                        Switch(
                            checked = settings.sakinahCountdownNotifEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { it.copy(sakinahCountdownNotifEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("sakinah_countdown_notif_toggle")
                        )
                    }
                    Text(
                        "ملاحظة: تعطيل هذا الخيار يخفي إشعار الوقت المتبقي فقط ولا يعطّل شاشة القفل النشطة أو خدمة المراقبة الأساسية التي يفرضها نظام أندرويد.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                }
            }
        }

        // 3. Separate Start & Completion Sounds with live previews
        item {
            SakinahCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = tokens.goldText)
                        Text("أصوات بدء القفل وانتهائه", style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        "نغمتان هادئتان تُشغَّلان مرة واحدة فقط عبر قناة إشعارات النظام (وليس قناة الوسائط).",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("صوت بدء القفل", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                            Text(SakinahSoundEffects.startLabel(settings.sakinahStartSoundKey), style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                        IconButton(
                            onClick = { SakinahSoundEffects.playStartPreview(context, settings.sakinahStartSoundKey) },
                            modifier = Modifier.testTag("sakinah_preview_start_sound")
                        ) {
                            Icon(Icons.Rounded.PlayCircle, contentDescription = "معاينة صوت البدء", tint = tokens.goldText)
                        }
                        Switch(
                            checked = settings.sakinahStartSoundEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahStartSoundEnabled = it) } }
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SakinahSoundEffects.startPresets, key = { "st_${it.key}" }) { preset ->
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

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("صوت انتهاء القفل", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                            Text(SakinahSoundEffects.completeLabel(settings.sakinahCompleteSoundKey), style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                        IconButton(
                            onClick = { SakinahSoundEffects.playCompletePreview(context, settings.sakinahCompleteSoundKey) },
                            modifier = Modifier.testTag("sakinah_preview_complete_sound")
                        ) {
                            Icon(Icons.Rounded.PlayCircle, contentDescription = "معاينة صوت الانتهاء", tint = tokens.goldText)
                        }
                        Switch(
                            checked = settings.sakinahCompleteSoundEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahCompleteSoundEnabled = it) } }
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SakinahSoundEffects.completePresets, key = { "cp_${it.key}" }) { preset ->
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

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("الاهتزاز الخفيف عند تحريك الدائرتين", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.sakinahHapticEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahHapticEnabled = it) } }
                        )
                    }
                }
            }
        }

        // 4. Lock Interface Texts (Lock name, motivational sentence, neutral completion message)
        item {
            SakinahCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("نصوص شاشة القفل وإشعار الإتمام", style = MaterialTheme.typography.titleSmall)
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
                        label = { Text("رسالة انتهاء القفل (محايدة افتراضياً)") },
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
                            guardMsg = "تم حفظ نصوص شاشة القفل."
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("حفظ النصوص") }
                }
            }
        }

        // 5. Allowed Apps Manager + Single Visible Application Policy
        item {
            SakinahCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("قفل الشاشة عند المخالفة المتعددة", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "يحاول إغلاق النافذة المخالفة أولاً ثم قفل الجهاز عبر مسؤول الجهاز مرة واحدة فقط دون تكرار لا نهائي.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText
                            )
                        }
                        Switch(
                            checked = settings.sakinahMultiWindowLockEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahMultiWindowLockEnabled = it) } }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("التطبيقات المسموح بها (${allowedEntries.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        FilledTonalButton(
                            onClick = { showAllowedPicker = true },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_manage_allowed_apps_btn")
                        ) { Text("إدارة") }
                    }

                    if (allowedEntries.isEmpty()) {
                        Text(
                            "لم يتم اختيار تطبيقات مسموح بها. تظل مكالمات الطوارئ ولوحة المفاتيح وإعدادات النظام متاحة دائماً للسلامة.",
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
                                Text(
                                    label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { onDeleteAppEntry(entry) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "إزالة من المسموح بها")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. Strict Mode & Optional Emergency PIN
        item {
            SakinahCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الوضع الصارم ورمز الطوارئ", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (hasActiveStrict) "يوجد حالياً وضع صارم نشط؛ الإيقاف اليدوي معطّل حتى انتهاء الوقت."
                        else "الوضع الصارم يمنع إيقاف الجلسة يدوياً من داخل التطبيق حتى ينتهي الوقت المحدد.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.secondaryText
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter(Char::isDigit).take(8) },
                        label = { Text("رمز PIN للطوارئ (4-8 أرقام، اختياري)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = pinInput.length >= 4,
                        onClick = {
                            val salt = LocalCrypto.generateSaltBase64()
                            val hash = LocalCrypto.hashPassword(pinInput, salt)
                            onUpdateSettings { it.copy(sakinahEmergencyPinHash = "$salt:$hash") }
                            pinInput = ""
                            guardMsg = "تم حفظ رمز الطوارئ محلياً."
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("حفظ رمز الطوارئ") }
                }
            }
        }

        // 7. Live Permissions & Honest Android Disclosures
        item {
            SakinahCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("الأذونات المطلوبة لسكينة", style = MaterialTheme.typography.titleSmall)
                    Text("إمكانية الوصول: ${if (permStatus.accessibilityGranted) "مفعّلة" else "غير مفعّلة"}", style = MaterialTheme.typography.bodySmall, color = if (permStatus.accessibilityGranted) tokens.successColor else tokens.warningColor)
                    Text("بيانات الاستخدام: ${if (permStatus.usageAccessGranted) "مفعّلة" else "غير مفعّلة"}", style = MaterialTheme.typography.bodySmall, color = if (permStatus.usageAccessGranted) tokens.successColor else tokens.warningColor)
                    Text("الظهور فوق التطبيقات: ${if (permStatus.overlayGranted) "مفعّلة" else "غير مفعّلة"}", style = MaterialTheme.typography.bodySmall, color = if (permStatus.overlayGranted) tokens.successColor else tokens.warningColor)
                    Text("مسؤول الجهاز (قفل الشاشة الاختياري): ${if (deviceAdminActive) "مفعّلة" else "غير مفعّلة"}", style = MaterialTheme.typography.bodySmall, color = if (deviceAdminActive) tokens.successColor else tokens.secondaryText)
                    Text(
                        "إفصاح تقني: تستخدم سكينة واجهات أندرويد القياسية فقط ولا يمكن للتطبيقات العادية إيقاف عمليات النظام أو كل النوافذ العائمة قسرياً في جميع الأجهزة. لا تُقرأ كلمات المرور أو محتوى الرسائل ولا تُرفع أي بيانات إلى أي خادم.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { activePermDialog = PermissionId.ACCESSIBILITY }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("إمكانية الوصول") }
                        OutlinedButton(onClick = { activePermDialog = PermissionId.USAGE_ACCESS }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("الاستخدام") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { activePermDialog = PermissionId.OVERLAY }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("النوافذ") }
                        OutlinedButton(onClick = { activePermDialog = PermissionId.DEVICE_ADMIN }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("مسؤول الجهاز") }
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
