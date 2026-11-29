package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineSaveTest {
    private val priv = "/data/user/0/dfast.app/files/offline"
    @Test fun aSongSavedAloneHasNoFolder() {
        assertNull(OfflineSave.folderOf(priv, "$priv/audio/a.m4a"))
        assertNull(OfflineSave.folderOf(priv, "$priv/video/a.mp4"))
    }
    @Test fun aPlaylistSaveUsesItsFolderForMusicAndVideo() {
        assertEquals("Chill", OfflineSave.folderOf(priv, "$priv/audio/Chill/a.m4a"))
        assertEquals("رحلات", OfflineSave.folderOf(priv, "$priv/video/رحلات/a.mp4"))
    }
    @Test fun deeperOrForeignPathsAreNotFolders() {
        assertNull(OfflineSave.folderOf(priv, "$priv/audio/Chill/sub/a.m4a"))
        assertNull(OfflineSave.folderOf(priv, "/storage/emulated/0/Download/a.m4a"))
        assertNull(OfflineSave.folderOf(priv, "$priv/other/Chill/a.m4a"))
        assertNull(OfflineSave.folderOf(priv, "a.m4a"))
    }
}
