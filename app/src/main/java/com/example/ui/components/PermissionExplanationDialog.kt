package com.example.ui.components

import android.Manifest
import android.os.Build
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

    val runtimeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val refreshed = PermissionManager.check(context, permissionId)
        currentEntry = refreshed
        waitedForReturn = true
        onResultVerified(refreshed)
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
                                    PermissionManager.openSettingsFor(context, permissionId)
                                }
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("perm_grant_btn_${permissionId.name}")
                    ) { Text("منح الصلاحية") }
                } else {
                    Button(
                        onClick = {
                            waitedForReturn = true
                            PermissionManager.openSettingsFor(context, permissionId)
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("perm_open_settings_btn_${permissionId.name}")
                    ) { Text("فتح الإعدادات") }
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
                    if (canRuntimeRequest) {
                        TextButton(
                            onClick = {
                                waitedForReturn = true
                                PermissionManager.openSettingsFor(context, permissionId)
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("فتح الإعدادات") }
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("perm_not_now_btn_${permissionId.name}")
                    ) { Text("ليس الآن") }
                }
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
