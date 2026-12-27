/*
 * Part of VClip Browser, a fork of Fulguris (https://github.com/Slion/Fulguris).
 * Licensed under the Common Public Attribution License Version 1.0 (CPAL-1.0).
 * See LICENSE.CPAL-1.0.
 */

package fulguris.browser

/**
 * Finds the real video address of the page currently shown in a tab.
 *
 * Candidate priority, highest first:
 *  1. a manifest exposed by the page's player configuration, e.g. Jable's
 *     `var hlsUrl = '…/master.m3u8'` (most reliable: the site itself names its stream);
 *  2. the direct URL of the main <video> element (the playing / largest one);
 *  3. HLS/DASH manifests seen in network requests or page resources;
 *  4. other media files seen in network requests or page resources.
 *
 * The second tier matters for players using a `blob:` URL (hls.js, dash.js, Shaka…):
 * `video.currentSrc` is then useless, but the manifest request was still observed.
 *
 * Hover-preview clips (Jable's `…/videos_screenshots/…` and `*.bkcdn.net/library/…`),
 * thumbnail images and `.ts`/`.m4s` segments are deliberately not treated as video links.
 */
object VideoLinkCollector {

    enum class Source { PAGE, NETWORK }
    enum class Kind { MANIFEST, FILE }

    data class Candidate(val url: String, val source: Source, val kind: Kind)

    /** Result of [PROBE_JS], split by how confident we are in each URL. */
    data class PageProbe(
        val config: List<String> = emptyList(),
        val video: List<String> = emptyList(),
        val manifests: List<String> = emptyList(),
        val media: List<String> = emptyList()
    )

    private val MANIFEST_EXTENSIONS = arrayOf("m3u8", "m3u", "mpd")
    private val MEDIA_EXTENSIONS = arrayOf(
        "m3u8", "m3u", "mpd", "mp4", "m4v", "webm", "mkv", "mov", "flv", "f4v", "3gp"
    )

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)

    private fun hostOf(url: String): String {
        val start = url.indexOf("://")
        if (start < 0) return ""
        return url.substring(start + 3).substringBefore('/').substringBefore(':').lowercase()
    }

    /** Whether [url] points at an HLS/DASH manifest such as `.m3u8` or `.mpd`. */
    fun isManifestUrl(url: String?): Boolean {
        val value = url?.trim().orEmpty()
        if (!isHttpUrl(value)) return false
        val withoutFragment = value.lowercase().substringBefore('#')
        val path = withoutFragment.substringBefore('?')
        if (MANIFEST_EXTENSIONS.any { path.endsWith(".$it") }) return true
        // Some sites keep the manifest type in the query: /play?format=m3u8
        val query = withoutFragment.substringAfter('?', "")
        return query.contains("m3u8") || query.contains(".mpd")
    }

    /** Whether [url] points at a playable media file or streaming manifest. */
    fun isVideoUrl(url: String?): Boolean {
        val value = url?.trim().orEmpty()
        if (!isHttpUrl(value)) return false
        val withoutFragment = value.lowercase().substringBefore('#')
        val path = withoutFragment.substringBefore('?')
        if (MEDIA_EXTENSIONS.any { path.endsWith(".$it") }) return true
        val query = withoutFragment.substringAfter('?', "")
        return query.contains("m3u8") || query.contains(".mpd")
    }

    /**
     * Hover-preview clips, thumbnails and similar non-programme media. Jable serves
     * related-video preview clips from `assets-cdn.jable.tv/contents/videos_screenshots/…`
     * and `*.bkcdn.net/library/…`; sites built on the same player use the same patterns.
     */
    fun isPreviewUrl(url: String?): Boolean {
        val value = url?.trim().orEmpty()
        if (value.isEmpty()) return false
        val path = value.substringBefore('#').substringBefore('?').lowercase()
        if (path.contains("/videos_screenshot") ||
            path.contains("/screenshot") ||
            path.contains("vidthumb")
        ) {
            return true
        }
        val host = hostOf(value)
        return (host == "bkcdn.net" || host.endsWith(".bkcdn.net")) && path.contains("/library/")
    }

    /** Returns [raw] as a trimmed http(s) URL, or null when it is not one. */
    fun normalizeHttpUrl(raw: String?): String? {
        var value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        // URLs coming from raw page source may carry HTML entities.
        value = value.replace("&amp;", "&")
        if (!isHttpUrl(value)) return null
        if (value.any { it.isWhitespace() }) return null
        return value
    }

    private fun kindOf(url: String): Kind =
        if (isManifestUrl(url)) Kind.MANIFEST else Kind.FILE

    private fun toCandidates(urls: List<String>, source: Source): List<Candidate> {
        val result = ArrayList<Candidate>()
        for (raw in urls) {
            val url = normalizeHttpUrl(raw) ?: continue
            if (!isVideoUrl(url) || isPreviewUrl(url)) continue
            result.add(Candidate(url, source, kindOf(url)))
        }
        return result
    }

    private fun unique(candidates: List<Candidate>): List<Candidate> {
        val seen = HashSet<String>()
        val result = ArrayList<Candidate>()
        for (candidate in candidates) {
            if (seen.add(candidate.url)) result.add(candidate)
        }
        return result
    }

    /**
     * All candidates in priority order. Network-manifest candidates must be passed
     * most-recent-first; network media files likewise.
     */
    fun merge(
        probe: PageProbe,
        networkManifests: List<String> = emptyList(),
        networkMedia: List<String> = emptyList()
    ): List<Candidate> = unique(tiers(probe, networkManifests, networkMedia).flatten())

    /**
     * Candidates of the highest-priority non-empty tier only. When this returns a single
     * entry the caller can copy it without asking the user.
     */
    fun bestCandidates(
        probe: PageProbe,
        networkManifests: List<String> = emptyList(),
        networkMedia: List<String> = emptyList()
    ): List<Candidate> {
        for (tier in tiers(probe, networkManifests, networkMedia)) {
            val nonEmpty = unique(tier)
            if (nonEmpty.isNotEmpty()) return nonEmpty
        }
        return emptyList()
    }

    private fun tiers(
        probe: PageProbe,
        networkManifests: List<String>,
        networkMedia: List<String>
    ): List<List<Candidate>> = listOf(
        // 1. The site's own player configuration (e.g. var hlsUrl = '…').
        toCandidates(probe.config, Source.PAGE),
        // 2. What the main <video> element itself plays.
        toCandidates(probe.video, Source.PAGE),
        // 3. Manifests: live network requests first, then page resource entries / scripts.
        toCandidates(networkManifests, Source.NETWORK) + toCandidates(probe.manifests, Source.PAGE),
        // 4. Other media files: network first, then page resource entries.
        toCandidates(networkMedia, Source.NETWORK) + toCandidates(probe.media, Source.PAGE)
    )

    /**
     * Parses the JSON value handed to an evaluateJavascript callback from [PROBE_JS].
     * Android JSON-encodes the script result, so a script returning a string yields a
     * quoted JSON string containing our JSON array of `tag|url` entries.
     */
    fun parseJsResult(raw: String?): PageProbe {
        val entries = parseJsonArray(raw)
        val config = ArrayList<String>()
        val video = ArrayList<String>()
        val manifests = ArrayList<String>()
        val media = ArrayList<String>()
        for (entry in entries) {
            val separator = entry.indexOf('|')
            if (separator <= 0) continue
            val url = entry.substring(separator + 1)
            when (entry.substring(0, separator)) {
                "cfg" -> config.add(url)
                "vid" -> video.add(url)
                "man" -> manifests.add(url)
                "med" -> media.add(url)
            }
        }
        return PageProbe(config, video, manifests, media)
    }

    private fun parseJsonArray(raw: String?): List<String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "null") return emptyList()
        val payload = when {
            text.startsWith("[") -> text
            text.startsWith("\"") -> decodeJsonString(text) ?: return emptyList()
            else -> return emptyList()
        }
        return parseQuotedStrings(payload)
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

    private fun parseQuotedStrings(text: String): List<String> {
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
     * Injected into the page to gather candidate URLs. Returns a JSON string of
     * `tag|url` entries, at most 80:
     *   cfg = manifest from player configuration, vid = main <video> source,
     *   man = other manifests, med = other media files.
     */
    val PROBE_JS: String = """
(function(){
  try{
    var MEDIA=/\.(m3u8|m3u|mpd|mp4|m4v|webm|mkv|mov|flv|f4v|3gp)(?![a-z0-9])/i;
    var MANIFEST=/\.(m3u8|m3u|mpd)(?![a-z0-9])/i;
    function abs(u){
      if(!u||typeof u!=='string')return '';
      u=u.trim();
      if(!u||u.indexOf('blob:')===0||u.indexOf('data:')===0)return '';
      try{
        var a=new URL(u,document.baseURI).href;
        return /^https?:/i.test(a)?a:'';
      }catch(e){return '';}
    }
    function isPreview(u){
      var p=u.toLowerCase().split('#')[0].split('?')[0];
      if(p.indexOf('/videos_screenshot')>=0||p.indexOf('/screenshot')>=0||p.indexOf('vidthumb')>=0)return true;
      var h=p.indexOf('://')>=0?p.split('://')[1].split('/')[0]:'';
      if(/(^|\.)bkcdn\.net$/.test(h)&&p.indexOf('/library/')>=0)return true;
      return false;
    }
    function add(arr,u){
      u=abs(u);
      if(!u||isPreview(u)||!MEDIA.test(u.split('#')[0]))return;
      if(arr.indexOf(u)<0)arr.push(u);
    }
    function addManifest(arr,u){
      u=abs(u);
      if(!u||isPreview(u)||!MANIFEST.test(u))return;
      if(arr.indexOf(u)<0)arr.push(u);
    }
    function addRaw(arr,u){
      u=abs(u);
      if(!u||isPreview(u))return;
      if(arr.indexOf(u)<0)arr.push(u);
    }
    var docs=[];
    function addDoc(d,depth){
      if(!d||!d.querySelectorAll||depth>3||docs.indexOf(d)>=0)return;
      docs.push(d);
      var fs;
      try{fs=d.querySelectorAll('iframe');}catch(e){return;}
      for(var i=0;i<fs.length;i++){
        try{var fd=fs[i].contentDocument;if(fd)addDoc(fd,depth+1);}catch(e){}
      }
    }
    addDoc(document,0);

    function score(v){
      try{
        var r=v.getBoundingClientRect?v.getBoundingClientRect():null;
        var w=r?r.width:(v.clientWidth||0),h=r?r.height:(v.clientHeight||0);
        var s=w*h;
        if(v.controls)s+=5000;
        if(!v.paused&&!v.ended)s+=10000;
        if(v.currentTime>0)s+=1000;
        return s;
      }catch(e){return 0;}
    }
    var best=null,bestScore=-1;
    for(var di=0;di<docs.length;di++){
      var vs;
      try{vs=docs[di].querySelectorAll('video');}catch(e){continue;}
      for(var vi=0;vi<vs.length;vi++){
        var sc=score(vs[vi]);
        if(sc>bestScore){bestScore=sc;best=vs[vi];}
      }
    }

    var probe={config:[],video:[],manifests:[],media:[]};
    if(best){
      addRaw(probe.video,best.currentSrc);
      addRaw(probe.video,best.src);
      try{
        var ss=best.querySelectorAll('source');
        for(var si=0;si<ss.length;si++){addRaw(probe.video,ss[si].src);addRaw(probe.video,ss[si].getAttribute('src'));}
        var ds=['data-src','data-video','data-video-url','data-url','data-m3u8','data-hls','data-file'];
        for(var dk=0;dk<ds.length;dk++)add(probe.video,best.getAttribute(ds[dk]));
      }catch(e){}
    }

    var scriptText='';
    for(var si2=0;si2<docs.length;si2++){
      try{
        var scs=docs[si2].querySelectorAll('script');
        for(var s2=0;s2<scs.length;s2++)scriptText+='\n'+(scs[s2].textContent||'');
      }catch(e){}
    }
    try{
      var cfgRe=/(["']?)(?:hlsUrl|hls_url|hls_urls|m3u8_url|m3u8Url|playlist_url|manifest_url|master_url)\1\s*[:=]\s*["']([^"']+)["']/gi;
      var cm;
      while((cm=cfgRe.exec(scriptText))!==null)addManifest(probe.config,cm[2]);
    }catch(e){}

    for(var pi=0;pi<docs.length;pi++){
      var es=[];
      try{
        if(docs[pi]===document)es=performance.getEntriesByType('resource')||[];
        else es=docs[pi].defaultView.performance.getEntriesByType('resource')||[];
      }catch(e){}
      for(var ei=0;ei<es.length;ei++){
        var name=es[ei].name;
        if(!name||isPreview(name))continue;
        if(MANIFEST.test(name))addManifest(probe.manifests,name);
        else if(MEDIA.test(name))add(probe.media,name);
      }
    }

    try{
      var html=document.documentElement?document.documentElement.innerHTML:'';
      var text=scriptText+'\n'+html;
      var mre=/https?:\/\/[^"'\s<>\\]+\.(?:m3u8|m3u|mpd)(?:\?[^"'\s<>\\]*)?/gi;
      var mm,lim=0;
      while((mm=mre.exec(text))!==null&&lim<30){addManifest(probe.manifests,mm[0]);lim++;}
    }catch(e){}

    for(var da=0;da<docs.length;da++){
      try{
        var nodes=docs[da].querySelectorAll('[data-m3u8],[data-hls],[data-video-url],[data-src],[data-file]');
        var dattrs=['data-m3u8','data-hls','data-video-url','data-src','data-file'];
        for(var ni=0;ni<nodes.length;ni++){
          for(var ai=0;ai<dattrs.length;ai++){
            var av=nodes[ni].getAttribute(dattrs[ai]);
            if(av&&MANIFEST.test(av))addManifest(probe.manifests,av);
          }
        }
      }catch(e){}
    }

    var out=[];
    function emit(tag,arr){for(var oi=0;oi<arr.length;oi++)out.push(tag+'|'+arr[oi]);}
    emit('cfg',probe.config);emit('vid',probe.video);emit('man',probe.manifests);emit('med',probe.media);
    return JSON.stringify(out.slice(0,80));
  }catch(e){return '[]';}
})()
""".trimIndent()
}
