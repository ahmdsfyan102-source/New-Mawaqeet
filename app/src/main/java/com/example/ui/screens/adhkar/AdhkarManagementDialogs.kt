package com.example.ui.screens.adhkar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.DhikrItemEntity
import com.example.ui.components.MawaqeetCard
import com.example.ui.theme.LocalMawaqeetTokens

@Composable
internal fun AddEditDhikrDialog(
    categoryKey: String,
    existing: DhikrItemEntity?,
    defaultHasRepeat: Boolean = categoryKey == "MORNING" || categoryKey == "EVENING",
    onDismiss: () -> Unit,
    onSave: (text: String, hasRepeatCount: Boolean, repeatCount: Int, source: String) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val isFloating = categoryKey == "WADHKURU"
    var text by remember(existing?.id) { mutableStateOf(existing?.text ?: "") }
    var hasRepeat by remember(existing?.id) {
        mutableStateOf(if (isFloating) true else (existing?.hasRepeatCount ?: defaultHasRepeat))
    }
    var countText by remember(existing?.id) {
        mutableStateOf(
            if (existing != null && existing.hasRepeatCount) existing.targetCount.toString() else "1"
        )
    }
    var source by remember(existing?.id) { mutableStateOf(existing?.source ?: "") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(tokens.corners.hero),
        title = {
            Text(
                if (existing == null) "إضافة ذكر جديد" else "تعديل الذكر",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        validationError = null
                    },
                    label = { Text("نص الذكر") },
                    minLines = 3,
                    maxLines = 8,
                    shape = RoundedCornerShape(tokens.corners.medium),
                    modifier = Modifier.fillMaxWidth().testTag("dhikr_dialog_text_input")
                )

                if (!isFloating) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(tokens.corners.small))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .clickable { hasRepeat = !hasRepeat }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تحديد عدد تكرارات", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "أوقف الخيار للأذكار التي لا تتطلب عدادًا رقميًا.",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText
                            )
                        }
                        Switch(
                            checked = hasRepeat,
                            onCheckedChange = { hasRepeat = it },
                            modifier = Modifier.testTag("dhikr_dialog_has_repeat_switch")
                        )
                    }

                    if (hasRepeat) {
                        OutlinedTextField(
                            value = countText,
                            onValueChange = {
                                countText = it.filter(Char::isDigit).take(4)
                                validationError = null
                            },
                            label = { Text("عدد التكرار المطلوب") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(tokens.corners.medium),
                            modifier = Modifier.fillMaxWidth().testTag("dhikr_dialog_count_input")
                        )
                    }

                    OutlinedTextField(
                        value = source,
                        onValueChange = { source = it },
                        label = { Text("المصدر أو الملاحظة (اختياري)") },
                        singleLine = true,
                        shape = RoundedCornerShape(tokens.corners.medium),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (validationError != null) {
                    Text(
                        validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.errorColor
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = text.trim()
                    if (trimmed.isEmpty()) {
                        validationError = "يرجى إدخال نص الذكر."
                        return@Button
                    }
                    val count = if (isFloating) {
                        1
                    } else if (hasRepeat) {
                        val parsed = countText.toIntOrNull()
                        if (parsed == null || parsed < 1) {
                            validationError = "يرجى إدخال عدد تكرار صحيح (1 فأكثر)."
                            return@Button
                        }
                        parsed
                    } else {
                        1
                    }
                    onSave(trimmed, if (isFloating) true else hasRepeat, count, source.trim())
                },
                shape = RoundedCornerShape(tokens.corners.medium),
                modifier = Modifier.heightIn(min = 48.dp).testTag("dhikr_dialog_save_btn")
            ) {
                Text("حفظ")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
internal fun AdhkarManageDialog(
    categoryTitle: String,
    items: List<DhikrItemEntity>,
    onDismiss: () -> Unit,
    onAddClick: () -> Unit,
    onEditClick: (DhikrItemEntity) -> Unit,
    onDeleteConfirm: (DhikrItemEntity) -> Unit,
    onMoveUp: (DhikrItemEntity) -> Unit,
    onMoveDown: (DhikrItemEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var pendingDelete by remember { mutableStateOf<DhikrItemEntity?>(null) }

    if (pendingDelete != null) {
        val target = pendingDelete!!
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            shape = RoundedCornerShape(tokens.corners.hero),
            title = { Text("تأكيد حذف الذكر") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "هل أنت متأكد من حذف هذا الذكر من قسم «$categoryTitle»؟ لن يؤثر الحذف على أي قسم آخر.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    MawaqeetCard(
                        tintColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        contentPadding = 10.dp
                    ) {
                        Text(
                            text = target.text,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteConfirm(target)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                    shape = RoundedCornerShape(tokens.corners.medium),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("dhikr_delete_confirm_btn")
                ) {
                    Text("حذف")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDelete = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("إلغاء")
                }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(tokens.corners.hero),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("إدارة أذكار القسم", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "$categoryTitle • ${items.size} عنصر",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.secondaryText
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "إغلاق")
                    }
                }

                Button(
                    onClick = onAddClick,
                    shape = RoundedCornerShape(tokens.corners.medium),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("adhkar_manage_add_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("إضافة ذكر جديد لهذا القسم")
                }

                HorizontalDivider(color = tokens.cardBorderColor)

                if (items.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            "لا توجد أذكار في هذا القسم حالياً.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.secondaryText
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(items, key = { _, d -> d.id }) { index, item ->
                            val statusLabel = when {
                                item.isCompleted -> "مكتمل"
                                item.hasRepeatCount && item.completedCount > 0 -> "قيد الإنجاز"
                                else -> "لم يبدأ"
                            }
                            val statusColor = when {
                                item.isCompleted -> tokens.successColor
                                item.hasRepeatCount && item.completedCount > 0 -> tokens.goldText
                                else -> tokens.secondaryText
                            }
                            MawaqeetCard(
                                contentPadding = 12.dp,
                                borderColor = if (item.isCompleted) tokens.successColor.copy(alpha = 0.45f) else null
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (item.originalNumber > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(tokens.corners.small))
                                                    .background(tokens.gold.copy(alpha = 0.18f))
                                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    "#${item.originalNumber}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = tokens.goldText
                                                )
                                            }
                                        }
                                        Text(
                                            statusLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = statusColor,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (item.isUserAdded) {
                                            Text("• مضاف", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                                        } else if (item.isModifiedByUser) {
                                            Text("• معدّل", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                                        }
                                    }

                                    if (item.hasRepeatCount) {
                                        Text(
                                            "${item.completedCount} / ${item.targetCount}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.secondaryText
                                        )
                                    }
                                }

                                if (item.sectionTitleLabel.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        item.sectionTitleLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = tokens.goldText,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = item.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row {
                                        IconButton(
                                            onClick = { onMoveUp(item) },
                                            enabled = index > 0,
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "تحريك للأعلى")
                                        }
                                        IconButton(
                                            onClick = { onMoveDown(item) },
                                            enabled = index < items.lastIndex,
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "تحريك للأسفل")
                                        }
                                    }
                                    Row {
                                        IconButton(
                                            onClick = { onEditClick(item) },
                                            modifier = Modifier.size(48.dp).testTag("dhikr_manage_edit_${item.id}")
                                        ) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "تعديل", tint = tokens.goldText)
                                        }
                                        IconButton(
                                            onClick = { pendingDelete = item },
                                            modifier = Modifier.size(48.dp).testTag("dhikr_manage_delete_${item.id}")
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = tokens.errorColor)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DhikrReaderDialog(
    dhikr: DhikrItemEntity,
    onDismiss: () -> Unit,
    onAdvance: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.92f),
            shape = RoundedCornerShape(tokens.corners.hero),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            dhikr.sectionTitleLabel.ifBlank { "ذكر رقم ${dhikr.originalNumber}" },
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.goldText
                        )
                        if (dhikr.hasRepeatCount) {
                            Text(
                                "التقدم: ${dhikr.completedCount} / ${dhikr.targetCount}",
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.secondaryText
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "إغلاق")
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = tokens.cardBorderColor)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp)
                ) {
                    Text(
                        text = dhikr.text,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 32.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (!dhikr.isCompleted) {
                    Button(
                        onClick = {
                            onAdvance()
                            if (!dhikr.hasRepeatCount || dhikr.completedCount + 1 >= dhikr.targetCount) {
                                onDismiss()
                            }
                        },
                        shape = RoundedCornerShape(tokens.corners.medium),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    ) {
                        Text(
                            if (dhikr.hasRepeatCount) {
                                "تسجيل تكرار (${dhikr.completedCount} / ${dhikr.targetCount})"
                            } else {
                                "أتممت القراءة"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
