# Third-party data and library notices

## Adhan Kotlin
- Artifact: `com.batoulapps.adhan:adhan2:0.0.7`
- Purpose: offline astronomical prayer-time calculations.
- License: MIT.
- Project: https://github.com/batoulapps/adhan-kotlin

## AndroidX WorkManager
- Artifact: `androidx.work:work-runtime-ktx:2.12.0`
- Purpose: durable, deferrable processing of smart background location transitions.
- License: Apache License 2.0.
- Project: https://developer.android.com/jetpack/androidx/releases/work

## GeoNames
- Dataset: build-generated standalone `geonames_places.db` SQLite reference database, derived from the official GeoNames `allCountries.zip` source; every valid `featureClass=P` populated-place row is retained, including records with population 0.
- Attribution: GeoNames (https://www.geonames.org/).
- License: Creative Commons Attribution 4.0 (CC BY 4.0).
- Scope: the full populated-place subset (`featureClass=P`) from `allCountries`; non-populated geographical features are excluded because this app searches for settlements. No minimum-population filter is applied.

## Timeshape and timezone boundary data
- Artifact: `net.iakovlev:timeshape:2026b.29`.
- Purpose: offline lookup from geographic coordinates to IANA time-zone IDs.
- Library code license: MIT.
- Timezone boundary data is derived from OpenStreetMap through timezone-boundary-builder and is distributed under the Open Database License (ODbL).
- Project: https://github.com/RomanIakovlev/timeshape
- Data source: https://github.com/evansiroky/timezone-boundary-builder

## zstd-jni
- Artifact: `com.github.luben:zstd-jni:1.5.7-11` (Android AAR).
- Purpose: native decompression support for the Android Timeshape distribution.
- License: BSD 2-Clause.
- Project: https://github.com/luben/zstd-jni

## SQLite JDBC (build-time only)
- Artifact: `org.xerial:sqlite-jdbc:3.50.3.0`.
- Purpose: generate and validate the bundled GeoNames SQLite database on the build host. This dependency is not included in the Android app.
- License: Apache License 2.0.
- Project: https://github.com/xerial/sqlite-jdbc
