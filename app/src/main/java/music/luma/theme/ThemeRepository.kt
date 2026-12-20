package music.luma.theme

import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface ThemeRepository {
    fun observe(): Flow<ThemeLoad>
    suspend fun select(id: String): ThemeResult
    suspend fun saveHome(layout: List<Module>, revision: Long): ThemeResult
    suspend fun saveTheme(profile: ThemeProfile, revision: Long): ThemeResult
    suspend fun saveAs(profile: ThemeProfile, name: String, revision: Long): ThemeResult
    suspend fun resetTheme(id: String, revision: Long): ThemeResult
    suspend fun deleteCustom(id: String, revision: Long): ThemeResult
}

internal fun validLayout(layout: List<Module>, home: Boolean): Boolean {
    val expected = if (home) ThemePresets.home else ThemePresets.player
    return layout.size == expected.size &&
        layout.map { it.id }.toSet() == expected.map { it.id }.toSet() &&
        if (home) layout.any { it.visible } else layout.all { it.visible }
}

internal fun validProfile(profile: ThemeProfile): Boolean = with(profile) {
    name.isNotBlank() && name.length <= 48 && name.none { it.isISOControl() } &&
        ThemePresets.isBuiltIn(basePresetId) && validLayout(playerLayout, false) &&
        listOf(style.backgroundId, style.coverId, style.controlId, style.effectId)
            .all(ThemePresets::isBuiltIn) &&
        style.motionSpeed in 0.5f..2f && style.effectIntensity in 0f..1f &&
        listOf(basePalette.background, basePalette.surface, basePalette.text, basePalette.accent)
            .all { it ushr 24 == 255 }
}

/** Both stores run the same rules against the latest state inside one transaction. */
abstract class BaseThemeRepository : ThemeRepository {
    protected abstract suspend fun transaction(change: (ThemeState) -> ThemeResult): ThemeResult

    private suspend fun update(revision: Long?, change: (ThemeState) -> ThemeState?) =
        transaction { current ->
            when {
                revision != null && revision != current.revision -> ThemeResult.Error(ThemeError.CONFLICT)
                else -> change(current)?.let {
                    ThemeResult.Ready(it.copy(revision = current.revision + 1))
                } ?: ThemeResult.Error(ThemeError.INVALID)
            }
        }

    override suspend fun select(id: String) = update(null) { state ->
        if (state.themes.any { it.id == id }) state.copy(activeThemeId = id) else null
    }

    override suspend fun saveHome(layout: List<Module>, revision: Long) = update(revision) { state ->
        layout.toList().takeIf { validLayout(it, true) }?.let { state.copy(homeLayout = it) }
    }

    override suspend fun saveTheme(profile: ThemeProfile, revision: Long) = update(revision) { state ->
        val old = state.themes.find { it.id == profile.id } ?: return@update null
        val draft = profile.copy(name = profile.name.trim(), playerLayout = profile.playerLayout.toList())
        if (old.basePresetId != draft.basePresetId || !validProfile(draft) ||
            (ThemePresets.isBuiltIn(old.id) && old.name != draft.name) ||
            state.themes.any { it.id != draft.id && it.name.equals(draft.name, true) }
        ) return@update null
        state.copy(themes = state.themes.map { if (it.id == draft.id) draft else it })
    }

    override suspend fun saveAs(profile: ThemeProfile, name: String, revision: Long) = update(revision) { state ->
        val source = state.themes.find { it.id == profile.id } ?: return@update null
        val draft = profile.copy(id = "custom-" + UUID.randomUUID(), name = name.trim(),
            playerLayout = profile.playerLayout.toList())
        if (source.basePresetId != draft.basePresetId || !validProfile(draft) ||
            state.themes.any { it.name.equals(draft.name, true) }) return@update null
        state.copy(activeThemeId = draft.id, themes = state.themes + draft)
    }

    override suspend fun resetTheme(id: String, revision: Long) = update(revision) { state ->
        val original = ThemePresets.installed.find { it.id == id } ?: return@update null
        state.copy(themes = state.themes.map { if (it.id == id) original else it })
    }

    override suspend fun deleteCustom(id: String, revision: Long) = update(revision) { state ->
        val item = state.themes.find { it.id == id && !ThemePresets.isBuiltIn(it.id) } ?: return@update null
        state.copy(
            activeThemeId = if (state.activeThemeId == id) item.basePresetId else state.activeThemeId,
            themes = state.themes - item
        )
    }
}

class FakeThemeRepository(initial: ThemeState = ThemePresets.defaults) : BaseThemeRepository() {
    private val flow = MutableStateFlow<ThemeLoad>(ThemeLoad.Loaded(ThemeResult.Ready(initial)))
    private val mutex = Mutex()
    private var current = initial
    var failNextWrite = false
    override fun observe(): Flow<ThemeLoad> = flow
    override suspend fun transaction(change: (ThemeState) -> ThemeResult) = mutex.withLock {
        if (failNextWrite) {
            failNextWrite = false
            return@withLock ThemeResult.Error(ThemeError.STORAGE)
        }
        change(current).also {
            if (it is ThemeResult.Ready) {
                current = it.state
                flow.value = ThemeLoad.Loaded(it)
            }
        }
    }
}
