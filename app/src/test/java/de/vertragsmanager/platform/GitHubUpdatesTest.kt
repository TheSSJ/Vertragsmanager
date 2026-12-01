package de.vertragsmanager.platform

import org.junit.Assert.*
import org.junit.Test

class GitHubUpdatesTest {
    @Test fun comparesVersionComponentsNumerically() {
        assertTrue(GitHubUpdates.isNewer("v1.10", "1.9"))
        assertTrue(GitHubUpdates.isNewer("v1.1.2", "1.1"))
        assertFalse(GitHubUpdates.isNewer("v1.0", "1.1"))
        assertFalse(GitHubUpdates.isNewer("v1.1.0", "1.1"))
    }

    @Test fun rejectsInvalidTagsAndKeepsLinksOnTheProject() {
        assertThrows(IllegalArgumentException::class.java) {
            GitHubUpdates.isNewer("v1.2-beta", "1.1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GitHubUpdates.releaseUrl("../../other-project")
        }
        assertEquals("https://github.com/TheSSJ/Vertragsmanager/releases/tag/v1.2",
            GitHubUpdates.releaseUrl("v1.2"))
    }
}
