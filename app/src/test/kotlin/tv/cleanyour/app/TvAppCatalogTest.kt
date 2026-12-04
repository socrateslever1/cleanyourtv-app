package tv.cleanyour.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvAppCatalogTest {
    @Test fun sourcesUseHttpsAndNamesAreUnique() {
        assertTrue(TvAppCatalog.entries.all { it.source.startsWith("https://") })
        assertEquals(TvAppCatalog.entries.size, TvAppCatalog.entries.map { it.name }.distinct().size)
    }

    @Test fun nativeAbiDetectionRejectsNonLibraryPaths() {
        assertEquals("arm64-v8a", TvApkSideload.nativeAbi("lib/arm64-v8a/libvideo.so"))
        assertNull(TvApkSideload.nativeAbi("assets/lib/arm64-v8a/libvideo.so"))
        assertNull(TvApkSideload.nativeAbi("lib/unknown/libvideo.so"))
    }

    @Test fun handlesLegacyAndModernAbiLists() {
        val abis = TvApkSideload.deviceAbis("arm64-v8a,armeabi-v7a", "armeabi-v7a", "")
        assertEquals(setOf("arm64-v8a", "armeabi-v7a"), abis)
        assertEquals(true, TvApkSideload.compatible(setOf("armeabi-v7a"), abis))
        assertEquals(false, TvApkSideload.compatible(setOf("x86"), abis))
        assertNull(TvApkSideload.compatible(setOf("x86"), emptySet()))
        assertEquals(true, TvApkSideload.compatible(emptySet(), emptySet()))
    }
}
