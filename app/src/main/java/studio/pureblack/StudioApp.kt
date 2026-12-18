package studio.pureblack

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import studio.pureblack.library.*
import studio.pureblack.playback.OutputState

val Context.settings by preferencesDataStore("studio")
class StudioApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Language.load(this)
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db by lazy { Room.databaseBuilder(this, StudioDb::class.java, "collection.db").addMigrations(StudioDb.FROM_1, StudioDb.FROM_2, StudioDb.FROM_3, StudioDb.FROM_4).build() }
    val dao by lazy { db.catalog() }
    val art by lazy { Artwork(this) }
    val library by lazy { Library(this, dao, art, scope) }
    val output = MutableStateFlow(OutputState())
    val ready = MutableStateFlow(false)
}

