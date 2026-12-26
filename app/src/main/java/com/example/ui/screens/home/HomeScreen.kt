package com.example.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AppSettingsEntity
import com.example.data.local.PrayerConfigEntity
import com.example.domain.calendar.HijriCalendar
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import com.example.ui.components.FloatingNavItem
import com.example.ui.components.MawaqeetCard
import com.example.ui.theme.*
import java.util.Calendar
import java.util.TimeZone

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
    nowMillis: Long,
    onOpenObligatoryPrayers: () -> Unit,
    onNavigateSection: (String) -> Unit,
    bottomBarHeight: PaddingValues
) {
    val tokens = LocalMawaqeetTokens.current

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

            // Two preserved full-width cards below the grid
            MawaqeetCard(
                modifier = Modifier.fillMaxWidth().testTag("home_card_ballighoo"),
                borderColor = tokens.gold.copy(alpha = 0.42f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MenuBook,
                        contentDescription = null,
                        tint = tokens.goldText,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "بَلِّغُوا عَنِّي وَلَوْ آيَةً",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(tokens.spacing.itemGap))

            MawaqeetCard(
                modifier = Modifier.fillMaxWidth().testTag("home_card_salawat"),
                borderColor = tokens.gold.copy(alpha = 0.42f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        tint = tokens.goldText,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "الصلاة على النبي ﷺ",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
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
