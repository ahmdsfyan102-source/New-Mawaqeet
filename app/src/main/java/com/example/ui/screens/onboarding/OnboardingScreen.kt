package com.example.ui.screens.onboarding

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Handler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.AppSettingsEntity
import com.example.data.local.GeoNamesStore
import com.example.domain.prayer.CalculationMethod
import com.example.domain.prayer.Madhhab
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dedicated full-screen first-launch onboarding flow (NOT a popup or dialog).
 * Steps:
 * 1. Location selection (manual GeoNames offline search or optional GPS)
 * 2. Prayer calculation method & madhhab
 * 3. Time & regional preferences (12/24h, Hijri offset -1/0/+1)
 * 4. Appearance preferences (Light/Dark, Soft Shadows/Glassmorphism, Spacing)
 * Note: No user-name step (Plus-only) and no mandatory font-selection step.
 */
@Composable
fun OnboardingScreen(
    settings: AppSettingsEntity,
    onSearchCities: suspend (String) -> List<com.example.data.local.GeoPlaceEntity>,
    onFindNearestCity: suspend (Double, Double) -> com.example.data.local.GeoPlaceEntity?,
    onResolveTimeZone: suspend (Double, Double, String) -> String,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val scope = rememberCoroutineScope()
    var step by remember(settings.onboardingStep) { mutableIntStateOf(settings.onboardingStep.coerceIn(0, 3)) }
    var searchQuery by remember { mutableStateOf("") }
    var showLocationEdu by remember { mutableStateOf(false) }
    var gpsStatusMsg by remember { mutableStateOf<String?>(null) }
    var filteredCities by remember { mutableStateOf<List<com.example.data.local.GeoPlaceEntity>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var citySearchError by remember { mutableStateOf<String?>(null) }
    var citySearchRetry by remember { mutableIntStateOf(0) }

    val geoImporting by GeoNamesStore.isPreparing.collectAsStateWithLifecycle()

    LaunchedEffect(searchQuery, citySearchRetry) {
        isSearching = true
        citySearchError = null
        try {
            if (searchQuery.isNotBlank()) delay(180L)
            filteredCities = onSearchCities(searchQuery)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            filteredCities = emptyList()
            citySearchError = error.localizedMessage ?: "تعذر تجهيز قاعدة المدن المحلية."
        } finally {
            isSearching = false
        }
    }

    @SuppressLint("MissingPermission")
    fun readGpsOnce() {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (locationManager == null) {
            gpsStatusMsg = "خدمة الموقع غير متاحة على هذا الجهاز."
            return
        }

        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { provider -> runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false) }
        if (providers.isEmpty()) {
            gpsStatusMsg = "فعّل خدمات الموقع في الجهاز ثم أعد المحاولة."
            return
        }

        gpsStatusMsg = "جارٍ تحديد موقع موثوق؛ لن تُقبل الإحداثيات القديمة أو ضعيفة الدقة..."
        val now = System.currentTimeMillis()
        // Only a recent, measured GPS cache may be used as a fallback. Network cache can
        // represent a coarse tower estimate and is deliberately never used as a fallback.
        val cachedGps = runCatching {
            locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        }.getOrNull()?.takeIf {
            com.example.platform.LocationFixPolicy.isTrustedForCitySelection(it, now)
        }

        fun applyLocation(location: Location?) {
            if (location == null ||
                !com.example.platform.LocationFixPolicy.isTrustedForCitySelection(location, System.currentTimeMillis())
            ) {
                gpsStatusMsg = "رفض التطبيق موقعاً غير موثوق. لم تتغير المدينة؛ حاول مجدداً في مكان مفتوح."
                return
            }

            scope.launch {
                try {
                    // Resolve the city before writing anything. A failed match must not leave
                    // new coordinates paired with the previous city's name or timezone.
                    val nearest = onFindNearestCity(location.latitude, location.longitude)
                    if (nearest == null) {
                        gpsStatusMsg = "وصل موقع صالح، لكن لم نعثر على مدينة مأهولة قريبة. لم تتغير المدينة."
                        return@launch
                    }

                    val selectedZone = if (settings.manualTimeZoneEnabled) {
                        settings.timeZoneId
                    } else {
                        onResolveTimeZone(location.latitude, location.longitude, nearest.timeZoneId)
                    }

                    onUpdateSettings {
                        it.copy(
                            cityNameAr = nearest.arabicName.ifBlank { nearest.name },
                            cityNameEn = nearest.asciiName,
                            countryNameAr = nearest.countryName,
                            countryNameEn = java.util.Locale("", nearest.countryIso).getDisplayCountry(java.util.Locale.ENGLISH),
                            adminRegion = nearest.admin1,
                            geoNameId = nearest.geoNameId,
                            latitude = location.latitude,
                            longitude = location.longitude,
                            timeZoneId = if (it.manualTimeZoneEnabled) it.timeZoneId else selectedZone,
                            locationSelected = true,
                            locationPinned = false,
                            gpsEnabled = true
                        )
                    }
                    gpsStatusMsg = "تم تحديد الموقع بدقة ${location.accuracy.toInt()} متر: ${nearest.displayLabel()} • $selectedZone"
                } catch (error: Exception) {
                    gpsStatusMsg = "تعذر استكمال تحديد المدينة: ${error.localizedMessage ?: "خطأ غير معروف"}"
                }
            }
        }

        val completed = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        var providerIndex = 0

        fun finishWithoutFreshFix() {
            if (!completed.compareAndSet(false, true)) return
            handler.removeCallbacksAndMessages(null)
            if (cachedGps != null) {
                applyLocation(cachedGps)
            } else {
                gpsStatusMsg = "لم يصل موقع GPS موثوق خلال المهلة. لم تتغير المدينة؛ تحقق من إذن الموقع وإشارة GPS ثم أعد المحاولة."
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            fun requestNextProvider() {
                if (completed.get()) return
                if (providerIndex >= providers.size) {
                    finishWithoutFreshFix()
                    return
                }

                val provider = providers[providerIndex++]
                val providerCompleted = AtomicBoolean(false)
                val timeout = Runnable {
                    if (providerCompleted.compareAndSet(false, true)) requestNextProvider()
                }
                handler.postDelayed(timeout, 10_000L)

                try {
                    locationManager.getCurrentLocation(provider, null, context.mainExecutor) { location ->
                        if (!providerCompleted.compareAndSet(false, true)) return@getCurrentLocation
                        handler.removeCallbacks(timeout)
                        val trusted = location != null &&
                            com.example.platform.LocationFixPolicy.isTrustedForCitySelection(
                                location, System.currentTimeMillis()
                            )
                        if (trusted && completed.compareAndSet(false, true)) {
                            handler.removeCallbacksAndMessages(null)
                            applyLocation(location)
                        } else {
                            requestNextProvider()
                        }
                    }
                } catch (_: Exception) {
                    if (providerCompleted.compareAndSet(false, true)) {
                        handler.removeCallbacks(timeout)
                        requestNextProvider()
                    }
                }
            }
            requestNextProvider()
        } else {
            val listeners = mutableListOf<LocationListener>()

            fun requestNextProvider() {
                if (completed.get()) return
                if (providerIndex >= providers.size) {
                    finishWithoutFreshFix()
                    return
                }

                val provider = providers[providerIndex++]
                val providerCompleted = AtomicBoolean(false)
                lateinit var listener: LocationListener

                fun finishProvider(location: Location?) {
                    if (!providerCompleted.compareAndSet(false, true)) return
                    runCatching { locationManager.removeUpdates(listener) }
                    handler.removeCallbacksAndMessages(listener)

                    val trusted = location != null &&
                        com.example.platform.LocationFixPolicy.isTrustedForCitySelection(
                            location, System.currentTimeMillis()
                        )
                    if (trusted && completed.compareAndSet(false, true)) {
                        handler.removeCallbacksAndMessages(null)
                        listeners.forEach { runCatching { locationManager.removeUpdates(it) } }
                        applyLocation(location)
                    } else {
                        requestNextProvider()
                    }
                }

                listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) = finishProvider(location)
                    @Deprecated("Deprecated by Android")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = finishProvider(null)
                }
                listeners += listener

                try {
                    locationManager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                    handler.postAtTime(
                        { finishProvider(null) },
                        listener,
                        android.os.SystemClock.uptimeMillis() + 10_000L
                    )
                } catch (_: Exception) {
                    finishProvider(null)
                }
            }
            requestNextProvider()
        }
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (granted) readGpsOnce()
        else gpsStatusMsg = "تم رفض إذن الموقع. يمكنك اختيار مدينتك من البحث المحلي."
    }

    if (showLocationEdu) {
        PermissionEducationDialog(
            info = PermissionEducationInfo(
                title = "إذن الموقع الجغرافي",
                featureUsed = "تحديد المدينة تلقائياً لحساب مواقيت الصلاة",
                whyRequired = "لتحديد إحداثيات موقعك محلياً وحساب أوقات الصلاة بدقة.",
                benefit = "تحديث المدينة تلقائياً عند السفر دون إدخال يدوي. لا تُرفع إحداثياتك إلى أي خادم.",
                ifRefused = "تستطيع البحث عن مدينتك يدوياً من قاعدة GeoNames المحلية دون اتصال.",
                settingsPathHint = "إعدادات الجهاز ← التطبيقات ← مواقيت ← الأذونات ← الموقع",
                icon = Icons.Rounded.LocationOn
            ),
            onContinue = {
                showLocationEdu = false
                locationLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
                )
            },
            onDismiss = { showLocationEdu = false }
        )
    }

    MawaqeetScreenBackground(variant = step) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = tokens.spacing.screenPadding, vertical = 14.dp)
                .widthIn(max = 580.dp)
                .align(Alignment.Center)
        ) {
            // Brand Header + Progress
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MawaqeetLogoImage(size = 48.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("مرحباً بك في مواقيت", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "إعداد سريع يعمل بالكامل محلياً دون اتصال",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "${step + 1} / 4",
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.goldText
                )
            }
            Spacer(Modifier.height(12.dp))

            LinearProgressIndicator(
                progress = { (step + 1) / 4f },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = tokens.gold,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Spacer(Modifier.height(16.dp))

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (step) {
                    0 -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Text("اختيار الموقع", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "بحث فوري دون اتصال عبر قاعدة GeoNames المدمجة محلياً في Room.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))

                            OutlinedButton(
                                onClick = {
                                    val hasPerm =
                                        ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.ACCESS_COARSE_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED ||
                                        ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.ACCESS_FINE_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) readGpsOnce() else showLocationEdu = true
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("onboarding_gps_btn")
                            ) {
                                Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("تحديد الموقع تلقائياً (GPS)")
                            }
                            if (gpsStatusMsg != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    gpsStatusMsg!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.goldText
                                )
                            }
                            Spacer(Modifier.height(10.dp))

                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("ابحث عن مدينتك أو بلدتك") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                singleLine = true,
                                shape = RoundedCornerShape(tokens.corners.medium),
                                modifier = Modifier.fillMaxWidth().testTag("onboarding_city_search")
                            )
                            citySearchError?.let { message ->
                                Column {
                                    Text(
                                        "تعذر تحميل المدن: $message",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    TextButton(
                                        onClick = { citySearchRetry++ },
                                        enabled = !isSearching
                                    ) { Text("إعادة المحاولة") }
                                }
                            }
                            Spacer(Modifier.height(10.dp))

                            if (settings.locationSelected) {
                                MawaqeetCard(
                                    tintColor = tokens.goldContainer,
                                    borderColor = tokens.gold.copy(alpha = 0.55f),
                                    contentPadding = 12.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = tokens.goldText)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "المدينة المحددة: ${settings.cityNameAr}" +
                                                (if (settings.adminRegion.isNotBlank()) " — ${settings.adminRegion}" else "") +
                                                " — ${settings.countryNameAr}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = tokens.onGoldContainer
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }

                            if (geoImporting) {
                                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "جارٍ تجهيز قاعدة المدن المحلية للاستخدام دون اتصال...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.secondaryText
                                    )
                                }
                            }
                            if (isSearching && filteredCities.isEmpty()) {
                                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        CircularProgressIndicator()
                                        Spacer(Modifier.height(8.dp))
                                        Text("جارٍ البحث في المدن المحلية...", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                                    }
                                }
                            } else if (!isSearching && citySearchError == null && filteredCities.isEmpty()) {
                                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Text(
                                        if (searchQuery.isBlank()) "لا توجد مدن متاحة حالياً." else "لم يتم العثور على مدينة مطابقة لـ «${searchQuery.trim()}». جرّب الاسم بالعربية أو الإنجليزية.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.secondaryText,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(filteredCities, key = { it.geoNameId }) { city ->
                                        val selected = settings.locationSelected && settings.geoNameId == city.geoNameId
                                        MawaqeetCard(
                                            onClick = {
                                                scope.launch {
                                                    gpsStatusMsg = "جارٍ مطابقة إحداثيات المدينة مع قاعدة المناطق الزمنية..."
                                                    val selectedZone = if (settings.manualTimeZoneEnabled) {
                                                        settings.timeZoneId
                                                    } else {
                                                        onResolveTimeZone(city.latitude, city.longitude, city.timeZoneId)
                                                    }
                                                    onUpdateSettings {
                                                        it.copy(
                                                            cityNameAr = city.name,
                                                            cityNameEn = city.asciiName,
                                                            countryNameAr = city.countryName,
                                                            countryNameEn = city.countryName,
                                                            adminRegion = city.admin1,
                                                            geoNameId = city.geoNameId,
                                                            latitude = city.latitude,
                                                            longitude = city.longitude,
                                                            timeZoneId = selectedZone,
                                                            locationSelected = true,
                                                            locationPinned = true
                                                        )
                                                    }
                                                    gpsStatusMsg = "تم اعتماد المدينة والمنطقة الزمنية: $selectedZone"
                                                }
                                            },
                                            borderColor = if (selected) tokens.gold else null,
                                            contentPadding = 12.dp,
                                            modifier = Modifier.fillMaxWidth().testTag("city_item_${city.geoNameId}")
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(city.name, style = MaterialTheme.typography.titleSmall)
                                                    Text(
                                                        listOfNotNull(
                                                            city.admin1.takeIf { it.isNotBlank() && it != city.name },
                                                            city.countryName,
                                                            city.timeZoneId
                                                        ).joinToString(" • "),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                if (selected) {
                                                    Icon(Icons.Rounded.Check, contentDescription = "محدد", tint = tokens.goldText)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            Text("إعدادات حساب الصلاة", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "اختر طريقة الحساب والمذهب الفقهي (حساب فلكي محلي ويمكنك تعديله لاحقاً من الإعدادات).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(14.dp))
                            Text("طريقة الحساب", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            CalculationMethod.entries.forEach { method ->
                                val active = settings.calculationMethod == method.id
                                MawaqeetCard(
                                    onClick = { onUpdateSettings { it.copy(calculationMethod = method.id) } },
                                    borderColor = if (active) tokens.gold else null,
                                    contentPadding = 12.dp,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(selected = active, onClick = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(method.labelAr, style = MaterialTheme.typography.bodyLarge)
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("المذهب (لحساب العصر)", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Madhhab.entries.forEach { m ->
                                    val active = settings.madhhab == m.id
                                    MawaqeetCard(
                                        onClick = { onUpdateSettings { it.copy(madhhab = m.id) } },
                                        borderColor = if (active) tokens.gold else null,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            m.labelAr,
                                            style = MaterialTheme.typography.titleSmall,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            Text("الوقت والتقويم", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(14.dp))
                            Text("تنسيق الوقت", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf(false to "12 ساعة (ص / م)", true to "24 ساعة").forEach { (is24, lbl) ->
                                    val active = settings.use24Hour == is24
                                    MawaqeetCard(
                                        onClick = { onUpdateSettings { it.copy(use24Hour = is24) } },
                                        borderColor = if (active) tokens.gold else null,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(lbl, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            Text("تعديل التاريخ الهجري", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "التاريخ الهجري محسوب محلياً. يمكنك تقديمه أو تأخيره يوماً واحداً.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf(-1 to "-1 يوم", 0 to "بدون تعديل", 1 to "+1 يوم").forEach { (off, lbl) ->
                                    val active = settings.hijriOffset == off
                                    MawaqeetCard(
                                        onClick = { onUpdateSettings { it.copy(hijriOffset = off) } },
                                        borderColor = if (active) tokens.gold else null,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(lbl, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            Text("بداية الأسبوع في التقويم", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf(6 to "السبت", 7 to "الأحد", 1 to "الاثنين").forEach { (day, lbl) ->
                                    val active = settings.weekStartDay == day
                                    MawaqeetCard(
                                        onClick = { onUpdateSettings { it.copy(weekStartDay = day) } },
                                        borderColor = if (active) tokens.gold else null,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(lbl, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            Text("المظهر (اختياري)", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "اختر النمط المفضل لك الآن، ويمكنك تعديله في أي وقت من الإعدادات.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(14.dp))
                            Text("الوضع", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf(false to "نهاري (عاجي دافئ)", true to "ليلي (بني داكن)").forEach { (dark, lbl) ->
                                    val active = settings.isDarkMode == dark
                                    MawaqeetCard(
                                        onClick = { onUpdateSettings { it.copy(isDarkMode = dark) } },
                                        borderColor = if (active) tokens.gold else null,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(lbl, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Text("شكل البطاقات والمكونات", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                CardStyleMode.entries.forEach { mode ->
                                    val active = settings.cardStyle == mode.key
                                    MawaqeetCard(
                                        onClick = { onUpdateSettings { it.copy(cardStyle = mode.key) } },
                                        borderColor = if (active) tokens.gold else null,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(40.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (mode == CardStyleMode.GLASSMORPHISM)
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                    else MaterialTheme.colorScheme.surfaceVariant
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                if (mode == CardStyleMode.GLASSMORPHISM) Icons.Rounded.BlurOn else Icons.Rounded.Layers,
                                                contentDescription = null,
                                                tint = tokens.gold
                                            )
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            mode.labelAr,
                                            textAlign = TextAlign.Center,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Text("المسافات والتوزيع", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                SpacingMode.entries.forEach { mode ->
                                    val active = settings.spacingMode == mode.key
                                    MawaqeetCard(
                                        onClick = { onUpdateSettings { it.copy(spacingMode = mode.key) } },
                                        borderColor = if (active) tokens.gold else null,
                                        contentPadding = 10.dp,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        SpacingIllustration(mode)
                                        Spacer(Modifier.height(6.dp))
                                        Text(mode.labelAr, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (step > 0) {
                    OutlinedButton(
                        onClick = {
                            step -= 1
                            onUpdateSettings { it.copy(onboardingStep = step) }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("onboarding_prev_btn")
                    ) {
                        Text("السابق")
                    }
                }
                Button(
                    onClick = {
                        if (step < 3) {
                            step += 1
                            onUpdateSettings { it.copy(onboardingStep = step) }
                        } else {
                            onComplete()
                        }
                    },
                    enabled = step > 0 || settings.locationSelected,
                    modifier = Modifier.weight(1.4f).heightIn(min = 50.dp).testTag("onboarding_next_btn")
                ) {
                    Text(if (step < 3) "التالي" else "ابدأ استخدام مواقيت")
                }
            }
        }
    }
}
