package com.orbssexp.phonecam.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UpdatesTest {
    private fun asset(name: String) =
        """{"name":"$name","size":1234,"content_type":"application/octet-stream",""" +
            """"browser_download_url":"https://github.com/orbssexp/phonecam/releases/download/v0.2.3/$name"}"""

    private fun release(tag: String, vararg assets: String, body: String = "Fixes and things") =
        """{"url":"https://api.github.com/repos/orbssexp/phonecam/releases/1","tag_name":"$tag","name":"$tag",""" +
            """"draft":false,"prerelease":false,"body":"$body","assets":[${assets.joinToString(",") { asset(it) }}]}"""

    @Test fun parses_release_and_picks_the_apk() {
        val json = release(
            "v0.2.3",
            "PhoneCam_0.2.3_x64-setup.exe", "PhoneCam_0.2.3_x64-setup.exe.sig", "latest.json", "PhoneCam.ipa", "PhoneCam.apk",
        )
        val r = Updates.parseLatest(json)
        assertNotNull(r)
        assertEquals("0.2.3", r!!.version)
        assertEquals("https://github.com/orbssexp/phonecam/releases/download/v0.2.3/PhoneCam.apk", r.apkUrl)
        assertEquals("Fixes and things", r.notes)
    }

    @Test fun picks_the_first_apk_when_there_are_several() {
        val r = Updates.parseLatest(release("v1.0.0", "a.apk", "b.apk"))!!
        assertTrue(r.apkUrl.endsWith("/a.apk"))
    }

    @Test fun no_apk_means_null() {
        assertNull(Updates.parseLatest(release("v0.2.3", "setup.exe", "latest.json", "PhoneCam.ipa")))
        assertNull(Updates.parseLatest(release("v0.2.3")))
    }

    @Test fun malformed_tag_or_json_means_null() {
        assertNull(Updates.parseLatest(release("nightly", "PhoneCam.apk")))
        assertNull(Updates.parseLatest(release("v1.2", "PhoneCam.apk")))
        assertNull(Updates.parseLatest("not json"))
        assertNull(Updates.parseLatest("""{"assets":[]}"""))
        assertNull(Updates.parseLatest("[]"))
    }

    @Test fun missing_body_gives_empty_notes() {
        val json = """{"tag_name":"v0.3.0","assets":[{"name":"PhoneCam.apk","browser_download_url":"https://x/PhoneCam.apk"}]}"""
        assertEquals("", Updates.parseLatest(json)!!.notes)
    }

    @Test fun is_newer_compares_numerically() {
        assertTrue(Updates.isNewer("0.2.2", "0.2.10"))
        assertFalse(Updates.isNewer("0.2.3", "0.2.3"))
        assertFalse(Updates.isNewer("0.3.0", "0.2.9"))
        assertTrue(Updates.isNewer("0.2.9", "0.3.0"))
        assertTrue(Updates.isNewer("0.9.9", "1.0.0"))
    }

    @Test fun malformed_versions_are_never_newer() {
        assertFalse(Updates.isNewer("garbage", "0.2.3"))
        assertFalse(Updates.isNewer("0.2.3", "garbage"))
        assertFalse(Updates.isNewer("0.2", "0.2.3"))
        assertFalse(Updates.isNewer("0.2.3", "0.2.3.1"))
        assertFalse(Updates.isNewer("", ""))
        assertFalse(Updates.isNewer("0.2.3", "0.2.x"))
    }

    @Test fun should_check_at_most_every_six_hours() {
        val six = 6L * 60 * 60 * 1000
        assertTrue(Updates.shouldCheck(0, 1_000))
        assertFalse(Updates.shouldCheck(10_000, 10_000))
        assertFalse(Updates.shouldCheck(10_000, 10_000 + six - 1))
        assertTrue(Updates.shouldCheck(10_000, 10_000 + six))
        assertTrue(Updates.shouldCheck(10_000, 10_000 + six + 1))
    }

    @Test fun should_check_when_the_clock_went_backwards() {
        assertTrue(Updates.shouldCheck(5_000_000, 1_000))
    }
}
