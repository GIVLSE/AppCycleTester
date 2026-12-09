package com.sequmio.givlse

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale
import com.sequmio.givlse.model.RunPhase
import com.sequmio.givlse.runner.RunnerRuntime
import com.sequmio.givlse.runner.RecorderRuntime

/** Only UI language is changed. No process-global Locale.setDefault or cloud preference. */
internal object AppLanguage {
    val tags = listOf("", "en", "ru", "nb", "es", "pt-BR", "de", "fr", "id", "hi", "vi", "tr", "ja")
    private const val PREFS = "sequmio_ui_locale"
    private const val KEY = "language"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun label(tag: String, system: String): String = when (tag) {
        "en" -> "English"
        "ru" -> "Русский"
        "nb" -> "Norsk bokmål"
        "es" -> "Español"
        "pt-BR" -> "Português (Brasil)"
        "de" -> "Deutsch"
        "fr" -> "Français"
        "id" -> "Bahasa Indonesia"
        "hi" -> "हिन्दी"
        "vi" -> "Tiếng Việt"
        "tr" -> "Türkçe"
        "ja" -> "日本語"
        else -> system
    }

    fun selected(context: Context): String {
        val raw = if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales
                ?.let { if (it.isEmpty) "" else it[0].toLanguageTag() }.orEmpty()
        } else prefs(context).getString(KEY, "").orEmpty()
        if (raw == "in" || raw.startsWith("in-")) return "id"
        return raw.takeIf { it in tags }
            ?: Locale.forLanguageTag(raw).language.takeIf { it in tags }
            ?: ""
    }

    fun activityContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = selected(base)
        if (tag.isEmpty()) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
        return base.createConfigurationContext(config)
    }

    fun apply(activity: Activity, tag: String): Boolean {
        if (tag !in tags || activity.isFinishing || activity.isDestroyed) return false
        if (RunnerRuntime.state.value.phase in listOf(RunPhase.RUNNING, RunPhase.PAUSED) ||
            RecorderRuntime.state.value.recording) return false
        if (tag == selected(activity)) return true
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                val manager = activity.getSystemService(LocaleManager::class.java)
                    ?: return false
                manager.applicationLocales = LocaleList.forLanguageTags(tag)
            } else {
                if (!prefs(activity).edit().putString(KEY, tag).commit()) return false
                activity.recreate()
            }
            true
        }.getOrDefault(false)
    }
}
