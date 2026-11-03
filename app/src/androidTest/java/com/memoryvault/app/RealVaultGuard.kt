package com.memoryvault.app

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue

/**
 * A few device tests work in the folder where the real vault lives (its safety copies "pre-migration" and "pre-rekey",
 * the recovery database, the recovery flag) or open the real vault (HealthCheckTest). They are skipped unless the run says
 * that the vault was exported first:
 *
 *   adb shell am instrument -w -e vaultExported yes -e class ... com.memoryvault.app.test/androidx.test.runner.AndroidJUnitRunner
 *
 * Pass it only after Settings -> Export vault has been done and confirmed (docs/review-fixes/PROGRESS.md, "Rule: the real vault").
 * The quality tests (QualityHarness) do not need it: their database exists only in memory.
 */
object RealVaultGuard {
    fun allowed(): Boolean = InstrumentationRegistry.getArguments().getString("vaultExported") == "yes"

    /** Skips the test (and, through [allowed], its clean-up) unless the vault was exported first. */
    fun require() = assumeTrue(
        "touches the folder of the real vault: export it first (Settings -> Export vault), then pass -e vaultExported yes",
        allowed(),
    )
}
