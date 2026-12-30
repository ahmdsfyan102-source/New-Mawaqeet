package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.domain.calendar.HijriCalendar
import com.example.domain.format.FormatUtils
import com.example.ui.theme.LocalMawaqeetTokens
import java.time.LocalDate

/**
 * Reusable compact monthly date picker supporting BOTH Gregorian and genuine tabular Hijri
 * month grids (weekday-aligned, 29/30-day structure, leap year, month/year navigation,
 * today/selected highlights, and global [hijriOffsetDays]). Internally returns Gregorian [LocalDate].
 */
@Composable
fun CompactDatePickerDialog(
    initialDate: LocalDate = LocalDate.now(),
    title: String = "اختيار التاريخ",
    primaryCalendarSystem: String = "GREGORIAN",
    hijriOffsetDays: Int = 0,
    weekStartDay: Int = 6,
    minDate: LocalDate? = null,
    maxDate: LocalDate? = null,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val today = remember { LocalDate.now() }
    var useHijri by remember { mutableStateOf(primaryCalendarSystem.equals("HIJRI", ignoreCase = true)) }
    var selectedDate by remember { mutableStateOf(initialDate) }

    val initialHijri = remember(initialDate, hijriOffsetDays) {
        HijriCalendar.localDateToHijri(initialDate, hijriOffsetDays)
    }
    var gYear by remember { mutableIntStateOf(initialDate.year) }
    var gMonth by remember { mutableIntStateOf(initialDate.monthValue) }
    var hYear by remember { mutableIntStateOf(initialHijri.year) }
    var hMonth by remember { mutableIntStateOf(initialHijri.month) }

    val weekDays = remember(weekStartDay) { HijriCalendar.orderedWeekDays(weekStartDay) }
    val cells = remember(useHijri, gYear, gMonth, hYear, hMonth, weekStartDay, hijriOffsetDays) {
        if (useHijri) {
            HijriCalendar.buildHijriMonthGrid(hYear, hMonth, weekStartDay, hijriOffsetDays)
        } else {
            HijriCalendar.buildGregorianMonthGrid(gYear, gMonth, weekStartDay, hijriOffsetDays)
        }
    }
    val selectedHijri = remember(selectedDate, hijriOffsetDays) {
        HijriCalendar.localDateToHijri(selectedDate, hijriOffsetDays)
    }

    Dialog(onDismissRequest = onDismiss) {
        MawaqeetCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 368.dp)
                .testTag("compact_date_picker_dialog"),
            cornerRadius = tokens.corners.hero,
            contentPadding = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header + calendar toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = !useHijri,
                            onClick = {
                                if (useHijri) {
                                    gYear = selectedDate.year
                                    gMonth = selectedDate.monthValue
                                    useHijri = false
                                }
                            },
                            label = { Text("ميلادي", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 36.dp).testTag("date_picker_mode_gregorian")
                        )
                        FilterChip(
                            selected = useHijri,
                            onClick = {
                                if (!useHijri) {
                                    val hd = HijriCalendar.localDateToHijri(selectedDate, hijriOffsetDays)
                                    hYear = hd.year
                                    hMonth = hd.month
                                    useHijri = true
                                }
                            },
                            label = { Text("هجري", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 36.dp).testTag("date_picker_mode_hijri")
                        )
                    }
                }

                // Selected summary pill
                Surface(
                    color = tokens.gold.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(tokens.corners.small),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            text = if (useHijri) selectedHijri.formattedAr() else FormatUtils.ltr(selectedDate.toString()),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = tokens.goldText
                        )
                        Text(
                            text = if (useHijri) FormatUtils.ltr(selectedDate.toString()) else selectedHijri.formattedAr(),
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                }

                // Month & Year navigation
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = {
                            if (useHijri) {
                                val (ny, nm) = HijriCalendar.stepHijriMonth(hYear, hMonth, -1)
                                hYear = ny; hMonth = nm
                            } else {
                                val prev = LocalDate.of(gYear, gMonth, 1).minusMonths(1)
                                gYear = prev.year; gMonth = prev.monthValue
                            }
                        },
                        modifier = Modifier.testTag("date_picker_prev_month")
                    ) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "الشهر السابق")
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (useHijri) {
                                "${HijriCalendar.monthNamesAr.getOrElse(hMonth - 1) { "" }} $hYear هـ"
                            } else {
                                "${HijriCalendar.gregorianMonthNamesAr.getOrElse(gMonth - 1) { "" }} $gYear"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (useHijri) {
                                "طول الشهر: ${HijriCalendar.daysInHijriMonth(hYear, hMonth)} يوم"
                            } else {
                                "طول الشهر: ${LocalDate.of(gYear, gMonth, 1).lengthOfMonth()} يوم"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }

                    IconButton(
                        onClick = {
                            if (useHijri) {
                                val (ny, nm) = HijriCalendar.stepHijriMonth(hYear, hMonth, 1)
                                hYear = ny; hMonth = nm
                            } else {
                                val next = LocalDate.of(gYear, gMonth, 1).plusMonths(1)
                                gYear = next.year; gMonth = next.monthValue
                            }
                        },
                        modifier = Modifier.testTag("date_picker_next_month")
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "الشهر التالي")
                    }
                }

                // Weekday headers
                Row(modifier = Modifier.fillMaxWidth()) {
                    weekDays.forEach { dow ->
                        Text(
                            text = HijriCalendar.weekdayShortAr(dow.value),
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Month grid (rows of 7)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    cells.chunked(7).forEach { week ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            week.forEach { cell ->
                                val isSelected = cell.date == selectedDate
                                val isToday = cell.date == today
                                val disabled = (minDate != null && cell.date.isBefore(minDate)) ||
                                    (maxDate != null && cell.date.isAfter(maxDate))
                                val bgColor = when {
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    isToday -> tokens.gold.copy(alpha = 0.22f)
                                    else -> androidx.compose.ui.graphics.Color.Transparent
                                }
                                val textColor = when {
                                    disabled -> tokens.secondaryText.copy(alpha = 0.35f)
                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                    !cell.isInDisplayedMonth -> tokens.secondaryText.copy(alpha = 0.48f)
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 42.dp)
                                        .clip(CircleShape)
                                        .background(bgColor)
                                        .then(
                                            if (isToday && !isSelected) Modifier.border(1.dp, tokens.gold, CircleShape)
                                            else Modifier
                                        )
                                        .clickable(enabled = !disabled) {
                                            selectedDate = cell.date
                                            if (!cell.isInDisplayedMonth) {
                                                if (useHijri) {
                                                    hYear = cell.hijriDate.year
                                                    hMonth = cell.hijriDate.month
                                                } else {
                                                    gYear = cell.date.year
                                                    gMonth = cell.date.monthValue
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = cell.displayDay.toString(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = textColor,
                                        fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick jump to today + actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            selectedDate = today
                            gYear = today.year
                            gMonth = today.monthValue
                            val hd = HijriCalendar.localDateToHijri(today, hijriOffsetDays)
                            hYear = hd.year
                            hMonth = hd.month
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("اليوم")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("date_picker_cancel")
                        ) {
                            Text("إلغاء")
                        }
                        Button(
                            onClick = { onConfirm(selectedDate) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("date_picker_confirm")
                        ) {
                            Text("تأكيد")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable clickable date field that displays the selected date in the user's preferred calendar
 * (with secondary counterpart) and opens [CompactDatePickerDialog] on tap.
 */
@Composable
fun CompactDatePickerField(
    label: String,
    selectedDate: LocalDate?,
    placeholder: String = "اختر التاريخ",
    primaryCalendarSystem: String = "GREGORIAN",
    hijriOffsetDays: Int = 0,
    weekStartDay: Int = 6,
    onSelect: (LocalDate) -> Unit,
    onClear: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    testTag: String = "date_picker_field"
) {
    val tokens = LocalMawaqeetTokens.current
    var showDialog by remember { mutableStateOf(false) }

    if (showDialog) {
        CompactDatePickerDialog(
            initialDate = selectedDate ?: LocalDate.now(),
            title = label,
            primaryCalendarSystem = primaryCalendarSystem,
            hijriOffsetDays = hijriOffsetDays,
            weekStartDay = weekStartDay,
            onDismiss = { showDialog = false },
            onConfirm = { picked ->
                onSelect(picked)
                showDialog = false
            }
        )
    }

    val isHijriPrimary = primaryCalendarSystem.equals("HIJRI", ignoreCase = true)
    val valueText = if (selectedDate != null) {
        val hd = HijriCalendar.localDateToHijri(selectedDate, hijriOffsetDays)
        if (isHijriPrimary) "${hd.formattedAr()}  •  ${FormatUtils.ltr(selectedDate.toString())}"
        else "${FormatUtils.ltr(selectedDate.toString())}  •  ${hd.formattedAr()}"
    } else placeholder

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(tokens.corners.medium))
            .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.medium))
            .clickable { showDialog = true }
            .testTag(testTag),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.CalendarMonth, contentDescription = label, tint = tokens.goldText, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selectedDate != null) MaterialTheme.colorScheme.onSurface else tokens.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onClear != null && selectedDate != null) {
                TextButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("مسح", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
