package tv.cleanyour.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WearInventorySnapshotTest {
    @Test fun acceptsEmptyThirdPartyButRequiresSystemList() {
        assertEquals(1, WearInventorySnapshot.parse("", "package:com.android.settings")?.entries?.size)
        assertNull(WearInventorySnapshot.parse("", ""))
    }

    @Test fun rejectsMalformedOrOversizedOutput() {
        assertNull(WearInventorySnapshot.parse("permission denied", "package:com.android.settings"))
        assertNull(WearInventorySnapshot.parse("", "package:com.android.settings\nerror"))
        assertNull(WearInventorySnapshot.parse("x".repeat(WearInventorySnapshot.MAX_BYTES + 1), "package:com.android.settings"))
    }
}
