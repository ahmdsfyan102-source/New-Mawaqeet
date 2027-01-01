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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.automirrored.outlined.*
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
import com.example.data.local.MawaqeetRepository
import com.example.data.local.PrayerConfigEntity
import com.example.domain.calendar.HijriCalendar
import com.example.domain.format.FormatUtils
import com.example.domain.home.CarouselCategory
import com.example.domain.home.ForgottenDhikrCard
import com.example.domain.home.UpcomingCarouselItem
import com.example.domain.prayer.PrayerCalculator
import com.example.platform.HapticsHelper
import com.example.ui.components.FloatingNavItem
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.*
import kotlinx.coroutines.delay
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
 */
object HomeAndNavRegistry {
    val allHomeSections: List<HomeSectionDef> = listOf(
        HomeSectionDef("prayer_hub", "الصلاة", Icons.Rounded.Mosque, Icons.Outlined.Mosque),
        HomeSectionDef("adhkar_hub", "الأذكار", Icons.Rounded.AutoStories, Icons.Outlined.AutoStories),
        HomeSectionDef("appointments_hub", "المواعيد", Icons.AutoMirrored.Rounded.EventNote, Icons.AutoMirrored.Outlined.EventNote),
        HomeSectionDef("tasks", "المهام", Icons.Rounded.TaskAlt, Icons.Outlined.TaskAlt),
        HomeSectionDef("calendar", "التقويم", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth),
        HomeSectionDef("notes", "الملاحظات", Icons.Rounded.EditNote, Icons.Outlined.EditNote),
        HomeSectionDef("sakinah", "سكينة", Icons.Rounded.Shield, Icons.Outlined.Shield),
        HomeSectionDef("settings", "الإعدادات", Icons.Rounded.Settings, Icons.Outlined.Settings),
        HomeSectionDef("tasbeeh", "السبحة", Icons.Rounded.TripOrigin, Icons.Outlined.TripOrigin)
    )

    val allNavCandidates: List<FloatingNavItem> = listOf(
        FloatingNavItem("home", "الرئيسية", Icons.Rounded.Home, Icons.Outlined.Home),
        FloatingNavItem("prayer_hub", "الصلاة", Icons.Rounded.Mosque, Icons.Outlined.Mosque),
        FloatingNavItem("adhkar_hub", "الأذكار", Icons.Rounded.AutoStories, Icons.Outlined.AutoStories),
        FloatingNavItem("appointments_hub", "المواعيد", Icons.AutoMirrored.Rounded.EventNote, Icons.AutoMirrored.Outlined.EventNote),
        FloatingNavItem("tasks", "المهام", Icons.Rounded.TaskAlt, Icons.Outlined.TaskAlt),
        FloatingNavItem("calendar", "التقويم", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth),
        FloatingNavItem("notes", "الملاحظات", Icons.Rounded.EditNote, Icons.Outlined.EditNote),
        FloatingNavItem("sakinah", "سكينة", Icons.Rounded.Shield, Icons.Outlined.Shield),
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
        val parsed = csv.split(',')
            .map { raw ->
                val trimmed = raw.trim()
                if (trimmed == "obligatory_prayers") "prayer_hub" else trimmed
            }
            .mapNotNull { byRoute[it] }
            .distinctBy { it.route }
            .toMutableList()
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
    carouselItems: List<UpcomingCarouselItem> = emptyList(),
    nowMillis: Long,
    onOpenObligatoryPrayers: () -> Unit,
    onNavigateSection: (String) -> Unit,
    onIncrementSalawat: () -> Unit = {},
    onResetSalawat: () -> Unit = {},
    onAdvanceDhikrCard: () -> Unit = {},
    onResetDhikrCard: () -> Unit = {},
    bottomBarHeight: PaddingValues
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var showSalawatResetConfirm by remember { mutableStateOf(false) }
    var lastSalawatTapElapsed by remember { mutableLongStateOf(0L) }
    var lastDhikrTapElapsed by remember { mutableLongStateOf(0L) }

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
                .padding(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp))
        ) {
            // Isolated leaf clock & next-prayer hero card (owns its own 1s tick)
            HomeHeroPrayerCard(
                settings = settings,
                prayerConfigs = prayerConfigs,
                baseNowMillis = nowMillis,
                onOpenObligatoryPrayers = onOpenObligatoryPrayers
            )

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
                                    modifier = Modifier.weight(1f).heightIn(min = 104.dp)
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

            // Configurable Upcoming Content Carousel (real persisted local entries only)
            if (settings.homeCarouselEnabled) {
                Spacer(Modifier.height(tokens.spacing.sectionGap))
                UpcomingContentCarouselSection(
                    items = carouselItems,
                    showIndicators = settings.homeCarouselShowIndicators,
                    timeZoneId = settings.timeZoneId,
                    use24Hour = settings.use24Hour,
                    onItemClick = { onNavigateSection(it.destinationRoute) }
                )
            }

            Spacer(Modifier.height(tokens.spacing.sectionGap))

            // New Independent «واذكر ربك إذا نسيت» Card (exact 5-dhikr × 10-tap sequence)
            val dhikrState = ForgottenDhikrCard.fromSettings(settings)
            ForgottenDhikrHomeCard(
                state = dhikrState,
                onTapAdvance = {
                    val nowElapsed = SystemClock.elapsedRealtime()
                    if (nowElapsed - lastDhikrTapElapsed >= 120L && !dhikrState.completed) {
                        lastDhikrTapElapsed = nowElapsed
                        HapticsHelper.lightTap(context, settings.hapticsEnabled)
                        onAdvanceDhikrCard()
                    }
                },
                onReset = {
                    HapticsHelper.lightTap(context, settings.hapticsEnabled)
                    onResetDhikrCard()
                }
            )

            Spacer(Modifier.height(tokens.spacing.itemGap))

            // Interactive «الصلاة على النبي ﷺ» card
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
            shape = RoundedCornerShape(tokens.corners.hero),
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
}

/**
 * Isolated leaf hero card that runs its own 1-second tick so the root NavHost
 * and all sibling screens avoid unnecessary recompositions.
 */
@Composable
private fun HomeHeroPrayerCard(
    settings: AppSettingsEntity,
    prayerConfigs: List<PrayerConfigEntity>,
    baseNowMillis: Long,
    onOpenObligatoryPrayers: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var liveNowMillis by remember { mutableLongStateOf(System.currentTimeMillis().coerceAtLeast(baseNowMillis)) }
    LaunchedEffect(Unit) {
        while (true) {
            liveNowMillis = System.currentTimeMillis()
            val msToNextSec = 1_000L - (liveNowMillis % 1_000L)
            delay(msToNextSec.coerceAtLeast(250L))
        }
    }

    val schedule = remember(
        liveNowMillis / 30_000L,
        settings.latitude,
        settings.longitude,
        settings.timeZoneId,
        settings.calculationMethod,
        settings.madhhab,
        settings.highLatitudeRule,
        prayerConfigs
    ) {
        PrayerCalculator.calculateDay(
            nowMillis = liveNowMillis,
            latitude = settings.latitude,
            longitude = settings.longitude,
            timeZoneId = settings.timeZoneId,
            methodId = settings.calculationMethod,
            madhhabId = settings.madhhab,
            highLatitudeRuleId = settings.highLatitudeRule,
            configs = prayerConfigs
        )
    }

    val hijri = remember(liveNowMillis / 60_000L, settings.timeZoneId, settings.hijriOffset) {
        HijriCalendar.fromEpochMillis(liveNowMillis, settings.timeZoneId, settings.hijriOffset)
    }
    val gregDateText = remember(liveNowMillis / 60_000L, settings.timeZoneId) {
        val c = Calendar.getInstance(TimeZone.getTimeZone(settings.timeZoneId)).apply { timeInMillis = liveNowMillis }
        "${c.get(Calendar.DAY_OF_MONTH)} ${HijriCalendar.gregorianMonthNamesAr[c.get(Calendar.MONTH)]} ${c.get(Calendar.YEAR)}"
    }
    val primaryDate = if (settings.primaryCalendarSystem == "GREGORIAN") gregDateText else hijri.formattedAr()
    val secondaryDate = if (settings.primaryCalendarSystem == "GREGORIAN") hijri.formattedAr() else gregDateText
    val currentTimeText = remember(liveNowMillis / 1000L, settings.timeZoneId, settings.use24Hour) {
        FormatUtils.formatTime(liveNowMillis, settings.timeZoneId, settings.use24Hour)
    }
    val nextPrayerTimeText = FormatUtils.formatTime(schedule.nextPrayer.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour)
    val countdownText = FormatUtils.formatCountdown(schedule.nextPrayer.adjustedEpochMillis - liveNowMillis)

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
                    .background(heroTextColor.copy(alpha = 0.12f))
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
}

@Composable
private fun UpcomingContentCarouselSection(
    items: List<UpcomingCarouselItem>,
    showIndicators: Boolean,
    timeZoneId: String,
    use24Hour: Boolean,
    onItemClick: (UpcomingCarouselItem) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Upcoming, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "القادم قريباً",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (items.isNotEmpty()) {
                Text(
                    text = "${items.size} عناصر",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
            }
        }

        if (items.isEmpty()) {
            MawaqeetCard(
                modifier = Modifier.fillMaxWidth().testTag("home_carousel_empty"),
                contentPadding = 14.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Rounded.EventAvailable,
                        contentDescription = null,
                        tint = tokens.secondaryText,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "لا توجد مهام أو مواعيد قادمة ضمن الفئات المفعّلة حالياً.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.secondaryText
                    )
                }
            }
        } else {
            val pagerState = rememberPagerState(pageCount = { items.size })
            HorizontalPager(
                state = pagerState,
                pageSpacing = 10.dp,
                contentPadding = PaddingValues(end = if (items.size > 1) 24.dp else 0.dp),
                modifier = Modifier.fillMaxWidth().testTag("home_upcoming_carousel")
            ) { page ->
                val item = items[page]
                val icon = when (item.category) {
                    CarouselCategory.TASK -> Icons.Rounded.TaskAlt
                    CarouselCategory.APPOINTMENT -> Icons.Rounded.Event
                    CarouselCategory.OCCASION -> Icons.Rounded.Celebration
                    CarouselCategory.MEDICATION -> Icons.Rounded.Medication
                    CarouselCategory.STUDY -> Icons.Rounded.School
                    CarouselCategory.TRAVEL -> Icons.Rounded.FlightTakeoff
                }
                val timeLabel = remember(item.triggerEpochMillis, timeZoneId, use24Hour) {
                    val cal = Calendar.getInstance(TimeZone.getTimeZone(timeZoneId)).apply { timeInMillis = item.triggerEpochMillis }
                    val dayText = "${cal.get(Calendar.DAY_OF_MONTH)} ${HijriCalendar.gregorianMonthNamesAr[cal.get(Calendar.MONTH)]}"
                    "$dayText • ${FormatUtils.formatTime(item.triggerEpochMillis, timeZoneId, use24Hour)}"
                }
                MawaqeetCard(
                    onClick = { onItemClick(item) },
                    borderColor = tokens.gold.copy(alpha = 0.35f),
                    contentPadding = 14.dp,
                    modifier = Modifier.fillMaxWidth().testTag("home_carousel_item_${item.uniqueId}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(tokens.corners.small))
                                .background(tokens.gold.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(icon, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = item.category.labelAr,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.goldText,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${item.subtitle} — $timeLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "فتح", tint = tokens.secondaryText)
                    }
                }
            }

            if (showIndicators && items.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(items.size) { index ->
                        val active = pagerState.currentPage == index
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .height(6.dp)
                                .width(if (active) 20.dp else 6.dp)
                                .clip(CircleShape)
                                .background(if (active) tokens.gold else tokens.cardBorderColor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ForgottenDhikrHomeCard(
    state: ForgottenDhikrCard.State,
    onTapAdvance: () -> Unit,
    onReset: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val progressFraction = if (state.completed) 1f else state.stepCount.toFloat() / ForgottenDhikrCard.TAPS_PER_DHIKR.toFloat()

    MawaqeetCard(
        onClick = { if (!state.completed) onTapAdvance() },
        borderColor = tokens.gold.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth().testTag("home_card_forgotten_dhikr")
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Spa, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = ForgottenDhikrCard.CARD_TITLE_AR,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = tokens.goldContainer,
                    shape = CircleShape,
                    modifier = Modifier.testTag("forgotten_dhikr_step_badge")
                ) {
                    Text(
                        text = if (state.completed) "5/5" else "${state.stepIndex + 1}/${ForgottenDhikrCard.SEQUENCE.size}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = tokens.onGoldContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (state.completed) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(tokens.corners.medium))
                        .background(tokens.selectedContainer)
                        .padding(vertical = 16.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(30.dp))
                    Text(
                        text = ForgottenDhikrCard.COMPLETION_MESSAGE_AR,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("forgotten_dhikr_completion_text")
                    )
                }
            } else {
                Text(
                    text = state.currentDhikr,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .testTag("forgotten_dhikr_current_text")
                )

                LinearProgressIndicator(
                    progress = { progressFraction },
                    color = tokens.gold,
                    trackColor = tokens.cardBorderColor.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "اضغط على البطاقة للتسبيح والانتقال التلقائي",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Text(
                        text = "${state.stepCount} / ${ForgottenDhikrCard.TAPS_PER_DHIKR}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = tokens.goldText,
                        modifier = Modifier.testTag("forgotten_dhikr_counter_text")
                    )
                }
            }

            // 5-dot step indicator + Reset / Repeat action
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ForgottenDhikrCard.SEQUENCE.forEachIndexed { idx, _ ->
                        val isDone = state.completed || idx < state.stepIndex
                        val isCurrent = !state.completed && idx == state.stepIndex
                        Box(
                            modifier = Modifier
                                .size(if (isCurrent) 12.dp else 8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isDone -> tokens.gold
                                        isCurrent -> tokens.goldText
                                        else -> tokens.cardBorderColor.copy(alpha = 0.6f)
                                    }
                                )
                        )
                    }
                }
                TextButton(
                    onClick = onReset,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("forgotten_dhikr_reset_btn")
                ) {
                    Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (state.completed) "إعادة الأذكار" else "تصفير وإعادة")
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
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(tokens.corners.small))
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
