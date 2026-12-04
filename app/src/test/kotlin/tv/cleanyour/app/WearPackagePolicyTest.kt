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

    // Regression cases taken from a real Galaxy Watch 7 (SM-L315F, Wear OS), where these
    // were listed by `pm list packages -3` and were wrongly classified as USER_REMOVABLE.
    @Test fun knoxPackagesAreProtected() {
        assertEquals(Category.PROTECTED, cat("com.sds.emm.cloud.knox.samsung", false))
        assertEquals(Category.PROTECTED, cat("com.samsung.android.knox.containercore", true))
        assertEquals(Category.PROTECTED, cat("com.samsung.knox.securefolder", false))
    }

    @Test fun walletAndFindMyDeviceAreProtected() {
        assertEquals(Category.PROTECTED, cat("com.google.android.apps.walletnfcrel", false))
        assertEquals(Category.PROTECTED, cat("com.google.android.apps.adm", false))
        assertEquals(Category.PROTECTED, cat("com.samsung.android.watch.findmywatch", true))
    }

    @Test fun newProtectionsStillMatchWholeSegmentsOnly() {
        assertEquals(Category.USER_REMOVABLE, cat("com.sds.emmx.notes", false))
        assertEquals(Category.USER_REMOVABLE, cat("com.google.android.apps.admin", false))
        assertEquals(Category.USER_REMOVABLE, cat("com.samsung.knoxlike.app", false))
    }

    @Test fun realWatchUserAppsStayRemovableExceptTheCriticalOnes() {
        val removable = listOf(
            "com.whatsapp", "com.spotify.music", "com.google.android.gm", "com.google.android.keep",
            "com.microsoft.office.outlook", "com.samsung.android.oneconnect",
            "com.samsung.android.watch.watchface.heritageclassic", "com.sec.android.app.sbrowser",
            "com.samsung.sree", "net.kusik.wristchess",
        )
        removable.forEach { assertEquals(it, Category.USER_REMOVABLE, cat(it, false)) }
        // Broad Samsung prefix keeps these two protected. Conservative on purpose.
        assertEquals(Category.PROTECTED, cat("com.samsung.android.wear.calculator", false))
        assertEquals(Category.PROTECTED, cat("com.samsung.android.wear.voicerecorder", false))
    }

    @Test fun invalidNamesAreProtected() {
        assertEquals(Category.PROTECTED, cat("", false))
        assertEquals(Category.PROTECTED, cat("rm -rf /", false))
        assertEquals(Category.PROTECTED, cat("com.x;reboot", false))
    }
}
