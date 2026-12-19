package dev.hasali.cronus.index

import org.fdroid.CompatibilityChecker
import org.fdroid.index.v2.PackageManifest

/** Accepts only versions that declare themselves as watch apps and pass the [delegate]. */
class WatchAppChecker(private val delegate: CompatibilityChecker) : CompatibilityChecker {
    override fun isCompatible(manifest: PackageManifest): Boolean =
        WATCH_FEATURE in manifest.featureNames.orEmpty() && delegate.isCompatible(manifest)
}

private const val WATCH_FEATURE = "android.hardware.type.watch"
