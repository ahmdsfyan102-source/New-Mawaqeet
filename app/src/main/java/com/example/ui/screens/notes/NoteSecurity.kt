package com.example.ui.screens.notes

import com.example.data.local.NoteEntity
import com.example.platform.LocalCrypto
import org.json.JSONObject

/**
 * Real local zero-knowledge encryption helper for Notes (AES-256-GCM + salted PBKDF2WithHmacSHA256).
 * Encrypts the full note payload (title, body, checklist, table, rich formatting) and clears all
 * plaintext columns before persisting to Room so locked notes cannot leak content from disk.
 */
object NoteSecurity {

    data class ChecklistLine(val checked: Boolean, val text: String)

    fun parseChecklist(jsonOrLines: String): List<ChecklistLine> {
        if (jsonOrLines.isBlank()) return emptyList()
        return jsonOrLines.split("\n")
            .filter { it.isNotBlank() }
            .map { line ->
                when {
                    line.startsWith("1|") -> ChecklistLine(true, line.removePrefix("1|"))
                    line.startsWith("0|") -> ChecklistLine(false, line.removePrefix("0|"))
                    line.startsWith("[x] ", ignoreCase = true) -> ChecklistLine(true, line.substring(4))
                    line.startsWith("[ ] ") -> ChecklistLine(false, line.substring(4))
                    else -> ChecklistLine(false, line)
                }
            }
    }

    fun serializeChecklist(lines: List<ChecklistLine>): String {
        return lines.joinToString("\n") { if (it.checked) "1|${it.text}" else "0|${it.text}" }
    }

    fun encodePayloadJson(note: NoteEntity): String {
        return JSONObject().apply {
            put("title", note.title)
            put("content", note.content)
            put("noteType", note.noteType)
            put("checklistJson", note.checklistJson)
            put("tableJson", note.tableJson)
            put("richSpansJson", note.richSpansJson)
            put("drawingJson", note.drawingJson)
        }.toString()
    }

    fun lockNote(
        note: NoteEntity,
        secret: String,
        method: String = "PASSWORD",
        visibilityMode: String = note.lockVisibilityMode,
        existingSalt: String? = null,
        existingHash: String? = null
    ): NoteEntity {
        val salt = existingSalt?.takeIf { it.isNotBlank() } ?: LocalCrypto.generateSaltBase64()
        val hash = existingHash?.takeIf { it.isNotBlank() } ?: LocalCrypto.hashPassword(secret, salt)
        val payload = encodePayloadJson(note)
        val cipher = LocalCrypto.encryptText(payload, secret, salt)
        val storedTitle = if (visibilityMode == "ANONYMOUS" || visibilityMode == "HIDDEN") "" else note.title
        return note.copy(
            title = storedTitle,
            content = "",
            checklistJson = "",
            tableJson = "",
            richSpansJson = "",
            drawingJson = "",
            isLocked = true,
            lockMethod = method,
            passwordSalt = salt,
            passwordHash = hash,
            lockedCipherText = cipher,
            lockVisibilityMode = visibilityMode,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    fun unlockNote(locked: NoteEntity, secret: String): NoteEntity? {
        if (!locked.isLocked) return locked
        if (!LocalCrypto.verifyPassword(secret, locked.passwordSalt, locked.passwordHash)) {
            return null
        }
        val cipher = locked.lockedCipherText ?: return locked
        val decrypted = LocalCrypto.decryptText(cipher, secret, locked.passwordSalt.orEmpty())
            ?: return null
        return runCatching {
            val obj = JSONObject(decrypted)
            locked.copy(
                title = obj.optString("title", locked.title),
                content = obj.optString("content", ""),
                noteType = obj.optString("noteType", locked.noteType),
                checklistJson = obj.optString("checklistJson", ""),
                tableJson = obj.optString("tableJson", ""),
                richSpansJson = obj.optString("richSpansJson", ""),
                drawingJson = obj.optString("drawingJson", "")
            )
        }.getOrElse {
            // Backwards compatibility with older v7 notes that only encrypted raw content text
            locked.copy(content = decrypted)
        }
    }

    fun removeLock(unlocked: NoteEntity): NoteEntity {
        return unlocked.copy(
            isLocked = false,
            lockMethod = "NONE",
            passwordSalt = null,
            passwordHash = null,
            lockedCipherText = null,
            updatedAtMillis = System.currentTimeMillis()
        )
    }
}
