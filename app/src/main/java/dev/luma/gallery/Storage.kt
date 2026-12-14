package dev.luma.gallery

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton

@HiltAndroidApp
class Luma : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: Context) = ImageLoader.Builder(context)
        .components { add(VideoFrameDecoder.Factory()) }.build()
}

@Entity
data class Album(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity
data class Tag(@PrimaryKey val key: String, val favorite: Boolean = false,
               val hidden: Boolean = false, val album: Long? = null)

@Dao
abstract class Catalog {
    @Query("SELECT * FROM Album ORDER BY name COLLATE NOCASE")
    abstract fun albums(): Flow<List<Album>>
    @Query("SELECT * FROM Tag")
    abstract fun tags(): Flow<List<Tag>>
    @Insert abstract suspend fun add(album: Album): Long
    @Update abstract suspend fun rename(album: Album)
    @Delete protected abstract suspend fun remove(album: Album)
    @Query("UPDATE Tag SET album = NULL WHERE album = :id")
    protected abstract suspend fun detach(id: Long)
    @Transaction open suspend fun deleteAlbum(album: Album) {
        detach(album.id)
        remove(album)
    }
    @Query("SELECT * FROM Tag WHERE `key` = :key")
    protected abstract suspend fun find(key: String): Tag?
    @Upsert protected abstract suspend fun save(tag: Tag)
    @Delete protected abstract suspend fun removeTag(tag: Tag)
    @Transaction open suspend fun restored(old: String, new: String) {
        val tag = find(old) ?: return
        if (old != new) removeTag(tag)
        save(tag.copy(key = new,hidden = false))
    }
    @Transaction open suspend fun change(keys: List<String>, action: String, album: Long?) {
        for (key in keys) {
            val tag = find(key) ?: Tag(key)
            save(when (action) {
                "favorite" -> tag.copy(favorite = !tag.favorite)
                "show" -> tag.copy(hidden = false)
                "move" -> tag.copy(album = album)
                else -> error("Unknown action")
            })
        }
    }
}

@Database(entities = [Album::class, Tag::class], version = 1)
abstract class LibraryDb : RoomDatabase() { abstract fun catalog(): Catalog }

@Module @InstallIn(SingletonComponent::class)
object StorageModule {
    @Provides @Singleton fun catalog(@ApplicationContext context: Context): Catalog =
        Room.databaseBuilder(context, LibraryDb::class.java, "library.db").build().catalog()
}

private val Context.settings by preferencesDataStore("settings")
data class Options(val theme: Int = 0, val columns: Int = 0, val gap: Int = 2,
                   val sort: Int = 0, val autoplay: Boolean = false, val hidden: Boolean = true)

class Preferences @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.settings
    val options = store.data.catch {
        if (it is java.io.IOException) emit(emptyPreferences()) else throw it
    }.map { p ->
        fun value(key: String, default: Int = 0) = p[intPreferencesKey(key)] ?: default
        Options(value("theme"), value("columns"), value("gap",2), value("sort"),
            value("auto") == 1, value("hidden",1) == 1)
    }
    suspend fun set(key: String, value: Int) {
        store.edit { it[intPreferencesKey(key)] = value }
    }
}
