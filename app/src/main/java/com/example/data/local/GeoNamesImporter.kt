package com.example.data.local

/**
 * GeoNames is no longer streamed into the user's Room database.
 *
 * The catalogue is generated as a standalone SQLite file during the build and opened read-only
 * by [GeoNamesStore]. This file remains as an explicit migration marker; no runtime importer
 * remains in this module.
 */
