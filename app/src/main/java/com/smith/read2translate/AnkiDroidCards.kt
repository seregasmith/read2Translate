package com.smith.read2translate

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import com.smith.read2translate.core.AnkiSentenceCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class AnkiDeck(val id: Long, val name: String)

internal sealed interface AnkiSetup {
    data object Unavailable : AnkiSetup
    data object PermissionRequired : AnkiSetup
    data object CollectionUnavailable : AnkiSetup
    data class Decks(val options: List<AnkiDeck>) : AnkiSetup
}

internal enum class AnkiSaveResult { ADDED, SETUP_REQUIRED, PERMISSION_REQUIRED, DECK_MISSING, NOTE_TYPE_CHANGED, FAILED }

internal class AnkiDroidCards(private val context: Context) {
    private val preferences = context.getSharedPreferences("anki_cards", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    val selectedDeckId: Long? get() = preferences.getLong(DECK, 0L).takeIf { it > 0 }

    fun selectDeck(deck: AnkiDeck) {
        preferences.edit { putLong(DECK, deck.id) }
    }

    suspend fun setup(): AnkiSetup {
        if (!providerAvailable()) return AnkiSetup.Unavailable
        if (!permissionGranted()) return AnkiSetup.PermissionRequired
        return try {
            val decks = readDecks()
            writes.withLock { sentenceNoteType(createIfMissing = false) }
            AnkiSetup.Decks(decks)
        } catch (error: CancellationException) {
            throw error
        } catch (_: SecurityException) {
            AnkiSetup.PermissionRequired
        } catch (_: RuntimeException) {
            AnkiSetup.CollectionUnavailable
        }
    }

    suspend fun add(card: AnkiSentenceCard): AnkiSaveResult = writes.withLock {
        val deckId = selectedDeckId ?: return@withLock AnkiSaveResult.SETUP_REQUIRED
        if (!providerAvailable()) return@withLock AnkiSaveResult.SETUP_REQUIRED
        if (!permissionGranted()) return@withLock AnkiSaveResult.PERMISSION_REQUIRED
        try {
            if (readDecks().none { it.id == deckId }) return@withLock AnkiSaveResult.DECK_MISSING
            val noteType = sentenceNoteType(createIfMissing = true) ?: return@withLock AnkiSaveResult.NOTE_TYPE_CHANGED
            val fields = ContentValues().apply {
                put("mid", noteType)
                put("flds", card.front + FIELD_SEPARATOR + card.back)
                put("tags", "read2translate")
            }
            // AnkiDroid API v2 routes the note to this deck as part of the insert.
            val destination = NOTES.buildUpon().appendQueryParameter("deckId", deckId.toString()).build()
            if (resolver.bulkInsert(destination, arrayOf(fields)) == 1) AnkiSaveResult.ADDED
            else AnkiSaveResult.FAILED
        } catch (error: CancellationException) {
            throw error
        } catch (_: SecurityException) {
            AnkiSaveResult.PERMISSION_REQUIRED
        } catch (_: RuntimeException) {
            AnkiSaveResult.FAILED
        }
    }

    private fun providerAvailable(): Boolean =
        context.packageManager.resolveContentProvider(AUTHORITY, 0)?.packageName == PACKAGE

    private fun permissionGranted(): Boolean =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    private fun readDecks(): List<AnkiDeck> {
        val columns = arrayOf("deck_id", "deck_name", "deck_dyn")
        val cursor = checkNotNull(resolver.query(DECKS, columns, null, null, null))
        return cursor.use {
            val id = it.getColumnIndexOrThrow("deck_id")
            val name = it.getColumnIndexOrThrow("deck_name")
            val filtered = it.getColumnIndexOrThrow("deck_dyn")
            buildList {
                while (it.moveToNext()) {
                    // AnkiDroid versions return this flag as a boolean string or an integer.
                    val dynamic = it.getString(filtered)
                    if (dynamic == "false" || dynamic == "0") add(AnkiDeck(it.getLong(id), it.getString(name)))
                }
            }
        }.sortedBy { it.name.lowercase() }
    }

    private fun sentenceNoteType(createIfMissing: Boolean): Long? {
        var existingName = false
        val columns = arrayOf("_id", "name", "field_names", "num_cards", "type")
        val cursor = checkNotNull(resolver.query(MODELS, columns, null, null, null))
        cursor.use {
            val id = it.getColumnIndexOrThrow("_id")
            val name = it.getColumnIndexOrThrow("name")
            val fields = it.getColumnIndexOrThrow("field_names")
            val cards = it.getColumnIndexOrThrow("num_cards")
            val type = it.getColumnIndexOrThrow("type")
            while (it.moveToNext()) {
                if (it.getString(name) == NOTE_TYPE) {
                    existingName = true
                    if (it.getString(fields) == FIELDS && it.getInt(cards) == 1 && it.getInt(type) == 0) {
                        return it.getLong(id).also(::repairAnswerTemplate)
                    }
                }
            }
        }
        if (existingName || !createIfMissing) return null
        // The provider generates a standard front/back template from the first two fields.
        val values = ContentValues().apply {
            put("name", NOTE_TYPE)
            put("field_names", FIELDS)
            put("num_cards", 1)
        }
        return ContentUris.parseId(checkNotNull(resolver.insert(MODELS, values))).also(::repairAnswerTemplate)
    }

    private fun repairAnswerTemplate(modelId: Long) {
        val template = ContentUris.withAppendedId(MODELS, modelId).buildUpon()
            .appendPath("templates")
            .appendPath("0")
            .build()
        val cursor = checkNotNull(resolver.query(template, arrayOf(ANSWER_FORMAT), null, null, null))
        val answer = cursor.use {
            check(it.moveToFirst())
            it.getString(it.getColumnIndexOrThrow(ANSWER_FORMAT))
        }
        val corrected = correctedAnkiAnswerFormat(answer) ?: return
        val values = ContentValues().apply { put(ANSWER_FORMAT, corrected) }
        check(resolver.update(template, values, null, null) == 1)
    }

    companion object {
        const val PACKAGE = "com.ichi2.anki"
        const val PERMISSION = "$PACKAGE.permission.READ_WRITE_DATABASE"

        private const val AUTHORITY = "$PACKAGE.flashcards"
        private const val DECK = "deck_id"
        private const val ANSWER_FORMAT = "answer_format"
        private const val FIELD_SEPARATOR = '\u001f'
        private const val NOTE_TYPE = "Read2Translate Sentence"
        private const val FIELDS = "English\u001fRussian"
        private val authority = "content://$AUTHORITY".toUri()
        private val DECKS = Uri.withAppendedPath(authority, "decks")
        private val MODELS = Uri.withAppendedPath(authority, "models")
        private val NOTES = Uri.withAppendedPath(authority, "notes")
        private val writes = Mutex()
    }
}

// Some AnkiDroid releases generate a default answer with literal backslash-n text.
internal fun correctedAnkiAnswerFormat(answer: String): String? =
    "{{FrontSide}}<hr id=answer>{{Russian}}".takeIf {
        answer == """{{FrontSide}}\n\n<hr id=answer>\n\n{{Russian}}"""
    }
