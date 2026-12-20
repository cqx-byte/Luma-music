package music.luma.theme

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import music.luma.themeui.ThemeController
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun editorUsesCommittedSelectionBeforeCollectorCatchesUp() = runBlocking {
        val storeJob = SupervisorJob()
        try {
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + storeJob)) {
                File(temp.root, "editor.preferences_pb")
            }
            val quality = stringPreferencesKey("quality")
            val offset = stringPreferencesKey("offset")
            val active = stringPreferencesKey("active")
            store.edit { it[quality] = "320k"; it[offset] = "200"; it[active] = "original" }
            val repo = ThemeStore(store)
            val controller = ThemeController(RuntimeEnvironment.getApplication(), this, repo)
            val before = ThemeLoad.Loaded(repo.load())
            controller.accept(before)
            // Intentionally don't collect the flow yet. The editor needs the committed revision now.
            controller.selectTheme("vinyl") { controller.startPlayerEdit() }
            coroutineContext.job.children.toList().joinAll()
            controller.accept(before)
            assertEquals(1L, controller.playerEditRevision)
            val draft = requireNotNull(controller.playerDraft)
            assertEquals("vinyl", draft.id)
            controller.updatePlayerDraft(draft.copy(style = draft.style.copy(backgroundId = "aurora")))
            controller.openSaveAs()
            controller.confirmSaveAs("夜间黑胶")
            coroutineContext.job.children.toList().joinAll()
            val saved = ThemeStore(store).load().ready()
            assertEquals(saved, controller.savedState)
            assertEquals("夜间黑胶", saved.active.name)
            assertEquals("aurora", saved.active.style.backgroundId)
            assertEquals("vinyl", saved.active.style.coverId)
            assertEquals(draft, saved.themes.single { it.id == "vinyl" })
            controller.startPlayerEdit()
            controller.updatePlayerDraft(saved.active.copy(colorMode = ColorMode.FIXED))
            controller.discardPlayerEdit()
            assertEquals(saved, repo.load().ready())
            controller.deleteCustom(saved.activeThemeId)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(draft, controller.activeProfile)
            val prefs = store.data.first()
            assertEquals("320k", prefs[quality])
            assertEquals("200", prefs[offset])
            assertEquals("original", prefs[active])
        } finally {
            storeJob.cancelAndJoin()
        }
    }

    @Test fun failedSelectionStaysOnPageAndFailedSaveKeepsDraftForRetry() = runBlocking {
        val repo = FakeThemeRepository()
        val controller = ThemeController(RuntimeEnvironment.getApplication(), this, repo)
        controller.accept(ThemeLoad.Loaded(repo.load()))
        repo.failNextWrite = true
        controller.selectTheme("aurora") { fail("must not open the wrong theme") }
        yield()
        assertEquals("sakura", controller.activeProfile.id)
        assertEquals(ThemeError.STORAGE, controller.actionError)
        val layout = controller.homeLayout.reversed()
        controller.startHomeEdit()
        controller.updateHomeDraft(layout)
        repo.failNextWrite = true
        controller.saveHomeDraft { fail("must keep editor open") }
        yield()
        assertEquals(layout, controller.homeDraft)
        assertEquals(ThemeError.STORAGE, controller.actionError)
        var closed = false
        controller.saveHomeDraft { closed = true }
        yield()
        assertTrue(closed)
        assertNull(controller.homeDraft)
        assertEquals(layout, repo.load().ready().homeLayout)
    }

    @Test fun realStoreRestartsAndProtectsOtherSettings() = runBlocking {
        val path = File(temp.root, "luma.preferences_pb")
        val source = stringPreferencesKey("active")
        val theme = stringPreferencesKey("appearance.themes")
        suspend fun session(block: suspend (DataStore<Preferences>) -> Unit) {
            val job = SupervisorJob()
            try {
                block(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { path })
            } finally {
                job.cancelAndJoin()
            }
        }
        var saved: ThemeState? = null
        session { store ->
            store.edit { it[source] = "original" }
            val repo = ThemeStore(store)
            assertEquals(ThemeLoad.Loading, repo.observe().first())
            assertEquals(null, store.data.first()[theme])
            saved = exerciseRepository(repo)
            assertEquals("original", store.data.first()[source])
        }
        session { store ->
            val repo = ThemeStore(store)
            assertEquals(saved, repo.load().ready())
            assertEquals("original", store.data.first()[source])
            val before = repo.load().ready()
            val edits = List(2) { async(Dispatchers.Default) {
                ThemeStore(store).saveAs(before.active, "新主题$it", before.revision)
            } }.awaitAll()
            assertEquals(1, edits.count { it is ThemeResult.Ready })
            assertEquals(1, edits.count { it == ThemeResult.Error(ThemeError.CONFLICT) })
            assertEquals(before.revision + 1, repo.load().ready().revision)
            for ((value, reason) in listOf("{broken" to ThemeError.CORRUPT,
                """{"version":2}""" to ThemeError.UNSUPPORTED_VERSION)) {
                store.edit { it[theme] = value }
                assertEquals(ThemeResult.Error(reason), repo.load())
                assertEquals(ThemeResult.Error(reason), repo.select("sakura"))
                assertEquals(value, store.data.first()[theme])
            }
        }
    }

    @Test fun missingModulesAndUnknownSelectionRecover() {
        val raw = ThemeCodec.write(ThemePresets.defaults.copy(
            activeThemeId = "missing", homeLayout = listOf(Module("similar"), Module("similar"))
        ))
        val state = ThemeCodec.read(raw).ready()
        assertEquals("sakura", state.activeThemeId)
        assertEquals(listOf("similar", "recommendations", "playlists"), state.homeLayout.map { it.id })
    }
}
