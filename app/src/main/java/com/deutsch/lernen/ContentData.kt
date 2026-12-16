package com.deutsch.lernen

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Bundled course content, generated 1:1 from the website sources (see NATIVE_PORT_STATUS.md). */

private fun readAsset(context: Context, name: String): String =
    context.applicationContext.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }

private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
private fun <T> JSONArray.mapObjects(f: (JSONObject) -> T): List<T> = List(length()) { f(getJSONObject(it)) }

/** One practice question; options empty => type-the-answer (fill in the blank). */
data class PracticeItem(val prompt: String, val options: List<String>, val answer: String, val fb: String = "")

// ───────── Grammatik ─────────
data class GrammarExample(val de: String, val bn: String, val note: String)
data class GrammarSection(val heading: String, val theory: List<String>, val examples: List<GrammarExample>)
data class GrammarTopic(val slug: String, val topicId: String, val title: String, val sections: List<GrammarSection>, val practice: List<PracticeItem>)

object GrammarData {
    @Volatile private var cache: List<GrammarTopic>? = null
    fun load(context: Context): List<GrammarTopic> = cache ?: synchronized(this) {
        cache ?: JSONArray(readAsset(context, "grammar.json")).mapObjects { t ->
            GrammarTopic(
                t.getString("slug"), t.getString("topic"), t.getString("title"),
                t.getJSONArray("sections").mapObjects { s ->
                    GrammarSection(
                        s.getString("h"), s.getJSONArray("theory").strings(),
                        s.getJSONArray("ex").let { ex -> List(ex.length()) { i -> ex.getJSONArray(i).let { GrammarExample(it.getString(0), it.optString(1), it.optString(2)) } } }
                    )
                },
                t.getJSONArray("questions").let { qs ->
                    List(qs.length()) { i ->
                        val q = qs.getJSONArray(i)
                        PracticeItem(q.getString(1), q.getJSONArray(2).strings(), q.getString(3), q.optString(4))
                    }
                }
            )
        }.also { cache = it }
    }
}

// ───────── Lesen ─────────
data class ReadingPassage(
    val slug: String, val level: String, val xp: Int, val title: String, val titleBn: String, val icon: String,
    val category: String, val desc: String, val de: String, val bn: String,
    val vocab: List<Pair<String, String>>, val questions: List<PracticeItem>
)

object ReadingData {
    @Volatile private var cache: List<ReadingPassage>? = null
    fun load(context: Context): List<ReadingPassage> = cache ?: synchronized(this) {
        cache ?: JSONArray(readAsset(context, "lesen.json")).mapObjects { p ->
            ReadingPassage(
                p.getString("slug"), p.getString("level"), p.optInt("xp", 25), p.getString("title"), p.optString("titleBn"),
                p.optString("icon", "📖"), p.optString("cat"), p.optString("desc"), p.getString("de"), p.optString("bn"),
                p.getJSONArray("vocab").let { v -> List(v.length()) { i -> v.getJSONArray(i).let { it.getString(0) to it.getString(1) } } },
                p.getJSONArray("q").let { qs ->
                    List(qs.length()) { i ->
                        val q = qs.getJSONArray(i); val opts = q.getJSONArray(1).strings()
                        PracticeItem(q.getString(0), opts, opts[q.getInt(2)])
                    }
                }
            )
        }.also { cache = it }
    }
}

// ───────── Hören ─────────
data class ListeningClip(
    val id: String, val title: String, val subtitle: String, val level: String, val category: String, val icon: String,
    val transcript: List<Pair<String, String>>, val questions: List<PracticeItem>
)

object ListeningData {
    @Volatile private var cache: List<ListeningClip>? = null
    fun load(context: Context): List<ListeningClip> = cache ?: synchronized(this) {
        cache ?: JSONArray(readAsset(context, "hoeren.json")).mapObjects { c ->
            ListeningClip(
                c.getString("id"), c.getString("title"), c.optString("sub"), c.getString("level"), c.optString("cat"), c.optString("icon", "🎧"),
                c.getJSONArray("tr").let { t -> List(t.length()) { i -> t.getJSONArray(i).let { it.getString(0) to it.optString(1) } } },
                c.getJSONArray("q").let { qs ->
                    List(qs.length()) { i ->
                        val q = qs.getJSONArray(i); val opts = q.getJSONArray(1).strings()
                        PracticeItem(q.getString(0), opts, opts[q.getInt(2)], q.optString(3))
                    }
                }
            )
        }.also { cache = it }
    }
}

// ───────── Sprechen ─────────
data class ShadowSet(val id: String, val level: String, val title: String, val bn: String, val icon: String, val xp: Int, val sentences: List<Pair<String, String>>)
data class SpeakingTask(val id: String, val name: String, val sub: String, val xp: Int)
data class SpeakingPrompt(val de: String, val bn: String, val level: String)

object SpeakingData {
    fun shadowing(context: Context): List<ShadowSet> = JSONArray(readAsset(context, "shadowing.json")).mapObjects { s ->
        ShadowSet(
            s.getString("id"), s.getString("level"), s.getString("title"), s.optString("bn"), s.optString("icon", "🔄"), s.optInt("xp", 40),
            s.getJSONArray("s").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { it.getString(0) to it.optString(1) } } }
        )
    }

    fun tasks(context: Context): List<SpeakingTask> = JSONObject(readAsset(context, "sprechen.json")).getJSONArray("tasks").let { a ->
        List(a.length()) { i -> a.getJSONArray(i).let { SpeakingTask(it.getString(0), it.getString(1), it.optString(2), it.getInt(3)) } }
    }

    fun prompts(context: Context): List<SpeakingPrompt> = JSONObject(readAsset(context, "sprechen.json")).getJSONArray("prompts").let { a ->
        List(a.length()) { i -> a.getJSONArray(i).let { SpeakingPrompt(it.getString(0), it.optString(1), it.optString(2)) } }
    }
}

// ───────── Lernreise ─────────
data class JourneyTopic(val id: String, val icon: String, val name: String, val desc: String, val xp: Int)
data class JourneyLevel(val id: String, val emoji: String, val name: String, val desc: String, val xpRequired: Int, val topics: List<JourneyTopic>)

object JourneyData {
    fun load(context: Context): List<JourneyLevel> = JSONArray(readAsset(context, "lernreise.json")).mapObjects { l ->
        JourneyLevel(
            l.getString("id"), l.optString("emoji"), l.getString("name"), l.optString("desc"), l.optInt("xp"),
            l.getJSONArray("t").let { t -> List(t.length()) { i -> t.getJSONArray(i).let { JourneyTopic(it.getString(0), it.optString(1), it.getString(2), it.optString(3), it.optInt(4)) } } }
        )
    }
}


// ───────── Sprechthemen / Aussprache-Lektionen / Zungenbrecher ─────────
data class TopicVocab(val de: String, val bn: String, val en: String, val example: String)
data class TopicLine(val speaker: String, val de: String, val bn: String, val en: String)
data class SpeakTopic(
    val id: String, val title: String, val topicId: String, val xp: Int, val subBn: String, val subEn: String,
    val vocab: List<TopicVocab>, val dialogue: List<TopicLine>, val tasks: List<Pair<String, String>>
)

data class PronExample(val word: String, val ipa: String, val bn: String, val en: String, val sentence: String)
data class PronExercise(val qBn: String, val qEn: String, val optsBn: List<String>, val optsEn: List<String>, val answer: Int)
data class PronLesson(
    val id: String, val title: String, val topicId: String, val xp: Int, val subBn: String, val subEn: String,
    val examples: List<PronExample>, val exercises: List<PronExercise>
)
data class Twister(val text: String, val level: String, val bn: String, val en: String)

object SpeakingTopicsData {
    fun topics(context: Context): List<SpeakTopic> = JSONArray(readAsset(context, "sprechen_topics.json")).mapObjects { t ->
        val sub = t.getJSONArray("sub")
        SpeakTopic(
            t.getString("id"), t.getString("title"), t.getString("topic"), t.optInt("xp", 50), sub.optString(0), sub.optString(1),
            t.getJSONArray("vocab").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { TopicVocab(it.getString(0), it.optString(1), it.optString(2), it.optString(3)) } } },
            t.getJSONArray("dlg").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { TopicLine(it.getString(0), it.getString(1), it.optString(2), it.optString(3)) } } },
            t.getJSONArray("tasks").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { it.optString(0) to it.optString(1) } } }
        )
    }

    fun lessons(context: Context): List<PronLesson> = JSONArray(readAsset(context, "aussprache_topics.json")).mapObjects { t ->
        val sub = t.getJSONArray("sub")
        PronLesson(
            t.getString("id"), t.getString("title"), t.getString("topic"), t.optInt("xp", 30), sub.optString(0), sub.optString(1),
            t.getJSONArray("ex").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { PronExample(it.getString(0), it.optString(1), it.optString(2), it.optString(3), it.optString(4)) } } },
            t.getJSONArray("q").let { a ->
                List(a.length()) { i ->
                    val q = a.getJSONArray(i)
                    PronExercise(q.getString(0), q.optString(1), q.getJSONArray(2).strings(), q.getJSONArray(3).strings(), q.getInt(4))
                }
            }
        )
    }

    fun twisters(context: Context): List<Twister> = JSONArray(readAsset(context, "zungenbrecher.json")).let { a ->
        List(a.length()) { i -> a.getJSONArray(i).let { Twister(it.getString(0), it.getString(1), it.optString(2), it.optString(3)) } }
    }
}
