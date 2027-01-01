package com.example.ui.screens.adhkar

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CustomSoundEntity
import com.example.data.local.DhikrItemEntity
import com.example.domain.adhkar.DefaultAdhkarCatalog
import com.example.platform.AudioPreviewPlayer
import com.example.platform.BuiltInSounds
import com.example.platform.HapticsHelper
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.delay

data class AdhkarSectionDef(val key: String, val titleAr: String, val icon: ImageVector, val isSpecial: Boolean = false)

val AdhkarSections = listOf(
    AdhkarSectionDef(DefaultAdhkarCatalog.KEY_MORNING, "أذكار الصباح", Icons.Rounded.WbSunny),
    AdhkarSectionDef(DefaultAdhkarCatalog.KEY_EVENING, "أذكار المساء", Icons.Rounded.NightsStay),
    AdhkarSectionDef(DefaultAdhkarCatalog.KEY_SLEEP, "أذكار النوم", Icons.Rounded.Bedtime),
    AdhkarSectionDef(DefaultAdhkarCatalog.KEY_WAKEUP, "أذكار الاستيقاظ", Icons.Rounded.Alarm),
    AdhkarSectionDef(DefaultAdhkarCatalog.KEY_AFTER_PRAYER, "الأذكار بعد الصلاة المفروضة", Icons.Rounded.Mosque),
    AdhkarSectionDef(DefaultAdhkarCatalog.KEY_TRAVEL, "أذكار السفر", Icons.Rounded.Flight),
    AdhkarSectionDef(DefaultAdhkarCatalog.KEY_MOSQUE, "أذكار المسجد", Icons.Rounded.Mosque),
    AdhkarSectionDef("WADHKURU", "واذكروا الله", Icons.Rounded.PictureInPictureAlt, isSpecial = true)
)

@Composable
fun AdhkarHubScreen(
    allDhikrs: List<DhikrItemEntity> = emptyList(),
    settings: AppSettingsEntity = AppSettingsEntity(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit = {},
    onOpenCategory: (String, String) -> Unit,
    onOpenMosqueHub: () -> Unit = { onOpenCategory(DefaultAdhkarCatalog.KEY_MOSQUE, "أذكار المسجد") },
    onOpenWadhkuru: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var pickingAdhkarTimeFor by remember { mutableStateOf<String?>(null) }

    if (pickingAdhkarTimeFor != null) {
        val isMorning = pickingAdhkarTimeFor == "MORNING"
        val current = if (isMorning) settings.morningAdhkarReminderTime else settings.eveningAdhkarReminderTime
        val parts = current.split(":")
        val initH = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: if (isMorning) 6 else 17
        val initM = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        CircularTimePickerDialog(
            initialHour24 = initH,
            initialMinute = initM,
            use24Hour = settings.use24Hour,
            title = if (isMorning) "وقت تذكير أذكار الصباح" else "وقت تذكير أذكار المساء",
            onDismiss = { pickingAdhkarTimeFor = null },
            onConfirm = { h, m ->
                val formatted = "%02d:%02d".format(h, m)
                if (isMorning) {
                    onUpdateSettings { it.copy(morningAdhkarReminderTime = formatted) }
                } else {
                    onUpdateSettings { it.copy(eveningAdhkarReminderTime = formatted) }
                }
                pickingAdhkarTimeFor = null
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 8.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        item(key = "adhkar_daily_reminders") {
            MawaqeetCard(
                contentPadding = 12.dp,
                modifier = Modifier.fillMaxWidth().testTag("adhkar_daily_reminders_card")
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "التذكيرات اليومية لأذكار الصباح والمساء",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = tokens.goldText
                    )
                    AdhkarReminderRow(
                        label = "تذكير أذكار الصباح",
                        timeText = settings.morningAdhkarReminderTime,
                        use24Hour = settings.use24Hour,
                        enabled = settings.morningAdhkarReminderEnabled,
                        icon = Icons.Rounded.WbSunny,
                        testTagPrefix = "adhkar_morning_reminder",
                        onToggle = { checked ->
                            onUpdateSettings { it.copy(morningAdhkarReminderEnabled = checked) }
                        },
                        onPickTime = { pickingAdhkarTimeFor = "MORNING" }
                    )
                    HorizontalDivider(color = tokens.cardBorderColor)
                    AdhkarReminderRow(
                        label = "تذكير أذكار المساء",
                        timeText = settings.eveningAdhkarReminderTime,
                        use24Hour = settings.use24Hour,
                        enabled = settings.eveningAdhkarReminderEnabled,
                        icon = Icons.Rounded.NightsStay,
                        testTagPrefix = "adhkar_evening_reminder",
                        onToggle = { checked ->
                            onUpdateSettings { it.copy(eveningAdhkarReminderEnabled = checked) }
                        },
                        onPickTime = { pickingAdhkarTimeFor = "EVENING" }
                    )
                }
            }
        }
        items(AdhkarSections) { sec ->
            val sectionItems = remember(allDhikrs, sec.key) {
                if (sec.key == DefaultAdhkarCatalog.KEY_MOSQUE) {
                    allDhikrs.filter {
                        it.categoryKey == DefaultAdhkarCatalog.KEY_MOSQUE_GOING ||
                            it.categoryKey == DefaultAdhkarCatalog.KEY_MOSQUE_ENTERING ||
                            it.categoryKey == DefaultAdhkarCatalog.KEY_MOSQUE_LEAVING
                    }
                } else {
                    allDhikrs.filter { it.categoryKey == sec.key }
                }
            }
            val doneCount = sectionItems.count { it.isCompleted }
            val totalCount = sectionItems.size

            MawaqeetCard(
                onClick = {
                    when {
                        sec.isSpecial -> onOpenWadhkuru()
                        sec.key == DefaultAdhkarCatalog.KEY_MOSQUE -> onOpenMosqueHub()
                        else -> onOpenCategory(sec.key, sec.titleAr)
                    }
                },
                borderColor = when {
                    sec.isSpecial -> tokens.gold.copy(alpha = 0.55f)
                    totalCount > 0 && doneCount == totalCount -> tokens.successColor.copy(alpha = 0.55f)
                    else -> null
                },
                tintColor = if (sec.isSpecial) tokens.goldContainer.copy(alpha = if (tokens.isDark) 0.5f else 0.7f) else null,
                modifier = Modifier.fillMaxWidth().testTag("adhkar_section_${sec.key}")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(tokens.corners.medium))
                            .background(tokens.gold.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(sec.icon, contentDescription = sec.titleAr, tint = tokens.goldText, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sec.titleAr, style = MaterialTheme.typography.titleMedium)
                        val subtitleText = when {
                            sec.isSpecial -> "نوافذ ذكر عائمة فوق التطبيقات"
                            sec.key == DefaultAdhkarCatalog.KEY_MOSQUE -> "3 أقسام مستقلة • المنجز $doneCount من $totalCount"
                            totalCount > 0 && doneCount == totalCount -> "مكتمل ($totalCount / $totalCount)"
                            totalCount > 0 -> "المنجز $doneCount من $totalCount"
                            else -> ""
                        }
                        if (subtitleText.isNotBlank()) {
                            Text(
                                subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (!sec.isSpecial && totalCount > 0 && doneCount == totalCount) {
                                    tokens.successColor
                                } else {
                                    tokens.secondaryText
                                }
                            )
                        }
                    }
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = tokens.secondaryText)
                }
            }
        }
    }
}

/**
 * Dedicated hub screen keeping the 3 Mosque Adhkar subsections strictly separated and independent.
 */
@Composable
fun MosqueAdhkarHubScreen(
    allDhikrs: List<DhikrItemEntity>,
    onOpenSubSection: (String, String) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 8.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        items(DefaultAdhkarCatalog.mosqueSubSections, key = { it.categoryKey }) { sub ->
            val subItems = remember(allDhikrs, sub.categoryKey) {
                allDhikrs.filter { it.categoryKey == sub.categoryKey }
            }
            val doneCount = subItems.count { it.isCompleted }
            val totalCount = subItems.size
            val icon = when (sub.categoryKey) {
                DefaultAdhkarCatalog.KEY_MOSQUE_GOING -> Icons.AutoMirrored.Rounded.DirectionsWalk
                DefaultAdhkarCatalog.KEY_MOSQUE_ENTERING -> Icons.AutoMirrored.Rounded.Login
                else -> Icons.AutoMirrored.Rounded.Logout
            }

            MawaqeetCard(
                onClick = { onOpenSubSection(sub.categoryKey, sub.titleAr) },
                borderColor = if (totalCount > 0 && doneCount == totalCount) tokens.successColor.copy(alpha = 0.55f) else null,
                modifier = Modifier.fillMaxWidth().testTag("mosque_sub_${sub.categoryKey}")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(tokens.corners.medium))
                            .background(tokens.gold.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = sub.titleAr, tint = tokens.goldText, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(sub.titleAr, style = MaterialTheme.typography.titleMedium)
                        if (!sub.instructionAr.isNullOrBlank()) {
                            Text(
                                sub.instructionAr,
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.goldText,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            if (totalCount > 0 && doneCount == totalCount) "مكتمل ($totalCount / $totalCount)"
                            else "المنجز $doneCount من $totalCount",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (totalCount > 0 && doneCount == totalCount) tokens.successColor else tokens.secondaryText
                        )
                    }
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = tokens.secondaryText)
                }
            }
        }
    }
}

/**
 * Full-featured Adhkar list screen with:
 * - Active queue (completed items automatically exit until round reset, persisted in Room)
 * - Automatic advance to next uncompleted dhikr
 * - Support for both counted (exact X / Y counter) and uncounted ("أتممت القراءة") items
 * - Full verbatim text display with zero truncation + optional comfortable reader for long texts
 * - Independent Mosque instruction banner (non-numbered)
 * - Completion congratulations state + "إعادة الأذكار من البداية" button
 * - Built-in section manager (Add / Edit / Delete with confirm / Reorder)
 */
@Composable
fun AdhkarListScreen(
    categoryKey: String,
    categoryTitle: String,
    allDhikrs: List<DhikrItemEntity>,
    onAdvance: (DhikrItemEntity) -> Unit,
    onAddUserDhikr: (categoryKey: String, text: String, hasRepeatCount: Boolean, repeatCount: Int, source: String) -> Unit,
    onEditDhikr: (id: Long, newText: String, hasRepeatCount: Boolean, repeatCount: Int, source: String) -> Unit,
    onDeleteDhikr: (DhikrItemEntity) -> Unit,
    onMoveDhikr: (categoryKey: String, id: Long, moveUp: Boolean) -> Unit,
    onResetCategory: (String) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current

    val sectionItems = remember(allDhikrs, categoryKey) {
        allDhikrs.filter { it.categoryKey == categoryKey }
            .sortedWith(compareBy<DhikrItemEntity> { it.sortOrder }.thenBy { it.originalNumber }.thenBy { it.id })
    }
    val activeItems = remember(sectionItems) { sectionItems.filter { !it.isCompleted } }
    val completedCount = sectionItems.size - activeItems.size
    val totalCount = sectionItems.size
    val sectionProgress = if (totalCount > 0) completedCount.toFloat() / totalCount.toFloat() else 0f
    val instructionBanner = remember(categoryKey) { DefaultAdhkarCatalog.instructionForCategory(categoryKey) }

    var showManageDialog by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingDhikr by remember { mutableStateOf<DhikrItemEntity?>(null) }
    var readingDhikr by remember { mutableStateOf<DhikrItemEntity?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }

    if (showManageDialog) {
        AdhkarManageDialog(
            categoryTitle = categoryTitle,
            items = sectionItems,
            onDismiss = { showManageDialog = false },
            onAddClick = { showAddDialog = true },
            onEditClick = { editingDhikr = it },
            onDeleteConfirm = { onDeleteDhikr(it) },
            onMoveUp = { onMoveDhikr(categoryKey, it.id, true) },
            onMoveDown = { onMoveDhikr(categoryKey, it.id, false) }
        )
    }

    if (showAddDialog || editingDhikr != null) {
        val currentEdit = editingDhikr
        AddEditDhikrDialog(
            categoryKey = categoryKey,
            existing = currentEdit,
            onDismiss = {
                showAddDialog = false
                editingDhikr = null
            },
            onSave = { txt, hasRepeat, count, src ->
                if (currentEdit != null) {
                    onEditDhikr(currentEdit.id, txt, hasRepeat, count, src)
                } else {
                    onAddUserDhikr(categoryKey, txt, hasRepeat, count, src)
                }
                showAddDialog = false
                editingDhikr = null
            }
        )
    }

    if (readingDhikr != null) {
        val liveReaderItem = sectionItems.firstOrNull { it.id == readingDhikr!!.id } ?: readingDhikr!!
        DhikrReaderDialog(
            dhikr = liveReaderItem,
            onDismiss = { readingDhikr = null },
            onAdvance = {
                HapticsHelper.lightTap(context, tokens.hapticsEnabled)
                onAdvance(liveReaderItem)
            }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            shape = RoundedCornerShape(tokens.corners.hero),
            title = { Text("إعادة الأذكار من البداية") },
            text = {
                Text("هل تريد تصفير عدّادات وتقدم قسم «$categoryTitle» فقط دون التأثير على الأقسام الأخرى أو تعديلاتك؟")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        onResetCategory(categoryKey)
                    },
                    shape = RoundedCornerShape(tokens.corners.medium),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("إعادة البدء") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("إلغاء") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = tokens.spacing.screenPadding)
    ) {
        Spacer(Modifier.height(6.dp))

        // Section Header Summary & Management Trigger
        MawaqeetCard(contentPadding = 12.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (totalCount > 0) "تم إنجاز $completedCount من $totalCount" else categoryTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (totalCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { sectionProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = if (completedCount == totalCount) tokens.successColor else tokens.goldText,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (completedCount > 0 && activeItems.isNotEmpty()) {
                        IconButton(
                            onClick = { showResetConfirm = true },
                            modifier = Modifier.size(48.dp).testTag("adhkar_header_reset_btn")
                        ) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = "إعادة القسم", tint = tokens.goldText)
                        }
                    }
                    OutlinedButton(
                        onClick = { showManageDialog = true },
                        shape = RoundedCornerShape(tokens.corners.medium),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("adhkar_manage_btn")
                    ) {
                        Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إدارة", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Non-numbered Mosque entering / leaving instruction banner
        if (!instructionBanner.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            MawaqeetCard(
                tintColor = tokens.goldContainer.copy(alpha = if (tokens.isDark) 0.45f else 0.78f),
                borderColor = tokens.gold.copy(alpha = 0.5f),
                contentPadding = 12.dp,
                modifier = Modifier.fillMaxWidth().testTag("mosque_instruction_banner")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = tokens.goldText)
                    Text(
                        text = instructionBanner,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = tokens.onGoldContainer
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        when {
            sectionItems.isEmpty() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.AutoStories,
                        title = categoryTitle,
                        subtitle = "لا توجد أذكار في هذا القسم حالياً. يمكنك إضافة أذكارك الخاصة محلياً الآن.",
                        actionLabel = "إضافة ذكر",
                        onAction = { showAddDialog = true }
                    )
                }
            }

            activeItems.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = mawaqeetBottomClearance(extra = 12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    MawaqeetCard(
                        borderColor = tokens.successColor.copy(alpha = 0.55f),
                        tintColor = if (tokens.isDark) NightCardElevated else WarmIvoryElevated,
                        contentPadding = 24.dp,
                        modifier = Modifier.fillMaxWidth().testTag("adhkar_completion_card")
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(tokens.successColor.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = "مكتمل",
                                    tint = tokens.successColor,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                            Text(
                                DefaultAdhkarCatalog.COMPLETION_MESSAGE_AR,
                                style = MaterialTheme.typography.titleLarge,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "$categoryTitle • $totalCount من $totalCount مكتمل",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.secondaryText,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = {
                                    HapticsHelper.gentlePulse(context, tokens.hapticsEnabled)
                                    onResetCategory(categoryKey)
                                },
                                shape = RoundedCornerShape(tokens.corners.medium),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("adhkar_reset_section_btn")
                            ) {
                                Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(DefaultAdhkarCatalog.RESET_BUTTON_LABEL_AR, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { showManageDialog = true },
                                shape = RoundedCornerShape(tokens.corners.medium),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Text("إدارة الأذكار")
                            }
                        }
                    }
                }
            }

            else -> {
                val currentDhikr = activeItems.first()
                AnimatedContent(
                    targetState = currentDhikr.id,
                    transitionSpec = {
                        fadeIn(tween(if (tokens.reducedMotion) 0 else 220)) togetherWith
                            fadeOut(tween(if (tokens.reducedMotion) 0 else 180))
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "adhkar_active_card"
                ) { targetId ->
                    val displayed = activeItems.firstOrNull { it.id == targetId } ?: currentDhikr
                    val remainingAfterThis = (activeItems.size - 1).coerceAtLeast(0)
                    val isLongText = displayed.text.length > 350

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = mawaqeetBottomClearance(extra = 16.dp)),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DhikrActiveCard(
                            dhikr = displayed,
                            remainingAfterThis = remainingAfterThis,
                            isLongText = isLongText,
                            onAdvance = {
                                HapticsHelper.lightTap(context, tokens.hapticsEnabled)
                                onAdvance(displayed)
                            },
                            onOpenReader = { readingDhikr = displayed },
                            onShare = {
                                val shareText = buildString {
                                    if (displayed.sectionTitleLabel.isNotBlank()) {
                                        append(displayed.sectionTitleLabel)
                                        append("\n")
                                    }
                                    append(displayed.text)
                                }
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "مشاركة الذكر"))
                            }
                        )

                        if (activeItems.size > 1) {
                            val nextItem = activeItems[1]
                            MawaqeetCard(
                                tintColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                contentPadding = 12.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "التالي: رقم ${nextItem.originalNumber}" +
                                            if (nextItem.sectionTitleLabel.isNotBlank()) " — ${nextItem.sectionTitleLabel}" else "",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = tokens.secondaryText
                                    )
                                    Text(
                                        "متبقي ${activeItems.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.goldText
                                    )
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
private fun DhikrActiveCard(
    dhikr: DhikrItemEntity,
    remainingAfterThis: Int,
    isLongText: Boolean,
    onAdvance: () -> Unit,
    onOpenReader: () -> Unit,
    onShare: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val safeTarget = dhikr.targetCount.coerceAtLeast(1)
    val inProgress = dhikr.hasRepeatCount && dhikr.completedCount > 0 && !dhikr.isCompleted
    val statusLabel = when {
        dhikr.isCompleted -> "مكتمل"
        inProgress -> "قيد الإنجاز"
        else -> "لم يبدأ"
    }
    val statusColor = when {
        dhikr.isCompleted -> tokens.successColor
        inProgress -> tokens.goldText
        else -> tokens.secondaryText
    }
    val progress = if (dhikr.hasRepeatCount) {
        dhikr.completedCount.toFloat() / safeTarget.toFloat()
    } else 0f

    MawaqeetCard(
        borderColor = when {
            dhikr.isCompleted -> tokens.successColor.copy(alpha = 0.6f)
            inProgress -> tokens.gold.copy(alpha = 0.55f)
            else -> null
        },
        contentPadding = 18.dp,
        modifier = Modifier.fillMaxWidth().testTag("dhikr_card_${dhikr.id}")
    ) {
        // Card header: Original number + status badge + optional long reader button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (dhikr.originalNumber > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(tokens.corners.small))
                            .background(tokens.gold.copy(alpha = 0.2f))
                            .border(1.dp, tokens.gold.copy(alpha = 0.4f), RoundedCornerShape(tokens.corners.small))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${dhikr.originalNumber}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = tokens.goldText
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(tokens.corners.small))
                        .background(statusColor.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dhikr.hasRepeatCount) {
                    Text(
                        text = "${dhikr.completedCount} / $safeTarget",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = tokens.goldText,
                        modifier = Modifier.testTag("dhikr_counter_${dhikr.id}")
                    )
                }
                if (isLongText) {
                    IconButton(
                        onClick = onOpenReader,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = "قراءة مريحة", tint = tokens.goldText)
                    }
                }
            }
        }

        if (dhikr.sectionTitleLabel.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = dhikr.sectionTitleLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = tokens.goldText
            )
        }

        Spacer(Modifier.height(12.dp))

        // Full verbatim text — NEVER truncated or ellipsized
        Text(
            text = dhikr.text,
            style = MaterialTheme.typography.titleMedium.copy(
                lineHeight = if (isLongText) 31.sp else 29.sp,
                fontWeight = FontWeight.Normal
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        )

        if (dhikr.source.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = dhikr.source,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.secondaryText
            )
        }

        Spacer(Modifier.height(16.dp))

        if (dhikr.hasRepeatCount) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                color = if (dhikr.isCompleted) tokens.successColor else tokens.goldText,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(Modifier.height(14.dp))
        }

        // Bottom controls: Share + Count/Complete primary action
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onAdvance,
                shape = RoundedCornerShape(tokens.corners.medium),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .testTag("dhikr_action_${dhikr.id}")
            ) {
                if (dhikr.hasRepeatCount) {
                    Icon(Icons.Rounded.TouchApp, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "تكرار (${dhikr.completedCount} / $safeTarget)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Icon(Icons.Rounded.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "أتممت القراءة",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            IconButton(
                onClick = onShare,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(tokens.corners.medium))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .testTag("dhikr_share_${dhikr.id}")
            ) {
                Icon(
                    Icons.Rounded.Share,
                    contentDescription = "مشاركة الذكر",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        if (remainingAfterThis > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "عند الإتمام يُعرض الذكر التالي تلقائياً.",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.secondaryText,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Special Floating Adhkar System — "واذكروا الله"
 * Implements every approved control with instant live preview.
 */
@Composable
fun WadhkuruAllahScreen(
    settings: AppSettingsEntity,
    allDhikrs: List<DhikrItemEntity>,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onToggleOverlayService: (Boolean) -> Unit,
    onUpsertDhikr: (DhikrItemEntity) -> Unit,
    onUpdateDhikr: (DhikrItemEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val previewPlayer = remember(context) { AudioPreviewPlayer(context) }
    var showOverlayEdu by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var editingDhikr by remember { mutableStateOf<DhikrItemEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var customIntervalText by remember(settings.overlayIntervalMinutes) { mutableStateOf(settings.overlayIntervalMinutes.toString()) }
    var previewTrigger by remember { mutableIntStateOf(0) }
    var previewVisible by remember { mutableStateOf(true) }

    DisposableEffect(Unit) { onDispose { previewPlayer.stop() } }

    LaunchedEffect(settings.overlayPosition, settings.overlayDirection, previewTrigger) {
        previewVisible = false
        delay(120)
        previewVisible = true
    }

    val floatingItems = remember(allDhikrs, searchQuery, settings.overlayOrderMode) {
        val base = allDhikrs.filter { it.categoryKey == "WADHKURU" }
            .filter { searchQuery.isBlank() || it.text.contains(searchQuery.trim(), ignoreCase = true) }
        when (settings.overlayOrderMode) {
            "USER_ORDER" -> base.sortedBy { it.sortOrder }
            else -> base
        }
    }

    val sampleDhikrText = floatingItems.firstOrNull { it.isEnabled }?.text ?: "سبحان الله وبحمده"
    val fontSizeSp = listOf(12f, 14f, 16f, 18.5f, 21f).getOrElse(settings.overlayFontSizeStep) { 16f }

    if (showOverlayEdu) {
        PermissionEducationDialog(
            info = PermissionEducationInfo(
                title = "إذن الظهور فوق التطبيقات الأخرى",
                featureUsed = "واذكروا الله — نوافذ الذكر العائمة",
                whyRequired = "لعرض نافذة الذكر الأفقية فوق التطبيقات الأخرى أثناء استخدامك للجهاز.",
                benefit = "تذكير لطيف بالذكر دون مقاطعة عملك، يختفي فوراً عند اللمس.",
                ifRefused = "تبقى المعاينة وإدارة الأذكار وجميع أقسام مواقيت الأخرى تعمل بشكل طبيعي.",
                settingsPathHint = "إعدادات الجهاز ← التطبيقات ← الظهور فوق التطبيقات الأخرى ← مواقيت",
                icon = Icons.Rounded.PictureInPictureAlt
            ),
            onContinue = {
                showOverlayEdu = false
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                runCatching { context.startActivity(intent) }
            },
            onDismiss = { showOverlayEdu = false }
        )
    }

    if (showAddDialog || editingDhikr != null) {
        AddEditDhikrDialog(
            categoryKey = "WADHKURU",
            existing = editingDhikr,
            onDismiss = { showAddDialog = false; editingDhikr = null },
            onSave = { txt, _, _, _ ->
                if (editingDhikr != null) {
                    onUpdateDhikr(editingDhikr!!.copy(text = txt, isModifiedByUser = true))
                } else {
                    onUpsertDhikr(
                        DhikrItemEntity(
                            categoryKey = "WADHKURU",
                            stableKey = "USER_WADHKURU_${System.currentTimeMillis()}",
                            text = txt,
                            targetCount = 1,
                            remainingCount = 1,
                            isUserAdded = true
                        )
                    )
                }
                showAddDialog = false
                editingDhikr = null
            }
        )
    }

    val hasOverlayPerm = Settings.canDrawOverlays(context)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.screenPadding)
            .padding(top = 8.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        MawaqeetCard(borderColor = tokens.gold.copy(alpha = 0.45f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("تفعيل نوافذ «واذكروا الله»", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (hasOverlayPerm) "إذن الظهور فوق التطبيقات ممنوح" else "يتطلب إذن الظهور فوق التطبيقات للعمل خارج التطبيق",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasOverlayPerm) tokens.successColor else tokens.warningColor
                    )
                }
                Switch(
                    checked = settings.overlayEnabled,
                    onCheckedChange = { enable ->
                        if (enable && !hasOverlayPerm) showOverlayEdu = true
                        onToggleOverlayService(enable)
                    },
                    modifier = Modifier.testTag("wadhkuru_master_switch")
                )
            }
            if (!hasOverlayPerm) {
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { showOverlayEdu = true }) {
                    Text("شرح ومنح إذن الظهور فوق التطبيقات")
                }
            }
        }

        MawaqeetCard {
            Text("معاينة مباشرة (تتحدث تلقائياً)", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))

            val slideOffset by animateFloatAsState(
                targetValue = if (previewVisible) 0f else 1f,
                animationSpec = tween(if (tokens.reducedMotion) 0 else 280),
                label = "overlay_preview_slide"
            )
            val tx = when (settings.overlayDirection) {
                "FROM_LEFT" -> -160f * slideOffset
                "FROM_RIGHT" -> 160f * slideOffset
                else -> 0f
            }
            val ty = when (settings.overlayDirection) {
                "FROM_TOP" -> -70f * slideOffset
                "FROM_BOTTOM" -> 70f * slideOffset
                else -> 0f
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(tokens.corners.hero))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(tokens.corners.hero))
                    .padding(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(74.dp)
                        .clip(RoundedCornerShape(tokens.corners.medium))
                        .border(
                            width = if (settings.overlayPosition == "TOP") 1.5.dp else 1.dp,
                            color = if (settings.overlayPosition == "TOP") tokens.gold else Color.Transparent,
                            shape = RoundedCornerShape(tokens.corners.medium)
                        )
                        .clickable {
                            onUpdateSettings {
                                it.copy(
                                    overlayPosition = "TOP",
                                    overlayDirection = if (it.overlayDirection == "FROM_BOTTOM") "FROM_TOP" else it.overlayDirection
                                )
                            }
                            previewTrigger++
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (settings.overlayPosition == "TOP") {
                        OverlaySampleBubble(sampleDhikrText, fontSizeSp, settings.overlayAlpha, tx, ty) { previewTrigger++ }
                    } else {
                        Text("أعلى الشاشة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(74.dp)
                        .clip(RoundedCornerShape(tokens.corners.medium))
                        .border(
                            width = if (settings.overlayPosition == "BOTTOM") 1.5.dp else 1.dp,
                            color = if (settings.overlayPosition == "BOTTOM") tokens.gold else Color.Transparent,
                            shape = RoundedCornerShape(tokens.corners.medium)
                        )
                        .clickable {
                            onUpdateSettings {
                                it.copy(
                                    overlayPosition = "BOTTOM",
                                    overlayDirection = if (it.overlayDirection == "FROM_TOP") "FROM_BOTTOM" else it.overlayDirection
                                )
                            }
                            previewTrigger++
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (settings.overlayPosition == "BOTTOM") {
                        OverlaySampleBubble(sampleDhikrText, fontSizeSp, settings.overlayAlpha, tx, ty) { previewTrigger++ }
                    } else {
                        Text("أسفل الشاشة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "تعرض النافذة نص الذكر فقط دون أزرار أو عناوين، وتختفي فوراً عند اللمس.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        MawaqeetCard {
            Text("اتجاه الدخول", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            val dirOptions = if (settings.overlayPosition == "TOP") {
                listOf("FROM_LEFT" to "من اليسار", "FROM_TOP" to "من الأعلى", "FROM_RIGHT" to "من اليمين")
            } else {
                listOf("FROM_LEFT" to "من اليسار", "FROM_BOTTOM" to "من الأسفل", "FROM_RIGHT" to "من اليمين")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                dirOptions.forEach { (dirKey, lbl) ->
                    FilterChip(
                        selected = settings.overlayDirection == dirKey,
                        onClick = {
                            onUpdateSettings { it.copy(overlayDirection = dirKey) }
                            previewTrigger++
                        },
                        label = { Text(lbl, maxLines = 1) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
            }
        }

        MawaqeetCard {
            Text("الفاصل بين النوافذ", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(5, 15, 30, 60).forEach { mins ->
                    FilterChip(
                        selected = settings.overlayIntervalMinutes == mins,
                        onClick = {
                            customIntervalText = mins.toString()
                            onUpdateSettings { it.copy(overlayIntervalMinutes = mins) }
                        },
                        label = { Text("$mins د") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = customIntervalText,
                onValueChange = { v ->
                    val c = v.filter { it.isDigit() }.take(4)
                    customIntervalText = c
                    c.toIntOrNull()?.let { n -> if (n >= 1) onUpdateSettings { it.copy(overlayIntervalMinutes = n) } }
                },
                label = { Text("فاصل مخصص (دقيقة ≥ 1)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Text("مدة ظهور النافذة: ${settings.overlayDurationSeconds} ثانية (10 إلى 60)", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = settings.overlayDurationSeconds.toFloat(),
                onValueChange = { v -> onUpdateSettings { it.copy(overlayDurationSeconds = v.toInt().coerceIn(10, 60)) } },
                valueRange = 10f..60f
            )
        }

        MawaqeetCard {
            Text("حجم خط النافذة المستقل: ${fontSizeSp.toInt()} sp", style = MaterialTheme.typography.labelLarge)
            Text(
                "مرتبط بنفس نوع الخط المختار للتطبيق لكن حجمه مستقل.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = settings.overlayFontSizeStep.toFloat(),
                onValueChange = { v -> onUpdateSettings { it.copy(overlayFontSizeStep = v.toInt().coerceIn(0, 4)) } },
                valueRange = 0f..4f,
                steps = 3
            )
            Spacer(Modifier.height(8.dp))
            Text("الشفافية المستقلة: ${(settings.overlayAlpha * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = settings.overlayAlpha,
                onValueChange = { v -> onUpdateSettings { it.copy(overlayAlpha = v.coerceIn(0.35f, 1.0f)) } },
                valueRange = 0.35f..1.0f
            )
            Spacer(Modifier.height(8.dp))
            Text("عند زيادة النص عن سطرين", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = settings.overlayLongTextMode == "EXPAND",
                    onClick = { onUpdateSettings { it.copy(overlayLongTextMode = "EXPAND") } },
                    label = { Text("تمديد النافذة") },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                )
                FilterChip(
                    selected = settings.overlayLongTextMode == "SCROLL",
                    onClick = { onUpdateSettings { it.copy(overlayLongTextMode = "SCROLL") } },
                    label = { Text("تمرير داخل النافذة") },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                )
            }
        }

        MawaqeetCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("صوت عند ظهور النافذة", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = settings.overlaySoundEnabled, onCheckedChange = { v -> onUpdateSettings { it.copy(overlaySoundEnabled = v) } })
            }
            if (settings.overlaySoundEnabled) {
                SoundPickerField(
                    label = "نغمة نافذة «واذكروا الله»",
                    selectedSoundKey = settings.overlaySoundKey,
                    selectedSoundUri = settings.overlaySoundUri,
                    isAdhan = false,
                    customSounds = customSounds,
                    volume = settings.overlaySoundVolume,
                    onSelect = { k, u ->
                        onUpdateSettings { it.copy(overlaySoundKey = k, overlaySoundUri = u) }
                    },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    testTag = "wadhkuru_sound_picker"
                )
                Spacer(Modifier.height(6.dp))
                Text("مستوى صوت النافذة: ${(settings.overlaySoundVolume * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = settings.overlaySoundVolume,
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(overlaySoundVolume = v) }
                        previewPlayer.updateVolume(v)
                    }
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("اهتزاز خفيف مرة واحدة عند الظهور", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = settings.overlayHapticEnabled, onCheckedChange = { v -> onUpdateSettings { it.copy(overlayHapticEnabled = v) } })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("الظهور أثناء وضع ملء الشاشة", style = MaterialTheme.typography.bodyLarge)
                    Text("قد تقيد بعض الأنظمة أو الشركات المصنّعة ذلك.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = settings.overlayAllowFullscreen, onCheckedChange = { v -> onUpdateSettings { it.copy(overlayAllowFullscreen = v) } })
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = tokens.cardBorderColor)
            Text("ترتيب الأذكار", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("APP_ORDER" to "الترتيب الأصلي", "RANDOM" to "عشوائي").forEach { (k, lbl) ->
                    val active = if (settings.overlayOrderMode == "RANDOM") k == "RANDOM" else k == "APP_ORDER"
                    FilterChip(
                        selected = active,
                        onClick = { onUpdateSettings { it.copy(overlayOrderMode = k) } },
                        label = { Text(lbl, maxLines = 1) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("dhikr_order_$k")
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("إدارة أذكار «واذكروا الله»", style = MaterialTheme.typography.titleMedium)
            Button(onClick = { showAddDialog = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("إضافة")
            }
        }
        MawaqeetSearchField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "بحث في الأذكار...",
            modifier = Modifier.fillMaxWidth()
        )
        floatingItems.forEach { d ->
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        d.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (d.isEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { editingDhikr = d }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل الذكر")
                    }
                    Switch(
                        checked = d.isEnabled,
                        onCheckedChange = { onUpdateDhikr(d.copy(isEnabled = it)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlaySampleBubble(
    text: String,
    fontSizeSp: Float,
    alpha: Float,
    tx: Float,
    ty: Float,
    onTap: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val bg = (if (tokens.isDark) NightCard else WarmIvoryElevated).copy(alpha = alpha)
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .graphicsLayer {
                translationX = tx
                translationY = ty
            }
            .clip(RoundedCornerShape(tokens.corners.medium))
            .background(bg)
            .border(1.dp, tokens.gold.copy(alpha = 0.45f), RoundedCornerShape(tokens.corners.medium))
            .clickable(onClick = onTap)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = fontSizeSp.sp,
            fontFamily = tokens.activeFont.roles.body,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

@Composable
private fun AdhkarReminderRow(
    label: String,
    timeText: String,
    use24Hour: Boolean,
    enabled: Boolean,
    icon: ImageVector,
    testTagPrefix: String,
    onToggle: (Boolean) -> Unit,
    onPickTime: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val parts = timeText.split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 6
    val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    val formattedTime = com.example.domain.format.FormatUtils.formatHourMinute(hour, minute, use24Hour)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(icon, contentDescription = label, tint = tokens.goldText, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = if (enabled) "يومياً الساعة $formattedTime" else "متوقف • $formattedTime",
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) tokens.goldText else tokens.secondaryText
            )
        }
        TextButton(
            onClick = onPickTime,
            modifier = Modifier.heightIn(min = 48.dp).testTag("${testTagPrefix}_time_btn")
        ) {
            Text(formattedTime)
        }
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.testTag("${testTagPrefix}_switch")
        )
    }
}

