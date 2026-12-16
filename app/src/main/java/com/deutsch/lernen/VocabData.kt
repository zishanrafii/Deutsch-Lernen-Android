package com.deutsch.lernen

import android.content.Context
import org.json.JSONArray

data class VocabWord(val id: String, val german: String, val bengali: String, val example: String)

/** Same six levels / id prefixes as the website (`a1-001` ... `c2-2400`). */
enum class VocabLevel(val code: String, val title: String, val subtitle: String) {
    A1("a1", "A1", "Anfänger · শুরু"),
    A2("a2", "A2", "Grundlagen · মৌলিক"),
    B1("b1", "B1", "Mittelstufe · মধ্যম"),
    B2("b2", "B2", "Gehobene Mittelstufe"),
    C1("c1", "C1", "Fortgeschritten · উন্নত"),
    C2("c2", "C2", "Meisterhaft · দক্ষ");

    companion object {
        fun fromWordId(id: String): VocabLevel? = entries.firstOrNull { id.startsWith(it.code + "-") }
    }
}

object VocabData {
    /** Website rule: 20 words = 1 sub-level; next one unlocks at 70% mastery of the previous. */
    const val SUBLEVEL_SIZE = 20
    const val UNLOCK_RATIO = 0.7

    private val cache = HashMap<VocabLevel, List<VocabWord>>()

    /** Reads assets/vocab/vocab_<level>.json: [[id, german, bengali, example], ...]. Call off the main thread. */
    @Synchronized
    fun load(context: Context, level: VocabLevel): List<VocabWord> = cache.getOrPut(level) {
        val text = context.applicationContext.assets
            .open("vocab/vocab_${level.code}.json")
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val arr = JSONArray(text)
        List(arr.length()) { i ->
            val row = arr.getJSONArray(i)
            VocabWord(row.getString(0), row.getString(1), row.getString(2), row.optString(3, ""))
        }
    }

    fun subLevels(words: List<VocabWord>): List<List<VocabWord>> = words.chunked(SUBLEVEL_SIZE)

    fun masteredIn(words: List<VocabWord>, mastered: Set<String>): Int = words.count { it.id in mastered }

    fun isUnlocked(subs: List<List<VocabWord>>, index: Int, mastered: Set<String>): Boolean {
        if (index <= 0) return true
        val prev = subs.getOrNull(index - 1) ?: return false
        return masteredIn(prev, mastered) >= Math.ceil(UNLOCK_RATIO * prev.size).toInt()
    }
}
