package dev.luma.gallery

import androidx.paging.PagingSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    private val photo = Media("a","One.jpg","DCIM/Camera/","image/jpeg",1000,30,0,false,0,80,60)
    private val video = photo.copy(key="b",name="clip.mp4",mime="video/mp4",bytes=52428800)
    private val hidden = photo.copy(key="c")
    private val trash = photo.copy(key="d",trashed=true)
    private val library = Library(listOf(photo,video,hidden,trash),
        tags = mapOf("a" to Tag("a",favorite=true,album=7),"c" to Tag("c",hidden=true,favorite=true)))

    @Test fun visibility() {
        assertEquals(listOf(photo,video), library.visible)
        assertEquals(listOf(photo,video), library.select("folder/DCIM/Camera/",""))
        assertEquals(listOf(photo),library.select("Favorites",""))
        assertEquals(listOf(hidden),library.legacyHidden)
        assertTrue(library.select("Hidden","").isEmpty())
        assertEquals(listOf(trash),library.select("Trash",""))
        assertEquals(listOf(photo),library.select("album/7",""))
    }

    @Test fun filters() {
        assertEquals(listOf(video),library.select("Large files",""))
        assertEquals(listOf(video),library.select("Videos",""))
        assertEquals(listOf(video),library.select("Search","CLIP"))
        assertEquals(listOf(photo,video),library.select("Search","camera"))
    }

    @Test fun durationLabels() {
        assertEquals("0:00",duration(-1))
        assertEquals("1:15",duration(75999))
        assertEquals("1:01:01",duration(3661000))
    }

    @Test fun pageBoundaries() = runBlocking {
        val rows = List(201) { RowItem.Header(it.toString()) }
        val source = TimelineSource(rows)
        val first = source.load(PagingSource.LoadParams.Refresh(null,90,false)) as PagingSource.LoadResult.Page
        val middle = source.load(PagingSource.LoadParams.Append(first.nextKey!!,90,false)) as PagingSource.LoadResult.Page
        val last = source.load(PagingSource.LoadParams.Append(middle.nextKey!!,90,false)) as PagingSource.LoadResult.Page
        val prior = source.load(PagingSource.LoadParams.Prepend(last.prevKey!!,90,false)) as PagingSource.LoadResult.Page
        assertEquals(middle.data,prior.data)
        assertEquals(rows,first.data+middle.data+last.data)
        assertNull(first.prevKey)
        assertNull(last.nextKey)
    }
}
