package com.example.ui.screens.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AppSettingsEntity
import com.example.data.local.BallighooItemEntity
import com.example.data.local.MawaqeetRepository
import com.example.data.local.PrayerConfigEntity
import com.example.domain.calendar.HijriCalendar
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import com.example.platform.HapticsHelper
import com.example.ui.components.FloatingNavItem
import com.example.ui.components.MawaqeetCard
import com.example.ui.theme.*
import java.util.Calendar
import java.util.TimeZone

private const val IBRAHIMIC_SALAWAT_TEXT =
    "اللَّهُمَّ صَلِّ عَلَى مُحَمَّدٍ وَعَلَى آلِ مُحَمَّدٍ كَمَا صَلَّيْتَ عَلَى إِبْرَاهِيمَ وَعَلَى آلِ إِبْرَاهِيمَ إِنَّكَ حَمِيدٌ مَجِيدٌ، اللَّهُمَّ بَارِكْ عَلَى مُحَمَّدٍ وَعَلَى آلِ مُحَمَّدٍ كَمَا بَارَكْتَ عَلَى إِبْرَاهِيمَ وَعَلَى آلِ إِبْرَاهِيمَ إِنَّكَ حَمِيدٌ مَجِيدٌ"

data class HomeSectionDef(
    val route: String,
    val labelAr: String,
    val icon: ImageVector,
    val outlinedIcon: ImageVector
)

/**
 * Single authoritative registry for the 9 permanent Home sections and customizable Bottom Nav.
 * Default RTL order per Prompt 2:
 * Row 1: الصلاة — الأذكار — المواعيد
 * Row 2: المهام — التقويم — الملاحظات
 * Row 3: سكينة — الإعدادات — السبحة
 */
object HomeAndNavRegistry {
    val allHomeSections: List<HomeSectionDef> = listOf(
        HomeSectionDef("prayer_hub", "الصلاة", Icons.Rounded.Mosque, Icons.Outlined.Mosque),
        HomeSectionDef("adhkar_hub", "الأذكار", Icons.Rounded.AutoStories, Icons.Outlined.AutoStories),
        HomeSectionDef("appointments_hub", "المواعيد", Icons.Rounded.EventNote, Icons.Outlined.EventNote),
        HomeSectionDef("tasks", "المهام", Icons.Rounded.TaskAlt, Icons.Outlined.TaskAlt),
        HomeSectionDef("calendar", "التقويم", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth),
        HomeSectionDef("notes", "الملاحظات", Icons.Rounded.EditNote, Icons.Outlined.EditNote),
        HomeSectionDef("sakinah", "سكينة", Icons.Rounded.SelfImprovement, Icons.Outlined.SelfImprovement),
        HomeSectionDef("settings", "الإعدادات", Icons.Rounded.Settings, Icons.Outlined.Settings),
        HomeSectionDef("tasbeeh", "السبحة", Icons.Rounded.TripOrigin, Icons.Outlined.TripOrigin)
    )

    val allNavCandidates: List<FloatingNavItem> = listOf(
        FloatingNavItem("home", "الرئيسية", Icons.Rounded.Home, Icons.Outlined.Home),
        FloatingNavItem("obligatory_prayers", "الصلوات", Icons.Rounded.Mosque, Icons.Outlined.Mosque),
        FloatingNavItem("adhkar_hub", "الأذكار", Icons.Rounded.AutoStories, Icons.Outlined.AutoStories),
        FloatingNavItem("appointments_hub", "المواعيد", Icons.Rounded.EventNote, Icons.Outlined.EventNote),
        FloatingNavItem("tasks", "المهام", Icons.Rounded.TaskAlt, Icons.Outlined.TaskAlt),
        FloatingNavItem("calendar", "التقويم", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth),
        FloatingNavItem("notes", "الملاحظات", Icons.Rounded.EditNote, Icons.Outlined.EditNote),
        FloatingNavItem("sakinah", "سكينة", Icons.Rounded.SelfImprovement, Icons.Outlined.SelfImprovement),
        FloatingNavItem("tasbeeh", "السبحة", Icons.Rounded.TripOrigin, Icons.Outlined.TripOrigin),
        FloatingNavItem("settings", "الإعدادات", Icons.Rounded.Settings, Icons.Outlined.Settings)
    )

    fun resolveHomeOrder(csv: String): List<HomeSectionDef> {
        val byRoute = allHomeSections.associateBy { it.route }
        val ordered = csv.split(',').mapNotNull { byRoute[it.trim()] }.distinctBy { it.route }
        val missing = allHomeSections.filter { it.route !in ordered.map { o -> o.route }.toSet() }
        return ordered + missing
    }

    fun resolveBottomNav(csv: String): List<FloatingNavItem> {
        val byRoute = allNavCandidates.associateBy { it.route }
        val parsed = csv.split(',').mapNotNull { byRoute[it.trim()] }.distinctBy { it.route }.toMutableList()
        // Home is permanently fixed in the bottom navigation bar
        val homeItem = byRoute["home"]!!
        if (parsed.none { it.route == "home" }) parsed.add(0, homeItem)
        val clamped = parsed.take(6)
        if (clamped.size < 4) {
            allNavCandidates.forEach { cand ->
                if (clamped.size < 4 && clamped.none { it.route == cand.route }) {
                    return resolveBottomNav((clamped + cand).joinToString(",") { it.route })
                }
            }
        }
        return clamped
    }
}

@Composable
fun HomeScreen(
    settings: AppSettingsEntity,
    prayerConfigs: List<PrayerConfigEntity>,
    ballighooItems: List<BallighooItemEntity> = emptyList(),
    nowMillis: Long,
    onOpenObligatoryPrayers: () -> Unit,
    onNavigateSection: (String) -> Unit,
    onIncrementSalawat: () -> Unit = {},
    onResetSalawat: () -> Unit = {},
    onSwitchBallighoo: (Int) -> Unit = {},
    onAddBallighooItem: (String, String) -> Unit = { _, _ -> },
    bottomBarHeight: PaddingValues
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var showSalawatResetConfirm by remember { mutableStateOf(false) }
    var showAddBallighooDialog by remember { mutableStateOf(false) }
    var lastSalawatTapElapsed by remember { mutableLongStateOf(0L) }

    val todayIso = remember(nowMillis / 60_000L, settings.timeZoneId) {
        MawaqeetRepository.todayIso(settings.timeZoneId)
    }
    val todaySalawatCount = if (settings.salawatDateIso == todayIso) settings.salawatDailyCount else 0

    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "مشاركة")) }
    }

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "تم النسخ إلى الحافظة", Toast.LENGTH_SHORT).show()
    }

    val schedule = remember(
        nowMillis / 30_000L,
        settings.latitude,
        settings.longitude,
        settings.timeZoneId,
        settings.calculationMethod,
        settings.madhhab,
        settings.highLatitudeRule,
        prayerConfigs
    ) {
        PrayerCalculator.calculateDay(
            nowMillis = nowMillis,
            latitude = settings.latitude,
            longitude = settings.longitude,
            timeZoneId = settings.timeZoneId,
            methodId = settings.calculationMethod,
            madhhabId = settings.madhhab,
            highLatitudeRuleId = settings.highLatitudeRule,
            configs = prayerConfigs
        )
    }

    val hijri = remember(nowMillis / 60_000L, settings.timeZoneId, settings.hijriOffset) {
        HijriCalendar.fromEpochMillis(nowMillis, settings.timeZoneId, settings.hijriOffset)
    }
    val gregDateText = remember(nowMillis / 60_000L, settings.timeZoneId) {
        val c = Calendar.getInstance(TimeZone.getTimeZone(settings.timeZoneId)).apply { timeInMillis = nowMillis }
        "${c.get(Calendar.DAY_OF_MONTH)} ${HijriCalendar.gregorianMonthNamesAr[c.get(Calendar.MONTH)]} ${c.get(Calendar.YEAR)}"
    }
    val primaryDate = if (settings.primaryCalendarSystem == "GREGORIAN") gregDateText else hijri.formattedAr()
    val secondaryDate = if (settings.primaryCalendarSystem == "GREGORIAN") hijri.formattedAr() else gregDateText
    val currentTimeText = remember(nowMillis / 1000L, settings.timeZoneId, settings.use24Hour) {
        FormatUtils.formatTime(nowMillis, settings.timeZoneId, settings.use24Hour)
    }
    val nextPrayerTimeText = FormatUtils.formatTime(schedule.nextPrayer.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour)
    val countdownText = FormatUtils.formatCountdown(schedule.nextPrayer.adjustedEpochMillis - nowMillis)

    val orderedSections = remember(settings.homeOrderCsv) {
        HomeAndNavRegistry.resolveHomeOrder(settings.homeOrderCsv)
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.screenPadding)
                .padding(bottom = bottomBarHeight.calculateBottomPadding() + 96.dp, top = 6.dp)
        ) {
            // Primary Clickable Next-Prayer Hero Card
            val heroShape = RoundedCornerShape(tokens.corners.hero)
            val heroTextColor = if (tokens.isDark) NightTextPrimary else WarmIvoryElevated

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (tokens.cardStyle == CardStyleMode.SOFT_SHADOWS) {
                            Modifier.shadow(10.dp, heroShape, ambientColor = EspressoBrown.copy(alpha = 0.28f))
                        } else Modifier
                    )
                    .clip(heroShape)
                    .background(tokens.heroGradient())
                    .border(1.dp, MutedGold.copy(alpha = 0.45f), heroShape)
                    .clickable(onClick = onOpenObligatoryPrayers)
                    .testTag("home_next_prayer_card")
                    .padding(tokens.spacing.cardPadding + 4.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column {
                            Text(
                                text = currentTimeText,
                                style = MaterialTheme.typography.displaySmall,
                                color = heroTextColor,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = primaryDate,
                                style = MaterialTheme.typography.bodyMedium,
                                color = NightGoldText
                            )
                            Text(
                                text = "$secondaryDate • ${settings.cityNameAr.ifBlank { "اختر المدينة" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = heroTextColor.copy(alpha = 0.86f)
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "الصلاة القادمة",
                                style = MaterialTheme.typography.labelMedium,
                                color = NightGoldText
                            )
                            Text(
                                text = schedule.nextPrayer.key.labelAr,
                                style = MaterialTheme.typography.headlineMedium,
                                color = heroTextColor,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = nextPrayerTimeText,
                                style = MaterialTheme.typography.titleMedium,
                                color = heroTextColor.copy(alpha = 0.94f)
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(tokens.corners.medium))
                            .background(Color.White.copy(alpha = 0.12f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "المتبقي",
                            style = MaterialTheme.typography.labelLarge,
                            color = heroTextColor.copy(alpha = 0.90f)
                        )
                        Text(
                            text = countdownText,
                            style = MaterialTheme.typography.titleLarge,
                            color = NightGoldText,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "لمشاهدة بقية أوقات الصلوات اضغط هنا",
                        style = MaterialTheme.typography.labelMedium,
                        color = heroTextColor.copy(alpha = 0.88f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(tokens.spacing.sectionGap))

            // Customizable 9-Section Grid (3×3 OR 2-Column with 9th card centered)
            val isTwoCol = settings.homeGridLayout == "TWO_COL"
            Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)) {
                if (!isTwoCol) {
                    orderedSections.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
                        ) {
                            rowItems.forEach { item ->
                                HomeSectionTile(
                                    item = item,
                                    onClick = { onNavigateSection(item.route) },
                                    modifier = Modifier.weight(1f).aspectRatio(1.04f)
                                )
                            }
                        }
                    }
                } else {
                    val pairs = orderedSections.dropLast(1).chunked(2)
                    pairs.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
                        ) {
                            rowItems.forEach { item ->
                                HomeSectionTile(
                                    item = item,
                                    onClick = { onNavigateSection(item.route) },
                                    modifier = Modifier.weight(1f).heightIn(min = 104.dp)
                                )
                            }
                        }
                    }
                    val ninth = orderedSections.lastOrNull()
                    if (ninth != null) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            HomeSectionTile(
                                item = ninth,
                                onClick = { onNavigateSection(ninth.route) },
                                modifier = Modifier.fillMaxWidth(0.52f).heightIn(min = 104.dp)
                            )
                        }
                    }
                }
            }

            // Optional Home Trash Shortcut (controlled in Notes/Settings)
            if (settings.showNotesTrashOnHome) {
                Spacer(Modifier.height(tokens.spacing.itemGap))
                MawaqeetCard(
                    onClick = { onNavigateSection("trash_hub") },
                    contentPadding = 12.dp,
                    modifier = Modifier.fillMaxWidth().testTag("home_trash_shortcut")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = tokens.goldText)
                        Spacer(Modifier.width(10.dp))
                        Text("اختصار سلة المهملات", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = tokens.secondaryText)
                    }
                }
            }

            Spacer(Modifier.height(tokens.spacing.sectionGap))

            // Interactive «بَلِّغُوا عَنِّي وَلَوْ آيَةً» card with changeable persisted content
            val activeBallighoo = if (ballighooItems.isNotEmpty()) {
                ballighooItems[settings.ballighooItemIndex.mod(ballighooItems.size)]
            } else null

            MawaqeetCard(
                modifier = Modifier.fillMaxWidth().testTag("home_card_ballighoo"),
                borderColor = tokens.gold.copy(alpha = 0.42f)
            ) {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.MenuBook, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "بَلِّغُوا عَنِّي وَلَوْ آيَةً",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        if (ballighooItems.size > 1) {
                            Text(
                                text = "${settings.ballighooItemIndex.mod(ballighooItems.size) + 1}/${ballighooItems.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText
                            )
                        }
                    }

                    if (activeBallighoo != null) {
                        Text(
                            text = activeBallighoo.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        )
                        if (activeBallighoo.sourceLabel.isNotBlank()) {
                            Text(
                                text = activeBallighoo.sourceLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.goldText,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        Text(
                            text = "لا توجد عبارات مضافة حالياً. أضف نصاً أو ذكراً لتبديله ومشاركته.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.secondaryText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (ballighooItems.size > 1) {
                            TextButton(
                                onClick = {
                                    HapticsHelper.lightTap(context, settings.hapticsEnabled)
                                    onSwitchBallighoo((settings.ballighooItemIndex + 1).mod(ballighooItems.size))
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("ballighoo_switch_btn")
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("تبديل")
                            }
                        }
                        if (activeBallighoo != null) {
                            IconButton(
                                onClick = {
                                    copyText("بلغوا عني", activeBallighoo.text + if (activeBallighoo.sourceLabel.isNotBlank()) "\n— ${activeBallighoo.sourceLabel}" else "")
                                },
                                modifier = Modifier.testTag("ballighoo_copy_btn")
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "نسخ النص", tint = tokens.secondaryText, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = {
                                    shareText(activeBallighoo.text + if (activeBallighoo.sourceLabel.isNotBlank()) "\n— ${activeBallighoo.sourceLabel}" else "")
                                },
                                modifier = Modifier.testTag("ballighoo_share_btn")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = "مشاركة النص", tint = tokens.goldText, modifier = Modifier.size(20.dp))
                            }
                        }
                        IconButton(
                            onClick = { showAddBallighooDialog = true },
                            modifier = Modifier.testTag("ballighoo_add_btn")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "إضافة نص جديد", tint = tokens.secondaryText, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(tokens.spacing.itemGap))

            // Interactive «الصلاة على النبي ﷺ» card with full Ibrahimic text, debounced daily counter, reset confirm, copy & share
            MawaqeetCard(
                onClick = {
                    val nowElapsed = SystemClock.elapsedRealtime()
                    if (nowElapsed - lastSalawatTapElapsed >= 120L) {
                        lastSalawatTapElapsed = nowElapsed
                        HapticsHelper.lightTap(context, settings.hapticsEnabled)
                        onIncrementSalawat()
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("home_card_salawat"),
                borderColor = tokens.gold.copy(alpha = 0.42f)
            ) {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Favorite, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "الصلاة على النبي ﷺ",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = tokens.goldContainer,
                            shape = CircleShape,
                            modifier = Modifier.testTag("salawat_daily_counter")
                        ) {
                            Text(
                                text = "اليوم: $todaySalawatCount",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = tokens.onGoldContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Text(
                        text = IBRAHIMIC_SALAWAT_TEXT,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "اضغط على البطاقة لزيادة عدّاد اليوم (يُصفّر تلقائياً عند 00:00 بتوقيت مدينتك)",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { copyText("الصلاة الإبراهيمية", IBRAHIMIC_SALAWAT_TEXT) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("salawat_copy_btn")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("نسخ")
                        }
                        TextButton(
                            onClick = { shareText(IBRAHIMIC_SALAWAT_TEXT) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("salawat_share_btn")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("مشاركة")
                        }
                        TextButton(
                            onClick = { if (todaySalawatCount > 0) showSalawatResetConfirm = true },
                            enabled = todaySalawatCount > 0,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("salawat_reset_btn")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("تصفير")
                        }
                    }
                }
            }
        }
    }

    if (showSalawatResetConfirm) {
        AlertDialog(
            onDismissRequest = { showSalawatResetConfirm = false },
            title = { Text("تصفير عدّاد الصلاة على النبي ﷺ") },
            text = { Text("هل تريد تصفير عدّاد اليوم الحالي ($todaySalawatCount)؟") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSalawatResetConfirm = false
                        onResetSalawat()
                    },
                    modifier = Modifier.testTag("salawat_reset_confirm_btn")
                ) { Text("تصفير", color = tokens.errorColor) }
            },
            dismissButton = {
                TextButton(onClick = { showSalawatResetConfirm = false }) { Text("إلغاء") }
            }
        )
    }

    if (showAddBallighooDialog) {
        var newText by remember { mutableStateOf("") }
        var newSource by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddBallighooDialog = false },
            title = { Text("إضافة نص لبطاقة بلّغوا عني") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newText,
                        onValueChange = { newText = it },
                        label = { Text("النص (آية أو ذكر أو فائدة)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newSource,
                        onValueChange = { newSource = it },
                        label = { Text("المصدر أو المرجع (اختياري)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newText.isNotBlank(),
                    onClick = {
                        onAddBallighooItem(newText.trim(), newSource.trim())
                        showAddBallighooDialog = false
                    }
                ) { Text("إضافة") }
            },
            dismissButton = {
                TextButton(onClick = { showAddBallighooDialog = false }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun HomeSectionTile(
    item: HomeSectionDef,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    MawaqeetCard(
        onClick = onClick,
        contentPadding = 12.dp,
        modifier = modifier.testTag("home_grid_${item.route}")
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tokens.gold.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.labelAr,
                    tint = if (tokens.isDark) NightGoldText else EspressoBrown,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.labelAr,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
