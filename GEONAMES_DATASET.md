# MAWAQEET GeoNames regional catalogue

- Default coverage: all 22 Arab League states (DZ, BH, KM, DJ, EG, IQ, JO, KW, LB, LY, MR, MA, OM, PS, QA, SA, SO, SD, SY, TN, AE, YE).
- Scope: every valid GeoNames record with featureClass=P from each country's official country archive. No population threshold is applied; zero-population settlements remain included. This includes cities, towns, villages and other populated-place records represented by GeoNames.
- World coverage: countries outside the Arab region are not embedded in the APK. They are intended to remain separate compressed, on-demand country packages so a user only stores the countries they need.
- Preserved data: GeoNames ID, primary and ASCII names, Arabic country name, ISO country code, administrative level 1 and 2, coordinates, feature class/code, population, IANA timezone and alternate names.
- Search: a build-generated normalized-name table indexes English names, primary names and Arabic aliases. Arabic normalization folds alef/hamza, taa marbuta, ya/maqsurah and diacritics before indexed prefix lookup.
- Nearest-place lookup: a SQLite R*Tree spatial index narrows coordinate candidates before exact distance ranking.
- Runtime: the app atomically copies the compact prebuilt SQLite file to private app storage and opens it read-only. It is not imported into Room or uploaded to a cloud database.
- Startup: the build validates full SQLite integrity, exact row count, presence of all 22 country codes, English and Arabic Cairo lookups, zero-population records, the R*Tree and indexed prefix query plan. Runtime checks the manifest and required tables/indexes without a full-table COUNT scan.
- Source: official GeoNames country archives, https://download.geonames.org/export/dump/ — GeoNames, https://www.geonames.org/, Creative Commons Attribution 4.0 (CC BY 4.0).
