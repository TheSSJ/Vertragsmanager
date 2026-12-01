package de.vertragsmanager.platform

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test

class GitHubUpdatesDeviceTest {
    @Test fun readsThePublicReleaseWithoutCredentials() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("checkGitHubLive") == "true")

        val tag = checkNotNull(GitHubUpdates.newerRelease("0.0"))
        assertEquals("https://github.com/TheSSJ/Vertragsmanager/releases/tag/$tag", GitHubUpdates.releaseUrl(tag))
        assertFalse(GitHubUpdates.isNewer(tag, tag))
    }
}
