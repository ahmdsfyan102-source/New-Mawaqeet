package com.example.ui.screens.sakinah

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Installed launchable application entry with real icon drawable.
 * Uses minimal launcher `<queries>` intent (Play-policy compliant, no QUERY_ALL_PACKAGES).
 */
data class InstalledAppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable? = null
)

fun loadLaunchableAppsWithIcons(pm: PackageManager, selfPackage: String): List<InstalledAppEntry> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return runCatching {
        pm.queryIntentActivities(intent, 0)
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == selfPackage) return@mapNotNull null
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg).ifBlank { pkg }
                val icon = runCatching { ri.loadIcon(pm) }.getOrNull()
                InstalledAppEntry(pkg, label, icon)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }.getOrDefault(emptyList())
}

fun drawableToImageBitmap(drawable: Drawable?, sizePx: Int = 96): ImageBitmap? {
    if (drawable == null) return null
    return runCatching {
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            drawable.bitmap.asImageBitmap()
        } else {
            val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: sizePx
            val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: sizePx
            val bmp = Bitmap.createBitmap(w.coerceAtMost(192), h.coerceAtMost(192), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp.asImageBitmap()
        }
    }.getOrNull()
}

@Composable
fun AppIconBadge(
    icon: Drawable?,
    label: String,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val bitmap = remember(icon) { drawableToImageBitmap(icon) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = label,
            contentScale = ContentScale.Fit,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .background(tokens.goldContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Apps,
                contentDescription = label,
                tint = tokens.onGoldContainer,
                modifier = Modifier.size(size * 0.56f)
            )
        }
    }
}

@Composable
fun SakinahAppPickerDialog(
    apps: List<InstalledAppEntry>,
    initialSelected: Set<String>,
    title: String,
    onDismiss: () -> Unit,
    onSave: (List<InstalledAppEntry>) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var query by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>().apply { addAll(initialSelected) } }
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps
        else apps.filter { it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MawaqeetSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "بحث بالاسم أو الحزمة...",
                    modifier = Modifier.fillMaxWidth().testTag("sakinah_app_search_field")
                )
                if (filtered.isEmpty()) {
                    Text(
                        "لا توجد تطبيقات مطابقة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.secondaryText
                    )
                } else {
                    LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                        items(filtered, key = { it.packageName }) { app ->
                            val isChecked = app.packageName in selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        if (isChecked) selected.remove(app.packageName) else selected.add(app.packageName)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { c ->
                                        if (c) {
                                            if (!selected.contains(app.packageName)) selected.add(app.packageName)
                                        } else {
                                            selected.remove(app.packageName)
                                        }
                                    }
                                )
                                AppIconBadge(icon = app.icon, label = app.label, size = 36.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        app.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        app.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(apps.filter { it.packageName in selected }) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_app_picker_save")
            ) {
                Text("حفظ (${selected.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("إلغاء")
            }
        }
    )
}
