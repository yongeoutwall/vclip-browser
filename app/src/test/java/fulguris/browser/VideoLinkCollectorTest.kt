/*
 * Part of VClip Browser, a fork of Fulguris (https://github.com/Slion/Fulguris).
 * Licensed under the Common Public Attribution License Version 1.0 (CPAL-1.0).
 * See LICENSE.CPAL-1.0.
 */

package fulguris.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoLinkCollectorTest {

    @Test
    fun isVideoUrl_matchesFilesAndManifests() {
        assertTrue(VideoLinkCollector.isVideoUrl("https://cdn.example.com/a/master.m3u8"))
        assertTrue(VideoLinkCollector.isVideoUrl("https://cdn.example.com/video.MP4?token=1"))
        assertTrue(VideoLinkCollector.isVideoUrl("https://cdn.example.com/video.webm#t=1"))
        assertTrue(VideoLinkCollector.isVideoUrl("https://cdn.example.com/play?format=m3u8&id=2"))
    }

    @Test
    fun isVideoUrl_rejectsSegmentsAndNonMedia() {
        assertFalse(VideoLinkCollector.isVideoUrl("https://cdn.example.com/seg/0001.ts"))
        assertFalse(VideoLinkCollector.isVideoUrl("https://cdn.example.com/seg/0001.m4s"))
        assertFalse(VideoLinkCollector.isVideoUrl("blob:https://example.com/1234"))
        assertFalse(VideoLinkCollector.isVideoUrl("https://example.com/page.html"))
        assertFalse(VideoLinkCollector.isVideoUrl(null))
    }

    @Test
    fun isManifestUrl_detectsManifestsOnly() {
        assertTrue(VideoLinkCollector.isManifestUrl("https://cdn.example.com/master.m3u8?token=1"))
        assertTrue(VideoLinkCollector.isManifestUrl("https://cdn.example.com/live.mpd"))
        assertTrue(VideoLinkCollector.isManifestUrl("https://cdn.example.com/play?format=m3u8"))
        assertFalse(VideoLinkCollector.isManifestUrl("https://cdn.example.com/clip.mp4"))
        assertFalse(VideoLinkCollector.isManifestUrl("blob:https://example.com/1"))
    }

    @Test
    fun isPreviewUrl_filtersScreenshotAndBkcdnClips() {
        assertTrue(
            VideoLinkCollector.isPreviewUrl(
                "https://assets-cdn.jable.tv/contents/videos_screenshots/14000/14473/preview.mp4"
            )
        )
        assertTrue(VideoLinkCollector.isPreviewUrl("https://z6v2p9a8.bkcdn.net/library/1015030/4c5f.mp4"))
        assertTrue(VideoLinkCollector.isPreviewUrl("https://cdn.example.com/pivi/vidthumb.mp4"))
        assertFalse(VideoLinkCollector.isPreviewUrl("https://cdn.example.com/movies/abc.mp4"))
        assertFalse(VideoLinkCollector.isPreviewUrl("https://example.com/library/abc.mp4"))
        assertFalse(VideoLinkCollector.isPreviewUrl(null))
    }

    @Test
    fun parseJsResult_splitsTaggedEntriesFromQuotedCallback() {
        val raw = "\"[\\\"cfg|https://stream.example.com/hls/abc/master.m3u8\\\"," +
            "\\\"vid|https://cdn.example.com/clip.mp4\\\"," +
            "\\\"man|https://cdn.example.com/720p/index.m3u8\\\"," +
            "\\\"med|https://cdn.example.com/other.webm\\\"]\""
        val probe = VideoLinkCollector.parseJsResult(raw)
        assertEquals(listOf("https://stream.example.com/hls/abc/master.m3u8"), probe.config)
        assertEquals(listOf("https://cdn.example.com/clip.mp4"), probe.video)
        assertEquals(listOf("https://cdn.example.com/720p/index.m3u8"), probe.manifests)
        assertEquals(listOf("https://cdn.example.com/other.webm"), probe.media)
    }

    @Test
    fun parseJsResult_acceptsBareArrayAndEscapes() {
        assertEquals(
            VideoLinkCollector.PageProbe(media = listOf("https://a/x.mp4")),
            VideoLinkCollector.parseJsResult("[\"med|https://a/x.mp4\"]")
        )
        val escaped = VideoLinkCollector.parseJsResult("\"[\\\"man|https://a/x.m3u8?u=1\\u0026t=2\\\"]\"")
        assertEquals(listOf("https://a/x.m3u8?u=1&t=2"), escaped.manifests)
        assertTrue(VideoLinkCollector.parseJsResult("null").config.isEmpty())
        assertTrue(VideoLinkCollector.parseJsResult("[]").video.isEmpty())
        assertTrue(VideoLinkCollector.parseJsResult("oops").manifests.isEmpty())
    }

    @Test
    fun normalizeHttpUrl_filtersJunk() {
        assertNull(VideoLinkCollector.normalizeHttpUrl("javascript:alert(1)"))
        assertNull(VideoLinkCollector.normalizeHttpUrl("https://a/b c.mp4"))
        assertEquals(
            "https://a/x.mp4?a=1&b=2",
            VideoLinkCollector.normalizeHttpUrl("https://a/x.mp4?a=1&amp;b=2")
        )
    }

    @Test
    fun jableLikePagePrefersConfiguredManifest() {
        val probe = VideoLinkCollector.PageProbe(
            config = listOf("https://stream.example.com/hls/abc/master.m3u8"),
            video = emptyList(), // currentSrc is blob:, so the JS probe contributes nothing
            manifests = listOf(
                "https://stream.example.com/hls/abc/master.m3u8",
                "https://stream.example.com/hls/abc/720p/index.m3u8"
            ),
            media = listOf("https://assets-cdn.jable.tv/contents/videos_screenshots/14000/14473/preview.mp4")
        )
        val networkManifests = listOf(
            "https://stream.example.com/hls/abc/720p/index.m3u8",
            "https://stream.example.com/hls/abc/master.m3u8"
        )
        val networkMedia = listOf(
            "https://video.saawsedge.com/video/ol_1234.mp4",
            "https://z6v2p9a8.bkcdn.net/library/1015030/4c5f.mp4",
            "https://assets-cdn.jable.tv/contents/videos_screenshots/14000/14474/preview.mp4"
        )
        val best = VideoLinkCollector.bestCandidates(probe, networkManifests, networkMedia)
        assertEquals(1, best.size)
        assertEquals("https://stream.example.com/hls/abc/master.m3u8", best[0].url)
        assertEquals(VideoLinkCollector.Source.PAGE, best[0].source)
        assertEquals(VideoLinkCollector.Kind.MANIFEST, best[0].kind)

        val all = VideoLinkCollector.merge(probe, networkManifests, networkMedia)
        assertFalse(all.any { it.url.contains("bkcdn.net") })
        assertFalse(all.any { it.url.contains("videos_screenshots") })
    }

    @Test
    fun bestCandidates_usesNextTierWhenConfigIsMissing() {
        // blob: player without a player-config variable: choose among manifests.
        val probe = VideoLinkCollector.PageProbe(
            video = emptyList(),
            manifests = listOf("https://stream.example.com/abc/master.m3u8"),
            media = listOf("https://cdn.example.com/thumb.mp4")
        )
        val networkManifests = listOf("https://stream.example.com/abc/720p/index.m3u8")
        val best = VideoLinkCollector.bestCandidates(probe, networkManifests, emptyList())
        assertEquals(
            listOf(
                "https://stream.example.com/abc/720p/index.m3u8",
                "https://stream.example.com/abc/master.m3u8"
            ),
            best.map { it.url }
        )
        assertEquals(
            listOf(VideoLinkCollector.Source.NETWORK, VideoLinkCollector.Source.PAGE),
            best.map { it.source }
        )
    }

    @Test
    fun bestCandidates_usesMainVideoSourceBeforeOtherManifests() {
        val probe = VideoLinkCollector.PageProbe(
            video = listOf("https://cdn.example.com/clip.mp4"),
            manifests = listOf("https://ads.example.com/promo.m3u8")
        )
        val best = VideoLinkCollector.bestCandidates(
            probe,
            listOf("https://ads.example.com/promo.m3u8"),
            emptyList()
        )
        assertEquals(listOf("https://cdn.example.com/clip.mp4"), best.map { it.url })
        assertEquals(VideoLinkCollector.Kind.FILE, best[0].kind)
    }

    @Test
    fun bestCandidates_fallsBackToMediaFilesAndDropsJunk() {
        val probe = VideoLinkCollector.PageProbe(
            media = listOf(
                "blob:https://example.com/1",
                "https://cdn.example.com/page-extra.mp4",
                "https://cdn.example.com/promo.jpg"
            )
        )
        val best = VideoLinkCollector.bestCandidates(
            probe,
            networkManifests = listOf("https://cdn.example.com/seg/1.ts", "not-a-url"),
            networkMedia = listOf("https://cdn.example.com/network.mp4")
        )
        assertEquals(
            listOf("https://cdn.example.com/network.mp4", "https://cdn.example.com/page-extra.mp4"),
            best.map { it.url }
        )
        assertEquals(
            listOf(VideoLinkCollector.Source.NETWORK, VideoLinkCollector.Source.PAGE),
            best.map { it.source }
        )
    }

    @Test
    fun probeScriptIsSelfContained() {
        assertTrue(VideoLinkCollector.PROBE_JS.contains("currentSrc"))
        assertTrue(VideoLinkCollector.PROBE_JS.contains("performance.getEntriesByType"))
        assertTrue(VideoLinkCollector.PROBE_JS.contains("hlsUrl"))
        assertTrue(VideoLinkCollector.PROBE_JS.contains("bkcdn"))
        assertFalse(VideoLinkCollector.PROBE_JS.contains("${'$'}{"))
    }
}
