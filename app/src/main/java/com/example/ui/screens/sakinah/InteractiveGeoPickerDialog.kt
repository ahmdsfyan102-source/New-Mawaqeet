package com.example.ui.screens.sakinah

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Geocoder
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.MawaqeetApp
import com.example.data.local.GeoPlaceEntity
import com.example.data.local.SakinahGeofenceEntity
import com.example.platform.SakinahPermissionHelper
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.theme.LocalMawaqeetTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.*

/**
 * Pure Web Mercator projection helpers used both by the interactive map picker
 * and by unit tests verifying tile coordinate and meter-to-pixel radius accuracy.
 */
object WebMercatorMath {
    const val TILE_SIZE = 256.0
    const val MIN_ZOOM = 3
    const val MAX_ZOOM = 18

    fun lonToWorldX(lon: Double, zoom: Int): Double {
        val n = (1 shl zoom).toDouble()
        return ((lon + 180.0) / 360.0) * n * TILE_SIZE
    }

    fun latToWorldY(lat: Double, zoom: Int): Double {
        val clamped = lat.coerceIn(-85.05112878, 85.05112878)
        val rad = Math.toRadians(clamped)
        val n = (1 shl zoom).toDouble()
        return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n * TILE_SIZE
    }

    fun worldXToLon(worldX: Double, zoom: Int): Double {
        val n = (1 shl zoom).toDouble()
        return (worldX / (n * TILE_SIZE)) * 360.0 - 180.0
    }

    fun worldYToLat(worldY: Double, zoom: Int): Double {
        val n = (1 shl zoom).toDouble()
        val a = PI - 2.0 * PI * (worldY / (n * TILE_SIZE))
        return Math.toDegrees(atan(0.5 * (exp(a) - exp(-a)))).coerceIn(-85.05112878, 85.05112878)
    }

    /** Ground resolution in meters per pixel at [lat] and [zoom] (256px tile convention). */
    fun metersPerPixel(lat: Double, zoom: Int): Double =
        156543.03392 * cos(Math.toRadians(lat.coerceIn(-85.0, 85.0))) / (1 shl zoom).toDouble()

    fun formatRadiusAr(meters: Double): String =
        if (meters >= 1000.0) {
            val km = meters / 1000.0
            if (km % 1.0 == 0.0) "${km.toInt()} كم" else String.format(Locale.US, "%.1f كم", km)
        } else {
            "${meters.toInt()} م"
        }
}

private data class PlaceSearchResult(
    val title: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val sourceLabel: String // "محلي" | "خرائط الإنترنت"
)

private fun isNetworkAvailable(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

/** Disk + memory cached OpenStreetMap tile loader (anonymous public tiles only; zero user data uploaded). */
private object OsmTileCache {
    private val memory = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 72
    }

    fun getMemory(key: String): Bitmap? = synchronized(memory) { memory[key] }

    suspend fun loadTile(context: Context, z: Int, x: Int, y: Int, onlineAllowed: Boolean): Bitmap? {
        val maxTile = 1 shl z
        val normX = ((x % maxTile) + maxTile) % maxTile
        if (y < 0 || y >= maxTile) return null
        val key = "${z}_${normX}_${y}"
        getMemory(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "osm_tiles/$z/$normX")
            val file = File(dir, "$y.png")
            if (file.isFile && file.length() > 100L) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    synchronized(memory) { memory[key] = bmp }
                    return@withContext bmp
                }
            }
            if (!onlineAllowed) return@withContext null
            runCatching {
                val conn = (URL("https://tile.openstreetmap.org/$z/$normX/$y.png").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5_000
                    readTimeout = 6_000
                    setRequestProperty("User-Agent", "MAWAQEET-Android/1.0 (local offline-first prayer app)")
                }
                if (conn.responseCode == 200) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    conn.disconnect()
                    if (bytes.size > 100) {
                        dir.mkdirs()
                        file.writeBytes(bytes)
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) {
                            synchronized(memory) { memory[key] = bmp }
                            return@withContext bmp
                        }
                    }
                } else {
                    conn.disconnect()
                }
                null
            }.getOrNull()
        }
    }
}

private suspend fun searchPlacesOnline(context: Context, query: String): List<PlaceSearchResult> =
    withContext(Dispatchers.IO) {
        if (!isNetworkAvailable(context) || query.trim().length < 2) return@withContext emptyList()
        // 1. Try OpenStreetMap Nominatim (no API key, supports Arabic streets/neighborhoods/places)
        val nomResults = runCatching {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://nominatim.openstreetmap.org/search?format=json&limit=8&accept-language=ar&q=$encoded"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 6_000
                setRequestProperty("User-Agent", "MAWAQEET-Android/1.0 (local offline-first prayer app)")
            }
            if (conn.responseCode != 200) {
                conn.disconnect()
                return@runCatching emptyList()
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val arr = JSONArray(body)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val display = obj.optString("display_name")
                    val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                    val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                    val parts = display.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    val title = parts.firstOrNull() ?: display
                    val subtitle = parts.drop(1).take(3).joinToString("، ")
                    add(PlaceSearchResult(title, subtitle, lat, lon, "خرائط"))
                }
            }
        }.getOrDefault(emptyList())
        if (nomResults.isNotEmpty()) return@withContext nomResults

        // 2. Fallback to Android platform Geocoder if available
        runCatching {
            if (!Geocoder.isPresent()) return@runCatching emptyList()
            val geocoder = Geocoder(context, Locale.forLanguageTag("ar"))
            @Suppress("DEPRECATION")
            geocoder.getFromLocationName(query.trim(), 6).orEmpty().mapNotNull { addr ->
                val title = addr.featureName ?: addr.locality ?: addr.subAdminArea ?: return@mapNotNull null
                val sub = listOfNotNull(addr.subLocality, addr.locality, addr.countryName)
                    .distinct().joinToString("، ")
                PlaceSearchResult(title, sub, addr.latitude, addr.longitude, "النظام")
            }
        }.getOrDefault(emptyList())
    }

@SuppressLint("MissingPermission")
private fun readLastKnownLocation(context: Context): Pair<Double, Double>? {
    if (!SakinahPermissionHelper.hasForegroundLocation(context)) return null
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val best = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
        .minByOrNull { it.accuracy } ?: return null
    return best.latitude to best.longitude
}

/**
 * Full interactive geographical location picker for Sakinah geofences.
 * - Interactive pan/zoom/tap OpenStreetMap slippy tile map with disk caching
 * - Graceful offline mode using bundled Arab GeoNames SQLite catalogue + reference grid
 * - Live location marker + accurate Mercator-projected radius circle
 * - Supports both creating new geofences and editing existing saved coordinates
 * - Stores all saved locations strictly locally on device
 */
@Composable
internal fun InteractiveGeoPickerDialog(
    existing: SakinahGeofenceEntity? = null,
    defaultLat: Double,
    defaultLon: Double,
    onDismiss: () -> Unit,
    onSave: (SakinahGeofenceEntity) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val app = context.applicationContext as? MawaqeetApp
    val scope = rememberCoroutineScope()

    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var addressLabel by remember(existing) { mutableStateOf(existing?.addressLabel ?: "") }
    var markerLat by remember(existing) { mutableDoubleStateOf(existing?.latitude ?: defaultLat) }
    var markerLon by remember(existing) { mutableDoubleStateOf(existing?.longitude ?: defaultLon) }
    var centerLat by remember(existing) { mutableDoubleStateOf(existing?.latitude ?: defaultLat) }
    var centerLon by remember(existing) { mutableDoubleStateOf(existing?.longitude ?: defaultLon) }
    var zoom by remember { mutableIntStateOf(if (existing != null) 15 else 13) }
    var radiusMeters by remember(existing) { mutableDoubleStateOf((existing?.radiusMeters ?: 200.0).coerceIn(50.0, 10_000.0)) }
    var triggerType by remember(existing) { mutableStateOf(existing?.triggerType ?: "ENTER") }
    var mode by remember(existing) { mutableStateOf(existing?.mode ?: "NORMAL") }
    var extensionMin by remember(existing) { mutableStateOf(existing?.extensionMinutes?.takeIf { it > 0 }?.toString() ?: "") }

    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<PlaceSearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var showManualCoords by remember { mutableStateOf(false) }
    var manualLat by remember(markerLat) { mutableStateOf(String.format(Locale.US, "%.6f", markerLat)) }
    var manualLon by remember(markerLon) { mutableStateOf(String.format(Locale.US, "%.6f", markerLon)) }

    var onlineAvailable by remember { mutableStateOf(isNetworkAvailable(context)) }
    var nearbyOfflinePlaces by remember { mutableStateOf<List<GeoPlaceEntity>>(emptyList()) }

    val locPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) {
            readLastKnownLocation(context)?.let { (la, lo) ->
                markerLat = la; markerLon = lo
                centerLat = la; centerLon = lo
                zoom = 16
            }
        }
    }

    // Load bundled offline nearby GeoNames landmark once for offline map orientation
    LaunchedEffect(Unit) {
        onlineAvailable = isNetworkAvailable(context)
        runCatching {
            app?.container?.extendedRepository?.findNearestGeoPlace(centerLat, centerLon)?.let { p ->
                nearbyOfflinePlaces = listOf(p)
            }
        }
    }

    // Combined debounced search: local GeoNames immediately + online Nominatim/Geocoder when connected
    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.length < 2) {
            searchResults = emptyList()
            searchError = null
            isSearching = false
            return@LaunchedEffect
        }
        delay(280L)
        isSearching = true
        searchError = null
        val local = runCatching {
            app?.container?.extendedRepository?.searchGeoPlaces(q, 10).orEmpty().map { p ->
                val display = p.arabicName.ifBlank { p.name }
                val sub = listOf(p.admin1, p.countryName).filter { it.isNotBlank() }.joinToString("، ")
                PlaceSearchResult(display, sub, p.latitude, p.longitude, "محلي")
            }
        }.getOrDefault(emptyList())
        searchResults = local

        onlineAvailable = isNetworkAvailable(context)
        if (onlineAvailable) {
            val online = searchPlacesOnline(context, q)
            searchResults = (online + local).distinctBy {
                "${(it.latitude * 1000).toInt()}_${(it.longitude * 1000).toInt()}"
            }.take(12)
        } else if (local.isEmpty()) {
            searchError = "لا يوجد اتصال بالإنترنت — لم يتم العثور على نتائج في القاعدة المحلية."
        }
        isSearching = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 18.dp),
            shape = RoundedCornerShape(tokens.corners.hero),
            color = resolveSakinahCardVisuals(tokens, MaterialTheme.colorScheme.background).fillColor,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "إغلاق")
                    }
                    Text(
                        if (existing == null) "اختيار موقع النطاق الجغرافي" else "تعديل النطاق الجغرافي",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = name.isNotBlank(),
                        onClick = {
                            val base = existing ?: SakinahGeofenceEntity(
                                name = name.trim(),
                                latitude = markerLat,
                                longitude = markerLon
                            )
                            onSave(
                                base.copy(
                                    name = name.trim(),
                                    latitude = markerLat,
                                    longitude = markerLon,
                                    radiusMeters = radiusMeters.coerceIn(50.0, 10_000.0),
                                    triggerType = triggerType,
                                    mode = mode,
                                    extensionMinutes = extensionMin.toIntOrNull()?.coerceIn(0, 720) ?: 0,
                                    extensionAnchor = if (triggerType == "ENTER") "ON_ENTER" else "ON_EXIT",
                                    addressLabel = addressLabel.trim()
                                )
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("geo_picker_save")
                    ) { Text("حفظ") }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Place search box (offline GeoNames + online OSM/Geocoder)
                    MawaqeetSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "ابحث عن مدينة، حي، شارع أو معلم...",
                        modifier = Modifier.fillMaxWidth().testTag("geo_picker_search")
                    )

                    if (isSearching) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (searchError != null) {
                        Text(searchError!!, style = MaterialTheme.typography.labelSmall, color = tokens.warningColor)
                    }
                    if (searchResults.isNotEmpty()) {
                        SakinahCard(contentPadding = 6.dp) {
                            searchResults.take(6).forEachIndexed { idx, res ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable {
                                            markerLat = res.latitude
                                            markerLon = res.longitude
                                            centerLat = res.latitude
                                            centerLon = res.longitude
                                            zoom = if (res.sourceLabel == "خرائط") 16 else 13
                                            addressLabel = listOf(res.title, res.subtitle).filter { it.isNotBlank() }.joinToString(" — ")
                                            if (name.isBlank()) name = res.title
                                            searchQuery = ""
                                            searchResults = emptyList()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Place, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(res.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (res.subtitle.isNotBlank()) {
                                            Text(res.subtitle, style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Text(res.sourceLabel, style = MaterialTheme.typography.labelSmall, color = tokens.goldText)
                                }
                                if (idx < searchResults.take(6).lastIndex) {
                                    HorizontalDivider(color = tokens.cardBorderColor)
                                }
                            }
                        }
                    }

                    // Interactive Slippy Map
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp)
                            .clip(RoundedCornerShape(tokens.corners.card))
                            .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.card))
                    ) {
                        OsmInteractiveMapCanvas(
                            centerLat = centerLat,
                            centerLon = centerLon,
                            markerLat = markerLat,
                            markerLon = markerLon,
                            radiusMeters = radiusMeters,
                            zoom = zoom,
                            onlineAllowed = onlineAvailable,
                            offlinePlaces = nearbyOfflinePlaces,
                            onPan = { dLat, dLon ->
                                centerLat = (centerLat + dLat).coerceIn(-85.0, 85.0)
                                centerLon = ((centerLon + dLon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
                            },
                            onZoomChange = { nextZoom ->
                                zoom = nextZoom.coerceIn(WebMercatorMath.MIN_ZOOM, WebMercatorMath.MAX_ZOOM)
                            },
                            onSelectPoint = { lat, lon ->
                                markerLat = lat
                                markerLon = lon
                                scope.launch {
                                    runCatching {
                                        val nearest = app?.container?.extendedRepository?.findNearestGeoPlace(lat, lon)
                                        if (nearest != null) {
                                            nearbyOfflinePlaces = listOf(nearest)
                                            if (addressLabel.isBlank()) {
                                                addressLabel = nearest.arabicName.ifBlank { nearest.name }
                                            }
                                        }
                                    }
                                }
                            }
                        )

                        // Map controls overlay (Zoom +/- and My Location)
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SmallFloatingActionButton(
                                onClick = { zoom = (zoom + 1).coerceAtMost(WebMercatorMath.MAX_ZOOM) },
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            ) { Icon(Icons.Rounded.Add, contentDescription = "تكبير الخريطة") }
                            SmallFloatingActionButton(
                                onClick = { zoom = (zoom - 1).coerceAtLeast(WebMercatorMath.MIN_ZOOM) },
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            ) { Icon(Icons.Rounded.Remove, contentDescription = "تصغير الخريطة") }
                            SmallFloatingActionButton(
                                onClick = {
                                    if (SakinahPermissionHelper.hasForegroundLocation(context)) {
                                        readLastKnownLocation(context)?.let { (la, lo) ->
                                            markerLat = la; markerLon = lo
                                            centerLat = la; centerLon = lo
                                            zoom = 16
                                        }
                                    } else {
                                        locPermLauncher.launch(
                                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                                        )
                                    }
                                },
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            ) { Icon(Icons.Rounded.MyLocation, contentDescription = "موقعي الحالي") }
                        }

                        // Connectivity + OSM attribution badge
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp)
                        ) {
                            Text(
                                text = if (onlineAvailable) "© OpenStreetMap • انقر على الخريطة لتحريك العلامة"
                                else "وضع غير متصل • البحث المحلي والمواقع المحفوظة تعمل",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (onlineAvailable) tokens.secondaryText else tokens.warningColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Offline/privacy transparency hint
                    Text(
                        "تُحفظ جميع الإحداثيات محلياً فقط ولا تُرفع لأي خادم. تحميل مربعات الخريطة والبحث عن الشوارع قد يتطلب إنترنت.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )

                    // Name & Address label
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("اسم الموقع (مثل: المسجد، الجامعة، المنزل)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("geo_picker_name")
                    )
                    if (addressLabel.isNotBlank()) {
                        Text("المنطقة: $addressLabel", style = MaterialTheme.typography.bodySmall, color = tokens.goldText)
                    }

                    // Radius slider + quick presets
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("نطاق التغطية:", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(
                            WebMercatorMath.formatRadiusAr(radiusMeters),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = tokens.goldText
                        )
                    }
                    Slider(
                        value = radiusMeters.toFloat(),
                        onValueChange = { radiusMeters = it.toDouble() },
                        valueRange = 50f..5000f,
                        modifier = Modifier.fillMaxWidth().testTag("geo_picker_radius_slider")
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0)) { r ->
                            FilterChip(
                                selected = abs(radiusMeters - r) < 15.0,
                                onClick = { radiusMeters = r },
                                label = { Text(WebMercatorMath.formatRadiusAr(r)) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    // Trigger & mode controls
                    Text("متى يُفعّل النطاق؟", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = triggerType == "ENTER",
                            onClick = { triggerType = "ENTER" },
                            label = { Text("عند الدخول") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                        FilterChip(
                            selected = triggerType == "EXIT",
                            onClick = { triggerType = "EXIT" },
                            label = { Text("عند الخروج") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == "NORMAL",
                            onClick = { mode = "NORMAL" },
                            label = { Text("عادي") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                        FilterChip(
                            selected = mode == "STRICT",
                            onClick = { mode = "STRICT" },
                            label = { Text("صارم") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }

                    OutlinedTextField(
                        value = extensionMin,
                        onValueChange = { extensionMin = it.filter(Char::isDigit).take(3) },
                        label = { Text("مدة جلسة تلقائية إضافية بالدقائق (اختياري)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Optional collapsed manual coordinates for power users
                    TextButton(
                        onClick = { showManualCoords = !showManualCoords },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            if (showManualCoords) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("الإحداثيات الحالية / تعديل يدوي (اختياري)")
                    }
                    if (showManualCoords) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = manualLat,
                                onValueChange = {
                                    manualLat = it
                                    it.toDoubleOrNull()?.takeIf { v -> v in -85.0..85.0 }?.let { v ->
                                        markerLat = v; centerLat = v
                                    }
                                },
                                label = { Text("خط العرض") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = manualLon,
                                onValueChange = {
                                    manualLon = it
                                    it.toDoubleOrNull()?.takeIf { v -> v in -180.0..180.0 }?.let { v ->
                                        markerLon = v; centerLon = v
                                    }
                                },
                                label = { Text("خط الطول") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OsmInteractiveMapCanvas(
    centerLat: Double,
    centerLon: Double,
    markerLat: Double,
    markerLon: Double,
    radiusMeters: Double,
    zoom: Int,
    onlineAllowed: Boolean,
    offlinePlaces: List<GeoPlaceEntity>,
    onPan: (deltaLat: Double, deltaLon: Double) -> Unit,
    onZoomChange: (Int) -> Unit,
    onSelectPoint: (lat: Double, lon: Double) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val tiles = remember { mutableStateMapOf<String, Bitmap>() }
    val bgTileColor = if (tokens.isDark) Color(0xFF2B221D) else Color(0xFFE7DFD2)
    val gridColor = if (tokens.isDark) Color(0xFF473930) else Color(0xFFC9BEA9)
    val markerColor = tokens.gold
    val markerCenterColor = if (tokens.isDark) Color(0xFF241712) else Color(0xFF3C1810)

    var viewportWidth by remember { mutableStateOf(600f) }
    var viewportHeight by remember { mutableStateOf(500f) }

    val centerWorldX = WebMercatorMath.lonToWorldX(centerLon, zoom)
    val centerWorldY = WebMercatorMath.latToWorldY(centerLat, zoom)
    val maxTile = 1 shl zoom

    val minTileX = floor((centerWorldX - viewportWidth / 2.0) / WebMercatorMath.TILE_SIZE).toInt()
    val maxTileX = floor((centerWorldX + viewportWidth / 2.0) / WebMercatorMath.TILE_SIZE).toInt()
    val minTileY = floor((centerWorldY - viewportHeight / 2.0) / WebMercatorMath.TILE_SIZE).toInt().coerceAtLeast(0)
    val maxTileY = floor((centerWorldY + viewportHeight / 2.0) / WebMercatorMath.TILE_SIZE).toInt().coerceAtMost(maxTile - 1)

    LaunchedEffect(zoom, minTileX, maxTileX, minTileY, maxTileY, onlineAllowed) {
        for (tx in minTileX..maxTileX) {
            for (ty in minTileY..maxTileY) {
                val normX = ((tx % maxTile) + maxTile) % maxTile
                val key = "${zoom}_${normX}_${ty}"
                if (!tiles.containsKey(key)) {
                    launch {
                        val bmp = OsmTileCache.loadTile(context, zoom, normX, ty, onlineAllowed)
                        if (bmp != null) tiles[key] = bmp
                    }
                }
            }
        }
    }

    var cumulativePinch by remember { mutableStateOf(1f) }
    val curCenterLat by rememberUpdatedState(centerLat)
    val curCenterLon by rememberUpdatedState(centerLon)
    val curZoom by rememberUpdatedState(zoom)

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .background(bgTileColor)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val cx = WebMercatorMath.lonToWorldX(curCenterLon, curZoom)
                    val cy = WebMercatorMath.latToWorldY(curCenterLat, curZoom)
                    val tapWorldX = cx + (offset.x - size.width / 2.0)
                    val tapWorldY = cy + (offset.y - size.height / 2.0)
                    onSelectPoint(
                        WebMercatorMath.worldYToLat(tapWorldY, curZoom),
                        WebMercatorMath.worldXToLon(tapWorldX, curZoom)
                    )
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val cx = WebMercatorMath.lonToWorldX(curCenterLon, curZoom)
                    val cy = WebMercatorMath.latToWorldY(curCenterLat, curZoom)
                    val nextLon = WebMercatorMath.worldXToLon(cx - dragAmount.x, curZoom)
                    val nextLat = WebMercatorMath.worldYToLat(cy - dragAmount.y, curZoom)
                    onPan(nextLat - curCenterLat, nextLon - curCenterLon)
                }
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoomChange, _ ->
                    if (pan != Offset.Zero) {
                        val cx = WebMercatorMath.lonToWorldX(curCenterLon, curZoom)
                        val cy = WebMercatorMath.latToWorldY(curCenterLat, curZoom)
                        val nextLon = WebMercatorMath.worldXToLon(cx - pan.x, curZoom)
                        val nextLat = WebMercatorMath.worldYToLat(cy - pan.y, curZoom)
                        onPan(nextLat - curCenterLat, nextLon - curCenterLon)
                    }
                    if (zoomChange != 1f) {
                        cumulativePinch *= zoomChange
                        if (cumulativePinch > 1.35f) {
                            onZoomChange(curZoom + 1); cumulativePinch = 1f
                        } else if (cumulativePinch < 0.72f) {
                            onZoomChange(curZoom - 1); cumulativePinch = 1f
                        }
                    }
                }
            }
    ) {
        viewportWidth = size.width
        viewportHeight = size.height

        // Draw cached / downloaded OSM tiles (or clean offline coordinate graticule when absent)
        for (tx in minTileX..maxTileX) {
            for (ty in minTileY..maxTileY) {
                val normX = ((tx % maxTile) + maxTile) % maxTile
                val left = (tx * WebMercatorMath.TILE_SIZE - centerWorldX + size.width / 2.0).toFloat()
                val top = (ty * WebMercatorMath.TILE_SIZE - centerWorldY + size.height / 2.0).toFloat()
                val key = "${zoom}_${normX}_${ty}"
                val bmp = tiles[key]
                if (bmp != null) {
                    drawImage(
                        image = bmp.asImageBitmap(),
                        dstOffset = IntOffset(left.toInt(), top.toInt()),
                        dstSize = IntSize(WebMercatorMath.TILE_SIZE.toInt() + 1, WebMercatorMath.TILE_SIZE.toInt() + 1)
                    )
                } else {
                    drawRect(
                        color = gridColor,
                        topLeft = Offset(left, top),
                        size = androidx.compose.ui.geometry.Size(WebMercatorMath.TILE_SIZE.toFloat(), WebMercatorMath.TILE_SIZE.toFloat()),
                        style = Stroke(width = 1.2f)
                    )
                    // Subtle inner cross grid for readable offline map reference
                    drawLine(gridColor.copy(alpha = 0.45f), Offset(left + 128f, top), Offset(left + 128f, top + 256f), 0.8f)
                    drawLine(gridColor.copy(alpha = 0.45f), Offset(left, top + 128f), Offset(left + 256f, top + 128f), 0.8f)
                }
            }
        }

        // Subtle offline nearby GeoNames landmark dots
        offlinePlaces.forEach { p ->
            val px = (WebMercatorMath.lonToWorldX(p.longitude, zoom) - centerWorldX + size.width / 2.0).toFloat()
            val py = (WebMercatorMath.latToWorldY(p.latitude, zoom) - centerWorldY + size.height / 2.0).toFloat()
            if (px in 0f..size.width && py in 0f..size.height) {
                drawCircle(color = markerCenterColor.copy(alpha = 0.65f), radius = 6f, center = Offset(px, py))
            }
        }

        // Selected location marker + accurate Mercator-projected geofence radius circle
        val mx = (WebMercatorMath.lonToWorldX(markerLon, zoom) - centerWorldX + size.width / 2.0).toFloat()
        val my = (WebMercatorMath.latToWorldY(markerLat, zoom) - centerWorldY + size.height / 2.0).toFloat()
        val mpp = WebMercatorMath.metersPerPixel(markerLat, zoom)
        val radiusPx = (radiusMeters / mpp).toFloat().coerceAtLeast(10f)

        drawCircle(color = markerColor.copy(alpha = 0.22f), radius = radiusPx, center = Offset(mx, my))
        drawCircle(color = markerColor, radius = radiusPx, center = Offset(mx, my), style = Stroke(width = 3f))

        // Pin drop shape
        val pinPath = Path().apply {
            moveTo(mx, my)
            lineTo(mx - 12f, my - 22f)
            lineTo(mx + 12f, my - 22f)
            close()
        }
        drawPath(pinPath, color = markerCenterColor)
        drawCircle(color = markerColor, radius = 14f, center = Offset(mx, my - 26f))
        drawCircle(color = markerCenterColor, radius = 5.5f, center = Offset(mx, my - 26f))
    }
}
