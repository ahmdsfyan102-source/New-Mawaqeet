package com.example.ui.components

import android.Manifest
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.platform.*
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Unified A–F Permission Explanation Dialog displayed before any Android runtime dialog
 * or System Settings redirect. Re-verifies the real OS permission state on ON_RESUME.
 *
 * For Device Administrator (`PermissionId.DEVICE_ADMIN`):
 * - Launches `ACTION_ADD_DEVICE_ADMIN` via `StartActivityForResult` WITHOUT
 *   `FLAG_ACTIVITY_NEW_TASK` so Android 8+/11/ColorOS keeps the confirmation dialog alive.
 * - Uses [SystemIntentGuard.suppressNextRelock] so returning never triggers App Lock.
 * - Supports explicit deactivation when already active.
 */
@Composable
fun PermissionExplanationDialog(
    permissionId: PermissionId,
    onDismiss: () -> Unit,
    onResultVerified: (PermissionStatusEntry) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val spec = remember(permissionId) { PermissionCatalog.spec(permissionId) }

    var currentEntry by remember(permissionId) { mutableStateOf(PermissionManager.check(context, permissionId)) }
    var waitedForReturn by remember(permissionId) { mutableStateOf(false) }
    var launchErrorMsg by remember(permissionId) { mutableStateOf<String?>(null) }

    val runtimeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val refreshed = PermissionManager.check(context, permissionId)
        currentEntry = refreshed
        waitedForReturn = true
        launchErrorMsg = null
        onResultVerified(refreshed)
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        Log.i(
            "SakinahDeviceAdmin",
            "DeviceAdmin activation resultCode=${result.resultCode}, active=${SakinahDeviceAdminReceiver.isActive(context)}"
        )
        val refreshed = PermissionManager.check(context, permissionId)
        currentEntry = refreshed
        waitedForReturn = true
        if (refreshed.state != PermissionState.GRANTED) {
            launchErrorMsg = "لم يتم تفعيل مسؤول الجهاز. يمكنك المحاولة مرة أخرى أو تفعيله من إعدادات الأمان في النظام."
        } else {
            launchErrorMsg = null
        }
        onResultVerified(refreshed)
    }

    fun launchDeviceAdminFlow() {
        SystemIntentGuard.suppressNextRelock()
        launchErrorMsg = null
        val intent = SakinahDeviceAdminReceiver.buildActivationIntent(context, forActivityResult = true)
        if (!SakinahDeviceAdminReceiver.canResolveIntent(context, intent)) {
            Log.e("SakinahDeviceAdmin", "Device Admin intent could not be resolved; opening security settings fallback")
            val fallback = SakinahDeviceAdminReceiver.launchSecuritySettingsFallback(context)
            if (fallback.isFailure) {
                launchErrorMsg = "تعذّر فتح شاشة مسؤول الجهاز على هذا النظام."
            } else {
                waitedForReturn = true
                launchErrorMsg = "تم فتح إعدادات الأمان كبديل. ابحث عن «تطبيقات مسؤول الجهاز» وفعّل «مواقيت»."
            }
            return
        }
        try {
            waitedForReturn = true
            Log.i(
                "SakinahDeviceAdmin",
                "Launching ACTION_ADD_DEVICE_ADMIN via StartActivityForResult flags=0x${intent.flags.toString(16)}"
            )
            deviceAdminLauncher.launch(intent)
        } catch (e: Exception) {
            Log.e("SakinahDeviceAdmin", "StartActivityForResult launch failed for Device Admin", e)
            launchErrorMsg = "تعذّر فتح شاشة مسؤول الجهاز (${e.javaClass.simpleName}). جرّب التفعيل من إعدادات الأمان."
        }
    }

    DisposableEffect(lifecycleOwner, permissionId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val refreshed = PermissionManager.check(context, permissionId)
                if (waitedForReturn || refreshed.state != currentEntry.state) {
                    currentEntry = refreshed
                    onResultVerified(refreshed)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isGranted = currentEntry.state == PermissionState.GRANTED
    val canRuntimeRequest = spec.mechanism == PermissionGrantMechanism.RUNTIME_DIALOG &&
        currentEntry.state != PermissionState.UNAVAILABLE

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                if (isGranted) Icons.Rounded.CheckCircle else Icons.Rounded.Security,
                contentDescription = null,
                tint = if (isGranted) tokens.successColor else tokens.goldText
            )
        },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(spec.nameAr, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${currentEntry.state.labelAr} • ${if (spec.isEssential) "أساسية للميزة" else "اختيارية"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = when (currentEntry.state) {
                        PermissionState.GRANTED -> tokens.successColor
                        PermissionState.NEEDS_REVIEW -> tokens.warningColor
                        PermissionState.UNAVAILABLE -> tokens.secondaryText
                        PermissionState.DENIED -> tokens.errorColor
                    }
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (waitedForReturn) {
                    Surface(
                        color = if (isGranted) tokens.successColor.copy(alpha = 0.14f) else tokens.warningColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(tokens.corners.small),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                if (isGranted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (isGranted) tokens.successColor else tokens.warningColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (isGranted) "تم التحقق: الصلاحية مفعّلة بنجاح."
                                else "تم التحقق: الصلاحية ما زالت ${currentEntry.state.labelAr}.",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (!launchErrorMsg.isNullOrBlank()) {
                    Surface(
                        color = tokens.errorColor.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(tokens.corners.small),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = launchErrorMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.errorColor,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                ExplanationSection("أ. لماذا نحتاجها؟", spec.whyNeededAr)
                ExplanationSection("ب. كيف تُستخدم؟", spec.howUsedAr)
                ExplanationSection("ج. الفائدة لك", spec.userBenefitAr)
                ExplanationSection("د. ماذا يحدث عند الرفض؟", spec.denialImpactAr)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(tokens.corners.small))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(16.dp))
                        Text("هـ. خطوات التفعيل", style = MaterialTheme.typography.labelLarge, color = tokens.goldText)
                    }
                    spec.instructionsAr.forEachIndexed { idx, step ->
                        Text("${idx + 1}. $step", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            if (!isGranted && spec.mechanism != PermissionGrantMechanism.NOT_REQUIRED_SAF_OR_QUERIES &&
                spec.mechanism != PermissionGrantMechanism.INSTALL_TIME_SYSTEM
            ) {
                if (canRuntimeRequest) {
                    Button(
                        onClick = {
                            launchErrorMsg = null
                            when (permissionId) {
                                PermissionId.POST_NOTIFICATIONS -> {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        runtimeLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                                    }
                                }
                                PermissionId.LOCATION -> runtimeLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                                else -> {
                                    waitedForReturn = true
                                    if (!PermissionManager.openSettingsFor(context, permissionId)) {
                                        launchErrorMsg = "تعذّر فتح شاشة إعدادات الصلاحية."
                                    }
                                }
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("perm_grant_btn_${permissionId.name}")
                    ) { Text("منح الصلاحية") }
                } else {
                    Button(
                        onClick = {
                            if (permissionId == PermissionId.DEVICE_ADMIN) {
                                launchDeviceAdminFlow()
                            } else {
                                waitedForReturn = true
                                launchErrorMsg = null
                                if (!PermissionManager.openSettingsFor(context, permissionId)) {
                                    launchErrorMsg = "تعذّر فتح شاشة إعدادات الصلاحية."
                                }
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("perm_open_settings_btn_${permissionId.name}")
                    ) {
                        Text(if (permissionId == PermissionId.DEVICE_ADMIN) "تفعيل مسؤول الجهاز" else "فتح الإعدادات")
                    }
                }
            } else {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("حسناً") }
            }
        },
        dismissButton = {
            if (!isGranted) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (permissionId == PermissionId.DEVICE_ADMIN) {
                        TextButton(
                            onClick = {
                                waitedForReturn = true
                                val fallback = SakinahDeviceAdminReceiver.launchSecuritySettingsFallback(context)
                                if (fallback.isFailure) {
                                    launchErrorMsg = "تعذّر فتح إعدادات الأمان في النظام."
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("إعدادات الأمان") }
                    } else if (canRuntimeRequest) {
                        TextButton(
                            onClick = {
                                waitedForReturn = true
                                if (!PermissionManager.openSettingsFor(context, permissionId)) {
                                    launchErrorMsg = "تعذّر فتح شاشة إعدادات الصلاحية."
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("فتح الإعدادات") }
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("perm_not_now_btn_${permissionId.name}")
                    ) { Text("ليس الآن") }
                }
            } else if (permissionId == PermissionId.DEVICE_ADMIN) {
                TextButton(
                    onClick = {
                        val disabled = SakinahDeviceAdminReceiver.deactivate(context)
                        val refreshed = PermissionManager.check(context, permissionId)
                        currentEntry = refreshed
                        waitedForReturn = true
                        launchErrorMsg = if (!disabled) {
                            "تعذّر إلغاء التفعيل تلقائياً. يمكنك إيقاف الصلاحية من إعدادات الأمان."
                        } else null
                        onResultVerified(refreshed)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("perm_deactivate_device_admin_btn")
                ) { Text("إلغاء التفعيل") }
            }
        }
    )
}

@Composable
private fun ExplanationSection(heading: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(heading, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
