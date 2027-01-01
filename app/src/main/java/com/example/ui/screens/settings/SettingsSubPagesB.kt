package com.example.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.platform.AppLockHelper
import com.example.platform.AutoBackupWorker
import com.example.platform.BackupCategoryId
import com.example.platform.BackupConflictItem
import com.example.platform.BackupInspectionResult
import com.example.platform.ConflictResolutionPolicy
import com.example.platform.LocalBackupManager
import com.example.platform.LocalCrypto
import com.example.platform.PatternLockGrid
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.LocalMawaqeetTokens
import kotlinx.coroutines.launch
import java.io.File

@Composable
internal fun PermissionsSubPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var entries by remember { mutableStateOf(com.example.platform.PermissionManager.checkAll(context)) }
    var revokedNotices by remember { mutableStateOf(com.example.platform.PermissionManager.detectAndRecordRevocations(context)) }
    var activeExplanationId by remember { mutableStateOf<com.example.platform.PermissionId?>(null) }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        entries = com.example.platform.PermissionManager.checkAll(context)
        revokedNotices = com.example.platform.PermissionManager.detectAndRecordRevocations(context)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                entries = com.example.platform.PermissionManager.checkAll(context)
                val newRevoked = com.example.platform.PermissionManager.detectAndRecordRevocations(context)
                if (newRevoked.isNotEmpty()) revokedNotices = newRevoked
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (activeExplanationId != null) {
        com.example.ui.components.PermissionExplanationDialog(
            permissionId = activeExplanationId!!,
            onDismiss = { activeExplanationId = null },
            onResultVerified = {
                entries = com.example.platform.PermissionManager.checkAll(context)
                revokedNotices = com.example.platform.PermissionManager.detectAndRecordRevocations(context)
            }
        )
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("الصلاحيات والأذونات", onBack) }
        item {
            Text(
                "يتحقق هذا القسم من حالة كل صلاحية مباشرة من نظام أندرويد دون افتراض التفعيل، مع توضيح أثر الرفض وخطوات الاستعادة.",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.secondaryText
            )
        }
        if (revokedNotices.isNotEmpty()) {
            item {
                MawaqeetCard(
                    tintColor = tokens.warningColor.copy(alpha = 0.12f),
                    borderColor = tokens.warningColor.copy(alpha = 0.55f)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "تم رصد سحب صلاحيات سابقة",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = tokens.warningColor
                        )
                        revokedNotices.forEach { notice ->
                            Text(
                                "• ${notice.nameAr}: ${notice.impactAr}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        TextButton(
                            onClick = { activeExplanationId = revokedNotices.first().id },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("مراجعة واستعادة الصلاحية") }
                    }
                }
            }
        }

        com.example.platform.PermissionSection.entries.forEach { section ->
            item(key = "section_${section.name}") {
                Spacer(Modifier.height(4.dp))
                Text(
                    section.titleAr,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = tokens.goldText,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            val sectionItems = entries.filter { it.spec.section == section }
            items(sectionItems, key = { it.spec.id.name }) { entry ->
                PermissionDetailCard(
                    entry = entry,
                    onExplain = { activeExplanationId = entry.spec.id },
                    onOpenSettings = {
                        if (entry.spec.id == com.example.platform.PermissionId.DEVICE_ADMIN) {
                            com.example.platform.SystemIntentGuard.suppressNextRelock()
                            val intent = com.example.platform.SakinahDeviceAdminReceiver.buildActivationIntent(
                                context,
                                forActivityResult = true
                            )
                            if (com.example.platform.SakinahDeviceAdminReceiver.canResolveIntent(context, intent)) {
                                runCatching { deviceAdminLauncher.launch(intent) }
                                    .onFailure {
                                        android.util.Log.e("SakinahDeviceAdmin", "Failed launching Device Admin from PermissionsSubPage", it)
                                        com.example.platform.SakinahDeviceAdminReceiver.launchSecuritySettingsFallback(context)
                                    }
                            } else {
                                com.example.platform.SakinahDeviceAdminReceiver.launchSecuritySettingsFallback(context)
                            }
                        } else {
                            com.example.platform.PermissionManager.openSettingsFor(context, entry.spec.id)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PermissionDetailCard(
    entry: com.example.platform.PermissionStatusEntry,
    onExplain: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val spec = entry.spec
    val statusColor = when (entry.state) {
        com.example.platform.PermissionState.GRANTED -> tokens.successColor
        com.example.platform.PermissionState.NEEDS_REVIEW -> tokens.warningColor
        com.example.platform.PermissionState.UNAVAILABLE -> tokens.secondaryText
        com.example.platform.PermissionState.DENIED -> tokens.errorColor
    }
    val canOpenSystem = spec.mechanism != com.example.platform.PermissionGrantMechanism.NOT_REQUIRED_SAF_OR_QUERIES &&
        spec.mechanism != com.example.platform.PermissionGrantMechanism.INSTALL_TIME_SYSTEM &&
        entry.state != com.example.platform.PermissionState.UNAVAILABLE

    MawaqeetCard(contentPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(spec.nameAr, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "${if (spec.isEssential) "أساسية" else "اختيارية"} • ${entry.state.labelAr}",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                AssistChip(
                    onClick = onExplain,
                    label = { Text(entry.state.labelAr, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            Text(spec.shortDescriptionAr, style = MaterialTheme.typography.bodySmall)
            Text("الحالة: ${entry.statusDetailAr}", style = MaterialTheme.typography.labelSmall, color = statusColor)
            Text("المزايا المعتمدة: ${spec.dependentFeaturesAr.joinToString("، ")}", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
            Text("عند الرفض: ${spec.denialImpactAr}", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onExplain,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("التفاصيل والخطوات") }
                if (canOpenSystem) {
                    Button(
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("فتح الإعدادات") }
                }
            }
        }
    }
}

@Composable
internal fun PrivacyLockSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var pin by remember { mutableStateOf("") }
    var firstPatternNodes by remember { mutableStateOf<List<Int>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val bioAvailable = remember(context) { AppLockHelper.isBiometricAvailable(context) }
    val bioStatus = remember(context) { AppLockHelper.biometricStatusTextAr(context) }

    val hasAnyCredential = !settings.appLockPinHash.isNullOrBlank() || !settings.appLockPatternHash.isNullOrBlank()

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("قفل التطبيق والخصوصية", onBack) }
        if (message != null) {
            item { MawaqeetCard(tintColor = tokens.goldContainer) { Text(message!!, style = MaterialTheme.typography.bodySmall) } }
        }
        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تفعيل قفل التطبيق المحلي", style = MaterialTheme.typography.titleSmall)
                        Text("الرمز والنمط مشفران محلياً بخوارزمية PBKDF2 مع Salt عشوائي.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Switch(
                        checked = settings.appLockEnabled,
                        onCheckedChange = { en ->
                            if (en && !hasAnyCredential) {
                                message = "قم بتعيين رمز PIN أو نمط سحب أولاً قبل التفعيل."
                            } else {
                                onUpdateSettings { it.copy(appLockEnabled = en, recentAppsPrivacyEnabled = if (!en) false else it.recentAppsPrivacyEnabled) }
                            }
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text("طريقة القفل الأساسية:", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("PIN" to "رمز PIN", "PATTERN" to "نمط", "BIOMETRIC" to "بصمة").forEach { (method, label) ->
                        FilterChip(
                            selected = settings.appLockMethod == method,
                            onClick = {
                                if (method == "BIOMETRIC" && !bioAvailable) {
                                    message = bioStatus
                                } else if (method == "BIOMETRIC" && !hasAnyCredential) {
                                    message = "يجب تعيين رمز PIN أو نمط كبديل احتياطي أولاً."
                                } else {
                                    onUpdateSettings { it.copy(appLockMethod = method) }
                                    message = "تم اختيار طريقة القفل: $label."
                                }
                            },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(bioStatus, style = MaterialTheme.typography.labelSmall, color = if (bioAvailable) tokens.successColor else tokens.secondaryText)

                Spacer(Modifier.height(10.dp))
                Text("مهلة إعادة القفل بعد الخروج:", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(0 to "فوري", 30 to "30 ث", 60 to "دقيقة", 300 to "5 د").forEach { (secs, lbl) ->
                        FilterChip(
                            selected = settings.appLockTimeoutSeconds == secs,
                            onClick = { onUpdateSettings { it.copy(appLockTimeoutSeconds = secs) } },
                            label = { Text(lbl, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }

        // PIN Configuration
        item {
            MawaqeetCard {
                Text("رمز PIN (4-8 أرقام)", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit).take(8) },
                    label = { Text("تعيين / تغيير رمز PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    enabled = pin.length >= 4,
                    onClick = {
                        val salt = LocalCrypto.generateSaltBase64()
                        val hash = LocalCrypto.hashPassword(pin, salt)
                        onUpdateSettings {
                            it.copy(
                                appLockSalt = salt,
                                appLockPinHash = hash,
                                appLockEnabled = true
                            )
                        }
                        pin = ""
                        message = "تم حفظ رمز PIN وتفعيل القفل."
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("حفظ رمز PIN") }
            }
        }

        // Pattern Configuration
        item {
            MawaqeetCard {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (firstPatternNodes == null) "تعيين / تغيير نمط السحب (4 نقاط على الأقل)"
                        else "أعد رسم نفس النمط للتأكيد",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(8.dp))
                    PatternLockGrid(
                        onPatternComplete = { nodes ->
                            if (firstPatternNodes == null) {
                                firstPatternNodes = nodes
                                message = "تم تسجيل النمط الأولي — أعد رسمه للتأكيد."
                            } else if (firstPatternNodes == nodes) {
                                val rawPattern = AppLockHelper.serializePattern(nodes)
                                val salt = LocalCrypto.generateSaltBase64()
                                val hash = LocalCrypto.hashPassword(rawPattern, salt)
                                onUpdateSettings {
                                    it.copy(
                                        appLockPatternSalt = salt,
                                        appLockPatternHash = hash,
                                        appLockMethod = "PATTERN",
                                        appLockEnabled = true
                                    )
                                }
                                firstPatternNodes = null
                                message = "تم حفظ النمط وتفعيله بنجاح."
                            } else {
                                firstPatternNodes = null
                                message = "النمطان غير متطابقين. حاول مرة أخرى."
                            }
                        }
                    )
                    if (firstPatternNodes != null) {
                        TextButton(onClick = { firstPatternNodes = null }) { Text("إلغاء وإعادة المحاولة") }
                    }
                }
            }
        }

        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("إخفاء التطبيق في شاشة التطبيقات الأخيرة (FLAG_SECURE)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (!settings.appLockEnabled) "متاح فقط عند تفعيل قفل التطبيق."
                            else "يمنع لقطات الشاشة ويعرض معاينة فارغة في قائمة التطبيقات الأخيرة.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.recentAppsPrivacyEnabled && settings.appLockEnabled,
                        enabled = settings.appLockEnabled,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(recentAppsPrivacyEnabled = it) } }
                    )
                }
            }
        }
    }
}

@Composable
internal fun BackupSubPage(
    settings: AppSettingsEntity,
    backupHistory: List<BackupMetadataEntity>,
    db: MawaqeetDatabase,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onRecordBackupMetadata: (BackupMetadataEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val scope = rememberCoroutineScope()

    var password by remember { mutableStateOf("") }
    var useEncryption by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var inspected by remember { mutableStateOf<BackupInspectionResult?>(null) }
    var restoreUriPending by remember { mutableStateOf<Uri?>(null) }
    var selectedCategories by remember(settings.backupLastSelectionJson) {
        mutableStateOf(BackupCategoryId.parseSelection(settings.backupLastSelectionJson))
    }
    var categoryCounts by remember { mutableStateOf<Map<BackupCategoryId, Int>>(emptyMap()) }
    var showCategorySelector by remember { mutableStateOf(false) }
    var showConflictsDialog by remember { mutableStateOf(false) }
    var conflictOverrides by remember { mutableStateOf<Map<String, ConflictResolutionPolicy>>(emptyMap()) }
    var defaultConflictPolicy by remember { mutableStateOf(ConflictResolutionPolicy.KEEP_NEWEST) }
    var restoreSelectedCats by remember { mutableStateOf<Set<BackupCategoryId>>(emptySet()) }

    LaunchedEffect(db) {
        categoryCounts = LocalBackupManager.countRecordsByCategory(db)
    }

    fun persistSelection(next: Set<BackupCategoryId>) {
        selectedCategories = next
        onUpdateSettings { it.copy(backupLastSelectionJson = BackupCategoryId.serializeSelection(next)) }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            scope.launch {
                isBusy = true
                val res = LocalBackupManager.exportToUri(
                    context = context,
                    db = db,
                    uri = uri,
                    password = if (useEncryption) password else null,
                    selectedCategories = selectedCategories
                )
                isBusy = false
                res.onSuccess { meta ->
                    onRecordBackupMetadata(meta)
                    onUpdateSettings { it.copy(lastBackupEpochMillis = meta.createdAtMillis) }
                    statusMsg = "تم إنشاء النسخة الانتقائية بنجاح (${meta.sizeBytes / 1024} ك.ب • ${selectedCategories.size} قسم)."
                }.onFailure { err ->
                    statusMsg = "فشل النسخ الاحتياطي: ${err.message}"
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            restoreUriPending = uri
            scope.launch {
                isBusy = true
                val res = LocalBackupManager.inspectUri(context, uri, password.takeIf { it.isNotBlank() }, db)
                isBusy = false
                res.onSuccess { result ->
                    inspected = result
                    restoreSelectedCats = result.categoryCounts.keys.ifEmpty { BackupCategoryId.defaultAllSelection() }
                    conflictOverrides = emptyMap()
                    statusMsg = null
                }.onFailure { statusMsg = "تعذّر فحص النسخة: ${it.message}" }
            }
        }
    }

    val autoFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
            }
            onUpdateSettings { it.copy(autoBackupUri = treeUri.toString()) }
            statusMsg = "تم اختيار مجلد النسخ الاحتياطي التلقائي بنجاح."
        }
    }

    if (showConflictsDialog && inspected != null && inspected!!.conflicts.isNotEmpty()) {
        val conflictsList = inspected!!.conflicts
        AlertDialog(
            onDismissRequest = { showConflictsDialog = false },
            title = { Text("مراجعة التعارضات (${conflictsList.size})") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "اختر طريقة حل كل تعارض أو طبّق سياسة واحدة على الجميع:",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                    conflictsList.take(30).forEach { conflict ->
                        val chosen = conflictOverrides[conflict.id] ?: defaultConflictPolicy
                        MawaqeetCard(contentPadding = 10.dp) {
                            Text(conflict.displayTitle, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                            Text("الحالي: ${conflict.existingSummary}", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                            Text("المستورد: ${conflict.importedSummary}", style = MaterialTheme.typography.labelSmall, color = tokens.goldText)
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                                ConflictResolutionPolicy.entries.forEach { policy ->
                                    FilterChip(
                                        selected = chosen == policy,
                                        onClick = { conflictOverrides = conflictOverrides + (conflict.id to policy) },
                                        label = { Text(policy.labelAr.substringAfter(" "), maxLines = 1) },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showConflictsDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("اعتماد الخيارات")
                }
            }
        )
    }

    if (inspected != null && inspected!!.rawJson != null) {
        val currentInspection = inspected!!
        AlertDialog(
            onDismissRequest = { inspected = null },
            title = { Text("معاينة النسخة قبل الاستعادة") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(if (currentInspection.isZipArchive) "نوع الملف: أرشيف ZIP شامل المرفقات (v${currentInspection.schemaVersion})" else "نوع الملف: نسخة JSON قديمة (متوافقة)")
                    Text(currentInspection.countsSummary, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "التحقق من السلامة (SHA-256): ${if (currentInspection.checksumValid) "سليم" else "غير متطابق"}",
                        color = if (currentInspection.checksumValid) tokens.successColor else tokens.errorColor,
                        style = MaterialTheme.typography.labelSmall
                    )

                    if (currentInspection.categoryCounts.isNotEmpty()) {
                        HorizontalDivider()
                        Text("الأقسام المتاحة للاستعادة الانتقائية:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        currentInspection.categoryCounts.forEach { (cat, cnt) ->
                            val checked = cat in restoreSelectedCats
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { c ->
                                        restoreSelectedCats = if (c) restoreSelectedCats + cat else restoreSelectedCats - cat
                                    }
                                )
                                Text("${cat.titleAr} ($cnt)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    if (currentInspection.conflicts.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            "تم رصد ${currentInspection.conflicts.size} تعارض محتمل عند الدمج:",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.warningColor,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                            ConflictResolutionPolicy.entries.forEach { p ->
                                FilterChip(
                                    selected = defaultConflictPolicy == p,
                                    onClick = { defaultConflictPolicy = p },
                                    label = { Text(p.labelAr.substringAfter(" "), maxLines = 1) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                )
                            }
                        }
                        TextButton(
                            onClick = { showConflictsDialog = true },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("مراجعة ومقارنة التعارضات")
                        }
                    }

                    currentInspection.dependenciesDisclosure.forEach { d ->
                        Text("• $d", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Text("يُنشأ تلقائياً سجل استرجاع محلي قبل الاستبدال النطاقي.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                }
            },
            confirmButton = {
                Button(
                    enabled = restoreSelectedCats.isNotEmpty(),
                    onClick = {
                        inspected = null
                        scope.launch {
                            isBusy = true
                            val r = LocalBackupManager.restoreAdvanced(
                                context = context,
                                db = db,
                                inspection = currentInspection,
                                selectedCategories = restoreSelectedCats,
                                replaceExisting = true
                            )
                            isBusy = false
                            if (r.isSuccess) {
                                com.example.platform.ReminderReconciler.reconcileAllAfterRestore(context)
                                categoryCounts = LocalBackupManager.countRecordsByCategory(db)
                            }
                            statusMsg = r.fold({ it.toArabicSummary() }, { "فشل الاستبدال: ${it.message}" })
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("استبدال المحدد") }
            },
            dismissButton = {
                TextButton(
                    enabled = restoreSelectedCats.isNotEmpty(),
                    onClick = {
                        inspected = null
                        scope.launch {
                            isBusy = true
                            val r = LocalBackupManager.restoreAdvanced(
                                context = context,
                                db = db,
                                inspection = currentInspection,
                                selectedCategories = restoreSelectedCats,
                                replaceExisting = false,
                                defaultConflictPolicy = defaultConflictPolicy,
                                perConflictOverrides = conflictOverrides
                            )
                            isBusy = false
                            if (r.isSuccess) {
                                com.example.platform.ReminderReconciler.reconcileAllAfterRestore(context)
                                categoryCounts = LocalBackupManager.countRecordsByCategory(db)
                            }
                            statusMsg = r.fold({ it.toArabicSummary() }, { "فشل الدمج: ${it.message}" })
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("دمج ذكي") }
            }
        )
    }

    val disclosures = remember(selectedCategories) {
        BackupCategoryId.resolveDependencyDisclosures(selectedCategories)
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding), contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SubPageHeader("النسخ الاحتياطي والاستعادة المتقدمة", onBack) }
        if (isBusy) {
            item {
                MawaqeetCard(tintColor = tokens.goldContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("جارٍ تنفيذ عملية النسخ/الاستعادة محلياً بأمان...", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (statusMsg != null) {
            item { MawaqeetCard(tintColor = tokens.goldContainer) { Text(statusMsg!!, style = MaterialTheme.typography.bodySmall) } }
        }
        item {
            MawaqeetCard {
                Text("إنشاء نسخة احتياطية انتقائية (ZIP + مرفقات)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("لا توجد قيود على Wi-Fi أو الشحن. تشمل قاعدة البيانات والمرفقات دون تكرار عبر SHA-256.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("الأقسام المحددة: ${selectedCategories.size} من ${BackupCategoryId.entries.size}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { showCategorySelector = !showCategorySelector }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (showCategorySelector) "إخفاء الأقسام" else "تخصيص الأقسام")
                    }
                }

                if (showCategorySelector) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { persistSelection(BackupCategoryId.defaultAllSelection()) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("تحديد الكل") }
                        OutlinedButton(
                            onClick = { persistSelection(emptySet()) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("إلغاء الكل") }
                    }
                    Spacer(Modifier.height(4.dp))
                    BackupCategoryId.entries.forEach { cat ->
                        val count = categoryCounts[cat] ?: 0
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = cat in selectedCategories,
                                onCheckedChange = { c ->
                                    persistSelection(if (c) selectedCategories + cat else selectedCategories - cat)
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${cat.titleAr} ($count)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text(cat.descriptionAr, style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                            }
                        }
                    }
                }

                if (disclosures.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    disclosures.forEach { d ->
                        Text("• $d", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("تشفير النسخة بكلمة مرور (AES-256-GCM)", modifier = Modifier.weight(1f))
                    Switch(checked = useEncryption, onCheckedChange = { useEncryption = it })
                }
                if (useEncryption) {
                    Text("تحذير: لا يمكن استعادة الملف المشفّر إذا نسيت كلمة المرور.", style = MaterialTheme.typography.labelSmall, color = tokens.errorColor)
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("كلمة مرور التشفير") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                } else {
                    Text("تنبيه خصوصية: النسخة غير المشفّرة تُحفظ بصيغة قابلة للقراءة محلياً؛ يُنصح بالتشفير عند حفظها خارج جهازك.", style = MaterialTheme.typography.labelSmall, color = tokens.warningColor)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !isBusy && selectedCategories.isNotEmpty() && (!useEncryption || password.length >= 4),
                        onClick = { exportLauncher.launch("mawaqeet_backup.${if (useEncryption) "mwqb" else "mwqzip"}") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("تصدير أرشيف") }
                    OutlinedButton(
                        enabled = !isBusy,
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("فحص واستعادة") }
                }
            }
        }
        // Auto-Backup WorkManager Card
        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("النسخ الاحتياطي التلقائي", style = MaterialTheme.typography.titleSmall)
                        Text("يعمل محلياً في الخلفية عبر WorkManager إلى المجلد المحدد.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Switch(
                        checked = settings.autoBackupEnabled,
                        onCheckedChange = { en ->
                            if (en && settings.autoBackupUri.isNullOrBlank()) {
                                statusMsg = "اختر مجلد الحفظ أولاً ثم فعّل النسخ التلقائي."
                            } else {
                                onUpdateSettings { it.copy(autoBackupEnabled = en) }
                                AutoBackupWorker.reconcile(context, en, settings.autoBackupFreq)
                            }
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("DAILY" to "يومي", "WEEKLY" to "أسبوعي", "MONTHLY" to "شهري").forEach { (freq, lbl) ->
                        FilterChip(
                            selected = settings.autoBackupFreq == freq,
                            onClick = {
                                onUpdateSettings { it.copy(autoBackupFreq = freq) }
                                if (settings.autoBackupEnabled) AutoBackupWorker.reconcile(context, true, freq)
                            },
                            label = { Text(lbl) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { autoFolderLauncher.launch(null) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(if (settings.autoBackupUri.isNullOrBlank()) "اختيار مجلد الحفظ التلقائي (SAF)" else "تغيير مجلد الحفظ التلقائي ✓")
                }
                if (settings.autoBackupLastStatus.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    val ok = settings.autoBackupLastStatus == "SUCCESS"
                    Text(
                        text = if (ok) "آخر تشغيل تلقائي: نجح (${FormatUtils.formatDateShortAr(settings.autoBackupLastRunMillis, settings.timeZoneId)})"
                        else "آخر تشغيل تلقائي: فشل — ${settings.autoBackupLastError}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ok) tokens.successColor else tokens.errorColor
                    )
                }
            }
        }
        if (restoreUriPending != null && inspected?.isEncrypted == true && inspected?.rawJson == null) {
            item {
                MawaqeetCard(tintColor = tokens.goldContainer) {
                    Text("الملف مشفّر — أدخل كلمة المرور ثم أعد الفحص:", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("كلمة المرور") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        scope.launch {
                            LocalBackupManager.inspectUri(context, restoreUriPending!!, password)
                                .onSuccess { inspected = it }
                                .onFailure { statusMsg = it.message }
                        }
                    }, modifier = Modifier.padding(top = 6.dp).heightIn(min = 48.dp)) { Text("فك التشفير والفحص") }
                }
            }
        }
        if (backupHistory.isNotEmpty()) {
            item { Text("سجل النسخ السابقة", style = MaterialTheme.typography.titleSmall, color = tokens.goldText) }
            items(backupHistory, key = { it.id }) { b ->
                MawaqeetCard(contentPadding = 12.dp) {
                    Text(b.displayName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    Text("${b.sizeBytes / 1024} ك.ب • ${b.status} • ${if (b.isEncrypted) "مشفّرة" else "غير مشفّرة"} • ${FormatUtils.formatDateShortAr(b.createdAtMillis, settings.timeZoneId)}", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                }
            }
        }
    }
}

@Composable
fun TrashHubScreen(
    notes: List<NoteEntity>,
    tasks: List<TaskEntity>,
    trashedTrips: List<TripEntity>,
    onRestoreNotes: (List<Long>) -> Unit,
    onDeleteNotePermanent: (NoteEntity) -> Unit,
    onRestoreTask: (TaskEntity) -> Unit,
    onDeleteTaskPermanent: (TaskEntity) -> Unit,
    onRestoreTrip: (TripEntity, Boolean) -> Unit,
    onDeleteTripPermanent: (TripEntity, Boolean, Boolean) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val tokens = LocalMawaqeetTokens.current
    val trashedNotes = remember(notes) { notes.filter { it.trashDeletedAtMillis != null } }
    val trashedTasks = remember(tasks) { tasks.filter { it.trashDeletedAtMillis != null } }

    var pendingPermanentDelete by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    pendingPermanentDelete?.let { (itemLabel, action) ->
        AlertDialog(
            onDismissRequest = { pendingPermanentDelete = null },
            title = { Text("تأكيد الحذف النهائي") },
            text = { Text("هل أنت متأكد من حذف «$itemLabel» نهائياً؟ لا يمكن التراجع عن هذا الإجراء.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                    onClick = {
                        pendingPermanentDelete = null
                        action()
                    }
                ) { Text("حذف نهائي") }
            },
            dismissButton = {
                TextButton(onClick = { pendingPermanentDelete = null }) { Text("إلغاء") }
            }
        )
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("سلة المهملات والبيانات المحذوفة", onBack) }
        item {
            MawaqeetCard {
                Text(
                    "الملاحظات: ${trashedNotes.size} (تُحذف نهائياً بعد 30 يوماً) • المهام: ${trashedTasks.size} • الرحلات: ${trashedTrips.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
            }
        }
        if (trashedNotes.isEmpty() && trashedTasks.isEmpty() && trashedTrips.isEmpty()) {
            item {
                MawaqeetCard {
                    Text(
                        "سلة المهملات فارغة حالياً.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.secondaryText
                    )
                }
            }
        }
        items(trashedNotes, key = { "tn_${it.id}" }) { n ->
            val label = n.title.ifBlank { "ملاحظة بدون عنوان" }
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ملاحظة: $label", modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRestoreNotes(listOf(n.id)) }) { Text("استعادة") }
                    IconButton(onClick = {
                        pendingPermanentDelete = label to { onDeleteNotePermanent(n) }
                    }) { Icon(Icons.Rounded.DeleteForever, contentDescription = "حذف نهائي", tint = tokens.errorColor) }
                }
            }
        }
        items(trashedTasks, key = { "tt_${it.id}" }) { t ->
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("مهمة: ${t.title}", modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRestoreTask(t) }) { Text("استعادة") }
                    IconButton(onClick = {
                        pendingPermanentDelete = t.title to { onDeleteTaskPermanent(t) }
                    }) { Icon(Icons.Rounded.DeleteForever, contentDescription = "حذف نهائي", tint = tokens.errorColor) }
                }
            }
        }
        items(trashedTrips, key = { "tr_${it.id}" }) { tr ->
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("رحلة: ${tr.title}", modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRestoreTrip(tr, true) }) { Text("استعادة") }
                    IconButton(onClick = {
                        pendingPermanentDelete = tr.title to { onDeleteTripPermanent(tr, false, false) }
                    }) { Icon(Icons.Rounded.DeleteForever, contentDescription = "حذف نهائي", tint = tokens.errorColor) }
                }
            }
        }
    }
}

@Composable
internal fun ResetSubPage(
    onResetSettingsOnly: () -> Unit,
    onFullResetPreservingBackups: () -> Unit,
    onResetAppearanceOnly: () -> Unit = {},
    onResetSakinahPrefsOnly: () -> Unit = {},
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var pendingReset by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    pendingReset?.let { (title, description, action) ->
        AlertDialog(
            onDismissRequest = { pendingReset = null },
            title = { Text(title) },
            text = { Text(description) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                    onClick = {
                        pendingReset = null
                        action()
                    }
                ) { Text("تأكيد إعادة الضبط") }
            },
            dismissButton = {
                TextButton(onClick = { pendingReset = null }) { Text("إلغاء") }
            }
        )
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("إعادة الضبط", onBack) }
        if (statusNotice != null) {
            item {
                MawaqeetCard(tintColor = tokens.goldContainer) {
                    Text(statusNotice!!, style = MaterialTheme.typography.bodySmall, color = tokens.onGoldContainer)
                }
            }
        }
        item {
            MawaqeetCard {
                Text("1. إعادة ضبط المظهر والويدجات فقط", style = MaterialTheme.typography.titleSmall)
                Text(
                    "يعيد الألوان، الخطوط، الزوايا، وإعدادات الويدجات للوضع الافتراضي دون المساس بالبيانات أو التنبيهات.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        pendingReset = Triple(
                            "تأكيد إعادة ضبط المظهر",
                            "سيتم إعادة المظهر والخطوط والزوايا وتنسيق الويدجات إلى القيم الافتراضية فقط.",
                            {
                                onResetAppearanceOnly()
                                statusNotice = "تمت إعادة ضبط المظهر والويدجات إلى الافتراضي."
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("إعادة ضبط المظهر والويدجات") }
            }
        }
        item {
            MawaqeetCard {
                Text("2. إعادة ضبط تفضيلات سكينة فقط", style = MaterialTheme.typography.titleSmall)
                Text(
                    "يعيد نصوص وأصوات وسلوك سكينة للقيم الافتراضية مع الاحتفاظ بقوائم التطبيقات والجداول المحفوظة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        pendingReset = Triple(
                            "تأكيد إعادة ضبط تفضيلات سكينة",
                            "سيتم إعادة نصوص وأصوات وسلوك قفل سكينة للافتراضي دون حذف بياناتك الأخرى.",
                            {
                                onResetSakinahPrefsOnly()
                                statusNotice = "تمت إعادة ضبط تفضيلات سكينة إلى الافتراضي."
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("إعادة ضبط تفضيلات سكينة") }
            }
        }
        item {
            MawaqeetCard {
                Text("3. إعادة ضبط جميع الإعدادات فقط", style = MaterialTheme.typography.titleSmall)
                Text(
                    "يعيد المظهر والأصوات والخطوط وكافة التفضيلات للافتراضي مع الاحتفاظ بجميع ملاحظاتك ومهامك ومواعيدك.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        pendingReset = Triple(
                            "تأكيد إعادة ضبط الإعدادات فقط",
                            "سيتم إعادة كافة إعدادات التطبيق إلى الوضع الافتراضي مع بقاء بياناتك الشخصية محفوظة.",
                            {
                                onResetSettingsOnly()
                                statusNotice = "تمت إعادة ضبط الإعدادات إلى الوضع الافتراضي."
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("إعادة ضبط الإعدادات فقط") }
            }
        }
        item {
            MawaqeetCard {
                Text("4. إعادة ضبط شاملة للتطبيق", style = MaterialTheme.typography.titleSmall, color = tokens.errorColor)
                Text(
                    "يحذف كافة البيانات المحلية ويعيد التهيئة. تبقى ملفات النسخ الاحتياطي الخارجية وقاعدة المدن العالمية محفوظة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                    onClick = {
                        pendingReset = Triple(
                            "تأكيد إعادة الضبط الكاملة",
                            "سيتم حذف جميع بيانات التطبيق المحلية وإعادة التهيئة. تبقى ملفات النسخ الاحتياطي الخارجية وقاعدة GeoNames دون حذف.",
                            onFullResetPreservingBackups
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("إعادة ضبط كاملة") }
            }
        }
    }
}

@Composable
internal fun AboutSubPage(settings: AppSettingsEntity, onBack: () -> Unit) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var cacheBytes by remember { mutableStateOf(folderSize(context.cacheDir)) }
    val dbFile = remember { context.getDatabasePath(MawaqeetDatabase.DB_NAME) }
    val dbSizeMb = remember(dbFile) { if (dbFile.exists()) dbFile.length() / (1024f * 1024f) else 0f }
    val versionName = com.example.BuildConfig.VERSION_NAME
    val versionCode = com.example.BuildConfig.VERSION_CODE

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("حول مواقيت", onBack) }
        item {
            MawaqeetCard {
                Text("مواقيت (MAWAQEET)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("الإصدار: $versionName (رقم البناء: $versionCode)", style = MaterialTheme.typography.bodyMedium, color = tokens.goldText)
                Spacer(Modifier.height(8.dp))
                Text(
                    "تطبيق أندرويد محلي بالكامل يعمل دون إنترنت، بدون إعلانات أو حسابات أو تتبّع سحابي.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
                Spacer(Modifier.height(10.dp))
                Text("حجم قاعدة البيانات المحلية (شاملة GeoNames): ${"%.1f".format(dbSizeMb)} م.ب", style = MaterialTheme.typography.bodySmall)
                Text("حجم الذاكرة المؤقتة (Cache): ${cacheBytes / 1024} ك.ب", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        context.cacheDir.deleteRecursively()
                        context.cacheDir.mkdirs()
                        cacheBytes = folderSize(context.cacheDir)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("مسح الذاكرة المؤقتة") }
            }
        }
    }
}

private fun folderSize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
