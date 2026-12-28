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
import com.example.platform.AppLockHelper
import com.example.platform.AutoBackupWorker
import com.example.platform.BackupInspectionResult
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
    val locGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val notifGranted = if (android.os.Build.VERSION.SDK_INT >= 33) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else true
    val overlayGranted = Settings.canDrawOverlays(context)

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding), contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SubPageHeader("الأذونات", onBack) }
        item {
            Text("حالة الأذونات الحالية فقط دون سجل تاريخي، وتعمل بشكل مشترك مع إعدادات سكينة.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
        }
        item { PermRow("الموقع الجغرافي", if (locGranted) "ممنوح" else "غير ممنوح", locGranted) {
            runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
        } }
        item { PermRow("الإشعارات", if (notifGranted) "ممنوح" else "غير ممنوح", notifGranted) {
            runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        } }
        item { PermRow("الظهور فوق التطبيقات", if (overlayGranted) "ممنوح" else "غير ممنوح", overlayGranted) {
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }
        } }
    }
}

@Composable
private fun PermRow(label: String, status: String, ok: Boolean, onOpen: () -> Unit) {
    val tokens = LocalMawaqeetTokens.current
    MawaqeetCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Text(status, style = MaterialTheme.typography.bodySmall, color = if (ok) tokens.successColor else tokens.warningColor)
            }
            OutlinedButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp)) { Text("فتح الإعداد") }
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
    var inspected by remember { mutableStateOf<BackupInspectionResult?>(null) }
    var restoreUriPending by remember { mutableStateOf<Uri?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            scope.launch {
                val res = LocalBackupManager.exportToUri(context, db, uri, if (useEncryption) password else null)
                res.onSuccess { meta ->
                    onRecordBackupMetadata(meta)
                    onUpdateSettings { it.copy(lastBackupEpochMillis = meta.createdAtMillis) }
                    statusMsg = "تم إنشاء النسخة الاحتياطية بنجاح (${meta.sizeBytes / 1024} ك.ب)."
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
                val res = LocalBackupManager.inspectUri(context, uri, password.takeIf { it.isNotBlank() })
                res.onSuccess { inspected = it; statusMsg = null }
                    .onFailure { statusMsg = "تعذّر فحص النسخة: ${it.message}" }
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

    if (inspected != null && inspected!!.rawJson != null) {
        val currentInspection = inspected!!
        AlertDialog(
            onDismissRequest = { inspected = null },
            title = { Text("معاينة النسخة قبل الاستعادة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (currentInspection.isZipArchive) "نوع الملف: أرشيف ZIP كامل شامل المرفقات" else "نوع الملف: نسخة JSON قديمة (متوافقة)")
                    Text(currentInspection.countsSummary)
                    Text("التحقق من السلامة (SHA-256): ${if (currentInspection.checksumValid) "سليم" else "غير متطابق"}", color = if (currentInspection.checksumValid) tokens.successColor else tokens.errorColor)
                    Text("يُنصح بأخذ نسخة احتياطية إضافية قبل الاستبدال الكامل.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                }
            },
            confirmButton = {
                Button(onClick = {
                    inspected = null
                    scope.launch {
                        val r = LocalBackupManager.restoreFromInspection(context, db, currentInspection, replaceExisting = true)
                        statusMsg = r.fold({ "تم استبدال البيانات واستعادة $it سجل مع المرفقات." }, { "فشلت الاستعادة: ${it.message}" })
                    }
                }) { Text("استبدال") }
            },
            dismissButton = {
                TextButton(onClick = {
                    inspected = null
                    scope.launch {
                        val r = LocalBackupManager.restoreFromInspection(context, db, currentInspection, replaceExisting = false)
                        statusMsg = r.fold({ "تم دمج $it سجل مع البيانات الحالية." }, { "فشل الدمج: ${it.message}" })
                    }
                }) { Text("دمج") }
            }
        )
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding), contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SubPageHeader("النسخ الاحتياطي والاستعادة (محلي SAF)", onBack) }
        if (statusMsg != null) {
            item { MawaqeetCard(tintColor = tokens.goldContainer) { Text(statusMsg!!, style = MaterialTheme.typography.bodySmall) } }
        }
        item {
            MawaqeetCard {
                Text("إنشاء نسخة احتياطية شاملة (ZIP + مرفقات)", style = MaterialTheme.typography.titleSmall)
                Text("لا توجد قيود على Wi-Fi أو الشحن. تشمل قاعدة البيانات وجميع صور ومرفقات الملاحظات والرحلات والمناسبات.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("تشفير النسخة بكلمة مرور (AES-256-GCM)", modifier = Modifier.weight(1f))
                    Switch(checked = useEncryption, onCheckedChange = { useEncryption = it })
                }
                if (useEncryption) {
                    Text("تحذير: لا يمكن استعادة الملف المشفّر إذا نسيت كلمة المرور.", style = MaterialTheme.typography.labelSmall, color = tokens.errorColor)
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("كلمة مرور التشفير") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !useEncryption || password.length >= 4,
                        onClick = { exportLauncher.launch("mawaqeet_backup.${if (useEncryption) "mwqb" else "mwqzip"}") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("تصدير أرشيف") }
                    OutlinedButton(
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

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding), contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SubPageHeader("سلة المهملات والبيانات المحذوفة", onBack) }
        item {
            MawaqeetCard {
                Text("الملاحظات: ${trashedNotes.size} (تُحذف نهائياً بعد 30 يوماً) • المهام: ${trashedTasks.size} • الرحلات: ${trashedTrips.size}", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
            }
        }
        items(trashedNotes, key = { "tn_${it.id}" }) { n ->
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ملاحظة: ${n.title.ifBlank { "بدون عنوان" }}", modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRestoreNotes(listOf(n.id)) }) { Text("استعادة") }
                    IconButton(onClick = { onDeleteNotePermanent(n) }) { Icon(Icons.Rounded.DeleteForever, contentDescription = "حذف نهائي", tint = tokens.errorColor) }
                }
            }
        }
        items(trashedTasks, key = { "tt_${it.id}" }) { t ->
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("مهمة: ${t.title}", modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRestoreTask(t) }) { Text("استعادة") }
                    IconButton(onClick = { onDeleteTaskPermanent(t) }) { Icon(Icons.Rounded.DeleteForever, contentDescription = "حذف نهائي", tint = tokens.errorColor) }
                }
            }
        }
        items(trashedTrips, key = { "tr_${it.id}" }) { tr ->
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("رحلة: ${tr.title}", modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRestoreTrip(tr, true) }) { Text("استعادة") }
                    IconButton(onClick = { onDeleteTripPermanent(tr, false, false) }) { Icon(Icons.Rounded.DeleteForever, contentDescription = "حذف نهائي", tint = tokens.errorColor) }
                }
            }
        }
    }
}

@Composable
internal fun ResetSubPage(
    onResetSettingsOnly: () -> Unit,
    onFullResetPreservingBackups: () -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var confirmFull by remember { mutableStateOf(false) }

    if (confirmFull) {
        AlertDialog(
            onDismissRequest = { confirmFull = false },
            title = { Text("تأكيد إعادة الضبط الكاملة") },
            text = { Text("سيتم حذف جميع بيانات التطبيق المحلية وإعادة التهيئة. تبقى ملفات النسخ الاحتياطي الخارجية وقاعدة GeoNames دون حذف.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                    onClick = { confirmFull = false; onFullResetPreservingBackups() }
                ) { Text("حذف وإعادة الضبط") }
            },
            dismissButton = { TextButton(onClick = { confirmFull = false }) { Text("إلغاء") } }
        )
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding), contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SubPageHeader("إعادة الضبط (3 مستويات آمنة)", onBack) }
        item {
            MawaqeetCard {
                Text("المستوى 1: إعادة ضبط الإعدادات فقط", style = MaterialTheme.typography.titleSmall)
                Text("يعيد المظهر والأصوات والخطوط للافتراضي مع الاحتفاظ بجميع ملاحظاتك ومهامك ومواعيدك.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onResetSettingsOnly, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("إعادة ضبط الإعدادات فقط") }
            }
        }
        item {
            MawaqeetCard {
                Text("المستوى 2: إعادة ضبط شاملة للتطبيق", style = MaterialTheme.typography.titleSmall, color = tokens.errorColor)
                Text("يحذف البيانات الداخلية ويحفظ النسخ الاحتياطية الخارجية وقاعدة المدن العالمية.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                Spacer(Modifier.height(6.dp))
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                    onClick = { confirmFull = true },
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

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding), contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SubPageHeader("حول مواقيت", onBack) }
        item {
            MawaqeetCard {
                Text("مواقيت (MAWAQEET)", style = MaterialTheme.typography.titleLarge)
                Text("الإصدار: ${settings.aboutVersion}", style = MaterialTheme.typography.bodyMedium, color = tokens.goldText)
                Spacer(Modifier.height(8.dp))
                Text("تطبيق أندرويد محلي بالكامل يعمل دون إنترنت، بدون إعلانات أو حسابات أو تتبّع سحابي.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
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
