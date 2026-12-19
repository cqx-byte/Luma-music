package music.luma.theme

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Inject applicationContext.prefs. Never create another DataStore for the same file. */
class ThemeStore(private val store: DataStore<Preferences>) : BaseThemeRepository() {
    private val key = stringPreferencesKey("appearance.themes")

    override fun observe(): Flow<ThemeLoad> = store.data
        .map { it[key] }
        .distinctUntilChanged()
        .map<String?, ThemeLoad> { ThemeLoad.Loaded(ThemeCodec.read(it)) }
        .flowOn(Dispatchers.Default)
        .onStart { emit(ThemeLoad.Loading) }
        .catch { e ->
            if (e !is IOException) throw e
            emit(ThemeLoad.Loaded(ThemeResult.Error(ThemeError.STORAGE)))
        }

    override suspend fun transaction(change: (ThemeState) -> ThemeResult): ThemeResult {
        var result: ThemeResult = ThemeResult.Error(ThemeError.STORAGE)
        try {
            store.edit { prefs ->
                val before = ThemeCodec.read(prefs[key])
                result = when (before) {
                    is ThemeResult.Error -> before
                    is ThemeResult.Ready -> change(before.state).also { after ->
                        if (after is ThemeResult.Ready) prefs[key] = ThemeCodec.write(after.state)
                    }
                }
            }
        } catch (_: IOException) {
            return ThemeResult.Error(ThemeError.STORAGE)
        }
        return result
    }
}

internal object ThemeCodec {
    private fun layout(items: List<Module>) = JSONArray().apply {
        items.forEach { put(JSONObject().put("id", it.id).put("visible", it.visible).put("size", it.size.name)) }
    }

    private fun profile(p: ThemeProfile) = with(p) {
        JSONObject().put("id", id).put("name", name).put("base", basePresetId)
            .put("mode", colorMode.name).put("player", layout(playerLayout))
            .put("palette", JSONArray().put(basePalette.background).put(basePalette.surface)
                .put(basePalette.text).put(basePalette.accent))
            .put("style", JSONObject().put("background", style.backgroundId).put("cover", style.coverId)
                .put("controls", style.controlId).put("effect", style.effectId)
                .put("intensity", style.effectIntensity.toDouble()).put("speed", style.motionSpeed.toDouble()))
    }

    fun write(s: ThemeState): String = JSONObject()
        .put("version", s.schemaVersion).put("revision", s.revision).put("active", s.activeThemeId)
        .put("home", layout(s.homeLayout)).put("themes", JSONArray().apply {
            s.themes.forEach { put(profile(it)) }
        }).toString()

    private fun readLayout(raw: JSONArray, home: Boolean): List<Module> {
        val defaults = if (home) ThemePresets.home else ThemePresets.player
        val remaining = defaults.associateBy { it.id }.toMutableMap()
        val result = mutableListOf<Module>()
        for (i in 0 until raw.length()) {
            val item = raw.getJSONObject(i)
            val default = remaining.remove(item.getString("id")) ?: continue
            val size = ModuleSize.entries.find { it.name == item.optString("size") } ?: default.size
            result.add(default.copy(visible = item.optBoolean("visible", true), size = size))
        }
        result.addAll(remaining.values)
        return result.takeIf { validLayout(it, home) } ?: defaults
    }

    private fun readProfile(o: JSONObject): ThemeProfile {
        val c = o.getJSONArray("palette")
        val s = o.getJSONObject("style")
        val p = ThemeProfile(
            o.getString("id"), o.getString("name"), o.getString("base"),
            ColorMode.valueOf(o.getString("mode")),
            Palette(c.getInt(0), c.getInt(1), c.getInt(2), c.getInt(3)),
            ThemeStyle(s.getString("background"), s.getString("cover"), s.getString("controls"),
                s.getString("effect"), s.getDouble("intensity").toFloat(), s.getDouble("speed").toFloat()),
            readLayout(o.getJSONArray("player"), home = false)
        )
        val preset = ThemePresets.installed.find { it.id == p.id }
        require(if (preset == null) p.id.startsWith("custom-")
            else p.basePresetId == preset.id && p.name == preset.name)
        require(validProfile(p))
        return p
    }

    fun read(raw: String?): ThemeResult {
        if (raw == null) return ThemeResult.Ready(ThemePresets.defaults)
        val invalid = ThemeResult.Error(ThemeError.CORRUPT)
        return try {
            val o = JSONObject(raw)
            if (o.getInt("version") != 1) return ThemeResult.Error(ThemeError.UNSUPPORTED_VERSION)
            val rev = o.getLong("revision")
            require(rev >= 0 && rev < Long.MAX_VALUE)
            val list = o.getJSONArray("themes")
            val themes = ThemePresets.installed.associateBy { it.id }.toMutableMap()
            val ids = mutableSetOf<String>()
            for (i in 0 until list.length()) {
                val p = readProfile(list.getJSONObject(i))
                require(ids.add(p.id))
                themes[p.id] = p
            }
            val active = o.getString("active").takeIf { it in themes } ?: ThemePresets.defaults.activeThemeId
            ThemeResult.Ready(ThemeState(active, readLayout(o.getJSONArray("home"), home = true),
                themes.values.toList(), rev))
        } catch (_: JSONException) {
            invalid
        } catch (_: IllegalArgumentException) {
            invalid
        }
    }
}
