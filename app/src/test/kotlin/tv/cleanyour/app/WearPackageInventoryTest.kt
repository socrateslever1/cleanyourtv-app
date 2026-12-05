package tv.cleanyour.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.cleanyour.app.WearPackagePolicy.Category

class WearPackageInventoryTest {
    private val thirdParty = """
        package:/data/app/~~abc==/com.example.watchface-1/base.apk=com.example.watchface
        package:/data/app/~~def==/com.example.tracker-2/base.apk=com.example.tracker
        garbage line
        package:/data/app/x/bad.apk=rm -rf
    """.trimIndent()

    private val system = """
        package:com.google.android.gms
        package:com.samsung.android.service.health
        package:com.samsung.android.wallpaper
        package:com.google.android.gms
    """.trimIndent()

    @Test fun parsesThirdPartyAndDropsInvalidNames() {
        val names = WearPackageInventory.parseThirdParty(thirdParty).map { it.name }
        assertEquals(listOf("com.example.watchface", "com.example.tracker"), names)
    }

    @Test fun parsesSystemAndDeduplicates() {
        val names = WearPackageInventory.parseSystem(system).map { it.name }
        assertEquals(3, names.size)
    }

    @Test fun inventoryPutsUserRemovableFirst() {
        val entries = WearPackageInventory.inventory(thirdParty, system)
        assertEquals(Category.USER_REMOVABLE, entries.first().verdict.category)
        assertEquals(Category.PROTECTED, entries.last().verdict.category)
    }

    @Test fun systemClassificationWinsWhenSourcesDisagree() {
        val entries = WearPackageInventory.inventory(
            "package:/data/app/base.apk=com.example.overlap",
            "package:com.example.overlap")
        assertEquals(1, entries.size)
        assertEquals(Category.SYSTEM_REVIEW_ONLY, entries.single().verdict.category)
        assertNull(WearPackageInventory.uninstallCommand(entries.single()))
    }

    @Test fun forgedVerdictCannotRemoveProtectedOrSystemPackage() {
        val forged = WearPackagePolicy.Verdict(Category.USER_REMOVABLE, "test")
        for (pkg in listOf(
            WearPackagePolicy.Package("com.google.android.gms", false),
            WearPackagePolicy.Package("com.example.system", true),
            WearPackagePolicy.Package("com.example;invalid", false)
        )) {
            assertNull(WearPackageInventory.uninstallCommand(WearPackageInventory.Entry(pkg, forged)))
        }
    }

    @Test fun uninstallCommandOnlyForUserRemovable() {
        val entries = WearPackageInventory.inventory(thirdParty, system)
        val removable = entries.filter { it.verdict.category == Category.USER_REMOVABLE }
        assertEquals("pm uninstall --user 0 com.example.watchface",
            WearPackageInventory.uninstallCommand(removable.first { it.pkg.name == "com.example.watchface" }))
        val protected = entries.first { it.pkg.name == "com.google.android.gms" }
        assertNull(WearPackageInventory.uninstallCommand(protected))
        val reviewOnly = entries.first { it.pkg.name == "com.samsung.android.wallpaper" }
        assertNull(WearPackageInventory.uninstallCommand(reviewOnly))
    }
}
