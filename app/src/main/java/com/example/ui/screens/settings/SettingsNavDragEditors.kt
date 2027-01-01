package com.example.ui.screens.settings

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.local.AppSettingsEntity
import com.example.ui.components.MawaqeetCard
import com.example.ui.screens.home.HomeAndNavRegistry
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Visual drag-and-drop editor for the Home screen's 9-tab section order.
 * Supports smooth handle dragging with haptic tick feedback and instant preview,
 * plus accessible up/down buttons for TalkBack and keyboard users.
 */
@Composable
internal fun HomeNineTabDragEditor(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val view = LocalView.current
    val density = LocalDensity.current
    val rowStepPx = with(density) { 58.dp.toPx() }

    val resolvedOrder = remember(settings.homeOrderCsv) {
        HomeAndNavRegistry.resolveHomeOrder(settings.homeOrderCsv)
    }
    var localList by remember(settings.homeOrderCsv) { mutableStateOf(resolvedOrder) }
    var draggingRoute by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    MawaqeetCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("ترتيب الأقسام التسعة (اسحب وأفلت)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "اسحب مقبض الترتيب لإعادة تنظيم أقسام الرئيسية فوراً.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                }
                TextButton(
                    onClick = { onUpdateSettings { it.copy(homeOrderCsv = AppSettingsEntity.DEFAULT_HOME_ORDER_CSV) } },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("إعادة") }
            }

            // Live mini 3x3 / 2-col preview strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(tokens.corners.small))
                    .background(tokens.gold.copy(alpha = if (tokens.isDark) 0.12f else 0.08f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                localList.forEachIndexed { i, sec ->
                    Box(
                        modifier = Modifier
                            .width(76.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(tokens.cardSurfaceColor)
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${i + 1}. ${sec.labelAr.take(6)}",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                localList.forEachIndexed { idx, sec ->
                    val isDragging = draggingRoute == sec.route
                    Surface(
                        shape = RoundedCornerShape(tokens.corners.small),
                        color = if (isDragging) tokens.selectedContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(
                            if (isDragging) 1.5.dp else 1.dp,
                            if (isDragging) tokens.gold else tokens.cardBorderColor
                        ),
                        shadowElevation = if (isDragging) 6.dp else 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .zIndex(if (isDragging) 10f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                scaleX = if (isDragging) 1.02f else 1f
                                scaleY = if (isDragging) 1.02f else 1f
                            }
                            .testTag("home_drag_item_${sec.route}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(40.dp)
                                    .pointerInput(sec.route, rowStepPx) {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                draggingRoute = sec.route
                                                dragOffsetY = 0f
                                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                            },
                                            onDragEnd = {
                                                draggingRoute = null
                                                dragOffsetY = 0f
                                                onUpdateSettings {
                                                    it.copy(homeOrderCsv = localList.joinToString(",") { item -> item.route })
                                                }
                                            },
                                            onDragCancel = {
                                                draggingRoute = null
                                                dragOffsetY = 0f
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetY += dragAmount
                                                val currentIndex = localList.indexOfFirst { it.route == sec.route }
                                                if (currentIndex >= 0) {
                                                    if (dragOffsetY > rowStepPx * 0.65f && currentIndex < localList.lastIndex) {
                                                        val mutable = localList.toMutableList()
                                                        val item = mutable.removeAt(currentIndex)
                                                        mutable.add(currentIndex + 1, item)
                                                        localList = mutable
                                                        dragOffsetY -= rowStepPx
                                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                    } else if (dragOffsetY < -rowStepPx * 0.65f && currentIndex > 0) {
                                                        val mutable = localList.toMutableList()
                                                        val item = mutable.removeAt(currentIndex)
                                                        mutable.add(currentIndex - 1, item)
                                                        localList = mutable
                                                        dragOffsetY += rowStepPx
                                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                    }
                                                }
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.DragHandle, contentDescription = "سحب لإعادة الترتيب", tint = tokens.goldText)
                            }
                            Icon(sec.icon, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("${idx + 1}. ${sec.labelAr}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            IconButton(
                                enabled = idx > 0,
                                onClick = {
                                    val mutable = localList.toMutableList()
                                    val tmp = mutable[idx - 1]; mutable[idx - 1] = mutable[idx]; mutable[idx] = tmp
                                    localList = mutable
                                    onUpdateSettings { it.copy(homeOrderCsv = mutable.joinToString(",") { item -> item.route }) }
                                }
                            ) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "لأعلى") }
                            IconButton(
                                enabled = idx < localList.lastIndex,
                                onClick = {
                                    val mutable = localList.toMutableList()
                                    val tmp = mutable[idx + 1]; mutable[idx + 1] = mutable[idx]; mutable[idx] = tmp
                                    localList = mutable
                                    onUpdateSettings { it.copy(homeOrderCsv = mutable.joinToString(",") { item -> item.route }) }
                                }
                            ) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "لأسفل") }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Separate visual drag-and-drop editor for the Bottom Navigation bar (4..6 items, Home locked).
 * Shows a live bar preview at top, draggable active items, and a toggle list of remaining candidates.
 */
@Composable
internal fun BottomNavDragEditor(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val view = LocalView.current
    val density = LocalDensity.current
    val rowStepPx = with(density) { 56.dp.toPx() }

    val resolvedNav = remember(settings.bottomNavCsv) {
        HomeAndNavRegistry.resolveBottomNav(settings.bottomNavCsv)
    }
    var activeList by remember(settings.bottomNavCsv) { mutableStateOf(resolvedNav) }
    var draggingRoute by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var addPositionIndex by remember(activeList) { mutableIntStateOf(activeList.size) }
    var addPositionMenuExpanded by remember { mutableStateOf(false) }

    val activeRoutes = remember(activeList) { activeList.map { it.route }.toSet() }
    val inactiveCandidates = remember(activeRoutes) {
        HomeAndNavRegistry.allNavCandidates.filter { it.route !in activeRoutes }
    }

    MawaqeetCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("محرر الشريط السفلي (اسحب وأفلت)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "اختر من 4 إلى 6 عناصر واسحب لتحديد ترتيبها في الشريط (الرئيسية ثابتة).",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                }
                TextButton(
                    onClick = { onUpdateSettings { it.copy(bottomNavCsv = AppSettingsEntity.DEFAULT_BOTTOM_NAV_CSV) } },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("إعادة") }
            }

            // Live Bottom Bar visual preview
            Surface(
                shape = RoundedCornerShape(tokens.corners.medium),
                color = if (tokens.isDark) MaterialTheme.colorScheme.surfaceContainerHigh else tokens.cardSurfaceColor,
                border = BorderStroke(1.dp, tokens.gold.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    activeList.forEach { navItem ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                if (navItem.route == "home") navItem.selectedIcon else navItem.unselectedIcon,
                                contentDescription = navItem.labelAr,
                                tint = if (navItem.route == "home") tokens.goldText else tokens.secondaryText,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                navItem.labelAr,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Text("العناصر النشطة (${activeList.size}/6)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = tokens.goldText)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                activeList.forEachIndexed { idx, navItem ->
                    val isDragging = draggingRoute == navItem.route
                    val isHome = navItem.route == "home"
                    Surface(
                        shape = RoundedCornerShape(tokens.corners.small),
                        color = if (isDragging) tokens.selectedContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(
                            if (isDragging) 1.5.dp else 1.dp,
                            if (isDragging) tokens.gold else tokens.cardBorderColor
                        ),
                        shadowElevation = if (isDragging) 6.dp else 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .zIndex(if (isDragging) 10f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                scaleX = if (isDragging) 1.02f else 1f
                                scaleY = if (isDragging) 1.02f else 1f
                            }
                            .testTag("bottom_nav_drag_${navItem.route}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(40.dp)
                                    .pointerInput(navItem.route, rowStepPx) {
                                        if (!isHome) detectVerticalDragGestures(
                                            onDragStart = {
                                                draggingRoute = navItem.route
                                                dragOffsetY = 0f
                                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                            },
                                            onDragEnd = {
                                                draggingRoute = null
                                                dragOffsetY = 0f
                                                onUpdateSettings {
                                                    it.copy(bottomNavCsv = activeList.joinToString(",") { item -> item.route })
                                                }
                                            },
                                            onDragCancel = {
                                                draggingRoute = null
                                                dragOffsetY = 0f
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetY += dragAmount
                                                val currentIndex = activeList.indexOfFirst { it.route == navItem.route }
                                                if (currentIndex >= 0) {
                                                    if (dragOffsetY > rowStepPx * 0.65f && currentIndex < activeList.lastIndex) {
                                                        val mutable = activeList.toMutableList()
                                                        val item = mutable.removeAt(currentIndex)
                                                        mutable.add(currentIndex + 1, item)
                                                        activeList = mutable
                                                        dragOffsetY -= rowStepPx
                                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                    } else if (dragOffsetY < -rowStepPx * 0.65f && currentIndex > 1) {
                                                        val mutable = activeList.toMutableList()
                                                        val item = mutable.removeAt(currentIndex)
                                                        mutable.add(currentIndex - 1, item)
                                                        activeList = mutable
                                                        dragOffsetY += rowStepPx
                                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                    }
                                                }
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.DragHandle, contentDescription = "سحب لإعادة الترتيب", tint = tokens.goldText)
                            }
                            Icon(navItem.selectedIcon, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                navItem.labelAr + if (isHome) " (ثابتة)" else "",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (!isHome) {
                                IconButton(
                                    enabled = activeList.size > 4,
                                    onClick = {
                                        val next = activeList.filter { it.route != navItem.route }
                                        activeList = next
                                        onUpdateSettings {
                                            it.copy(bottomNavCsv = next.joinToString(",") { item -> item.route })
                                        }
                                    }
                                ) {
                                    Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = "إزالة من الشريط", tint = tokens.errorColor)
                                }
                            }
                        }
                    }
                }
            }

            if (inactiveCandidates.isNotEmpty()) {
                HorizontalDivider(color = tokens.cardBorderColor)
                Text(
                    "إضافة عناصر للشريط (${activeList.size}/6)",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.secondaryText
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("موضع الإضافة", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Box {
                        OutlinedButton(
                            onClick = { addPositionMenuExpanded = true },
                            enabled = activeList.isNotEmpty()
                        ) {
                            val anchor = activeList.getOrNull((addPositionIndex - 1).coerceIn(0, activeList.lastIndex))
                            Text("بعد ${anchor?.labelAr ?: "الرئيسية"}")
                        }
                        DropdownMenu(
                            expanded = addPositionMenuExpanded,
                            onDismissRequest = { addPositionMenuExpanded = false }
                        ) {
                            activeList.forEachIndexed { index, item ->
                                DropdownMenuItem(
                                    text = { Text("بعد ${item.labelAr}") },
                                    onClick = {
                                        addPositionIndex = (index + 1).coerceAtLeast(1)
                                        addPositionMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                inactiveCandidates.forEach { cand ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(cand.unselectedIcon, contentDescription = null, tint = tokens.secondaryText, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(cand.labelAr, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        FilledTonalButton(
                            enabled = activeList.size < 6,
                            onClick = {
                                val targetIndex = addPositionIndex.coerceIn(1, activeList.size)
                                val next = activeList.toMutableList().apply { add(targetIndex, cand) }
                                activeList = next
                                onUpdateSettings {
                                    it.copy(bottomNavCsv = next.joinToString(",") { item -> item.route })
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("إضافة")
                        }
                    }
                }
            }
        }
    }
}
