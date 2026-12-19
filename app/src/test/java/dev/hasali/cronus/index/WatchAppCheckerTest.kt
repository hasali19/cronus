package dev.hasali.cronus.index

import org.fdroid.index.v2.FeatureV2
import org.fdroid.index.v2.ManifestV2
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchAppCheckerTest {
    private val watchApp = manifest("android.hardware.type.watch", "android.hardware.wifi")

    @Test
    fun `accepts compatible watch apps`() {
        assertTrue(WatchAppChecker { true }.isCompatible(watchApp))
    }

    @Test
    fun `rejects apps that don't declare the watch feature`() {
        assertFalse(WatchAppChecker { true }.isCompatible(manifest()))
        assertFalse(WatchAppChecker { true }.isCompatible(manifest("android.hardware.wifi")))
    }

    @Test
    fun `rejects watch apps that are incompatible with the device`() {
        assertFalse(WatchAppChecker { false }.isCompatible(watchApp))
    }

    private fun manifest(vararg features: String) =
        ManifestV2(versionName = "1", versionCode = 1, features = features.map { FeatureV2(it) })
}
