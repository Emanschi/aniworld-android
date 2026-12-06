package io.github.emanschi.aniworldandroid.core.update

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppUpdateTest {
    private fun release(tag: String, assets: String = "[]", draft: Boolean = false, prerelease: Boolean = false) = """
        {"tag_name":"$tag","name":"AniWorld $tag","body":"## Neu\n- **Downloads**\n- Fix `Player`",
         "html_url":"https://github.com/Emanschi/aniworld-android/releases/tag/$tag",
         "draft":$draft,"prerelease":$prerelease,"assets":$assets,"other":1}
    """.trimIndent()

    @Test
    fun compareVersions() {
        assertTrue(SemanticVersion.isNewer("0.10.0", "0.9.1"))
        assertTrue(SemanticVersion.isNewer("v1.0", "0.9.9"))
        assertFalse(SemanticVersion.isNewer("0.1.0", "0.1"))
        assertFalse(SemanticVersion.isNewer("0.2.0-beta", "0.2.0"))
        assertEquals(listOf(1, 2, 3), SemanticVersion.components("V1.2.3+45"))
    }

    @Test
    fun newerReleaseWithApk() {
        val assets = """[
            {"name":"app-release-unsigned.apk","size":1,"browser_download_url":"https://github.com/Emanschi/aniworld-android/releases/download/v0.2.0/app-release-unsigned.apk"},
            {"name":"AniWorld-0.2.0.apk","size":12345,"browser_download_url":"https://github.com/Emanschi/aniworld-android/releases/download/v0.2.0/AniWorld-0.2.0.apk"}
        ]"""
        val update = GitHubReleases.parseLatest(release("v0.2.0", assets), "0.1.0")!!
        assertEquals("0.2.0", update.version)
        assertEquals("https://github.com/Emanschi/aniworld-android/releases/download/v0.2.0/AniWorld-0.2.0.apk", update.apkUrl)
        assertEquals(12345L, update.apkSize)
        assertEquals("Neu\n• Downloads\n• Fix Player", update.excerpt)
    }

    @Test
    fun sameOrOlderVersionIsNoUpdate() {
        assertNull(GitHubReleases.parseLatest(release("v0.1.0"), "0.1.0"))
        assertNull(GitHubReleases.parseLatest(release("v0.0.9"), "0.1.0"))
    }

    @Test
    fun draftsAndPrereleasesAreIgnored() {
        assertNull(GitHubReleases.parseLatest(release("v0.3.0", draft = true), "0.1.0"))
        assertNull(GitHubReleases.parseLatest(release("v0.3.0", prerelease = true), "0.1.0"))
    }

    @Test
    fun foreignDownloadUrlsAreIgnored() {
        val assets = """[{"name":"evil.apk","browser_download_url":"https://example.com/evil.apk"},
            {"name":"x.apk","browser_download_url":"https://github.com/someone/else/releases/download/v1/x.apk"}]"""
        val update = GitHubReleases.parseLatest(release("v0.2.0", assets), "0.1.0")!!
        assertNull(update.apkUrl)
    }
}
