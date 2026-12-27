# GeoNames offline populated-place catalogue

The app does not download location data on the user's phone. The Android build prepares the offline asset on the developer's build machine.

## What is included

- Source: the official daily GeoNames `allCountries.zip` export.
- Included records: every row whose GeoNames feature class is `P` (populated place).
- This includes cities, towns, villages, and other populated settlements worldwide.
- No minimum population threshold is used. Records whose population is zero are retained.
- Non-settlement features such as mountains, rivers, and buildings are excluded because the app's city picker searches for populated places.
- The generated compressed TSV is packaged inside the APK and imported into Room on first launch. After installation, city search works offline.

## Build behavior

The Gradle task `prepareGeoNamesDataset` downloads the official archive once and caches it under the repository-root `.gradle/geonames/` directory. It streams the archive, filters only populated-place rows, and writes the compact app-specific TSV.GZ asset without unpacking the 1.4 GB text file to disk.

The first build on a new development machine therefore needs a working internet connection and several hundred megabytes of temporary disk space. The Android app itself does not need internet to search cities or calculate prayer times.

To refresh the source data manually, delete `.gradle/geonames/generated-assets/geonames_places.tsv.gz` and `.gradle/geonames/allCountries.zip` from the repository root, or build with:

```bash
./gradlew :app:prepareGeoNamesDataset -PrefreshGeoNames=true
```

The allCountries dump is large. The resulting APK and local Room database will be substantially larger than the former cities500-only version. The first import is streamed in batches and may take noticeable time; the UI waits for readiness and reports import failures instead of returning empty results silently.
