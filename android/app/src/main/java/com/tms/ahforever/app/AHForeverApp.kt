package com.tms.ahforever.app

import android.app.Application
import android.content.Context
import com.tms.ahforever.data.FarmFeedCache
import com.tms.ahforever.data.DataLoader
import com.tms.ahforever.data.KeyValueStore
import com.tms.ahforever.data.RecipeCache
import com.tms.ahforever.data.WebRecipeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** Holds the one model shared by the screens and by the background price check. */
class AHForeverApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var notifier: PhoneAlertNotifier
        private set
    private var created: AppModel? = null
    private var createdMembership: Membership? = null

    /** The model, made on first use. The background price check gets one with no debug switches. */
    val model: AppModel get() = model(DebugFlags())

    override fun onCreate() {
        super.onCreate()
        notifier = PhoneAlertNotifier(this)
    }

    fun model(flags: DebugFlags): AppModel = created ?: run {
        val store = PreferencesStore(this)
        val model = AppModel(
            loader = makeLoader(flags),
            store = store,
            notifier = notifier,
            ai = if (flags.fakeAI) ScriptedAIEngine() else null,
            farmSource = FirestoreFarmSource.make(this),
            farmCache = FarmFeedCache(File(noBackupFilesDir, "FarmFeed.json")),
            recipeSource = WebRecipeSource(),
            recipeCache = RecipeCache(File(noBackupFilesDir, "Recipes.json")),
            scope = scope,
            flags = flags,
        )
        created = model
        if (!flags.fakeAI) {
            // Finding out what the phone can run takes a moment, so the AI features appear once it's known.
            scope.launch {
                val setup = runCatching { PhoneAIEngine.setUp(this@AHForeverApp, model.cloudPermission) }.getOrNull() ?: return@launch
                model.ai = setup.engine
                model.modelDownload = setup.download
            }
        }
        model
    }

    fun membership(flags: DebugFlags): Membership = createdMembership ?: Membership(this, scope, flags.fakeStore).also { createdMembership = it }

    /**
     * Saved copies of the data go where Android doesn't clear them to free space and leaves them out of backups,
     * since they can always be downloaded again. Debug builds can read another copy of the data, with a separate
     * folder so it never mixes with the live data.
     */
    private fun makeLoader(flags: DebugFlags): DataLoader {
        val other = flags.dataBaseURL ?: return DataLoader(cacheDirectory = File(noBackupFilesDir, "AuctionData"))
        val host = runCatching { java.net.URI(other).host }.getOrNull() ?: "debug"
        return DataLoader(baseURL = other, cacheDirectory = File(noBackupFilesDir, "AuctionData-$host"))
    }
}

/** The app's saved settings and lists, kept in the phone's preferences. */
class PreferencesStore(context: Context) : KeyValueStore {
    private val preferences = context.getSharedPreferences("ahforever", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = preferences.getString(key, null)

    override fun putString(key: String, value: String?) {
        preferences.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}
