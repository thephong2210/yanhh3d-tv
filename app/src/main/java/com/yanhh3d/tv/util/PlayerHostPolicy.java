package com.yanhh3d.tv.util;

import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class PlayerHostPolicy {

    private static final Set<String> PRESERVED_VIDEO_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "yanhh3d.ee",
            "streamfree.vip",
            "streamfreevip.vip",
            "ibyteimg.com",
            "tiktokcdn.com",
            "tiktokcdn-us.com",
            "byteoversea.com",
            "ibytedtos.com",
            "donghuavip18.com",
            "donghuavip19.com",
            "donghuavip20.com",
            "donghuavip21.com"
    )));

    private static final Set<String> BLOCKED_TRACKER_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "googletagmanager.com",
            "google-analytics.com",
            "analytics.google.com",
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "adservice.google.com",
            "pagead2.googlesyndication.com",
            "tpc.googlesyndication.com",
            "fundingchoicesmessages.google.com",
            "static.cloudflareinsights.com",
            "cloudflareinsights.com",
            "facebook.net",
            "connect.facebook.net",
            "mc.yandex.ru",
            "yandex.ru",
            "histats.com",
            "whos.amung.us",
            "amung.us",
            "hotjar.com",
            "scorecardresearch.com",
            "quantserve.com",
            "clarity.ms",
            "popads.net",
            "popcash.net",
            "propellerads.com",
            "propush.me",
            "adsterra.com",
            "effectivegatecpm.com",
            "highperformanceformat.com",
            "profitabledisplaynetwork.com",
            "topcreativeformat.com",
            "onclickalgo.com",
            "onclkds.com",
            "acscdn.com",
            "alwingulla.com",
            "adtng.com",
            "juicyads.com",
            "exoclick.com",
            "trafficjunky.net",
            "hilltopads.net",
            "clickadu.com",
            "galaksion.com",
            "mgid.com",
            "taboola.com",
            "outbrain.com",
            "adskeeper.com",
            "monetag.com",
            "adnxs.com",
            "criteo.com",
            "pubmatic.com",
            "rubiconproject.com",
            "openx.net",
            "casalemedia.com",
            "bidswitch.net",
            "betweendigital.com",
            "betterbanner.com",
            "365vui.com",
            "syndication.exosrv.com",
            "a.magsrv.com",
            "realsrv.com",
            "tsyndicate.com",
            "ad-maven.com",
            "admaven.com",
            "richpush.co",
            "pushub.net",
            "notifpush.com",
            "2mdn.net",
            "doubleverify.com",
            "moatads.com",
            "adsrvr.org",
            "smartadserver.com",
            "mc.yandex.com",
            "yandex.com",
            "onclickperformance.com",
            "pemsrv.com",
            "bidgear.com",
            "revcontent.com",
            "pushwoosh.com",
            "onesignal.com",
            "adskeeper.co.uk",
            "trafficstars.com",
            "popunderjs.com"
    )));

    private static final String HLS_BRIDGE_IIFE =
            "(function(p,cfg){try{"
                    + "var post=function(ev,v){try{if(window.parent&&window.parent!==window){"
                    + "window.parent.postMessage({__yanhhEvt:ev,paused:!!(v&&v.paused),muted:!!(v&&v.muted),t:v?Number(v.currentTime||0):0,d:v?Number(v.duration||0):0},\"*\");"
                    + "}}catch(_){}};"
                    + "if(p&&p.playerId){window.__yanhhPlayerId=p.playerId;}"
                    + "var h=p&&p.hlsjs;"
                    + "var drm=(cfg&&cfg.__yanhhDrm)||(cfg&&cfg.drmSystems&&cfg.drmSystems[\"url.streamingkeydelivery\"])||null;"
                    + "var flushFn=(cfg&&cfg.__yanhhFlush)||(drm&&drm.flush)||null;"
                    + "var genFn=(cfg&&cfg.__yanhhGen)||(drm&&drm.generic)||null;"
                    + "if(h){window.__yanhhHls=h;}"
                    + "if(drm){window.__yanhhDrm=drm;}"
                    + "if(typeof flushFn===\"function\"){window.__yanhhFlush=flushFn;}"
                    + "if(typeof genFn===\"function\"){window.__yanhhGen=genFn;}"
                    + "if(window.name===\"yanhhNative\"&&h&&typeof flushFn===\"function\"&&!h.__yanhhNativeHooked){"
                    + "h.__yanhhNativeHooked=!0;"
                    + "window.__yanhhNativeSent=!1;"
                    + "h.on(\"hlsLevelLoaded\",function(_ev,data){try{"
                    + "if(window.__yanhhNativeSent)return;"
                    + "var d=data&&data.details;"
                    + "if(!d||d.live||!Array.isArray(d.fragments)||d.fragments.length===0)return;"
                    + "var frags=d.fragments.filter(function(f){return f&&f.sn!==\"initSegment\";});"
                    + "if(frags.length===0)return;"
                    + "var unsupportedEncrypted=frags.some(function(f){"
                    + "var kd=f.decryptdata;"
                    + "if(!kd)return !1;"
                    + "var m=String(kd.method||\"\").toUpperCase();"
                    + "if(m===\"\"||m===\"NONE\")return !1;"
                    + "if(m===\"AES-128\"&&kd.uri&&!kd.key)return !1;"
                    + "return m===\"AES-256\"||m===\"SAMPLE-AES-CENC\"||m===\"SAMPLE-AES-CTR\"||!!kd.key;"
                    + "});"
                    + "if(unsupportedEncrypted)return;"
                    + "window.__yanhhNativeSent=!0;"
                    + "window.__yanhhFrags=frags;"
                    + "try{h.stopLoad();}catch(_){}"
                    + "try{h.detachMedia();}catch(_){}"
                    + "h.startLoad=function(){};"
                    + "h.attachMedia=function(){};"
                    + "try{var jw=window.jwplayer?(window.__yanhhPlayerId?window.jwplayer(window.__yanhhPlayerId):window.jwplayer()):null;"
                    + "if(jw&&typeof jw.pause===\"function\"){jw.pause();}}catch(_){}"
                    + "try{var stEl=document.createElement(\"style\");"
                    + "stEl.textContent=\"html,body,*{display:none!important;animation:none!important;transition:none!important;}\";"
                    + "var hostEl=document.head||document.documentElement;"
                    + "if(hostEl){hostEl.appendChild(stEl);}}catch(_){}"
                    + "var st=0;"
                    + "try{"
                    + "if(h.config&&typeof h.config.startPosition===\"number\"&&h.config.startPosition>0){"
                    + "st=Math.floor(h.config.startPosition);"
                    + "}else{"
                    + "var el=document.querySelector(\"[data-starttime]\");"
                    + "if(el){st=parseInt(el.getAttribute(\"data-starttime\")||\"0\",10)||0;}"
                    + "}"
                    + "}catch(_){}"
                    + "var out={"
                    + "targetduration:Math.max(1,Math.ceil(Number(d.targetduration||10))),"
                    + "totalduration:Number(d.totalduration||0),"
                    + "starttime:st>0?st:0,"
                    + "fragments:frags.map(function(f,idx){"
                    + "var kd=f.decryptdata;"
                    + "var km=(kd&&kd.method)?String(kd.method).toUpperCase():\"\";"
                    + "var ku=(kd&&kd.uri)?String(kd.uri):\"\";"
                    + "var kiv=\"\";"
                    + "if(kd&&kd.iv&&kd.iv.length){kiv=\"0x\";for(var j=0;j<kd.iv.length;j++){var hx=kd.iv[j].toString(16);kiv+=(hx.length<2?\"0\":\"\")+hx;}}"
                    + "return {i:idx,d:Number(f.duration||10),u:String(f.url||\"\"),km:km,ku:ku,kiv:kiv,disc:!!f.ccChanged};"
                    + "})"
                    + "};"
                    + "if(window.parent&&window.parent!==window){"
                    + "window.parent.postMessage({__yanhhNativeManifest:out},\"*\");"
                    + "}"
                    + "}catch(_){}});"
                    + "}"
                    + "if(!window.__yanhhCmdBound){window.__yanhhCmdBound=!0;"
                    + "window.addEventListener(\"message\",function(e){try{"
                    + "if(!e||!e.data)return;"
                    + "if(e.data.__yanhhResolveFrag){"
                    + "var req=e.data.__yanhhResolveFrag;"
                    + "var idx=Number(req.index);"
                    + "var rid=req.id;"
                    + "var frags=window.__yanhhFrags;"
                    + "var hls=window.__yanhhHls;"
                    + "var dObj=window.__yanhhDrm;"
                    + "var fFn=window.__yanhhFlush;"
                    + "var gFn=window.__yanhhGen;"
                    + "var reply=function(url,err){try{if(window.parent&&window.parent!==window){"
                    + "window.parent.postMessage({__yanhhFragResolved:{id:rid,index:idx,url:url||\"\",err:err||\"\"}},\"*\");"
                    + "}}catch(_){}};"
                    + "if(!frags||!frags[idx]||!hls){reply(\"\",\"missing_frag\");return;}"
                    + "var orig=frags[idx];"
                    + "var clone=Object.assign(Object.create(Object.getPrototypeOf(orig)),orig);"
                    + "var fn=fFn;"
                    + "try{if(dObj&&typeof gFn===\"function\"){var k=gFn();if(k&&typeof dObj[k]===\"function\"){fn=dObj[k];}}}catch(_){}"
                    + "if(typeof fn!==\"function\"){reply(clone.url||\"\",\"no_flush\");return;}"
                    + "Promise.resolve(fn(hls,clone)).then(function(out){"
                    + "var u=(out&&out.url)||(clone&&clone.url)||\"\";"
                    + "reply(u,\"\");"
                    + "}).catch(function(err){reply(\"\",String(err&&err.message?err.message:err));});"
                    + "return;"
                    + "}"
                    + "if(e.data.__yanhhCmd!==\"play\")return;"
                    + "var jw=window.jwplayer?(window.__yanhhPlayerId?window.jwplayer(window.__yanhhPlayerId):window.jwplayer()):null;"
                    + "if(jw&&typeof jw.getState===\"function\"&&typeof jw.play===\"function\"){"
                    + "var st=jw.getState();"
                    + "if(st===\"idle\"||st===\"paused\"){jw.play({reason:\"autostart\"});return;}"
                    + "}"
                    + "var av=window.__yanhhActiveVideo||document.querySelector(\"video\");"
                    + "if(av&&av.paused){av.play().catch(function(){});}"
                    + "}catch(_){}});"
                    + "}"
                    + "var v=p&&p.video;"
                    + "if(v){window.__yanhhActiveVideo=v;v.__yanhhPlayingSent=!1;"
                    + "if(!v.__yanhhHooked){v.__yanhhHooked=!0;"
                    + "v.addEventListener(\"playing\",function(){v.__yanhhPlayingSent=!0;post(\"playing\",v);});"
                    + "v.addEventListener(\"pause\",function(){if(v.paused&&!v.ended)post(\"pause\",v);});"
                    + "v.addEventListener(\"waiting\",function(){post(\"waiting\",v);});"
                    + "v.addEventListener(\"ended\",function(){post(\"ended\",v);});"
                    + "v.addEventListener(\"timeupdate\",function(){if(!v.__yanhhPlayingSent&&!v.paused&&v.currentTime>0){v.__yanhhPlayingSent=!0;post(\"playing\",v);}"
                    + "var now=Date.now();if(!v.paused&&v.currentTime>3&&(!v.__yanhhLastProg||now-v.__yanhhLastProg>=10000)){v.__yanhhLastProg=now;post(\"progress\",v);}});"
                    + "}"
                    + "if(!v.paused&&!v.__yanhhPlayingSent){v.__yanhhPlayingSent=!0;post(\"playing\",v);}"
                    + "}"
                    + "}catch(_){}})(this,o)";
    private static final java.util.regex.Pattern HLS_PATCH_INIT_REGEX =
            java.util.regex.Pattern.compile("o\\.appendErrorMaxRetry=1,this\\.hlsjs=new ([A-Za-z0-9_$]+)\\(o\\)");
    private static final String HLS_PATCH_INIT_REPLACEMENT =
            "(o.__yanhhDrm=(o&&o.drmSystems&&o.drmSystems[\"url.streamingkeydelivery\"])||null),"
                    + "(o.__yanhhFlush=o.__yanhhDrm&&o.__yanhhDrm.flush),"
                    + "(o.__yanhhGen=o.__yanhhDrm&&o.__yanhhDrm.generic),"
                    + "o.appendErrorMaxRetry=1,o.lowLatencyMode=!1,o.maxBufferLength=14,o.maxMaxBufferLength=22,"
                    + "o.backBufferLength=5,o.frontBufferFlushThreshold=20,o.maxBufferSize=48e6,"
                    + "o.capLevelOnFPSDrop=!0,o.capLevelToPlayerSize=!0,this.hlsjs=new Dl(o),"
                    + HLS_BRIDGE_IIFE;
    private static final String JW_PATCH_AUTOSTART_TARGET =
            "autoStartOnStarttime:!0,autostart:!1";
    private static final String JW_PATCH_AUTOSTART_REPLACEMENT =
            "autoStartOnStarttime:!0,autostart:!0";
    private static final String JW_PATCH_AUTOSTART_ALT_TARGET =
            ",autostart:!1,allowFullscreen:";
    private static final String JW_PATCH_AUTOSTART_ALT_REPLACEMENT =
            ",autostart:!0,allowFullscreen:";
    private static final String HLS_PATCH_BACK_FRONT_TARGET =
            "backBufferLength:1/0,frontBufferFlushThreshold:1/0";
    private static final String HLS_PATCH_BACK_FRONT_REPLACEMENT =
            "backBufferLength:5,frontBufferFlushThreshold:20";
    private static final String HLS_PATCH_MAX_BUF_TARGET = "maxBufferLength:30";
    private static final String HLS_PATCH_MAX_BUF_REPLACEMENT = "maxBufferLength:14";
    private static final String HLS_PATCH_MAX_MAX_BUF_TARGET = "maxMaxBufferLength:600";
    private static final String HLS_PATCH_MAX_MAX_BUF_REPLACEMENT = "maxMaxBufferLength:22";
    private static final String HLS_PATCH_MAX_SIZE_TARGET = "maxBufferSize:6e7";
    private static final String HLS_PATCH_MAX_SIZE_REPLACEMENT = "maxBufferSize:48e6";
    private static final String HLS_PATCH_ELSE_BUF_TARGET = "else this.maxBufferLength=25";
    private static final String HLS_PATCH_ELSE_BUF_REPLACEMENT = "else this.maxBufferLength=14";

    private PlayerHostPolicy() {}

    public static boolean isAutoplayEmbedHost(String host) {
        String lower = normalizeHost(host);
        if (lower.isEmpty()) {
            return false;
        }
        return matchesDomain(lower, "streamfree.vip") || matchesDomain(lower, "streamfreevip.vip");
    }

    private static String extractStreamfreeJsPath(String url) {
        if (url == null || url.trim().isEmpty()) {
            return null;
        }
        String trimmed = url.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return null;
        }
        String host = extractHost(trimmed);
        if (!isAutoplayEmbedHost(host)) {
            return null;
        }
        String cleanPath = stripQueryAndFragment(lower);
        return cleanPath.endsWith(".js") ? cleanPath : null;
    }

    public static boolean isHlsProviderScriptUrl(String url) {
        String cleanPath = extractStreamfreeJsPath(url);
        return cleanPath != null && cleanPath.contains("/public/js/provider.hlsjs.");
    }

    public static boolean isJwPlayerScriptUrl(String url) {
        String cleanPath = extractStreamfreeJsPath(url);
        if (cleanPath == null) {
            return false;
        }
        int idx = cleanPath.indexOf("/public/js/");
        if (idx < 0) {
            return false;
        }
        String file = cleanPath.substring(idx + "/public/js/".length());
        if ("jwplayer.js".equals(file)) {
            return true;
        }
        if (!file.startsWith("jwplayer.")) {
            return false;
        }
        String hash = file.substring("jwplayer.".length(), file.length() - 3);
        if (hash.isEmpty()) {
            return false;
        }
        for (int i = 0; i < hash.length(); i++) {
            char c = hash.charAt(i);
            boolean valid = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || c == '-' || c == '_';
            if (!valid) {
                return false;
            }
        }
        return true;
    }

    /**
     * Enables JWPlayer autostart inside streamfree embeds where WebView already permits autoplay.
     */
    public static String patchJwPlayerScript(String script) {
        if (script == null || script.isEmpty()) {
            return null;
        }
        if (script.contains(JW_PATCH_AUTOSTART_TARGET)) {
            return script.replace(JW_PATCH_AUTOSTART_TARGET, JW_PATCH_AUTOSTART_REPLACEMENT);
        }
        if (script.contains(JW_PATCH_AUTOSTART_ALT_TARGET)) {
            return script.replace(JW_PATCH_AUTOSTART_ALT_TARGET, JW_PATCH_AUTOSTART_ALT_REPLACEMENT);
        }
        return null;
    }

    public static String getHeaderIgnoreCase(Map<String, String> headers, String headerName) {
        if (headers == null || headerName == null || headerName.isEmpty()) {
            return null;
        }
        String direct = headers.get(headerName);
        if (direct != null) {
            return direct;
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(headerName)) {
                return entry.getValue();
            }
        }
        return null;
    }

    public static Map<String, String> buildHlsPatchCorsHeaders(Map<String, String> requestHeaders) {
        Map<String, String> headers = new HashMap<>();
        String origin = getHeaderIgnoreCase(requestHeaders, "Origin");
        if (origin != null && !origin.trim().isEmpty() && !"null".equalsIgnoreCase(origin.trim())) {
            headers.put("Access-Control-Allow-Origin", origin.trim());
            headers.put("Access-Control-Allow-Credentials", "true");
            headers.put("Vary", "Origin");
        } else {
            headers.put("Access-Control-Allow-Origin", "*");
        }
        headers.put("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS");
        headers.put("Cache-Control", "public, max-age=3600");
        headers.put("Content-Type", "application/javascript; charset=utf-8");
        return headers;
    }

    public static String patchHlsProviderScript(String script) {
        if (script == null || script.isEmpty()) {
            return null;
        }
        String out = script;
        boolean matched = false;
        java.util.regex.Matcher initMatcher = HLS_PATCH_INIT_REGEX.matcher(out);
        if (initMatcher.find()) {
            String ctor = initMatcher.group(1);
            String replacement = HLS_PATCH_INIT_REPLACEMENT.replace("new Dl(o)", "new " + ctor + "(o)");
            out = initMatcher.replaceFirst(java.util.regex.Matcher.quoteReplacement(replacement));
            matched = true;
        }
        if (out.contains(HLS_PATCH_BACK_FRONT_TARGET)) {
            out = out.replace(HLS_PATCH_BACK_FRONT_TARGET, HLS_PATCH_BACK_FRONT_REPLACEMENT);
            matched = true;
        }
        if (out.contains(HLS_PATCH_MAX_BUF_TARGET)) {
            out = out.replace(HLS_PATCH_MAX_BUF_TARGET, HLS_PATCH_MAX_BUF_REPLACEMENT);
            matched = true;
        }
        if (out.contains(HLS_PATCH_MAX_MAX_BUF_TARGET)) {
            out = out.replace(HLS_PATCH_MAX_MAX_BUF_TARGET, HLS_PATCH_MAX_MAX_BUF_REPLACEMENT);
            matched = true;
        }
        if (out.contains(HLS_PATCH_MAX_SIZE_TARGET)) {
            out = out.replace(HLS_PATCH_MAX_SIZE_TARGET, HLS_PATCH_MAX_SIZE_REPLACEMENT);
            matched = true;
        }
        if (out.contains(HLS_PATCH_ELSE_BUF_TARGET)) {
            out = out.replace(HLS_PATCH_ELSE_BUF_TARGET, HLS_PATCH_ELSE_BUF_REPLACEMENT);
            matched = true;
        }
        return matched ? out : null;
    }

    public static boolean isPreservedVideoHost(String host) {
        String lower = normalizeHost(host);
        if (lower.isEmpty()) {
            return false;
        }
        for (String allowed : PRESERVED_VIDEO_HOSTS) {
            if (matchesDomain(lower, allowed)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBlockedTrackerHost(String host) {
        String lower = normalizeHost(host);
        if (lower.isEmpty()) {
            return false;
        }
        if (isPreservedVideoHost(lower)) {
            return false;
        }
        for (String blocked : BLOCKED_TRACKER_HOSTS) {
            if (matchesDomain(lower, blocked)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isAllowedNavigationHost(String host, String currentIframeHost) {
        return isAllowedNavigationHost(host, currentIframeHost, null);
    }

    public static boolean isAllowedNavigationHost(String host, String currentIframeHost, String activeBaseHost) {
        String lower = normalizeHost(host);
        if (lower.isEmpty()) {
            return false;
        }
        if (isBlockedTrackerHost(lower)) {
            return false;
        }
        if (matchesDomain(lower, "yanhh3d.ee")
                || matchesDomain(lower, "streamfree.vip")
                || matchesDomain(lower, "streamfreevip.vip")) {
            return true;
        }
        String normBase = normalizeHost(activeBaseHost);
        if (!normBase.isEmpty() && matchesDomain(lower, normBase)) {
            return true;
        }
        String normIframe = normalizeHost(currentIframeHost);
        if (!normIframe.isEmpty()) {
            return matchesDomain(lower, normIframe);
        }
        return false;
    }

    public static boolean isHttpOrHttpsUrl(String url) {
        if (url == null) {
            return false;
        }
        String trimmed = url.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x20 || c == 0x7F) {
                return false;
            }
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return false;
        }
        return !extractHost(trimmed).isEmpty();
    }

    public static String escapeHtmlAttr(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                default: sb.append(c); break;
            }
        }
        return sb.toString();
    }

    public static boolean isPlayerMountResource(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.contains("jwplayer.core.controls")
                || lower.contains("provider.hlsjs")
                || lower.contains("provider.html5")
                || lower.contains("/heatmap")
                || lower.contains(".m3u8")
                || lower.contains(".mp4");
    }

    public static boolean isCriticalHttpFailure(
            int statusCode,
            boolean isForMainFrame,
            String reqUrl,
            String currentIframeUrl,
            String currentIframeHost,
            String acceptHeader) {
        if (statusCode < 400 || reqUrl == null || reqUrl.isEmpty()) {
            return false;
        }
        String lowerUrl = reqUrl.toLowerCase(Locale.ROOT);
        String cleanPathUrl = stripQueryAndFragment(lowerUrl);
        String reqHost = extractHost(lowerUrl);
        if (isBlockedTrackerHost(reqHost)) {
            return false;
        }
        if (lowerUrl.contains("favicon.ico")
                || lowerUrl.contains("/heatmap")
                || lowerUrl.contains("/cdn-cgi/rum")
                || cleanPathUrl.endsWith(".png")
                || cleanPathUrl.endsWith(".jpg")
                || cleanPathUrl.endsWith(".jpeg")
                || cleanPathUrl.endsWith(".webp")
                || cleanPathUrl.endsWith(".gif")
                || cleanPathUrl.endsWith(".svg")
                || cleanPathUrl.endsWith(".woff")
                || cleanPathUrl.endsWith(".woff2")
                || cleanPathUrl.endsWith(".ttf")
                || cleanPathUrl.endsWith(".css")) {
            return false;
        }
        if (isForMainFrame) {
            return true;
        }
        if (currentIframeUrl != null && !currentIframeUrl.isEmpty() && sameEndpoint(lowerUrl, currentIframeUrl.toLowerCase(Locale.ROOT))) {
            return true;
        }
        if (cleanPathUrl.endsWith(".m3u8") || cleanPathUrl.endsWith(".mp4")
                || lowerUrl.contains(".m3u8") || lowerUrl.contains(".mp4")) {
            return true;
        }
        boolean isEmbedHost = matchesDomain(reqHost, "streamfree.vip")
                || matchesDomain(reqHost, "streamfreevip.vip")
                || (currentIframeHost != null && !currentIframeHost.isEmpty() && matchesDomain(reqHost, currentIframeHost.toLowerCase(Locale.ROOT)));
        if (!isEmbedHost) {
            return false;
        }
        String acceptLower = acceptHeader == null ? "" : acceptHeader.toLowerCase(Locale.ROOT);
        return acceptLower.contains("text/html")
                || lowerUrl.contains("/embed/")
                || lowerUrl.contains("/api/")
                || lowerUrl.contains("/sources")
                || cleanPathUrl.endsWith(".js");
    }

    public static String extractHost(String url) {
        if (url == null || url.trim().isEmpty()) {
            return "";
        }
        try {
            URI uri = URI.create(url.trim());
            String host = uri.getHost();
            if (host != null && !host.isEmpty()) {
                return host.toLowerCase(Locale.ROOT);
            }
        } catch (Exception ignored) {
        }
        String s = url.trim().toLowerCase(Locale.ROOT);
        int schemeIdx = s.indexOf("://");
        if (schemeIdx >= 0) {
            s = s.substring(schemeIdx + 3);
        }
        int slashIdx = s.length();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/' || c == '\\' || c == '?' || c == '#') {
                slashIdx = i;
                break;
            }
        }
        s = s.substring(0, slashIdx);
        int atIdx = s.lastIndexOf('@');
        if (atIdx >= 0) {
            s = s.substring(atIdx + 1);
        }
        if (s.startsWith("[")) {
            int closeBracket = s.indexOf(']');
            return closeBracket > 1 ? s.substring(1, closeBracket) : "";
        }
        int portIdx = s.indexOf(':');
        if (portIdx >= 0) {
            s = s.substring(0, portIdx);
        }
        return s;
    }

    private static String normalizeHost(String host) {
        if (host == null) {
            return "";
        }
        String lower = host.trim().toLowerCase(Locale.ROOT);
        while (lower.endsWith(".")) {
            lower = lower.substring(0, lower.length() - 1);
        }
        return lower;
    }

    private static boolean sameEndpoint(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        return stripFragmentAndTrailingSlash(a).equals(stripFragmentAndTrailingSlash(b));
    }

    private static String stripQueryAndFragment(String url) {
        int q = url.indexOf('?');
        int h = url.indexOf('#');
        int cut = -1;
        if (q >= 0 && h >= 0) {
            cut = Math.min(q, h);
        } else if (q >= 0) {
            cut = q;
        } else if (h >= 0) {
            cut = h;
        }
        return cut >= 0 ? url.substring(0, cut) : url;
    }

    private static String stripFragmentAndTrailingSlash(String url) {
        int hash = url.indexOf('#');
        String out = hash >= 0 ? url.substring(0, hash) : url;
        while (out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    private static boolean matchesDomain(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }
}
