package dev.luma.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class Library(
    val media: List<Media> = emptyList(), val albums: List<Album> = emptyList(),
    val tags: Map<String,Tag> = emptyMap(), val loading: Boolean = true, val error: String? = null
) {
    val visible = media.filter { !it.trashed && tags[it.key]?.hidden != true }
    val trash = media.filter { it.trashed }
    val legacyHidden = media.filter { !it.trashed && tags[it.key]?.hidden == true }
    val folders = visible.groupBy { it.folder }
    val custom = visible.groupBy { tags[it.key]?.album }
    fun select(filter: String, search: String): List<Media> = when {
        filter == "Trash" -> trash
        filter == "Hidden" -> emptyList() // Never reopen the pre-vault route from saved state.
        filter == "Favorites" -> visible.filter { tags[it.key]?.favorite == true }
        filter == "Videos" -> visible.filter { it.video }
        filter == "Large files" -> visible.filter { it.bytes >= 50L*1024*1024 }.sortedByDescending { it.bytes }
        filter == "Search" -> visible.filter {
            it.name.contains(search,true) || it.folder.contains(search,true) || it.day.toString().contains(search)
        }
        filter.startsWith("folder/") -> folders[filter.removePrefix("folder/")].orEmpty()
        filter.startsWith("album/") -> custom[filter.substringAfter('/').toLong()].orEmpty()
        else -> visible
    }
}

sealed interface RowItem {
    data class Header(val label: String): RowItem
    data class Tile(val index: Int, val media: Media): RowItem
}

class Timeline(val items: List<Media> = emptyList(), val groups: List<List<Media>> = emptyList(),
               val sizeOrder: Boolean = false) {
    // Store just section offsets. Paging creates tiles only for the requested window.
    private val headers = sortedMapOf<Int,String>().apply {
        if (groups.isNotEmpty()) {
            var offset = 0
            groups.forEachIndexed { index, group ->
                put(offset,"Match ${index+1}  ·  ${group.size} copies")
                offset += group.size+1
            }
        } else if (!sizeOrder) {
            val format = DateTimeFormatter.ofPattern("MMMM d, yyyy")
            var previous: java.time.LocalDate? = null
            items.forEachIndexed { index, media ->
                val day = media.day
                if (day != previous) put(index+size,day.format(format))
                previous = day
            }
        }
    }
    private val positions = headers.keys.toIntArray()
    private val rows = object : AbstractList<RowItem>() {
        override val size = items.size + positions.size
        override fun get(index: Int): RowItem {
            val section = positions.binarySearch(index)
            if (section >= 0) return RowItem.Header(headers.getValue(index))
            val item = index + section + 1
            return RowItem.Tile(item,items[item])
        }
    }
    val pages = Pager(PagingConfig(pageSize = 90, enablePlaceholders = false, maxSize = 450)) {
        TimelineSource(rows)
    }.flow
}

class TimelineSource(private val rows: List<RowItem>): PagingSource<Int, RowItem>() {
    override fun getRefreshKey(state: PagingState<Int,RowItem>): Int? {
        val page = state.anchorPosition?.let { state.closestPageToPosition(it) } ?: return null
        return page.prevKey ?: 0
    }
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int,RowItem> {
        val end = if (params is LoadParams.Prepend) params.key else
            minOf(rows.size, (params.key ?: 0) + params.loadSize)
        val start = if (params is LoadParams.Prepend) maxOf(0,end-params.loadSize) else params.key ?: 0
        return LoadResult.Page(rows.subList(start,end).toList(), start.takeIf { it > 0 }, end.takeIf { it < rows.size })
    }
}

@HiltViewModel
class GalleryModel @Inject constructor(
    private val repository: MediaRepository, private val db: Catalog, private val preferences: Preferences
): ViewModel() {
    val messages = Channel<String>(Channel.BUFFERED)
    val options = preferences.options.stateIn(viewModelScope, SharingStarted.Eagerly, Options())
    private val access = MutableStateFlow(false)
    @OptIn(ExperimentalCoroutinesApi::class)
    val library = combine(access.flatMapLatest { allowed ->
        if (allowed) repository.library else flowOf(Result.success(emptyList()))
    }, db.albums(), db.tags(), options.map { it.sort }.distinctUntilChanged()) { result, albums, tags, sort ->
        val list = result.getOrDefault(emptyList())
        Library(if (sort == 0) list.sortedByDescending { it.time } else list.sortedBy { it.time },
            albums, tags.associateBy { it.key }, false, result.exceptionOrNull()?.localizedMessage)
    }.catch { emit(Library(loading=false,error=it.localizedMessage ?: "Library unavailable")) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Library())

    fun setMediaAccess(allowed: Boolean) {
        access.value = allowed
        if (allowed) refresh()
    }
    fun refresh() = repository.reload()
    fun report(message: String) { messages.trySend(message) }
    private fun write(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() } catch (e: Exception) {
                ensureActive()
                report(e.localizedMessage ?: "Could not save changes")
            }
        }
    }
    fun setting(key: String, value: Int) = write { preferences.set(key,value) }
    fun change(list: List<Media>, action: String, album: Long? = null) = write {
        db.change(list.map { it.key },action,album)
    }
    fun save(album: Album, items: List<Media>) = write {
        if (album.id == 0L) {
            val id = db.add(album)
            if (items.isNotEmpty()) db.change(items.map { it.key },"move",id)
        } else db.rename(album)
    }
    fun remove(album: Album) = write { db.deleteAlbum(album) }
    suspend fun timeline(lib: Library, filter: String, query: String, progress: (String)->Unit) =
        withContext(Dispatchers.Default) {
            if (filter == "Duplicates") {
                val groups = repository.duplicates(lib.visible) { i,n -> progress("Comparing $i of $n files") }
                Timeline(groups.flatten(),groups)
            } else Timeline(lib.select(filter,query.trim()),sizeOrder = filter == "Large files")
        }
}
