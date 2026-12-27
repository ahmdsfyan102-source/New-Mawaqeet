import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.URL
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
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

// Generate a self-contained, read-only SQLite GeoNames catalogue on the build host.
// User devices never download GeoNames and never import millions of rows into Room.
val geoNamesCacheDir = rootProject.layout.projectDirectory.dir(".gradle/geonames")
val geoNamesZipFile = geoNamesCacheDir.file("allCountries.zip")
val geoNamesAdmin1File = geoNamesCacheDir.file("admin1CodesASCII.txt")
val geoNamesAdmin2File = geoNamesCacheDir.file("admin2Codes.txt")
val geoNamesGeneratedAssetsDir = geoNamesCacheDir.dir("generated-sqlite-assets")
val geoNamesPlacesAsset = geoNamesGeneratedAssetsDir.file("geonames_places.db")
val geoNamesExpectedCountAsset = geoNamesGeneratedAssetsDir.file("geonames_places.expected_count")

android.sourceSets.getByName("main").assets.srcDir(geoNamesGeneratedAssetsDir)

abstract class PrepareGeoNamesDatasetTask : DefaultTask() {
  @get:Input abstract val geoNamesSourceUrl: Property<String>
  @get:Input abstract val geoNamesDatasetSchema: Property<Int>
  @get:Input abstract val refreshGeoNames: Property<String>
  @get:Internal abstract val cacheDir: DirectoryProperty
  @get:Internal abstract val zipFile: RegularFileProperty
  @get:Internal abstract val admin1File: RegularFileProperty
  @get:Internal abstract val admin2File: RegularFileProperty
  @get:Internal abstract val generatedAssetsDir: DirectoryProperty
  @get:OutputFile abstract val placesAsset: RegularFileProperty
  @get:OutputFile abstract val expectedCountAsset: RegularFileProperty

  @TaskAction
  fun prepare() {
    val outputFile = placesAsset.get().asFile
    val manifestFile = expectedCountAsset.get().asFile
    val archiveFile = zipFile.get().asFile
    val admin1 = admin1File.get().asFile
    val admin2 = admin2File.get().asFile
    val schemaVersion = geoNamesDatasetSchema.get()
    val refreshRequested = refreshGeoNames.get() == "true"

    cacheDir.get().asFile.mkdirs()
    generatedAssetsDir.get().asFile.mkdirs()

    fun cachedDatabaseIsValid(): Boolean {
      if (!outputFile.isFile || outputFile.length() < 1_000_000L || !manifestFile.isFile) return false
      val manifest = manifestFile.readLines(StandardCharsets.UTF_8)
      val expected = manifest.getOrNull(0)?.trim()?.toLongOrNull() ?: return false
      val revision = manifest.getOrNull(1)?.trim().orEmpty()
      if (expected < 1_000_000L || revision.isBlank() ||
        manifest.getOrNull(2)?.trim()?.toIntOrNull() != schemaVersion) return false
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
          }
          meta["row_count"] == expected.toString() &&
            meta["dataset_revision"] == "$revision:$schemaVersion" &&
            meta["dataset_schema"] == schemaVersion.toString()
        }
      }.getOrDefault(false)
    }

    if (!refreshRequested && cachedDatabaseIsValid()) {
      logger.lifecycle("GeoNames SQLite catalogue is already prepared: ${outputFile.length()} bytes")
      return
    }

    if (refreshRequested || !archiveFile.exists() || archiveFile.length() < 50_000_000L) {
      val partialZip = File(archiveFile.parentFile, "allCountries.zip.part")
      partialZip.delete()
      logger.lifecycle("Downloading official GeoNames allCountries.zip (large build-host download)...")
      val connection = URL(geoNamesSourceUrl.get())
        .openConnection().apply {
          connectTimeout = 30_000
          readTimeout = 300_000
          setRequestProperty("User-Agent", "MAWAQEET-Android-Build/1.0")
        }
      connection.getInputStream().use { input ->
        BufferedInputStream(input, 1024 * 1024).use { buffered ->
          FileOutputStream(partialZip).use { output ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
              val read = buffered.read(buffer)
              if (read < 0) break
              output.write(buffer, 0, read)
            }
            output.fd.sync()
          }
        }
      }
      check(partialZip.length() >= 50_000_000L) { "GeoNames download is incomplete." }
      if (archiveFile.exists()) archiveFile.delete()
      check(partialZip.renameTo(archiveFile)) { "Could not finalize GeoNames archive." }
    }

    fun downloadSupportFile(url: String, target: File) {
      if (!refreshRequested && target.exists() && target.length() > 1_000L) return
      val partial = File(target.parentFile, target.name + ".part")
      partial.delete()
      URL(url).openConnection().apply {
        connectTimeout = 30_000
        readTimeout = 120_000
        setRequestProperty("User-Agent", "MAWAQEET-Android-Build/1.0")
      }.getInputStream().use { input ->
        BufferedInputStream(input, 128 * 1024).use { buffered ->
          FileOutputStream(partial).use { output ->
            buffered.copyTo(output, 128 * 1024)
            output.fd.sync()
          }
        }
      }
      check(partial.length() > 1_000L) { "GeoNames support download is incomplete: ${target.name}" }
      if (target.exists()) target.delete()
      check(partial.renameTo(target)) { "Could not finalize GeoNames support file: ${target.name}" }
    }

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

    downloadSupportFile("https://download.geonames.org/export/dump/admin1CodesASCII.txt", admin1)
    downloadSupportFile("https://download.geonames.org/export/dump/admin2Codes.txt", admin2)
    val admin1Names = loadAdminNames(admin1)
    val admin2Names = loadAdminNames(admin2)

    val partialOutput = File(outputFile.parentFile, "geonames_places.db.part")
    if (partialOutput.exists()) partialOutput.delete()
    var exportedPlaces = 0L
    var scannedRows = 0L
    var sourceRevision = 0L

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
            alternateNames TEXT NOT NULL
          )""")
          statement.execute("CREATE TABLE geonames_meta (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID")
          statement.execute("PRAGMA user_version=1")
        }

        database.autoCommit = false
        val insertSql = """INSERT INTO geonames_places
          (geoNameId, name, asciiName, countryName, countryIso, admin1, admin2,
           latitude, longitude, featureClass, featureCode, population, timeZoneId, alternateNames)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""

        database.prepareStatement(insertSql).use { insert ->
          ZipInputStream(BufferedInputStream(archiveFile.inputStream(), 1024 * 1024)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && entry.name != "allCountries.txt") {
              zip.closeEntry()
              entry = zip.nextEntry
            }
            val dataEntry = entry ?: error("GeoNames archive does not contain allCountries.txt.")
            sourceRevision = dataEntry.time.takeIf { it > 0L } ?: archiveFile.lastModified()

            BufferedReader(InputStreamReader(zip, StandardCharsets.UTF_8), 1024 * 1024).use { reader ->
              var pending = 0
              while (true) {
                val line = reader.readLine() ?: break
                scannedRows++
                var fieldStart = 0
                var featureClass = ""
                for (fieldIndex in 0..6) {
                  val tab = line.indexOf('\t', fieldStart)
                  if (tab < 0) break
                  if (fieldIndex == 6) featureClass = line.substring(fieldStart, tab)
                  fieldStart = tab + 1
                }
                if (featureClass != "P") continue
                val fields = line.split('\t')
                if (fields.size < 19) continue
                val id = fields[0].toLongOrNull() ?: continue
                val latitude = fields[4].toDoubleOrNull() ?: continue
                val longitude = fields[5].toDoubleOrNull() ?: continue
                if (!latitude.isFinite() || latitude !in -90.0..90.0 || !longitude.isFinite()) continue

                val countryIso = fields[8]
                val countryNameAr = if (countryIso.isBlank()) "" else
                  Locale("", countryIso).getDisplayCountry(Locale.forLanguageTag("ar"))
                val admin1Code = fields[10]
                val admin2Code = fields[11]
                val admin1Name = if (admin1Code.isBlank()) "" else admin1Names["$countryIso.$admin1Code"] ?: admin1Code
                val admin2Name = if (admin2Code.isBlank()) "" else admin2Names["$countryIso.$admin1Code.$admin2Code"] ?: admin2Code

                insert.setLong(1, id)
                insert.setString(2, fields[1])
                insert.setString(3, fields[2])
                insert.setString(4, countryNameAr)
                insert.setString(5, countryIso)
                insert.setString(6, admin1Name)
                insert.setString(7, admin2Name)
                insert.setDouble(8, latitude)
                insert.setDouble(9, longitude)
                insert.setString(10, fields[6])
                insert.setString(11, fields[7])
                insert.setLong(12, fields[14].toLongOrNull() ?: 0L)
                insert.setString(13, fields[17])
                insert.setString(14, fields[3])
                insert.addBatch()
                pending++
                exportedPlaces++

                if (pending >= 5_000) {
                  insert.executeBatch()
                  database.commit()
                  pending = 0
                }
                if (exportedPlaces % 500_000L == 0L) {
                  logger.lifecycle("GeoNames SQLite: inserted ${exportedPlaces} places from ${scannedRows} source rows...")
                }
              }
              if (pending > 0) insert.executeBatch()
            }
          }
        }
        database.commit()

        database.createStatement().use { statement ->
          statement.execute("CREATE INDEX idx_geo_name_nocase ON geonames_places(name COLLATE NOCASE)")
          statement.execute("CREATE INDEX idx_geo_ascii_nocase ON geonames_places(asciiName COLLATE NOCASE)")
          statement.execute("CREATE INDEX idx_geo_country_iso ON geonames_places(countryIso)")
          statement.execute("CREATE INDEX idx_geo_population_desc ON geonames_places(population DESC)")
          statement.execute("CREATE INDEX idx_geo_coordinates ON geonames_places(latitude, longitude)")
          statement.execute("CREATE INDEX idx_geo_feature_code ON geonames_places(featureCode)")
        }

        database.prepareStatement("INSERT INTO geonames_meta(key, value) VALUES (?, ?)").use { meta ->
          listOf(
            "row_count" to exportedPlaces.toString(),
            "dataset_revision" to "$sourceRevision:$schemaVersion",
            "dataset_schema" to schemaVersion.toString()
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
            check(cursor.next() && cursor.getString(1) == "ok") { "GeoNames SQLite integrity check failed." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_places").use { cursor ->
            check(cursor.next() && cursor.getLong(1) == exportedPlaces) { "GeoNames SQLite row count does not match inserted source rows." }
          }
          statement.executeQuery("""SELECT COUNT(*) FROM geonames_places
            WHERE countryIso='EG' AND (name LIKE 'Cairo%' OR asciiName LIKE 'Cairo%')""").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "English Cairo lookup validation failed." }
          }
          statement.executeQuery("""SELECT COUNT(*) FROM geonames_places
            WHERE alternateNames LIKE '%القاهرة%' OR name LIKE '%القاهرة%'""").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "Arabic Cairo alternate-name validation failed." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_places WHERE countryName LIKE '%مصر%'").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "Arabic country-name validation failed." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_places WHERE countryIso='EG' AND admin1 <> ''").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "Administrative-region validation failed." }
          }
          statement.executeQuery("""SELECT COUNT(*) FROM geonames_places
            WHERE latitude BETWEEN 29.5 AND 30.5 AND longitude BETWEEN 30.5 AND 32.0""").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "Nearest-place coordinate validation failed." }
          }
          statement.executeQuery("SELECT COUNT(*) FROM geonames_places WHERE population=0").use { cursor ->
            check(cursor.next() && cursor.getLong(1) > 0L) { "Zero-population places were not retained." }
          }
          statement.executeQuery("EXPLAIN QUERY PLAN SELECT geoNameId FROM geonames_places WHERE name LIKE 'Cairo%' COLLATE NOCASE").use { cursor ->
            var usesNameIndex = false
            while (cursor.next()) if (cursor.getString(4).contains("idx_geo_name_nocase")) usesNameIndex = true
            check(usesNameIndex) { "Prefix search is not using the GeoNames name index." }
          }
        }
      }

      check(exportedPlaces >= 1_000_000L) { "GeoNames export appears incomplete: only ${exportedPlaces} places were generated." }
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
      partialManifest.writeText("$exportedPlaces\n$sourceRevision\n$schemaVersion", StandardCharsets.UTF_8)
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
      logger.lifecycle("GeoNames SQLite ready: ${exportedPlaces} populated places; ${scannedRows} source rows; ${outputFile.length()} bytes.")
    } catch (error: Exception) {
      partialOutput.delete()
      throw GradleException("Could not generate and validate the GeoNames SQLite database. Details: ${error.message}", error)
    }
  }
}

val prepareGeoNamesDataset by tasks.registering(PrepareGeoNamesDatasetTask::class) {
  geoNamesSourceUrl.set("https://download.geonames.org/export/dump/allCountries.zip")
  geoNamesDatasetSchema.set(4)
  refreshGeoNames.set(providers.gradleProperty("refreshGeoNames").orElse("false"))
  cacheDir.set(geoNamesCacheDir)
  zipFile.set(geoNamesZipFile)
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
