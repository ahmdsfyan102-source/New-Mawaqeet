import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.sql.DriverManager
import java.util.zip.ZipInputStream

buildscript {
  repositories { mavenCentral() }
  dependencies {
    // Build-host-only driver; never packaged in the Android application.
    classpath("org.xerial:sqlite-jdbc:3.50.3.0")
  }
}

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.mawaqeet.app"
    minSdk = 26
    targetSdk = 37
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }

  // These upstream native libraries are intentionally packaged with their original symbols.
  // Explicitly exclude them from stripping to avoid AGP's non-fatal strip fallback warning.
  packaging {
    jniLibs {
      keepDebugSymbols += setOf(
        "**/libandroidx.graphics.path.so",
        "**/libzstd-jni-*.so"
      )
    }
  }
}

// Keep Robolectric tests isolated and deterministic. Several tests exercise process-wide
// singleton guards and SharedPreferences; parallel test forks can reset another test's latch
// between its acquire attempts, producing false regression failures.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
  maxHeapSize = "2g"
  maxParallelForks = 1
  forkEvery = 0
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

// Build a compact regional catalogue: every GeoNames populated-place row in the 22 Arab League states.
// The rest of the world is not bundled; country archives remain independently downloadable packages.
val geoNamesCacheDir = rootProject.layout.projectDirectory.dir(".gradle/geonames")
val geoNamesCountryArchivesDir = geoNamesCacheDir.dir("countries")
val geoNamesAdmin1File = geoNamesCacheDir.file("admin1CodesASCII.txt")
val geoNamesAdmin2File = geoNamesCacheDir.file("admin2Codes.txt")
val geoNamesGeneratedAssetsDir = geoNamesCacheDir.dir("generated-sqlite-assets")
val geoNamesPlacesAsset = geoNamesGeneratedAssetsDir.file("geonames_places.db")
val geoNamesExpectedCountAsset = geoNamesGeneratedAssetsDir.file("geonames_places.expected_count")

val arabCountries = listOf(
  "DZ", "BH", "KM", "DJ", "EG", "IQ", "JO", "KW", "LB", "LY", "MR",
  "MA", "OM", "PS", "QA", "SA", "SO", "SD", "SY", "TN", "AE", "YE"
)

android.sourceSets.getByName("main").assets.directories.add(geoNamesGeneratedAssetsDir.asFile.absolutePath)

abstract class PrepareGeoNamesDatasetTask : DefaultTask() {
  @get:Input abstract val geoNamesCountryCodes: ListProperty<String>
  @get:Input abstract val geoNamesDatasetSchema: Property<Int>
  @get:Input abstract val refreshGeoNames: Property<String>
  @get:Internal abstract val cacheDir: DirectoryProperty
  @get:Internal abstract val countryArchivesDir: DirectoryProperty
  @get:Internal abstract val admin1File: RegularFileProperty
  @get:Internal abstract val admin2File: RegularFileProperty
  @get:Internal abstract val generatedAssetsDir: DirectoryProperty
  @get:OutputFile abstract val placesAsset: RegularFileProperty
  @get:OutputFile abstract val expectedCountAsset: RegularFileProperty

  @TaskAction
  fun prepare() {
    val outputFile = placesAsset.get().asFile
    val manifestFile = expectedCountAsset.get().asFile
    val archiveDir = countryArchivesDir.get().asFile
    val admin1 = admin1File.get().asFile
    val admin2 = admin2File.get().asFile
    val countryCodes = geoNamesCountryCodes.get().distinct().sorted()
    val schemaVersion = geoNamesDatasetSchema.get()
    val refreshRequested = refreshGeoNames.get() == "true"

    check(countryCodes.size == 22) { "The default GeoNames package must contain exactly 22 Arab League countries." }
    cacheDir.get().asFile.mkdirs()
    archiveDir.mkdirs()
    generatedAssetsDir.get().asFile.mkdirs()

    fun cachedDatabaseIsValid(): Boolean {
      if (!outputFile.isFile || outputFile.length() < 100_000L || !manifestFile.isFile) return false
      val manifest = manifestFile.readLines(StandardCharsets.UTF_8)
      val expected = manifest.getOrNull(0)?.trim()?.toLongOrNull() ?: return false
      val revision = manifest.getOrNull(1)?.trim().orEmpty()
      val manifestCountries = manifest.getOrNull(3)?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
      if (expected < 10_000L || revision.isBlank() ||
        manifest.getOrNull(2)?.trim()?.toIntOrNull() != schemaVersion ||
        manifestCountries != countryCodes.toSet()) return false
      return runCatching {
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${outputFile.absolutePath}").use { db ->
          val meta = HashMap<String, String>()
          db.createStatement().use { statement ->
            statement.executeQuery("SELECT key, value FROM geonames_meta").use { cursor ->
              while (cursor.next()) meta[cursor.getString(1)] = cursor.getString(2)
            }
            statement.executeQuery("SELECT COUNT(*) FROM geonames_places").use { cursor ->
              check(cursor.next() && cursor.getLong(1) == expected)
            }
            statement.executeQuery("PRAGMA quick_check").use { cursor ->
              check(cursor.next() && cursor.getString(1) == "ok")
            }
            statement.executeQuery("SELECT COUNT(DISTINCT countryIso) FROM geonames_places").use { cursor ->
              check(cursor.next() && cursor.getInt(1) == 22)
            }
            statement.executeQuery("SELECT COUNT(*) FROM geonames_search_names WHERE normalizedName='القاهره'").use { cursor ->
              check(cursor.next() && cursor.getLong(1) > 0L)
            }
            statement.executeQuery("SELECT COUNT(*) FROM geonames_places WHERE latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180").use { cursor ->
              check(cursor.next() && cursor.getLong(1) == expected)
            }
          }
          meta["row_count"] == expected.toString() &&
            meta["dataset_revision"] == "$revision:$schemaVersion" &&
            meta["dataset_schema"] == schemaVersion.toString() &&
            meta["country_count"] == "22"
        }
      }.getOrDefault(false)
    }

    if (!refreshRequested && cachedDatabaseIsValid()) {
      logger.lifecycle("Arab GeoNames SQLite catalogue is already prepared: ${outputFile.length()} bytes")
      return
    }

    fun downloadFile(url: String, target: File, minBytes: Long) {
      if (!refreshRequested && target.isFile && target.length() >= minBytes) return
      val partial = File(target.parentFile, target.name + ".part")
      if (partial.exists()) partial.delete()
      val connection = URI(url).toURL().openConnection().apply {
        connectTimeout = 30_000
        readTimeout = 300_000
        setRequestProperty("User-Agent", "MAWAQEET-Android-Build/1.0")
      }
      connection.getInputStream().use { input ->
        BufferedInputStream(input, 1024 * 1024).use { buffered ->
          FileOutputStream(partial).use { output ->
            buffered.copyTo(output, 1024 * 1024)
            output.fd.sync()
          }
        }
      }
      check(partial.isFile && partial.length() >= minBytes) { "GeoNames download is incomplete: ${target.name}" }
      if (target.exists()) check(target.delete()) { "Could not replace cached GeoNames file: ${target.name}" }
      check(partial.renameTo(target)) { "Could not finalize GeoNames download: ${target.name}" }
    }

    countryCodes.forEach { code ->
      downloadFile("https://download.geonames.org/export/dump/$code.zip", File(archiveDir, "$code.zip"), 100L)
    }
    downloadFile("https://download.geonames.org/export/dump/admin1CodesASCII.txt", admin1, 1_000L)
    downloadFile("https://download.geonames.org/export/dump/admin2Codes.txt", admin2, 1_000L)

    fun loadAdminNames(file: File): Map<String, String> {
      val result = HashMap<String, String>()
      BufferedReader(InputStreamReader(file.inputStream(), StandardCharsets.UTF_8)).use { reader ->
        while (true) {
          val line = reader.readLine() ?: break
          val fields = line.split('\t', limit = 4)
          if (fields.size >= 2 && fields[0].isNotBlank() && fields[1].isNotBlank()) result[fields[0]] = fields[1]
        }
      }
      return result
    }

    fun containsArabic(value: String): Boolean = value.any { it in '\u0600'..'\u06FF' }
    fun normalizeSearchName(value: String): String {
      val stripped = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]").replace(value.trim(), "")
      val normalized = buildString(stripped.length) {
        stripped.forEach { char ->
          append(
            when (char) {
              'أ', 'إ', 'آ', 'ٱ', 'ٲ', 'ٳ' -> 'ا'
              'ة' -> 'ه'
              'ى' -> 'ي'
              'ؤ' -> 'و'
              'ئ' -> 'ي'
              else -> char.lowercaseChar()
            }
          )
        }
      }
      return Regex("\\s+").replace(normalized, " ").trim()
    }

    val admin1Names = loadAdminNames(admin1)
    val admin2Names = loadAdminNames(admin2)
    val partialOutput = File(outputFile.parentFile, "geonames_places.db.part")
    if (partialOutput.exists()) partialOutput.delete()
    var exportedPlaces = 0L
    var scannedRows = 0L
    var sourceRevision = 0L
    val countriesSeen = LinkedHashSet<String>()

    try {
      Class.forName("org.sqlite.JDBC")
      DriverManager.getConnection("jdbc:sqlite:${partialOutput.absolutePath}").use { database ->
        database.createStatement().use { statement ->
          statement.execute("PRAGMA journal_mode=OFF")
          statement.execute("PRAGMA synchronous=OFF")
          statement.execute("PRAGMA temp_store=MEMORY")
          statement.execute("PRAGMA cache_size=-65536")
          statement.execute("""CREATE TABLE geonames_places (
            geoNameId INTEGER NOT NULL PRIMARY KEY, name TEXT NOT NULL, asciiName TEXT NOT NULL,
            countryName TEXT NOT NULL, countryIso TEXT NOT NULL, admin1 TEXT NOT NULL, admin2 TEXT NOT NULL,
            latitude REAL NOT NULL, longitude REAL NOT NULL, featureClass TEXT NOT NULL,
            featureCode TEXT NOT NULL, population INTEGER NOT NULL, timeZoneId TEXT NOT NULL,
            alternateNames TEXT NOT NULL, arabicName TEXT NOT NULL
          )""")
          statement.execute("""CREATE TABLE geonames_search_names (
            normalizedName TEXT NOT NULL, geoNameId INTEGER NOT NULL,
            PRIMARY KEY (normalizedName, geoNameId)
          ) WITHOUT ROWID""")
          statement.execute("CREATE TABLE geonames_meta (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID")
          statement.execute("PRAGMA user_version=1")
        }

        database.autoCommit = false
        val insertPlaceSql = """INSERT INTO geonames_places
          (geoNameId, name, asciiName, countryName, countryIso, admin1, admin2,
           latitude, longitude, featureClass, featureCode, population, timeZoneId, alternateNames, arabicName)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
        val insertSearchSql = "INSERT OR IGNORE INTO geonames_search_names(normalizedName, geoNameId) VALUES (?, ?)"
        database.prepareStatement(insertPlaceSql).use { placeInsert ->
          database.prepareStatement(insertSearchSql).use { nameInsert ->
            for (code in countryCodes) {
              val archiveFile = File(archiveDir, "$code.zip")
              ZipInputStream(BufferedInputStream(archiveFile.inputStream(), 256 * 1024)).use { zip ->
                // Country archives can contain auxiliary text files. Read only the dataset
                // whose basename matches the ISO code; do not treat README/country metadata
                // as the actual populated-place rows.
                var entry = zip.nextEntry
                while (entry != null && entry.name.substringAfterLast('/') != "$code.txt") {
                  zip.closeEntry()
                  entry = zip.nextEntry
                }
                check(entry != null) { "GeoNames country archive $code.zip does not contain the expected $code.txt dataset." }
                sourceRevision = maxOf(sourceRevision, entry.time.takeIf { it > 0L } ?: archiveFile.lastModified())

                var countryScannedRows = 0L
                var countryExportedPlaces = 0L
                BufferedReader(InputStreamReader(zip, StandardCharsets.UTF_8), 256 * 1024).use { reader ->
                  var pendingPlaces = 0
                  while (true) {
                    val line = reader.readLine() ?: break
                    scannedRows++
                    countryScannedRows++
                    val fields = line.split('\t')
                    if (fields.size < 19 || fields[6] != "P") continue
                    val id = fields[0].toLongOrNull() ?: continue
                    val latitude = fields[4].toDoubleOrNull() ?: continue
                    val longitude = fields[5].toDoubleOrNull() ?: continue
                    if (!latitude.isFinite() || latitude !in -90.0..90.0 ||
                      !longitude.isFinite() || longitude !in -180.0..180.0) continue

                    val iso = fields[8].ifBlank { code }
                    if (iso != code) continue
                    val countryNameAr = Locale.Builder().setRegion(iso).build().getDisplayCountry(Locale.forLanguageTag("ar"))
                    val admin1Code = fields[10]
                    val admin2Code = fields[11]
                    val admin1Name = if (admin1Code.isBlank()) "" else admin1Names["$iso.$admin1Code"] ?: admin1Code
                    val admin2Name = if (admin2Code.isBlank()) "" else admin2Names["$iso.$admin1Code.$admin2Code"] ?: admin2Code
                    val alternates = fields[3]
                    val alternateParts = alternates.split(',')
                    val arabicName = alternateParts.firstOrNull(::containsArabic)
                      ?: fields[1].takeIf(::containsArabic).orEmpty()

                    placeInsert.setLong(1, id)
                    placeInsert.setString(2, fields[1])
                    placeInsert.setString(3, fields[2])
                    placeInsert.setString(4, countryNameAr)
                    placeInsert.setString(5, iso)
                    placeInsert.setString(6, admin1Name)
                    placeInsert.setString(7, admin2Name)
                    placeInsert.setDouble(8, latitude)
                    placeInsert.setDouble(9, longitude)
                    placeInsert.setString(10, fields[6])
                    placeInsert.setString(11, fields[7])
                    placeInsert.setLong(12, fields[14].toLongOrNull() ?: 0L)
                    placeInsert.setString(13, fields[17])
                    placeInsert.setString(14, alternates)
                    placeInsert.setString(15, arabicName)
                    placeInsert.addBatch()

                    val perPlaceNames = HashSet<String>()
                    fun addSearchName(value: String) {
                      val normalized = normalizeSearchName(value)
                      if (normalized.isNotEmpty() && perPlaceNames.add(normalized)) {
                        nameInsert.setString(1, normalized)
                        nameInsert.setLong(2, id)
                        nameInsert.addBatch()
                      }
                    }
                    addSearchName(fields[1])
                    addSearchName(fields[2])
                    if (arabicName.isNotBlank()) addSearchName(arabicName)
                    alternateParts.filter(::containsArabic).forEach(::addSearchName)

                    countriesSeen.add(iso)
                    pendingPlaces++
                    countryExportedPlaces++
                    exportedPlaces++
                    if (pendingPlaces >= 5_000) {
                      placeInsert.executeBatch()
                      nameInsert.executeBatch()
                      database.commit()
                      pendingPlaces = 0
                    }
                    if (exportedPlaces % 100_000L == 0L) {
                      logger.lifecycle("Arab GeoNames: $exportedPlaces populated places from $scannedRows country rows...")
                    }
                  }
                  if (pendingPlaces > 0) {
                    placeInsert.executeBatch()
                    nameInsert.executeBatch()
                    database.commit()
                  }
                }
                logger.lifecycle("GeoNames $code: scanned $countryScannedRows rows and retained $countryExportedPlaces populated places.")
                check(countryExportedPlaces > 0L) {
                  "GeoNames $code.txt was read, but no valid featureClass=P populated-place rows were retained."
                }
              }
            }
          }
        }
        check(countriesSeen == countryCodes.toSet()) {
          "The Arab GeoNames dataset is missing countries: ${(countryCodes.toSet() - countriesSeen).sorted().joinToString(", ")}"
        }

        database.createStatement().use { statement ->
          statement.execute("CREATE INDEX idx_geo_country_iso ON geonames_places(countryIso)")
          statement.execute("CREATE INDEX idx_geo_population_desc ON geonames_places(population DESC)")
          statement.execute("CREATE INDEX idx_geo_feature_code ON geonames_places(featureCode)")
          statement.execute("CREATE INDEX idx_geo_latitude_longitude ON geonames_places(latitude, longitude)")
          statement.execute("CREATE INDEX idx_geo_search_normalized ON geonames_search_names(normalizedName COLLATE NOCASE, geoNameId)")
          statement.execute("CREATE INDEX idx_geo_search_place ON geonames_search_names(geoNameId)")
          // Android platform SQLite does not guarantee the optional R*Tree module.
        }

        database.prepareStatement("INSERT INTO geonames_meta(key, value) VALUES (?, ?)").use { meta ->
          listOf(
            "row_count" to exportedPlaces.toString(),
            "dataset_revision" to "$sourceRevision:$schemaVersion",
            "dataset_schema" to schemaVersion.toString(),
            "country_count" to countriesSeen.size.toString()
          ).forEach { (key, value) ->
            meta.setString(1, key)
            meta.setString(2, value)
            meta.addBatch()
          }
          meta.executeBatch()
        }
        database.commit()
        database.autoCommit = true

        database.createStatement().use { statement ->
          statement.execute("ANALYZE")
          statement.execute("VACUUM")
          statement.executeQuery("PRAGMA quick_check").use { cursor ->
            check(cursor.next() && cursor.getString(1) == "ok") { "GeoNames regional SQLite integrity check failed." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_places").use { cursor ->
            check(cursor.next() && cursor.getLong(1) == exportedPlaces) { "GeoNames regional row count mismatch." }
          }
          statement.executeQuery("SELECT COUNT(DISTINCT countryIso) FROM geonames_places").use { cursor ->
            check(cursor.next() && cursor.getInt(1) == 22) { "Expected all 22 Arab countries in the generated catalogue." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_search_names WHERE normalizedName='cairo'").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "English Cairo indexed-search validation failed." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_search_names WHERE normalizedName='القاهره'").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "Arabic Cairo indexed-search validation failed." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_places WHERE countryIso='EG' AND admin1 <> ''").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "Administrative-region validation failed." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_places WHERE population=0").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "Zero-population populated places were not retained." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_places WHERE latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180").use { cursor ->
            check(cursor.next() && cursor.getLong(1) == exportedPlaces) { "Coordinate coverage validation failed." }
          }
          statement.executeQuery("EXPLAIN QUERY PLAN SELECT geoNameId FROM geonames_search_names WHERE normalizedName LIKE 'cairo%' COLLATE NOCASE").use { cursor ->
            var usesNameIndex = false
            while (cursor.next()) if (cursor.getString(4).contains("idx_geo_search_normalized")) usesNameIndex = true
            check(usesNameIndex) { "Indexed prefix search plan is not using idx_geo_search_normalized." }
          }
        }
      }

      check(exportedPlaces >= 10_000L) { "Arab GeoNames export appears incomplete: only $exportedPlaces populated places were generated." }
      check(sourceRevision > 0L) { "GeoNames source revision timestamp is invalid." }
      val previousOutput = File(outputFile.parentFile, "geonames_places.db.previous")
      if (previousOutput.exists()) check(previousOutput.delete()) { "Could not remove stale GeoNames build backup." }
      val hadPreviousOutput = outputFile.exists()
      if (hadPreviousOutput && !outputFile.renameTo(previousOutput)) {
        throw GradleException("Could not preserve the previously generated GeoNames SQLite asset.")
      }
      if (!partialOutput.renameTo(outputFile)) {
        if (hadPreviousOutput) previousOutput.renameTo(outputFile)
        throw GradleException("Could not finalize GeoNames SQLite asset.")
      }

      val partialManifest = File(manifestFile.parentFile, manifestFile.name + ".part")
      partialManifest.writeText(
        "$exportedPlaces\n$sourceRevision\n$schemaVersion\n${countryCodes.joinToString(",")}",
        StandardCharsets.UTF_8
      )
      if (manifestFile.exists() && !manifestFile.delete()) {
        outputFile.delete()
        if (hadPreviousOutput) previousOutput.renameTo(outputFile)
        throw GradleException("Could not replace GeoNames manifest.")
      }
      if (!partialManifest.renameTo(manifestFile)) {
        outputFile.delete()
        if (hadPreviousOutput) previousOutput.renameTo(outputFile)
        throw GradleException("Could not finalize GeoNames manifest.")
      }
      if (previousOutput.exists()) previousOutput.delete()
      logger.lifecycle("Arab GeoNames SQLite ready: $exportedPlaces populated places, ${countriesSeen.size} countries, ${outputFile.length()} bytes.")
    } catch (error: Exception) {
      partialOutput.delete()
      throw GradleException("Could not generate and validate the Arab GeoNames SQLite database. Details: ${error.message}", error)
    }
  }
}

val prepareGeoNamesDataset by tasks.registering(PrepareGeoNamesDatasetTask::class) {
  geoNamesCountryCodes.set(arabCountries)
  geoNamesDatasetSchema.set(6)
  refreshGeoNames.set(providers.gradleProperty("refreshGeoNames").orElse("false"))
  cacheDir.set(geoNamesCacheDir)
  countryArchivesDir.set(geoNamesCountryArchivesDir)
  admin1File.set(geoNamesAdmin1File)
  admin2File.set(geoNamesAdmin2File)
  generatedAssetsDir.set(geoNamesGeneratedAssetsDir)
  placesAsset.set(geoNamesPlacesAsset)
  expectedCountAsset.set(geoNamesExpectedCountAsset)
}

tasks.named("preBuild").configure {
  dependsOn(prepareGeoNamesDataset)
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // firebase-bom removed: MAWAQEET is strictly offline-only with zero Firebase runtime dependencies.
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.adhan.kotlin)
  implementation(libs.androidx.work.runtime.ktx)

  // Coordinate-to-IANA-time-zone lookup uses the bundled Timeshape boundary dataset.
  implementation("net.iakovlev:timeshape:2026b.29") {
    exclude(group = "com.github.luben", module = "zstd-jni")
  }
  implementation("com.github.luben:zstd-jni:1.5.7-11@aar")

  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
}
