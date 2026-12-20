package com.hyo.memo.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubUpdaterTest {

    @Test
    fun newerTagsWin() {
        assertTrue(GithubUpdater.isNewerVersion("v2.0.2", "2.0.1"))
        assertTrue(GithubUpdater.isNewerVersion("2.1.0", "2.0.1"))
        assertTrue(GithubUpdater.isNewerVersion("v2.0.10", "2.0.9"))
        assertTrue(GithubUpdater.isNewerVersion("3", "2.0.1"))
    }

    @Test
    fun sameOrOlderDoesNotWin() {
        assertFalse(GithubUpdater.isNewerVersion("v2.0.1", "2.0.1"))
        assertFalse(GithubUpdater.isNewerVersion("v2.0.0", "2.0.1"))
        assertFalse(GithubUpdater.isNewerVersion("v1.9.9", "2.0.1"))
        assertFalse(GithubUpdater.isNewerVersion("2.0.1", "2.0.1"))
    }

    @Test
    fun suffixesAreIgnoredForCoreVersion() {
        assertFalse(GithubUpdater.isNewerVersion("v2.0.1-hotfix", "2.0.1"))
        assertTrue(GithubUpdater.isNewerVersion("v2.0.2-beta1", "2.0.1"))
    }
}
