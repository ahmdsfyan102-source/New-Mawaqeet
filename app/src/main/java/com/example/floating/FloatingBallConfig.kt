package com.example.floating

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.json.JSONArray
import org.json.JSONObject

enum class FloatingBallMode(val key: String, val labelAr: String, val descriptionAr: String) {
    SINGLE("SINGLE", "ميزة واحدة", "يفتح النقر نافذة مصغّرة لميزة محددة مباشرةً"),
    MULTI("MULTI", "متعددة (شعاعي)", "يفتح النقر قائمة دائرية سريعة قابلة للتخصيص والترتيب"),
    SMART("SMART", "ذكي", "يدعم النقر والنقر المزدوج والضغط المطوّل بإجراءات مستقلة")
}

enum class FloatingSmartAction(val key: String, val labelAr: String) {
    NONE("NONE", "بلا إجراء"),
    RADIAL("RADIAL", "فتح القائمة الدائرية"),
    LAST_MODULE("LAST_MODULE", "آخر نافذة مستخدمة"),
    SINGLE_MODULE("SINGLE_MODULE", "الميزة الأساسية المختارة"),
    MINIMIZE_ALL("MINIMIZE_ALL", "تصغير جميع النوافذ"),
    HIDE_TEMP("HIDE_TEMP", "إخفاء الكرة مؤقتاً"),
    OPEN_APP("OPEN_APP", "فتح التطبيق الرئيسي"),
    OPEN_SETTINGS("OPEN_SETTINGS", "إعدادات كرة مواقيت");

    companion object {
        fun fromKey(raw: String?): FloatingSmartAction =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: NONE
    }
}

enum class FloatingAppearanceMode(val key: String, val labelAr: String) {
    FOLLOW_APP("FOLLOW_APP", "مطابقة مظهر التطبيق"),
    LIGHT("LIGHT", "فاتح دائماً"),
    DARK("DARK", "داكن دائماً"),
    SYSTEM("SYSTEM", "حسب مظهر النظام");

    companion object {
        fun fromKey(raw: String?): FloatingAppearanceMode =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: FOLLOW_APP
    }
}

enum class FloatingEdgeSide(val key: String) {
    START("START"),
    END("END"),
    FREE("FREE");

    companion object {
        fun fromKey(raw: String?): FloatingEdgeSide =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: END
    }
}

/**
 * Extensible registry of every module accessible from the Mawaqeet Floating Ball.
 * Modules with `supportsMiniWindow = true` open a live, interactive Compose mini-window
 * directly connected to the Room database and repositories.
 */
enum class FloatingModuleId(
    val key: String,
    val labelAr: String,
    val route: String,
    val icon: ImageVector,
    val supportsMiniWindow: Boolean,
    val defaultWidthDp: Float,
    val defaultHeightDp: Float,
    val allowedDuringSakinah: Boolean = false
) {
    TASBEEH("TASBEEH", "التسبيح", "tasbeeh", Icons.Rounded.TouchApp, true, 300f, 360f, true),
    NOTES("NOTES", "الملاحظات", "notes", Icons.Rounded.EditNote, true, 320f, 390f, false),
    ADHKAR("ADHKAR", "الأذكار", "adhkar_hub", Icons.Rounded.AutoAwesome, true, 310f, 370f, true),
    PRAYER("PRAYER", "الصلاة", "prayer_hub", Icons.Rounded.Mosque, true, 310f, 350f, true),
    TASKS("TASKS", "المهام", "tasks", Icons.Rounded.Checklist, true, 310f, 370f, false),
    CALENDAR("CALENDAR", "التقويم", "calendar", Icons.Rounded.CalendarMonth, true, 310f, 340f, false),
    APPOINTMENTS("APPOINTMENTS", "المواعيد", "normal_appointments", Icons.Rounded.Event, true, 310f, 350f, false),
    MEDICATION("MEDICATION", "الأدوية", "medication", Icons.Rounded.Medication, true, 310f, 340f, true),
    FINANCIAL("FINANCIAL", "المالية", "financial", Icons.Rounded.AccountBalanceWallet, true, 310f, 350f, false),
    TRIPS("TRIPS", "الرحلات", "travel", Icons.Rounded.Luggage, true, 310f, 340f, false),
    SAKINAH("SAKINAH", "سكينة", "sakinah", Icons.Rounded.Spa, true, 300f, 320f, true),
    STUDY("STUDY", "الدراسة", "study", Icons.Rounded.School, false, 300f, 300f, false),
    OCCASIONS("OCCASIONS", "المناسبات", "occasions", Icons.Rounded.Celebration, false, 300f, 300f, false);

    companion object {
        fun fromKey(raw: String?): FloatingModuleId? =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) }

        val defaultEnabledOrder: List<FloatingModuleId> = listOf(
            TASBEEH, NOTES, ADHKAR, PRAYER, TASKS, CALENDAR, SAKINAH, APPOINTMENTS
        )
    }
}

data class FloatingWindowConfig(
    val widthDp: Float,
    val heightDp: Float,
    val xFrac: Float = 0.5f,
    val yFrac: Float = 0.35f,
    val opacity: Float = 0.96f,
    val appearanceMode: String = "" // empty = inherit global floatingBallAppearanceMode
)

data class FloatingPoint(val x: Float, val y: Float)

object FloatingBallGeometry {

    fun parseModuleOrder(csv: String?): List<FloatingModuleId> {
        if (csv.isNullOrBlank()) return FloatingModuleId.defaultEnabledOrder
        val parsed = csv.split(",")
            .mapNotNull { FloatingModuleId.fromKey(it) }
            .distinct()
        return if (parsed.isEmpty()) FloatingModuleId.defaultEnabledOrder else parsed
    }

    fun serializeModuleOrder(modules: List<FloatingModuleId>): String =
        modules.distinct().joinToString(",") { it.key }

    fun parseWindowConfigs(json: String?): Map<String, FloatingWindowConfig> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(json)
            val result = mutableMapOf<String, FloatingWindowConfig>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val mod = FloatingModuleId.fromKey(k) ?: continue
                val item = obj.optJSONObject(k) ?: continue
                result[mod.key] = FloatingWindowConfig(
                    widthDp = item.optDouble("w", mod.defaultWidthDp.toDouble()).toFloat().coerceIn(240f, 440f),
                    heightDp = item.optDouble("h", mod.defaultHeightDp.toDouble()).toFloat().coerceIn(220f, 560f),
                    xFrac = item.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                    yFrac = item.optDouble("y", 0.35).toFloat().coerceIn(0f, 1f),
                    opacity = item.optDouble("a", 0.96).toFloat().coerceIn(0.45f, 1f),
                    appearanceMode = item.optString("m", "")
                )
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun serializeWindowConfigs(map: Map<String, FloatingWindowConfig>): String {
        val root = JSONObject()
        map.forEach { (key, cfg) ->
            root.put(
                key,
                JSONObject()
                    .put("w", cfg.widthDp.toDouble())
                    .put("h", cfg.heightDp.toDouble())
                    .put("x", cfg.xFrac.toDouble())
                    .put("y", cfg.yFrac.toDouble())
                    .put("a", cfg.opacity.toDouble())
                    .put("m", cfg.appearanceMode)
            )
        }
        return root.toString()
    }

    /** Clamps an overlay item strictly inside the usable screen bounds respecting system bars. */
    fun clampToBounds(
        x: Float,
        y: Float,
        itemW: Float,
        itemH: Float,
        boundsW: Float,
        boundsH: Float,
        insetTop: Float = 0f,
        insetBottom: Float = 0f
    ): FloatingPoint {
        val maxX = (boundsW - itemW).coerceAtLeast(0f)
        val maxY = (boundsH - insetBottom - itemH).coerceAtLeast(insetTop)
        return FloatingPoint(
            x = x.coerceIn(0f, maxX),
            y = y.coerceIn(insetTop, maxY)
        )
    }

    /** Snaps horizontally to the nearest screen edge (left/right). */
    fun snapToEdgeX(
        currentX: Float,
        ballSizePx: Float,
        boundsW: Float,
        marginPx: Float = 0f,
        isRtl: Boolean = true
    ): Pair<Float, FloatingEdgeSide> {
        val center = currentX + ballSizePx / 2f
        val snapLeft = center < boundsW / 2f
        val targetX = if (snapLeft) marginPx else (boundsW - ballSizePx - marginPx).coerceAtLeast(0f)
        val side = when {
            isRtl && snapLeft -> FloatingEdgeSide.END
            isRtl && !snapLeft -> FloatingEdgeSide.START
            !isRtl && snapLeft -> FloatingEdgeSide.START
            else -> FloatingEdgeSide.END
        }
        return targetX to side
    }

    /** Computes the horizontal offset so approximately half the ball rests tucked against its edge. */
    fun partialHideX(
        ballSizePx: Float,
        boundsW: Float,
        snappedToLeftPhysical: Boolean,
        hiddenFraction: Float = 0.48f
    ): Float {
        val tuck = (ballSizePx * hiddenFraction.coerceIn(0.25f, 0.65f))
        return if (snappedToLeftPhysical) -tuck else (boundsW - ballSizePx + tuck)
    }

    /**
     * Computes space-aware radial menu button centers around the floating ball.
     * Automatically opens the arc inward away from the nearest edge and clamps vertically.
     */
    fun computeRadialPositions(
        ballCenterX: Float,
        ballCenterY: Float,
        itemCount: Int,
        radiusPx: Float,
        itemSizePx: Float,
        boundsW: Float,
        boundsH: Float,
        insetTop: Float = 0f,
        insetBottom: Float = 0f
    ): List<FloatingPoint> {
        if (itemCount <= 0) return emptyList()
        val halfItem = itemSizePx / 2f
        val onLeftHalf = ballCenterX < boundsW / 2f
        val baseAngle = if (onLeftHalf) 0.0 else PI
        val maxSpread = if (itemCount <= 4) PI * 0.72 else PI * 0.94
        val startAngle = baseAngle - maxSpread / 2.0
        val step = if (itemCount == 1) 0.0 else maxSpread / (itemCount - 1)

        return List(itemCount) { index ->
            val angle = if (itemCount == 1) baseAngle else startAngle + step * index
            val cx = ballCenterX + (cos(angle) * radiusPx).toFloat()
            val cy = ballCenterY + (sin(angle) * radiusPx).toFloat()
            val clampedTopLeft = clampToBounds(
                x = cx - halfItem,
                y = cy - halfItem,
                itemW = itemSizePx,
                itemH = itemSizePx,
                boundsW = boundsW,
                boundsH = boundsH,
                insetTop = insetTop,
                insetBottom = insetBottom
            )
            FloatingPoint(clampedTopLeft.x, clampedTopLeft.y)
        }
    }

    /** Respects Sakinah focus policy: non-essential modules are restricted during active Sakinah lock. */
    fun shouldRestrictForSakinah(
        isSakinahActive: Boolean,
        isStrictMode: Boolean,
        module: FloatingModuleId
    ): Boolean {
        if (!isSakinahActive) return false
        if (module == FloatingModuleId.SAKINAH) return false
        return if (isStrictMode) true else !module.allowedDuringSakinah
    }
}
