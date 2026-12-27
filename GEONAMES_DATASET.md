# GeoNames reference catalogue

- Source: official GeoNames `allCountries.zip`, with `admin1CodesASCII.txt` and `admin2Codes.txt` for readable administrative labels.
- Build output: `geonames_places.db`, a standalone SQLite database generated on the build host and packaged as a compressed Android asset.
- Scope: every valid `featureClass=P` populated-place record from the source dump. No population threshold is applied; records with population `0` are retained.
- Preserved fields: GeoNames ID, primary and ASCII names, Arabic-localized country name, ISO country code, first- and second-level administrative labels, latitude/longitude, feature class/code, population, IANA timezone ID, and the original alternate-name field.
- Runtime: the app atomically copies the verified catalogue to its private database directory and opens it read-only. GeoNames is not imported into the user's Room database, and no network access is required on the device.
- User-data migration: Room schema v4 drops only the former derived `geonames_places` cache. App settings and all user-owned tables remain in place.
- Integrity checks: build generation verifies the SQLite integrity, exported row count, Arabic/English Cairo lookup, Arabic country-name lookup, administrative data, coordinate coverage, zero-population rows, and indexed prefix-search plan.
- Attribution: GeoNames, https://www.geonames.org/ — Creative Commons Attribution 4.0 (CC BY 4.0).
