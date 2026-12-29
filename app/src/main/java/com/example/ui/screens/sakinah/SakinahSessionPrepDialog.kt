package com.example.ui.screens.sakinah

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.platform.*
import com.example.ui.components.PermissionExplanationDialog
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Pre-session readiness screen tailored strictly to the selected Sakinah session configuration.
 * Shows required vs optional permissions, missing items, honest enforcement limits, and direct activation.
 * Never requests unrelated permissions (e.g. Location) and never falsely claims full enforcement when capabilities are missing.
 */
@Composable
fun SakinahSessionPrepDialog(
    sessionTitle: String,
    restrictionScope: String,
    enableAppBlocking: Boolean,
    enableWebsiteBlocking: Boolean,
    onDismiss: () -> Unit,
    onProceed: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var check by remember(restrictionScope, enableAppBlocking, enableWebsiteBlocking) {
        mutableStateOf(
            PermissionManager.checkForSakinahSession(
                context = context,
                restrictionScope = restrictionScope,
                enableAppBlocking = enableAppBlocking,
                enableWebsiteBlocking = enableWebsiteBlocking
            )
        )
    }
    var activeExplanationId by remember { mutableStateOf<PermissionId?>(null) }

    DisposableEffect(lifecycleOwner, restrictionScope, enableAppBlocking, enableWebsiteBlocking) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                check = PermissionManager.checkForSakinahSession(
                    context = context,
                    restrictionScope = restrictionScope,
                    enableAppBlocking = enableAppBlocking,
                    enableWebsiteBlocking = enableWebsiteBlocking
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (activeExplanationId != null) {
        PermissionExplanationDialog(
            permissionId = activeExplanationId!!,
            onDismiss = { activeExplanationId = null },
            onResultVerified = {
                check = PermissionManager.checkForSakinahSession(
                    context = context,
                    restrictionScope = restrictionScope,
                    enableAppBlocking = enableAppBlocking,
                    enableWebsiteBlocking = enableWebsiteBlocking
                )
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                if (check.hasCoreEnforcement) Icons.Rounded.Shield else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (check.hasCoreEnforcement) tokens.successColor else tokens.warningColor
            )
        },
        title = { Text("تجهيز جلسة: $sessionTitle", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = if (check.hasCoreEnforcement) tokens.successColor.copy(alpha = 0.12f)
                    else tokens.warningColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(tokens.corners.small),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = when {
                            check.isFullyReady -> "جميع الصلاحيات المطلوبة والاختيارية لهذه الجلسة مفعّلة."
                            check.hasCoreEnforcement -> "الصلاحيات الأساسية جاهزة، لكن توجد صلاحيات اختيارية غير مفعّلة قد تحسن الثبات."
                            else -> "بعض الصلاحيات الأساسية غير مفعّلة: لا يمكن ضمان الحماية الكاملة حتى تفعيلها."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                if (check.requiredEntries.isNotEmpty()) {
                    Text("صلاحيات أساسية لهذه الجلسة", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    check.requiredEntries.forEach { entry ->
                        PrepPermissionRow(entry, onActivate = { activeExplanationId = entry.spec.id })
                    }
                }
                if (check.optionalEntries.isNotEmpty()) {
                    Text("صلاحيات اختيارية لتحسين الاستمرارية", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    check.optionalEntries.forEach { entry ->
                        PrepPermissionRow(entry, onActivate = { activeExplanationId = entry.spec.id })
                    }
                }

                Text(
                    text = "تبقى مكالمات الطوارئ وإعدادات أندرويد متاحة دائماً للسلامة.",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onProceed,
                modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_prep_start_btn")
            ) {
                Text(if (check.hasCoreEnforcement) "بدء الجلسة" else "المتابعة بحماية جزئية")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") }
        }
    )
}

@Composable
private fun PrepPermissionRow(
    entry: PermissionStatusEntry,
    onActivate: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val ok = entry.state == PermissionState.GRANTED
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(tokens.corners.small),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = entry.state.labelAr,
                tint = if (ok) tokens.successColor else tokens.warningColor,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.spec.nameAr, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "${entry.state.labelAr} • ${entry.spec.shortDescriptionAr}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
            }
            if (!ok) {
                TextButton(
                    onClick = onActivate,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("تفعيل") }
            }
        }
    }
}
