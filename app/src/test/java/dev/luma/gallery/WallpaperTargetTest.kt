package dev.luma.gallery

import android.app.WallpaperManager
import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperTargetTest {
    @Test fun eachOptionTargetsOnlyTheRequestedScreens() {
        assertEquals(WallpaperManager.FLAG_SYSTEM, WallpaperTarget.HOME.flags)
        assertEquals(WallpaperManager.FLAG_LOCK, WallpaperTarget.LOCK.flags)
        assertEquals(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK, WallpaperTarget.BOTH.flags)
    }
}
