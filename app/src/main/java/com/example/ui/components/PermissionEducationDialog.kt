package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.ui.theme.LocalMawaqeetTokens

data class PermissionEducationInfo(
    val title: String,
    val featureUsed: String,
    val whyRequired: String,
    val benefit: String,
    val ifRefused: String,
    val settingsPathHint: String,
    val icon: ImageVector
)

/**
 * Mandatory educational step displayed BEFORE requesting any Android system permission.
 */
@Composable
fun PermissionEducationDialog(
    info: PermissionEducationInfo,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: (() -> Unit)? = null
) {
    val tokens = LocalMawaqeetTokens.current
    Dialog(onDismissRequest = onDismiss) {
        MawaqeetCard(
            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
            cornerRadius = tokens.corners.hero,
            contentPadding = 20.dp
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = info.icon,
                    contentDescription = null,
                    tint = tokens.gold,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = info.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(14.dp))
            EduRow("الميزة المستخدمة", info.featureUsed)
            EduRow("لماذا نحتاج هذا الإذن؟", info.whyRequired)
            EduRow("الفائدة", info.benefit)
            EduRow("في حال الرفض", info.ifRefused)
            EduRow("كيف تفعّله لاحقاً؟", info.settingsPathHint)
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(tokens.corners.medium),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("perm_edu_later")
                ) {
                    Text("ليس الآن")
                }
                Button(
                    onClick = onContinue,
                    shape = RoundedCornerShape(tokens.corners.medium),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("perm_edu_continue")
                ) {
                    Text("متابعة")
                }
            }
            if (onOpenSettings != null) {
                TextButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text("فتح إعدادات التطبيق")
                }
            }
        }
    }
}

@Composable
private fun EduRow(label: String, body: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
