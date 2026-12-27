import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipInputStream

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
  androidResources {
    // Prevent aapt2 from compressing or auto-gunzipping the offline GeoNames archive.
    noCompress += "gzbin"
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

// Build-time preparation of the complete GeoNames populated-place catalogue.
// The APK contains a locally compressed, offline-ready P-class dataset. The full upstream dump
// is cached in .gradle and only the populated-place records are emitted; no population threshold
// is applied. This download runs on the developer's build machine, never on the user's phone.
val geoNamesCacheDir = rootProject.layout.projectDirectory.dir(".gradle/geonames")
val geoNamesZipFile = geoNamesCacheDir.file("allCountries.zip")
val geoNamesAdmin1File = geoNamesCacheDir.file("admin1CodesASCII.txt")
val geoNamesAdmin2File = geoNamesCacheDir.file("admin2Codes.txt")
val geoNamesGeneratedAssetsDir = geoNamesCacheDir.dir("generated-assets")
val geoNamesPlacesAsset = geoNamesGeneratedAssetsDir.file("geonames_places.gzbin")
val geoNamesExpectedCountAsset = geoNamesGeneratedAssetsDir.file("geonames_places.expected_count")

android.sourceSets.getByName("main").assets.srcDir(geoNamesGeneratedAssetsDir)

abstract class PrepareGeoNamesDatasetTask : DefaultTask() {
  @get:Input
  abstract val geoNamesSourceUrl: Property<String>

  @get:Input
  abstract val geoNamesDatasetSchema: Property<Int>

  @get:Input
  abstract val refreshGeoNames: Property<String>

  @get:Internal
  abstract val cacheDir: DirectoryProperty

  @get:Internal
  abstract val zipFile: RegularFileProperty

  @get:Internal
  abstract val admin1File: RegularFileProperty

  @get:Internal
  abstract val admin2File: RegularFileProperty

  @get:Internal
  abstract val generatedAssetsDir: DirectoryProperty

  @get:OutputFile
  abstract val placesAsset: RegularFileProperty

  @get:OutputFile
  abstract val expectedCountAsset: RegularFileProperty

  @TaskAction
  fun prepare() {
    val outputFile = placesAsset.get().asFile
    val manifestFile = expectedCountAsset.get().asFile
    val archiveFile = zipFile.get().asFile
    val admin1 = admin1File.get().asFile
    val admin2 = admin2File.get().asFile
    val schemaVersion = geoNamesDatasetSchema.get()
    val sourceUrl = geoNamesSourceUrl.get()
    val refreshRequested = refreshGeoNames.get() == "true"

    // Migrate legacy .tsv.gz cache file to .gzbin so aapt2 never strips .gz or inflates the APK.
    val legacyTsvGz = File(outputFile.parentFile, "geonames_places.tsv.gz")
    if (!outputFile.exists() && legacyTsvGz.exists() && legacyTsvGz.length() > 1_000_000L) {
      check(legacyTsvGz.renameTo(outputFile)) { "Could not rename legacy GeoNames asset to .gzbin." }
    } else if (outputFile.exists() && legacyTsvGz.exists()) {
      legacyTsvGz.delete()
    }

    val existingManifest = if (manifestFile.exists()) {
      manifestFile.readLines(StandardCharsets.UTF_8)
    } else emptyList()
    val manifestIsValid =
      existingManifest.getOrNull(0)?.trim()?.toLongOrNull()?.let { it >= 1_000_000L } == true &&
      !existingManifest.getOrNull(1).isNullOrBlank() &&
      existingManifest.getOrNull(2) == schemaVersion.toString()
    if (!refreshRequested &&
      outputFile.exists() &&
      outputFile.length() > 1_000_000L &&
      manifestIsValid
    ) {
      logger.lifecycle("GeoNames populated-place asset is already prepared: ${outputFile.length()} bytes")
      return
    }

    cacheDir.get().asFile.mkdirs()
    generatedAssetsDir.get().asFile.mkdirs()

    if (refreshRequested || !archiveFile.exists() || archiveFile.length() < 50_000_000L) {
      val partialZip = File(archiveFile.parentFile, "allCountries.zip.part")
      partialZip.delete()
      logger.lifecycle("Downloading the official GeoNames allCountries.zip dataset (large download)...")
      val connection = URL(sourceUrl)
        .openConnection()
        .apply {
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
      check(partialZip.length() >= 50_000_000L) {
        "GeoNames download is incomplete. Delete .gradle/geonames/allCountries.zip.part and retry."
      }
      if (archiveFile.exists()) archiveFile.delete()
      check(partialZip.renameTo(archiveFile)) { "Could not finalize the downloaded GeoNames archive." }
    }

    fun downloadSupportFile(url: String, target: File) {
      if (!refreshRequested && target.exists() && target.length() > 1_000L) return
      val partial = File(target.parentFile, target.name + ".part")
      partial.delete()
      val connection = URL(url).openConnection().apply {
        connectTimeout = 30_000
        readTimeout = 120_000
        setRequestProperty("User-Agent", "MAWAQEET-Android-Build/1.0")
      }
      connection.getInputStream().use { input ->
        BufferedInputStream(input, 128 * 1024).use { buffered ->
          FileOutputStream(partial).use { output ->
            buffered.copyTo(output, 128 * 1024)
            output.fd.sync()
          }
        }
      }
      check(partial.length() > 1_000L) { "GeoNames support file download is incomplete: ${target.name}" }
      if (target.exists()) target.delete()
      check(partial.renameTo(target)) { "Could not finalize GeoNames support file: ${target.name}" }
    }

    // These small reference files turn admin codes from allCountries into readable region names.
    downloadSupportFile(
      "https://download.geonames.org/export/dump/admin1CodesASCII.txt",
      admin1
    )
    downloadSupportFile(
      "https://download.geonames.org/export/dump/admin2Codes.txt",
      admin2
    )

    fun loadAdminNames(file: File): Map<String, String> {
      val result = HashMap<String, String>()
      BufferedReader(InputStreamReader(file.inputStream(), StandardCharsets.UTF_8)).use { reader ->
        while (true) {
          val line = reader.readLine() ?: break
          val fields = line.split('\t', limit = 4)
          if (fields.size >= 2 && fields[0].isNotBlank() && fields[1].isNotBlank()) {
            result[fields[0]] = fields[1]
          }
        }
      }
      return result
    }
    val admin1Names = loadAdminNames(admin1)
    val admin2Names = loadAdminNames(admin2)

    val partialOutput = File(outputFile.parentFile, "geonames_places.gzbin.part")
    partialOutput.delete()
    var exportedPlaces = 0L
    var scannedRows = 0L
    var foundSourceFile = false
    var sourceRevision = 0L

    try {
      ZipInputStream(BufferedInputStream(archiveFile.inputStream(), 1024 * 1024)).use { zip ->
        var entry = zip.nextEntry
        while (entry != null && entry.name != "allCountries.txt") {
          zip.closeEntry()
          entry = zip.nextEntry
        }
        val dataEntry = entry ?: error("The downloaded ZIP does not contain allCountries.txt.")
        foundSourceFile = true
        sourceRevision = dataEntry.time.takeIf { it > 0L } ?: archiveFile.lastModified()

        BufferedReader(InputStreamReader(zip, StandardCharsets.UTF_8), 1024 * 1024).use { reader ->
          GZIPOutputStream(FileOutputStream(partialOutput), 1024 * 1024).use { gzip ->
            BufferedWriter(OutputStreamWriter(gzip, StandardCharsets.UTF_8), 1024 * 1024).use { writer ->
              while (true) {
                val line = reader.readLine() ?: break
                scannedRows++

                // Feature class is column 7 (zero-based 6). Skip all non-populated features
                // before splitting the entire row to reduce allocations over 13M+ records.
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
                val latitude = fields[4].toDoubleOrNull() ?: continue
                val longitude = fields[5].toDoubleOrNull() ?: continue
                if (!latitude.isFinite() || latitude !in -90.0..90.0 || !longitude.isFinite()) continue

                val countryIso = fields[8]
                val countryNameAr = if (countryIso.isBlank()) "" else {
                  Locale("", countryIso).getDisplayCountry(Locale.forLanguageTag("ar"))
                }
                val admin1Code = fields[10]
                val admin2Code = fields[11]
                val admin1Name = if (admin1Code.isBlank()) "" else {
                  admin1Names["$countryIso.$admin1Code"] ?: admin1Code
                }
                val admin2Name = if (admin2Code.isBlank()) "" else {
                  admin2Names["$countryIso.$admin1Code.$admin2Code"] ?: admin2Code
                }
                val outputFields = listOf(
                  fields[0],                         // GeoNames ID
                  fields[1],                         // UTF-8 primary name
                  fields[2],                         // ASCII name
                  countryNameAr,                     // localized country name
                  countryIso,
                  admin1Name,                        // readable first-level region
                  admin2Name,                        // readable second-level region
                  fields[4],                         // latitude
                  fields[5],                         // longitude
                  fields[6],                         // feature class (P)
                  fields[7],                         // feature code
                  fields[14].ifBlank { "0" },        // population; zero is retained
                  fields[17],                        // IANA timezone ID
                  fields[3]                          // alternate names
                )
                writer.write(outputFields.joinToString("\t"))
                writer.newLine()
                exportedPlaces++

                if (exportedPlaces % 500_000L == 0L) {
                  logger.lifecycle("GeoNames: exported ${exportedPlaces} populated places from ${scannedRows} records...")
                }
              }
            }
          }
        }
      }

      check(foundSourceFile) { "GeoNames allCountries.txt was not found in the official archive." }
      check(exportedPlaces >= 1_000_000L) {
        "GeoNames export appears incomplete: only ${exportedPlaces} populated-place records were processed."
      }
      if (outputFile.exists()) outputFile.delete()
      check(partialOutput.renameTo(outputFile)) { "Could not finalize the generated GeoNames asset." }
      manifestFile.writeText("$exportedPlaces\n$sourceRevision\n$schemaVersion", StandardCharsets.UTF_8)
      logger.lifecycle("GeoNames ready: ${exportedPlaces} populated places; zero-population settlements were retained.")
    } catch (error: Exception) {
      partialOutput.delete()
      throw GradleException(
        "Could not prepare the allCountries populated-place dataset. Check the build-machine network and disk space, then retry. Details: ${error.message}",
        error
      )
    }
  }
}

val prepareGeoNamesDataset by tasks.registering(PrepareGeoNamesDatasetTask::class) {
  geoNamesSourceUrl.set("https://download.geonames.org/export/dump/allCountries.zip")
  geoNamesDatasetSchema.set(3)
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
