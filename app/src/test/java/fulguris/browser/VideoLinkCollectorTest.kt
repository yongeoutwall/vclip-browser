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
    fun parseJsResult_decodesEvaluateJavascriptQuotedString() {
        val scriptResult = "\"[\\\"https://cdn.example.com/a.m3u8\\\",\\\"https://cdn.example.com/b.mp4\\\"]\""
        assertEquals(
            listOf("https://cdn.example.com/a.m3u8", "https://cdn.example.com/b.mp4"),
            VideoLinkCollector.parseJsResult(scriptResult)
        )
    }

    @Test
    fun parseJsResult_acceptsBareArrayAndEscapes() {
        assertEquals(
            listOf("https://a/x.mp4"),
            VideoLinkCollector.parseJsResult("[\"https://a/x.mp4\"]")
        )
        assertEquals(
            listOf("https://a/x.m3u8?u=1&t=2"),
            VideoLinkCollector.parseJsResult("\"[\\\"https://a/x.m3u8?u=1\\u0026t=2\\\"]\"")
        )
        assertTrue(VideoLinkCollector.parseJsResult("null").isEmpty())
        assertTrue(VideoLinkCollector.parseJsResult("[]").isEmpty())
        assertTrue(VideoLinkCollector.parseJsResult("oops").isEmpty())
    }

    @Test
    fun merge_prefersPageUrlsAndDropsDuplicatesAndBlob() {
        val page = listOf(
            "https://cdn.example.com/a.m3u8",
            "blob:https://example.com/abc",
            " https://cdn.example.com/b.mp4 "
        )
        val network = listOf(
            "https://cdn.example.com/a.m3u8",
            "https://cdn.example.com/c.m3u8?t=1"
        )
        val candidates = VideoLinkCollector.merge(page, network)
        assertEquals(3, candidates.size)
        assertEquals(VideoLinkCollector.Source.PAGE, candidates[0].source)
        assertEquals("https://cdn.example.com/a.m3u8", candidates[0].url)
        assertEquals("https://cdn.example.com/b.mp4", candidates[1].url)
        assertEquals(VideoLinkCollector.Source.NETWORK, candidates[2].source)
        assertEquals("https://cdn.example.com/c.m3u8?t=1", candidates[2].url)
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
    fun probeScriptIsSelfContained() {
        assertTrue(VideoLinkCollector.PROBE_JS.contains("currentSrc"))
        assertTrue(VideoLinkCollector.PROBE_JS.contains("performance.getEntriesByType"))
        assertFalse(VideoLinkCollector.PROBE_JS.contains("${'$'}{"))
    }
}
