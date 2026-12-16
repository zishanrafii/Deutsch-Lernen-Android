package com.deutsch.lernen

import android.content.Context

/**
 * Leitner-style spaced repetition for vocabulary, stored on the device (per account).
 * Boxes 1..5 -> next review after 1, 2, 4, 8, 16 days. A miss sends the word back to box 1.
 * The website's `masteredVocabIds` flag is untouched; this only decides what to review and when.
 */
class SrsStore(context: Context, uid: String) {
    private val prefs = context.applicationContext.getSharedPreferences("srs_$uid", Context.MODE_PRIVATE)
    private val intervals = intArrayOf(1, 2, 4, 8, 16)

    private fun today(): Long = System.currentTimeMillis() / 86_400_000L

    private fun read(id: String): Pair<Int, Long>? =
        prefs.getString(id, null)?.split(":")?.takeIf { it.size == 2 }?.let { (it[0].toIntOrNull() ?: 1) to (it[1].toLongOrNull() ?: 0L) }

    fun record(wordId: String, known: Boolean) {
        val box = if (known) minOf((read(wordId)?.first ?: 0) + 1, 5) else 1
        prefs.edit().putString(wordId, "$box:${today() + intervals[box - 1]}").apply()
    }

    /** Word ids whose review date has come, most overdue first. */
    fun dueIds(limit: Int = 20): List<String> {
        val t = today()
        return prefs.all.mapNotNull { (k, v) ->
            val due = (v as? String)?.split(":")?.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            if (due <= t) k to due else null
        }.sortedBy { it.second }.map { it.first }.take(limit)
    }

    fun dueCount(): Int {
        val t = today()
        return prefs.all.count { (_, v) -> ((v as? String)?.split(":")?.getOrNull(1)?.toLongOrNull() ?: Long.MAX_VALUE) <= t }
    }
}
