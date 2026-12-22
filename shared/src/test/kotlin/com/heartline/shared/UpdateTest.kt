// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared

import com.heartline.shared.update.AppVersion
import com.heartline.shared.update.AppVersion.Channel.BETA
import com.heartline.shared.update.AppVersion.Channel.DEV
import com.heartline.shared.update.AppVersion.Channel.STABLE
import com.heartline.shared.update.GitHubAsset
import com.heartline.shared.update.GitHubRelease
import com.heartline.shared.update.Releases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {
    private fun v(s: String) = AppVersion.parse(s)!!

    @Test
    fun parsesTags() {
        assertEquals(AppVersion(1, 2, 0), v("v1.2"))
        assertEquals(AppVersion(1, 2, 3, listOf("beta", "4")), v("1.2.3-beta.4+run.99"))
        assertNull(AppVersion.parse("latest"))
        assertEquals(AppVersion.Channel.DEV, v("1.0.0-dev.3").channel)
        assertEquals(AppVersion.Channel.BETA, v("1.0.0-rc.1").channel)
        assertEquals(AppVersion.Channel.STABLE, v("1.0.0").channel)
    }

    @Test
    fun fourPartVersions() {
        assertEquals(AppVersion(0, 0, 2, build = 102), v("v0.0.2.102"))
        assertEquals("0.0.2.102-dev.57", v("0.0.2.102-dev.57").toString())
        assertEquals(AppVersion.Channel.DEV, v("0.0.2.102-dev.57").channel)
        assertEquals(AppVersion.Channel.BETA, v("0.0.2.102-beta.1").channel)
        val sorted = "0.0.2 0.0.2.101 0.0.2.102-beta.1 0.0.2.102 0.0.2.103 0.0.3".split(" ")
        assertEquals(sorted, sorted.reversed().map(::v).sorted().map { it.toString() })
        assertEquals("0.0.2", v("0.0.2").toString())
    }

    @Test
    fun semverOrdering() {
        val sorted = "1.0.0-alpha 1.0.0-alpha.1 1.0.0-beta.2 1.0.0-beta.10 1.0.0-rc.1 1.0.0 1.0.1 1.1.0-beta.1 1.1.0 2.0.0".split(" ")
        assertEquals(sorted, sorted.shuffled(java.util.Random(4)).map(::v).sorted().map { it.toString() })
    }

    private val sample = """
        [
          {"tag_name":"v1.2.0-dev.9","prerelease":true,"draft":false,"body":"dev","html_url":"u","assets":[{"name":"Heartline-phone-1.2.0-dev.9.apk","browser_download_url":"d9"}]},
          {"tag_name":"v1.2.0-beta.2","prerelease":true,"body":"## New\n- b2","html_url":"https://github.com/r/releases/tag/v1.2.0-beta.2",
           "assets":[{"name":"Heartline-phone-1.2.0-beta.2.apk","size":10,"browser_download_url":"p"},{"name":"Heartline-watch-1.2.0-beta.2.apk","browser_download_url":"w"},{"name":"SHA256SUMS","browser_download_url":"s"}],"extra":1},
          {"tag_name":"v1.1.0","prerelease":false,"body":"stable","assets":[{"name":"Heartline-phone-1.1.0.apk","browser_download_url":"p1"},{"name":"Heartline-watch-1.1.0.apk","browser_download_url":"w1"}]},
          {"tag_name":"v1.3.0","draft":true,"assets":[{"name":"Heartline-phone-1.3.0.apk","browser_download_url":"x"}]},
          {"tag_name":"v1.0.0","prerelease":false,"assets":[]}
        ]
    """.trimIndent()

    @Test
    fun picksUpdatesByChannel() {
        val releases = Releases.parse(sample)
        assertEquals(4, releases.size) // the draft is dropped
        assertEquals("1.1.0", Releases.update(releases, "1.0.0", STABLE)!!.version.toString())
        val beta = Releases.update(releases, "1.0.0", BETA)!!
        assertEquals("1.2.0-beta.2", beta.version.toString())
        assertTrue(beta.isBeta)
        assertEquals("p", beta.phoneApk!!.url)
        assertEquals("s", beta.checksums!!.url)
        assertNull(Releases.update(releases, "1.1.0", STABLE))
        assertNull(Releases.update(releases, "1.2.0-beta.2", BETA))
        // A beta user who switches to stable only gets the next stable that is newer than their beta.
        assertNull(Releases.update(releases, "1.2.0-beta.1", STABLE))
        // Stable and beta tracks never get dev builds.
        assertTrue(listOf(STABLE, BETA).none { Releases.update(releases, "1.2.0-dev.3", it)?.version?.isDev == true })
    }

    private fun release(tag: String, day: Int) = GitHubRelease(
        tag = tag,
        prerelease = '-' in tag,
        publishedAt = "2026-10-%02dT10:00:00Z".format(day),
        assets = listOf(GitHubAsset("Heartline-phone-${tag.drop(1)}.apk", url = "u"))
    )

    /** Published in this order, one per day. */
    private val timeline = listOf(
        "v0.0.2.102-dev.57",
        "v0.0.2.102-beta.1",
        "v0.0.2.102-dev.60",
        "v0.0.2.102",
        "v0.0.2.103-beta.1",
        "v0.0.2.103-dev.70",
        "v0.0.2.101"
    ).mapIndexedNotNull { i, t -> Releases.toRelease(release(t, i + 1)) }

    private fun next(installed: String, track: AppVersion.Channel) = Releases.update(timeline, installed, track)?.version?.toString()

    @Test
    fun devTrackGetsEverythingNewer() {
        assertEquals("0.0.2.103-dev.70", next("0.0.2.102-dev.57", DEV))
        // A dev user who updated to a beta or stable stays on the dev track.
        assertEquals("0.0.2.103-dev.70", next("0.0.2.102-beta.1", DEV))
        assertEquals("0.0.2.103-dev.70", next("0.0.2.102", DEV))
        assertNull(next("0.0.2.103-dev.70", DEV))
        // Only the late hotfix for 0.0.2.101 is newer by date, and it isn't offered (older version).
        assertNull(next("0.0.2.103-dev.70", DEV))
        // A local build that isn't a release: version order, dev before the betas of its version.
        assertEquals("0.0.2.103-dev.70", next("0.0.2.103-dev.1", DEV))
    }

    @Test
    fun undatedDevBuildsDoNotOfferTheSameOrAnOlderBuild() {
        fun undated(tag: String) = Releases.toRelease(release(tag, 1).copy(publishedAt = null))!!
        val current = "1.2.3.4-dev.10"
        val older = undated("v1.2.3.4-dev.9")
        val installed = undated("v$current")
        assertNull(Releases.update(listOf(older), current, DEV))
        assertNull(Releases.update(listOf(installed), current, DEV))
        val newer = undated("v1.2.3.4-dev.11")
        assertEquals(newer, Releases.update(listOf(older, installed, newer), current, DEV))
    }

    @Test
    fun developmentBuildsSortBeforeBetasWhenDatesAreMissing() {
        val dev = Releases.toRelease(release("v1.2.3-dev.11", 1).copy(publishedAt = null))!!
        val beta = Releases.toRelease(release("v1.2.3-beta.1", 1).copy(publishedAt = null))!!
        assertEquals(beta, Releases.update(listOf(dev, beta), "1.2.3-dev.10", DEV))
        assertNull(Releases.update(listOf(dev), "1.2.3-beta.1", DEV))
        assertEquals(dev, Releases.update(listOf(dev), "1.2.2", DEV))
        assertEquals(beta, Releases.newest(listOf(beta, dev), DEV))
        assertEquals(beta, Releases.update(listOf(beta), "1.2.3-dev.10", BETA))
    }

    @Test
    fun localBuildsCompareDevNumbersEvenWhenTheFeedHasDates() {
        val dev = channels.last()
        assertNull(Releases.update(listOf(dev), "0.0.2.108-dev.14", DEV))
        val beta = channels.last { it.isBeta }
        assertFalse(Releases.watchBehind("0.0.2.108-beta.2", dev, channels))
        assertTrue(Releases.watchBehind("0.0.2.108-dev.8", beta, channels))
    }

    @Test
    fun betaTrackGetsBetasAndStables() {
        assertEquals("0.0.2.103-beta.1", next("0.0.2.102-beta.1", BETA))
        assertEquals("0.0.2.103-beta.1", next("0.0.2.102", BETA))
        assertNull(next("0.0.2.103-beta.1", BETA))
    }

    @Test
    fun stableTrackGetsOnlyStables() {
        assertEquals("0.0.2.102", next("0.0.2.101", STABLE))
        assertEquals("0.0.2.102", next("0.0.2.100", STABLE))
        assertNull(next("0.0.2.102", STABLE))
        assertEquals("0.0.2.102", Releases.newest(timeline, STABLE)!!.version.toString())
        assertEquals("0.0.2.101", Releases.newest(timeline, DEV)!!.version.toString()) // newest by date
    }

    @Test
    fun watchBehind() {
        val latest = Releases.update(Releases.parse(sample), "1.0.0", STABLE)
        assertTrue(Releases.watchBehind("1.0.0", latest))
        assertFalse(Releases.watchBehind("1.1.0", latest))
        assertFalse(Releases.watchBehind(null, latest))
    }

    /** Releases as the Build workflow now makes them: every version above every stable and beta so far. */
    private val channels = listOf(
        "v0.0.2.107-beta.1",
        "v0.0.2.107-dev.5",
        "v0.0.2.107",
        "v0.0.2.108-dev.9",
        "v0.0.2.108-beta.1",
        "v0.0.2.108-dev.12"
    ).mapIndexedNotNull { i, t ->
        Releases.toRelease(
            release(
                t,
                i + 1
            ).copy(
                assets = listOf(
                    GitHubAsset("Heartline-phone-${t.drop(1)}.apk", url = "p"),
                    GitHubAsset("Heartline-watch-${t.drop(1)}.apk", url = "w")
                )
            )
        )
    }

    @Test
    fun switchingChannelOnlyOffersLaterBuilds() {
        // The versionCode counts up with time, so an update installs only if it was published later.
        for (installed in channels) {
            for (track in AppVersion.Channel.entries) {
                val offered = Releases.update(channels, installed.version.toString(), track) ?: continue
                assertTrue("$installed on $track → $offered", offered.publishedAt!! > installed.publishedAt!!)
            }
        }
        // Stable → Development: the next dev build (or beta) after the installed release.
        assertEquals("0.0.2.108-dev.12", Releases.update(channels, "0.0.2.107", DEV)!!.version.toString())
        // Stable → Beta and Development → Stable / Beta.
        assertEquals("0.0.2.108-beta.1", Releases.update(channels, "0.0.2.107", BETA)!!.version.toString())
        assertEquals("0.0.2.107", Releases.update(channels, "0.0.2.107-dev.5", STABLE)!!.version.toString())
        assertEquals("0.0.2.108-beta.1", Releases.update(channels, "0.0.2.108-dev.9", BETA)!!.version.toString())
        assertEquals("0.0.2.107", Releases.update(channels, "0.0.2.107-beta.1", STABLE)!!.version.toString())
        // Nothing of the track published since: stays until its next release.
        assertNull(Releases.update(channels, "0.0.2.108-dev.12", BETA))
        assertNull(Releases.update(channels, "0.0.2.108-dev.12", STABLE))
    }

    @Test
    fun watchBehindAcrossChannels() {
        fun r(v: String) = channels.first { it.version.toString() == v }
        // Published later means newer, whatever the channel.
        assertTrue(Releases.watchBehind("0.0.2.108-dev.9", r("0.0.2.108-beta.1"), channels))
        assertTrue(Releases.watchBehind("0.0.2.107", r("0.0.2.108-dev.12"), channels))
        // A watch on a later build isn't told to install an earlier one.
        assertFalse(Releases.watchBehind("0.0.2.108-dev.12", r("0.0.2.108-beta.1"), channels))
        assertFalse(Releases.watchBehind("0.0.2.108-beta.1", r("0.0.2.108-beta.1"), channels))
        // A local watch build: version order.
        assertTrue(Releases.watchBehind("0.0.2.106", r("0.0.2.107"), channels))
    }

    @Test
    fun checksums() {
        val hash = "a".repeat(64)
        val map = Releases.parseChecksums("$hash  Heartline-phone-1.1.0.apk\n${"B".repeat(64)} *Heartline-watch-1.1.0.apk\ngarbage\n")
        assertEquals(hash, map["Heartline-phone-1.1.0.apk"])
        assertEquals("b".repeat(64), map["Heartline-watch-1.1.0.apk"])
        assertEquals(2, map.size)
    }
}
