package com.example.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.platform.PdfAppearanceMode
import com.example.platform.PdfExporter
import com.example.platform.PdfValidationSummary
import com.example.ui.theme.LocalMawaqeetTokens
import java.io.File
import kotlinx.coroutines.launch

/**
 * Shared PDF Export Preview & Options dialog with:
 * - Pre-export validation summary (page estimate, images, tables, checklists, warnings)
 * - Original vs Print-Friendly appearance selector
 * - Background generation on Dispatchers.IO
 * - Direct SAF Save-As or Share actions
 */
@Composable
fun PdfExportPreviewDialog(
    summary: PdfValidationSummary,
    suggestedFileName: String,
    onGeneratePdf: suspend (PdfAppearanceMode) -> Result<File>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val scope = rememberCoroutineScope()

    var appearance by remember { mutableStateOf(PdfAppearanceMode.ORIGINAL) }
    var isExporting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val file = pendingSaveFile
        pendingSaveFile = null
        if (uri != null && file != null) {
            scope.launch {
                val res = PdfExporter.savePdfToUri(context, file, uri)
                res.onSuccess {
                    Toast.makeText(context, "تم حفظ ملف PDF بنجاح.", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }.onFailure { err ->
                    errorMsg = "تعذّر حفظ الملف: ${err.message}"
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        icon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = tokens.goldText) },
        title = { Text("معاينة وتصدير PDF") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(summary.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                Surface(
                    shape = RoundedCornerShape(tokens.corners.small),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("الصفحات المتوقعة: ${summary.estimatedPages}", style = MaterialTheme.typography.bodySmall)
                        if (summary.tableCount > 0) {
                            Text("الجداول المنظمة: ${summary.tableCount} (بحدود RTL وتكرار الرأس)", style = MaterialTheme.typography.bodySmall)
                        }
                        if (summary.imageCount > 0) {
                            Text("الصور المضمّنة: ${summary.imageCount} (بالأبعاد الأصلية)", style = MaterialTheme.typography.bodySmall)
                        }
                        if (summary.checklistCount > 0) {
                            Text("قوائم التحقق: ${summary.checklistCount}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (summary.drawingCount > 0) {
                            Text("الرسومات اليدوية: ${summary.drawingCount}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                summary.warnings.forEach { warn ->
                    Text(warn, style = MaterialTheme.typography.labelSmall, color = tokens.warningColor)
                }

                Text("نمط المظهر", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    PdfAppearanceMode.entries.forEach { mode ->
                        FilterChip(
                            selected = appearance == mode,
                            onClick = { appearance = mode },
                            label = { Text(mode.labelAr, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }

                if (isExporting) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("جارٍ إنشاء ملف PDF بجودة عالية...", style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (errorMsg != null) {
                    Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = tokens.errorColor)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    enabled = !isExporting,
                    onClick = {
                        isExporting = true
                        errorMsg = null
                        scope.launch {
                            val res = onGeneratePdf(appearance)
                            isExporting = false
                            res.onSuccess { file ->
                                pendingSaveFile = file
                                val safeName = suggestedFileName.replace(Regex("[^a-zA-Z0-9_.-]"), "_").ifBlank { "export.pdf" }
                                saveLauncher.launch(if (safeName.endsWith(".pdf")) safeName else "$safeName.pdf")
                            }.onFailure { err ->
                                errorMsg = "تعذّر إنشاء PDF: ${err.message}"
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_export_save_btn")
                ) {
                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("حفظ")
                }
                Button(
                    enabled = !isExporting,
                    onClick = {
                        isExporting = true
                        errorMsg = null
                        scope.launch {
                            val res = onGeneratePdf(appearance)
                            isExporting = false
                            res.onSuccess { file ->
                                PdfExporter.sharePdf(context, file)
                                onDismiss()
                            }.onFailure { err ->
                                errorMsg = "تعذّر إنشاء PDF: ${err.message}"
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_export_share_btn")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("مشاركة")
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !isExporting, onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("إلغاء")
            }
        }
    )
}
