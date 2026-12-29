package com.example.ui.screens.sakinah

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.*
import com.example.platform.LocalCrypto
import com.example.platform.SakinahPermissionHelper
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * 12-card Sakinah Settings sub-page including Stop-Sakinah guard (blocked while active lock exists)
 * and honest Android OS permission checks.
 */
@Composable
internal fun SakinahSettingsPage(
    settings: AppSettingsEntity,
    appLists: List<SakinahAppListEntity>,
    activeSessions: List<SakinahActiveSessionEntity>,
    hasActiveStrict: Boolean,
    installedApps: List<*>,
    onBack: () -> Unit,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertAppEntry: (SakinahAppListEntity) -> Unit,
    onDeleteAppEntry: (SakinahAppListEntity) -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var phrase by remember(settings.sakinahBlockPhrase) { mutableStateOf(settings.sakinahBlockPhrase) }
    var pinInput by remember { mutableStateOf("") }
    var guardMsg by remember { mutableStateOf<String?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var permStatus by remember { mutableStateOf(SakinahPermissionHelper.check(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permStatus = SakinahPermissionHelper.check(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                }
                Text("إعدادات سكينة (12 بطاقة)", style = MaterialTheme.typography.titleMedium)
            }
        }

        if (guardMsg != null) {
            item {
                SakinahCard(tintColor = tokens.goldContainer) {
                    Text(guardMsg!!, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // 1. Toggle Sakinah (blocked while active lock exists)
        item {
            SakinahCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, tint = tokens.goldText)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("1. تفعيل سكينة", style = MaterialTheme.typography.titleSmall)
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

        // 2. Display style
        item {
            SakinahCard {
                Text("2. نمط عرض الجلسات", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("CARDS" to "بطاقات", "MINIMAL" to "مبسّط", "LIST" to "قائمة").forEach { (k, l) ->
                        FilterChip(selected = settings.sakinahSessionDisplayStyle == k, onClick = { onUpdateSettings { it.copy(sakinahSessionDisplayStyle = k) } }, label = { Text(l) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                }
            }
        }

        // 3. Block screen style
        item {
            SakinahCard {
                Text("3. نمط شاشة التذكير عند الحظر", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = settings.sakinahBlockDisplayStyle == "FULLSCREEN", onClick = { onUpdateSettings { it.copy(sakinahBlockDisplayStyle = "FULLSCREEN") } }, label = { Text("شاشة كاملة") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = settings.sakinahBlockDisplayStyle == "POPUP", onClick = { onUpdateSettings { it.copy(sakinahBlockDisplayStyle = "POPUP") } }, label = { Text("نافذة منبثقة") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
            }
        }

        // 4. Custom phrase
        item {
            SakinahCard {
                Text("4. رسالة التركيز الافتراضية", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = phrase, onValueChange = { phrase = it }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Button(onClick = { onUpdateSettings { it.copy(sakinahBlockPhrase = phrase) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("حفظ العبارة") }
            }
        }

        // 5. Sound & Haptics
        item {
            SakinahCard {
                Text("5. الصوت والاهتزاز", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("صوت التنبيه", modifier = Modifier.weight(1f))
                    Switch(checked = settings.sakinahSoundEnabled, onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahSoundEnabled = it) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("الاهتزاز", modifier = Modifier.weight(1f))
                    Switch(checked = settings.sakinahHapticEnabled, onCheckedChange = { onUpdateSettings { s -> s.copy(sakinahHapticEnabled = it) } })
                }
            }
        }

        // 6. General Lists summary
        item {
            SakinahCard {
                Text("6. قوائم التطبيقات العامة", style = MaterialTheme.typography.titleSmall)
                Text(
                    "محظورة: ${appLists.count { it.listScope == "GENERAL_BLOCKED" }} • مسموحة: ${appLists.count { it.listScope == "GENERAL_ALLOWED" }} • مثبتة مقروءة: ${installedApps.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
            }
        }

        // 7. Strict Mode protection note
        item {
            SakinahCard {
                Text("7. الوضع الصارم والحماية", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (hasActiveStrict) "يوجد حالياً وضع صارم نشط؛ تم تعطيل الإيقاف اليدوي حتى انتهاء المدة."
                    else "الوضع الصارم يمنع إيقاف الجلسة يدوياً من داخل التطبيق حتى انتهاء الوقت.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
            }
        }

        // 8. Emergency PIN setup
        item {
            SakinahCard {
                Text("8. رمز الطوارئ الاختياري", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = pinInput, onValueChange = { pinInput = it.filter(Char::isDigit).take(8) }, label = { Text("رمز PIN للطوارئ (4-8 أرقام)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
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

        // 9. Shared Android Permissions (verified live on resume)
        item {
            var activePermDialog by remember { mutableStateOf<com.example.platform.PermissionId?>(null) }
            var deviceAdminActive by remember {
                mutableStateOf(com.example.platform.SakinahDeviceAdminReceiver.isActive(context))
            }
            DisposableEffect(lifecycleOwner, context) {
                val obs = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        deviceAdminActive = com.example.platform.SakinahDeviceAdminReceiver.isActive(context)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }
            if (activePermDialog != null) {
                com.example.ui.components.PermissionExplanationDialog(
                    permissionId = activePermDialog!!,
                    onDismiss = {
                        activePermDialog = null
                        permStatus = SakinahPermissionHelper.check(context)
                        deviceAdminActive = com.example.platform.SakinahDeviceAdminReceiver.isActive(context)
                    },
                    onResultVerified = {
                        permStatus = SakinahPermissionHelper.check(context)
                        deviceAdminActive = com.example.platform.SakinahDeviceAdminReceiver.isActive(context)
                    }
                )
            }
            SakinahCard {
                Text("9. الأذونات المطلوبة لسكينة", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text("مسؤول الجهاز (قفل الشاشة الاختياري): ${if (deviceAdminActive) "مفعّلة" else "غير مفعّلة"}", style = MaterialTheme.typography.bodySmall, color = if (deviceAdminActive) tokens.successColor else tokens.secondaryText)
                Text("بيانات الاستخدام (للحدود اليومية): ${if (permStatus.usageAccessGranted) "مفعّلة" else "غير مفعّلة"}", style = MaterialTheme.typography.bodySmall, color = if (permStatus.usageAccessGranted) tokens.successColor else tokens.warningColor)
                Text("إمكانية الوصول (التطبيقات والنوافذ وشريط عنوان المتصفحات): ${if (permStatus.accessibilityGranted) "مفعّلة" else "غير مفعّلة"}", style = MaterialTheme.typography.bodySmall, color = if (permStatus.accessibilityGranted) tokens.successColor else tokens.warningColor)
                Text("الظهور فوق التطبيقات (مهم لتغطية تقسيم الشاشة والنوافذ المنبثقة): ${if (permStatus.overlayGranted) "مفعّلة" else "غير مفعّلة"}", style = MaterialTheme.typography.bodySmall, color = if (permStatus.overlayGranted) tokens.successColor else tokens.warningColor)
                Spacer(Modifier.height(4.dp))
                Text(
                    "إفصاح الشفافية: تفحص خدمة إمكانية الوصول أسماء التطبيقات والنوافذ الظاهرة أثناء الجلسات النشطة فقط، ولا تقرأ شريط العنوان إلا في المتصفحات المدعومة عند تفعيل «قفل المواقع الإلكترونية». لا تقرأ كلمات المرور أو محتوى الرسائل ولا ترفع أي بيانات. صلاحية مسؤول الجهاز لا تمنع إلغاء التثبيت.",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { activePermDialog = com.example.platform.PermissionId.USAGE_ACCESS }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("بيانات الاستخدام") }
                    OutlinedButton(onClick = { activePermDialog = com.example.platform.PermissionId.ACCESSIBILITY }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("إمكانية الوصول") }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { activePermDialog = com.example.platform.PermissionId.OVERLAY }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("الظهور فوق التطبيقات") }
                    OutlinedButton(onClick = { activePermDialog = com.example.platform.PermissionId.DEVICE_ADMIN }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(if (deviceAdminActive) "مسؤول الجهاز (مفعّل)" else "مسؤول الجهاز")
                    }
                }
            }
        }

        // 10. Website Blocking rules
        item {
            SakinahCard {
                Text("10. قفل المواقع الإلكترونية", style = MaterialTheme.typography.titleSmall)
                Text(
                    "تُدار قائمة المواقع الإلكترونية بشكل مستقل عن التطبيقات، ويمكن تشغيل قفل التطبيقات فقط أو المواقع فقط أو كليهما معاً في نفس الجلسة. يعتمد الحظر على قراءة شريط العنوان في المتصفحات المدعومة دون VPN أو خوادم خارجية.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
            }
        }

        // 11. Daily Limit reset rule
        item {
            SakinahCard {
                Text("11. تصفير الحدود اليومية", style = MaterialTheme.typography.titleSmall)
                Text("يتم التصفير تلقائياً عند الساعة 00:00 حسب المنطقة الزمنية (${settings.timeZoneId}).", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
            }
        }

        // 12. Battery, Reboot & Honest limitation note
        item {
            SakinahCard {
                Text("12. تحسين البطارية وإعادة التشغيل والقيود التقنية", style = MaterialTheme.typography.titleSmall)
                Text(
                    "تُحفظ الجلسات النشطة محلياً مع وقت الانتهاء الأصلي ومرجع زمني مقاوم لتلاعب ساعة الجهاز، وتُستعاد تلقائياً بعد فتح قفل الهاتف عقب إعادة التشغيل دون تصفير المدة. " +
                        "قد تتأخر إعادة ربط خدمة إمكانية الوصول لثوانٍ بعد إعادة التشغيل بحسب قيود أندرويد والشركة المصنعة، لذا يُنصح باستثناء التطبيق من توفير البطارية. " +
                        "تظل مكالمات الطوارئ وإعدادات النظام وإلغاء التثبيت متاحة دائماً للسلامة. " +
                        (if (permStatus.deviceOwnerActive) "حالة مالك الجهاز (Device Owner): مفعّلة." else "حالة مالك الجهاز (Device Owner): غير مفعّلة (تطبيق عادي)."),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { SakinahPermissionHelper.openBatteryOptimizationSettings(context) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("فتح إعدادات استثناء البطارية") }
            }
        }
    }
}
