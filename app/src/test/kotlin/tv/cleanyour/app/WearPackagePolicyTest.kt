package tv.cleanyour.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.cleanyour.app.WearPackagePolicy.Category
import tv.cleanyour.app.WearPackagePolicy.Package

class WearPackagePolicyTest {
    private fun cat(name: String, system: Boolean) = WearPackagePolicy.classify(Package(name, system)).category

    @Test fun protectsSafetyCriticalPackagesEvenWhenUserInstalled() {
        assertEquals(Category.PROTECTED, cat("com.google.android.gms", false))
        assertEquals(Category.PROTECTED, cat("com.google.android.gms.wearable", true))
        assertEquals(Category.PROTECTED, cat("com.samsung.android.service.health", false))
        assertEquals(Category.PROTECTED, cat("com.android.bluetooth", true))
    }

    @Test fun protectionMatchesWholeSegmentsOnly() {
        // "com.android.phonebook" must not be caught by the "com.android.phone" prefix.
        assertEquals(Category.SYSTEM_REVIEW_ONLY, cat("com.android.phonebook", true))
    }

    @Test fun unknownSystemPackagesAreReviewOnly() {
        assertEquals(Category.SYSTEM_REVIEW_ONLY, cat("com.samsung.android.wallpaper", true))
    }

    @Test fun userInstalledAppsAreRemovableOnlyWhenNotProtected() {
        val verdict = WearPackagePolicy.classify(Package("com.example.watchface", false))
        assertEquals(Category.USER_REMOVABLE, verdict.category)
        assertTrue(WearPackagePolicy.removable(verdict))
        assertFalse(WearPackagePolicy.reversibleAllowed(verdict))
    }

    @Test fun systemPackagesAreNeverRemovableInThisSlice() {
        val verdict = WearPackagePolicy.classify(Package("com.samsung.android.wallpaper", true))
        assertFalse(WearPackagePolicy.removable(verdict))
    }

    @Test fun invalidNamesAreProtected() {
        assertEquals(Category.PROTECTED, cat("", false))
        assertEquals(Category.PROTECTED, cat("rm -rf /", false))
        assertEquals(Category.PROTECTED, cat("com.x;reboot", false))
    }
}
