package com.example.ui.screens.appointments

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.AppSettingsEntity
import com.example.data.local.OccasionEntity
import com.example.platform.LocalMediaStorage
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.NearestEventCard
import com.example.ui.theme.LocalMawaqeetTokens
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OccasionsScreen(
    settings: AppSettingsEntity,
    occasions: List<OccasionEntity>,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsert: (OccasionEntity) -> Unit,
    onDelete: (OccasionEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var showAdd by remember { mutableStateOf(false) }

    // First-open retention prompt (default disabled)
    if (!settings.occasionHistoryPromptShown) {
        AlertDialog(
            onDismissRequest = { onUpdateSettings { it.copy(occasionHistoryPromptShown = true) } },
            title = { Text("الاحتفاظ بالمناسبات السابقة") },
            text = {
                Text("الخيار الافتراضي هو عدم الاحتفاظ بالمناسبات المنتهية لتوفير مساحة التخزين المحلية. هل ترغب بتفعيل حفظ المناسبات السابقة؟")
            },
            confirmButton = {
                Button(onClick = { onUpdateSettings { it.copy(retainOccasionHistory = true, occasionHistoryPromptShown = true) } }) {
                    Text("الاحتفاظ بها")
                }
            },
            dismissButton = {
                TextButton(onClick = { onUpdateSettings { it.copy(retainOccasionHistory = false, occasionHistoryPromptShown = true) } }) {
                    Text("عدم الاحتفاظ")
                }
            }
        )
    }

    if (showAdd) {
        OccasionEditorDialog(
            onDismiss = { showAdd = false },
            onSave = { onUpsert(it); showAdd = false }
        )
    }

    val nearest = occasions.firstOrNull()

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                NearestEventCard(
                    badgeLabel = "أقرب مناسبة قادمة",
                    eventTitle = nearest?.name,
                    eventDateTime = nearest?.dateIso,
                    countdownText = nearest?.let { "قريباً" },
                    emptyMessage = "لا توجد مناسبات مسجلة",
                    icon = Icons.Rounded.Celebration,
                    onClick = { showAdd = true }
                )
            }

            if (occasions.isEmpty()) {
                item {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.Celebration,
                        title = "المناسبات",
                        subtitle = "أضف مناسباتك الهجرية أو الميلادية مع صورة غلاف اختيارية وتذكيرات متعددة.",
                        actionLabel = "إضافة مناسبة",
                        onAction = { showAdd = true }
                    )
                }
            } else {
                items(occasions, key = { it.id }) { occ ->
                    MawaqeetCard(contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!occ.coverImagePath.isNullOrBlank()) {
                                AsyncImage(
                                    model = File(occ.coverImagePath),
                                    contentDescription = "صورة غلاف ${occ.name}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(54.dp).clip(RoundedCornerShape(12.dp))
                                )
                                Spacer(Modifier.width(12.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(occ.name, style = MaterialTheme.typography.titleSmall)
                                Text("${occ.category} • ${occ.dateIso}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (occ.timeText.isNotBlank()) Text(occ.timeText, style = MaterialTheme.typography.bodySmall, color = tokens.goldText)
                            }
                            IconButton(onClick = {
                                if (!settings.retainOccasionHistory) LocalMediaStorage.deleteLocalFile(occ.coverImagePath)
                                onDelete(occ)
                            }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المناسبة", tint = tokens.errorColor)
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAdd = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 20.dp, bottom = 92.dp)
        ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة مناسبة") }
    }
}

@Composable
private fun OccasionEditorDialog(
    onDismiss: () -> Unit,
    onSave: (OccasionEntity) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("عائلية") }
    var dateIso by remember { mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())) }
    var timeText by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var people by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var coverPath by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            coverPath = LocalMediaStorage.saveUriToPrivateStorage(context, uri)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("مناسبة جديدة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم المناسبة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("النوع / التصنيف") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = dateIso, onValueChange = { dateIso = it }, label = { Text("التاريخ (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (coverPath == null) "صورة غلاف (اختياري)" else "تم اختيار صورة غلاف ✓")
                }
                OutlinedTextField(value = timeText, onValueChange = { timeText = it }, label = { Text("الوقت (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = people, onValueChange = { people = it }, label = { Text("الأشخاص المرتبطون (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("الموقع (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("الوصف (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("ملاحظات خاصة (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        OccasionEntity(
                            name = name.trim(),
                            category = category.trim().ifBlank { "عامة" },
                            dateIso = dateIso.trim(),
                            timeText = timeText.trim(),
                            description = desc.trim(),
                            relatedPeople = people.trim(),
                            location = location.trim(),
                            privateNotes = notes.trim(),
                            coverImagePath = coverPath
                        )
                    )
                },
                enabled = name.isNotBlank() && dateIso.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
