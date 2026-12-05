package tv.cleanyour.core.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TvInteractiveCommandsTest {
    @Test fun commandsRejectInjectionAndUnexpectedValues() {
        assertEquals("monkey -p com.example.app -c android.intent.category.LAUNCHER 1",
            TvInteractiveCommands.launchLine("com.example.app"))
        assertEquals("input text 'abc%s123'", TvInteractiveCommands.textLine("abc%s123"))
        assertEquals("input keyevent 3", TvInteractiveCommands.keyLine(3))
        assertEquals("input tap 0 8191", TvInteractiveCommands.tapLine(0,8191))
        for (bad in listOf("com.example;id", "com.example\n", "com.example app", "com.example'")) {
            assertFailsWith<IllegalArgumentException> { TvInteractiveCommands.launchLine(bad) }
        }
        for (bad in listOf("a;id", "a' b", "a%s%q", "", "x".repeat(161))) {
            assertFailsWith<IllegalArgumentException> { TvInteractiveCommands.textLine(bad) }
        }
        assertFailsWith<IllegalArgumentException> { TvInteractiveCommands.keyLine(26) }
        assertFailsWith<IllegalArgumentException> { TvInteractiveCommands.tapLine(-1,0) }
        assertFailsWith<IllegalArgumentException> { TvInteractiveCommands.mirrorLine("a;id") }
    }

    @Test fun exactTvFeatureRequiredAndWatchAlwaysRejected() {
        assertTrue(TvInteractiveCommands.isTvFeatures("feature:android.software.leanback"))
        assertTrue(TvInteractiveCommands.isTvFeatures("feature:android.hardware.type.television"))
        assertFalse(TvInteractiveCommands.isTvFeatures("feature:android.software.leanback.foo"))
        assertFalse(TvInteractiveCommands.isTvFeatures("feature:android.software.leanback\nfeature:android.hardware.type.watch"))
        assertFalse(TvInteractiveCommands.isTvFeatures(""))
    }
}
