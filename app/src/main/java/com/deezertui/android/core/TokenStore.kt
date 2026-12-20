package com.deezertui.android.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent storage for the user's Deezer ARL token and app preferences.
 *
 * Guarantees the ARL token is stored verbatim and untouched across app updates,
 * theme changes, audio quality updates, and equalizer edits. Also supports
 * importing/exporting desktop `deezer-tui` compatible `config.json`.
 */
class TokenStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun getArl(): String? = prefs.getString(KEY_ARL, null)?.takeIf { it.isNotEmpty() }

    /**
     * Stores the exact ARL string intact (without modifying or re-encoding it).
     */
    @Synchronized
    fun setArl(arl: String?) {
        val editor = prefs.edit()
        if (arl.isNullOrEmpty()) {
            editor.remove(KEY_ARL)
            editor.remove(KEY_FAMILY_PROFILE_ID)
        } else {
            editor.putString(KEY_ARL, arl)
        }
        editor.apply()
    }

    @Synchronized
    fun getFamilyProfileId(): Long? =
        if (prefs.contains(KEY_FAMILY_PROFILE_ID)) prefs.getLong(KEY_FAMILY_PROFILE_ID, 0L).takeIf { it > 0L } else null

    @Synchronized
    fun setFamilyProfileId(profileId: Long?) {
        val editor = prefs.edit()
        if (profileId == null || profileId <= 0L) {
            editor.remove(KEY_FAMILY_PROFILE_ID)
        } else {
            editor.putLong(KEY_FAMILY_PROFILE_ID, profileId)
        }
        editor.apply()
    }

    @Synchronized
    fun getQuality(): AudioQuality =
        AudioQuality.fromConfig(prefs.getString(KEY_QUALITY, AudioQuality.MP3_128.apiFormat))

    @Synchronized
    fun setQuality(quality: AudioQuality) {
        prefs.edit().putString(KEY_QUALITY, quality.apiFormat).apply()
    }

    @Synchronized
    fun getTheme(): ThemeId =
        ThemeId.fromKey(prefs.getString(KEY_THEME, ThemeId.DARK_PURPLE.key))

    @Synchronized
    fun setTheme(theme: ThemeId) {
        prefs.edit().putString(KEY_THEME, theme.key).apply()
    }

    @Synchronized
    fun getLanguage(): AppLanguage =
        AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, AppLanguage.ES.code))

    @Synchronized
    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    @Synchronized
    fun getLayoutMode(): LayoutMode =
        LayoutMode.fromKey(prefs.getString(KEY_LAYOUT, LayoutMode.MODERN.key))

    @Synchronized
    fun setLayoutMode(mode: LayoutMode) {
        prefs.edit().putString(KEY_LAYOUT, mode.key).apply()
    }

    @Synchronized
    fun getEqSettings(): EqSettings {
        val enabled = prefs.getBoolean(KEY_EQ_ENABLED, false)
        val presetName = prefs.getString(KEY_EQ_PRESET, EqPreset.FLAT.name) ?: EqPreset.FLAT.name
        val preset = EqPreset.entries.firstOrNull { it.name == presetName } ?: EqPreset.FLAT
        val preamp = prefs.getFloat(KEY_EQ_PREAMP, 0f)
        val gainsRaw = prefs.getString(KEY_EQ_GAINS, null)
        val gains = if (gainsRaw != null) {
            val parts = gainsRaw.split(",").mapNotNull { it.toFloatOrNull() }
            if (parts.size == 10) parts else List(10) { 0f }
        } else {
            List(10) { 0f }
        }
        return EqSettings(enabled = enabled, preset = preset, gains = gains, preamp = preamp)
    }

    @Synchronized
    fun setEqSettings(eq: EqSettings) {
        prefs.edit()
            .putBoolean(KEY_EQ_ENABLED, eq.enabled)
            .putString(KEY_EQ_PRESET, eq.preset.name)
            .putFloat(KEY_EQ_PREAMP, eq.preamp)
            .putString(KEY_EQ_GAINS, eq.gains.joinToString(","))
            .apply()
    }

    /**
     * Export a `config.json` compatible with desktop `deezer-tui`, keeping the ARL intact.
     */
    @Synchronized
    fun exportDesktopConfigJson(): String {
        val eq = getEqSettings()
        val obj = JSONObject()
        getArl()?.let { obj.put("arl", it) }
        getFamilyProfileId()?.let { obj.put("family_profile_id", it) }
        obj.put("quality", getQuality().apiFormat)
        obj.put("theme", getTheme().key)
        obj.put("language", getLanguage().code)
        obj.put("layout", getLayoutMode().key)
        val eqObj = JSONObject()
        eqObj.put("enabled", eq.enabled)
        eqObj.put("preset", eq.preset.name)
        eqObj.put("preamp", eq.preamp.toDouble())
        val gainsArr = JSONArray()
        eq.gains.forEach { gainsArr.put(it.toDouble()) }
        eqObj.put("gains", gainsArr)
        obj.put("equalizer", eqObj)
        return obj.toString(2)
    }

    /**
     * Import settings (especially the ARL token and family profile) from a desktop
     * `deezer-tui` `config.json`. Returns the imported ARL if found.
     */
    @Synchronized
    fun importDesktopConfigJson(jsonText: String): String? {
        val obj = JSONObject(jsonText)
        val arl = obj.optString("arl", "").trim().takeIf { it.isNotEmpty() }
        if (arl != null) {
            setArl(arl)
        }
        if (obj.has("family_profile_id") && !obj.isNull("family_profile_id")) {
            val pid = obj.optLong("family_profile_id", 0L)
            if (pid > 0L) setFamilyProfileId(pid)
        }
        val q = obj.optString("quality", "")
        if (q.isNotEmpty()) setQuality(AudioQuality.fromConfig(q))
        val t = obj.optString("theme", "")
        if (t.isNotEmpty()) setTheme(ThemeId.fromKey(t))
        val l = obj.optString("language", "")
        if (l.isNotEmpty()) setLanguage(AppLanguage.fromCode(l))
        val lay = obj.optString("layout", "")
        if (lay.isNotEmpty()) setLayoutMode(LayoutMode.fromKey(lay))
        return arl
    }

    companion object {
        private const val PREFS_NAME = "deezer_tui_android_config"
        private const val KEY_ARL = "arl"
        private const val KEY_FAMILY_PROFILE_ID = "family_profile_id"
        private const val KEY_QUALITY = "quality"
        private const val KEY_THEME = "theme"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_LAYOUT = "layout"
        private const val KEY_EQ_ENABLED = "eq_enabled"
        private const val KEY_EQ_PRESET = "eq_preset"
        private const val KEY_EQ_PREAMP = "eq_preamp"
        private const val KEY_EQ_GAINS = "eq_gains"
    }
}
