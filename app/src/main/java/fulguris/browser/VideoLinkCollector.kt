/*
 * Part of VClip Browser, a fork of Fulguris (https://github.com/Slion/Fulguris).
 * Licensed under the Common Public Attribution License Version 1.0 (CPAL-1.0).
 * See LICENSE.CPAL-1.0.
 */

package fulguris.browser

/**
 * Finds the real video address of the page currently shown in a tab.
 *
 * Two sources are combined:
 *  - what the page itself exposes (video.currentSrc, <source>, data-* attributes and
 *    performance resource entries), collected with [PROBE_JS];
 *  - media requests observed by the tab's WebViewClient (HLS/DASH manifests and files).
 *
 * The second source matters for players (hls.js, dash.js, Shaka…) that feed a MSE
 * pipeline through a `blob:` URL: `video.currentSrc` is then useless, but the manifest
 * request is still visible to the browser.
 */
object VideoLinkCollector {

    enum class Source { PAGE, NETWORK }

    data class Candidate(val url: String, val source: Source)

    private val MEDIA_EXTENSIONS = arrayOf(
        "m3u8", "m3u", "mpd", "mp4", "m4v", "webm", "mkv", "mov", "flv", "f4v", "3gp"
    )

    /** Whether [url] points at a playable media file or a streaming manifest. */
    fun isVideoUrl(url: String?): Boolean {
        val value = url?.trim().orEmpty()
        if (value.isEmpty()) return false
        val lower = value.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val withoutFragment = value.substringBefore('#')
        val path = withoutFragment.substringBefore('?').lowercase()
        if (MEDIA_EXTENSIONS.any { path.endsWith(".$it") }) return true
        // Some sites keep the manifest type in the query string, e.g. /play?format=m3u8.
        val query = withoutFragment.substringAfter('?', "").lowercase()
        return query.contains("m3u8") || query.contains(".mpd")
    }

    /** Returns [raw] as a trimmed http(s) URL, or null when it is not one. */
    fun normalizeHttpUrl(raw: String?): String? {
        var value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        // Raw page source (the HTML fallback in PROBE_JS) may carry HTML entities.
        value = value.replace("&amp;", "&")
        val lower = value.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        if (value.any { it.isWhitespace() }) return null
        return value
    }

    /**
     * Combines page-derived and network-derived URLs, dropping duplicates and
     * non-http(s) values (blob:, data:…). Page URLs come first so they win in the chooser.
     */
    fun merge(pageUrls: List<String>, networkUrls: List<String>): List<Candidate> {
        val result = ArrayList<Candidate>()
        val seen = HashSet<String>()
        pageUrls.forEach { raw ->
            normalizeHttpUrl(raw)?.let { url ->
                if (seen.add(url)) result.add(Candidate(url, Source.PAGE))
            }
        }
        networkUrls.forEach { raw ->
            normalizeHttpUrl(raw)?.let { url ->
                if (seen.add(url)) result.add(Candidate(url, Source.NETWORK))
            }
        }
        return result
    }

    /**
     * Parses the value handed to an evaluateJavascript callback from [PROBE_JS].
     * Android JSON-encodes the script result, so a script returning a string yields a
     * quoted JSON string containing our JSON array.
     */
    fun parseJsResult(raw: String?): List<String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "null") return emptyList()
        val payload = when {
            text.startsWith("[") -> text
            text.startsWith("\"") -> decodeJsonString(text) ?: return emptyList()
            else -> return emptyList()
        }
        return parseJsonStringArray(payload)
    }

    private fun decodeJsonString(raw: String): String? {
        if (raw.length < 2 || raw[0] != '"' || raw[raw.length - 1] != '"') return null
        val out = StringBuilder(raw.length)
        var i = 1
        val end = raw.length - 1
        while (i < end) {
            val c = raw[i++]
            if (c != '\\') {
                out.append(c)
                continue
            }
            if (i >= end) return null
            when (val escaped = raw[i++]) {
                '"' -> out.append('"')
                '\\' -> out.append('\\')
                '/' -> out.append('/')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'u' -> {
                    if (i + 4 > end) return null
                    val code = raw.substring(i, i + 4).toIntOrNull(16) ?: return null
                    out.append(code.toChar())
                    i += 4
                }
                else -> out.append(escaped)
            }
        }
        return out.toString()
    }

    private fun parseJsonStringArray(text: String): List<String> {
        val out = ArrayList<String>()
        var i = 0

        fun skipWhitespace() {
            while (i < text.length && text[i].isWhitespace()) i++
        }

        skipWhitespace()
        if (i >= text.length || text[i] != '[') return emptyList()
        i++
        while (i < text.length) {
            skipWhitespace()
            if (i >= text.length) return out
            if (text[i] == ']') return out
            if (text[i] != '"') {
                // Tolerate unexpected tokens: skip to the next separator.
                while (i < text.length && text[i] != ',' && text[i] != ']') i++
                if (i < text.length && text[i] == ',') i++
                continue
            }
            val start = i
            i++
            var escaped = false
            while (i < text.length) {
                val c = text[i]
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    break
                }
                i++
            }
            if (i >= text.length) return out
            val quoted = text.substring(start, i + 1)
            i++
            decodeJsonString(quoted)?.let { out.add(it) }
            skipWhitespace()
            if (i < text.length && text[i] == ',') i++
        }
        return out
    }

    /**
     * Injected into the page to gather candidate URLs. Returns a JSON string (an array of
     * absolute http(s) URLs, at most 50) so it can be parsed by [parseJsResult].
     */
    val PROBE_JS: String = """
(function(){
  try{
    var out=[];
    function add(u){
      if(!u||typeof u!=='string')return;
      u=u.trim();
      if(!u)return;
      if(u.indexOf('blob:')===0||u.indexOf('data:')===0)return;
      try{
        var a=new URL(u,document.baseURI).href;
        if(/^https?:/i.test(a))out.push(a);
      }catch(e){}
    }
    function scanDoc(doc){
      if(!doc||!doc.querySelectorAll)return;
      var vs=doc.querySelectorAll('video');
      for(var i=0;i<vs.length;i++){
        var v=vs[i];
        add(v.currentSrc);add(v.src);
        var ss=v.querySelectorAll('source');
        for(var j=0;j<ss.length;j++){add(ss[j].src);add(ss[j].getAttribute('src'));}
        var attrs=['data-src','data-video','data-video-url','data-url','data-m3u8','data-hls','data-file'];
        for(var k=0;k<attrs.length;k++){var av=v.getAttribute(attrs[k]);if(av)add(av);}
      }
      var srcs=doc.querySelectorAll('source');
      for(var s=0;s<srcs.length;s++){add(srcs[s].src);add(srcs[s].getAttribute('src'));}
      var hosts=doc.querySelectorAll('[data-video-url],[data-m3u8],[data-hls],[data-src]');
      for(var h=0;h<hosts.length;h++){
        var ha=['data-video-url','data-m3u8','data-hls','data-src'];
        for(var q=0;q<ha.length;q++){
          var hv=hosts[h].getAttribute(ha[q]);
          if(hv&&/\.(m3u8|m3u|mpd|mp4|m4v|webm|mkv|mov|flv|f4v|3gp)(?![a-z0-9])/i.test(hv))add(hv);
        }
      }
      var ifr=doc.querySelectorAll('iframe');
      for(var f=0;f<ifr.length;f++){
        try{var d=ifr[f].contentDocument;if(d)scanDoc(d);}catch(e){}
      }
    }
    scanDoc(document);
    try{
      var es=performance.getEntriesByType('resource')||[];
      for(var e=0;e<es.length;e++){
        var n=es[e].name;
        if(n&&/\.(m3u8|m3u|mpd|mp4|m4v|webm|mkv|mov|flv|f4v|3gp)(?![a-z0-9])/i.test(n))out.push(n);
      }
    }catch(e){}
    try{
      var html=document.documentElement?document.documentElement.innerHTML:'';
      var re=/https?:\/\/[^"'\s<>\\]+\.(?:m3u8|mpd|mp4|m4v|webm|mkv|mov|flv)(?:\?[^"'\s<>\\]*)?/gi;
      var m,lim=0;
      while((m=re.exec(html))&&lim<20){out.push(m[0]);lim++;}
    }catch(e){}
    var seen={},res=[];
    for(var r=0;r<out.length;r++){if(!seen[out[r]]){seen[out[r]]=1;res.push(out[r]);}}
    return JSON.stringify(res.slice(0,50));
  }catch(e){return '[]';}
})()
""".trimIndent()
}
