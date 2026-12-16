package com.deutsch.lernen

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The language the learner reads explanations in — the website's `language` field ("bn" | "en"; the app's old "de" option counts as English).
 * Content that exists in both languages (speaking topics, pronunciation lessons, tongue twisters, dashboard labels) follows it.
 */
object AppLang {
    var code by mutableStateOf("bn")
        private set

    fun load(context: Context) {
        code = normalize(context.applicationContext.getSharedPreferences("app", Context.MODE_PRIVATE).getString("lang", "bn"))
    }

    fun set(context: Context, value: String?) {
        code = normalize(value)
        context.applicationContext.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString("lang", code).apply()
    }

    private fun normalize(v: String?) = if (v == "en" || v == "de") "en" else "bn"

    /** Picks the English text when English is selected and available, otherwise the Bangla one. */
    fun pick(bn: String, en: String): String = if (code == "en" && en.isNotBlank()) en else bn
}
