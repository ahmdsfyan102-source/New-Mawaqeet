package com.example.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MawaqeetApp
import com.example.data.local.BackupMetadataEntity
import java.util.concurrent.TimeUnit

/**
 * WorkManager background automatic local backup to a user-selected SAF tree URI.
 * Zero network, zero charging/Wi-Fi restrictions. Records explicit SUCCESS/FAILED status.
 */
class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MawaqeetApp ?: return Result.failure()
        val repo = app.container.repository
        val extRepo = app.container.extendedRepository
        val db = app.container.database

        val settings = repo.getSettingsOnce()
        if (!settings.autoBackupEnabled) return Result.success()

        val treeUriStr = settings.autoBackupUri
        val now = System.currentTimeMillis()
        if (treeUriStr.isNullOrBlank()) {
            repo.updateSettings {
                it.copy(
                    autoBackupLastStatus = "FAILED",
                    autoBackupLastError = "لم يتم تحديد مجلد حفظ للنسخ الاحتياطي التلقائي.",
                    autoBackupLastRunMillis = now
                )
            }
            return Result.success()
        }

        return runCatching {
            val treeUri = Uri.parse(treeUriStr)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val fileName = "mawaqeet_auto_backup_$now.mwqzip"
            val targetDocUri = DocumentsContract.createDocument(
                applicationContext.contentResolver,
                parentDocUri,
                "application/zip",
                fileName
            ) ?: error("تعذّر إنشاء ملف النسخة داخل المجلد المحدد. يرجى إعادة منح إذن المجلد.")

            val result = LocalBackupManager.exportToUri(
                context = applicationContext,
                db = db,
                uri = targetDocUri,
                password = null,
                displayNameOverride = fileName
            ).getOrThrow()

            extRepo.recordBackupMetadata(result)
            repo.updateSettings {
                it.copy(
                    autoBackupLastStatus = "SUCCESS",
                    autoBackupLastError = "",
                    autoBackupLastRunMillis = now,
                    lastBackupEpochMillis = result.createdAtMillis
                )
            }
            Result.success()
        }.getOrElse { err ->
            val msg = err.message ?: "فشل النسخ الاحتياطي التلقائي."
            extRepo.recordBackupMetadata(
                BackupMetadataEntity(
                    displayName = "auto_backup_failed_$now",
                    uriString = treeUriStr,
                    sizeBytes = 0L,
                    isEncrypted = false,
                    schemaVersion = LocalBackupManager.ARCHIVE_SCHEMA_VERSION,
                    status = "FAILED"
                )
            )
            repo.updateSettings {
                it.copy(
                    autoBackupLastStatus = "FAILED",
                    autoBackupLastError = msg,
                    autoBackupLastRunMillis = now
                )
            }
            Result.success()
        }
    }

    companion object {
        private const val WORK_NAME = "mawaqeet_auto_backup_work"

        fun reconcile(context: Context, enabled: Boolean, frequency: String) {
            runCatching {
                val wm = WorkManager.getInstance(context.applicationContext)
                if (!enabled) {
                    wm.cancelUniqueWork(WORK_NAME)
                    return@runCatching
                }
                val repeatDays = when (frequency) {
                    "DAILY" -> 1L
                    "MONTHLY" -> 30L
                    else -> 7L
                }
                val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(repeatDays, TimeUnit.DAYS).build()
                wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
            }
        }
    }
}
