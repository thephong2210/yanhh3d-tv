package com.yanhh3d.tv;

import com.yanhh3d.tv.util.PlayerHostPolicy;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class PlayerHostPolicyTest {

    @Test
    public void blockedTrackerHosts_blocksAdsAndTrackersWhilePreservingVideoHosts() {
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("www.googletagmanager.com"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("google-analytics.com"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("pagead2.googlesyndication.com"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("static.cloudflareinsights.com"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("cdn.popads.net"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("s10.histats.com"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("syndication.exosrv.com"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("effectivegatecpm.com"));

        // Preserved core site & video CDN hosts must never be blocked
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("yanhh3d.ee"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("www.yanhh3d.ee"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("streamfree.vip"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("edge1.streamfree.vip"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("streamfreevip.vip"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("cdn.streamfreevip.vip"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("ibyteimg.com"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("p16-sign-sg.ibyteimg.com"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("p19-ad-site-sign-sg.tiktokcdn.com"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("photos.donghuavip18.com"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("cdn.doubleverify.com"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("scripts.moatads.com"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("cdn.onesignal.com"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost(""));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost(null));
    }

    @Test
    public void allowedNavigationHost_restrictsRedirectsToTrustedEmbeds() {
        assertTrue(PlayerHostPolicy.isAllowedNavigationHost("yanhh3d.ee", "streamfree.vip"));
        assertTrue(PlayerHostPolicy.isAllowedNavigationHost("streamfree.vip", "streamfree.vip"));
        assertTrue(PlayerHostPolicy.isAllowedNavigationHost("sub.streamfree.vip", "streamfree.vip"));
        assertTrue(PlayerHostPolicy.isAllowedNavigationHost("streamfreevip.vip", "streamfree.vip"));
        assertTrue(PlayerHostPolicy.isAllowedNavigationHost("custom-mirror.example", "custom-mirror.example"));

        assertFalse(PlayerHostPolicy.isAllowedNavigationHost("popads.net", "streamfree.vip"));
        assertFalse(PlayerHostPolicy.isAllowedNavigationHost("evil-redirect.com", "streamfree.vip"));
        assertFalse(PlayerHostPolicy.isAllowedNavigationHost("", "streamfree.vip"));
        assertFalse(PlayerHostPolicy.isAllowedNavigationHost(null, null));
    }

    @Test
    public void playerMountResource_matchesMountChunksAndNotInitialScriptLoader() {
        assertTrue(PlayerHostPolicy.isPlayerMountResource("https://streamfree.vip/public/js/jwplayer.core.controls.js"));
        assertTrue(PlayerHostPolicy.isPlayerMountResource("https://streamfree.vip/public/js/provider.hlsjs.js"));
        assertTrue(PlayerHostPolicy.isPlayerMountResource("https://streamfree.vip/public/js/provider.html5.js"));
        assertTrue(PlayerHostPolicy.isPlayerMountResource("https://streamfree.vip/heatmap/UzC1XABG"));
        assertTrue(PlayerHostPolicy.isPlayerMountResource("https://p16-sign.ibyteimg.com/master.m3u8"));

        // Initial <head> jwplayer bundle loads even on dead embed pages; should not falsely mark mounted
        assertFalse(PlayerHostPolicy.isPlayerMountResource("https://streamfree.vip/public/js/jwplayer.5f8bd87f.js"));
        assertFalse(PlayerHostPolicy.isPlayerMountResource("https://streamfree.vip/public/static/app.15de130c.js"));
        assertFalse(PlayerHostPolicy.isPlayerMountResource(""));
        assertFalse(PlayerHostPolicy.isPlayerMountResource(null));
    }

    @Test
    public void criticalHttpFailure_triggersOnEmbedAndStreamErrorsNotTrackersOrAssets() {
        String iframe = "https://streamfree.vip/embed/vt/UzC1XABG";
        String host = "streamfree.vip";

        assertTrue(PlayerHostPolicy.isCriticalHttpFailure(404, false, iframe, iframe, host, "text/html"));
        assertTrue(PlayerHostPolicy.isCriticalHttpFailure(502, false, "https://streamfreevip.vip/embed/v/abc", iframe, host, "text/html"));
        assertTrue(PlayerHostPolicy.isCriticalHttpFailure(500, true, "https://yanhh3d.ee/", iframe, host, "text/html"));
        assertTrue(PlayerHostPolicy.isCriticalHttpFailure(403, false, "https://p16.ibyteimg.com/playlist.m3u8", iframe, host, "*/*"));
        assertTrue(PlayerHostPolicy.isCriticalHttpFailure(503, false, "https://streamfree.vip/api/sources", iframe, host, "application/json"));
        assertTrue(PlayerHostPolicy.isCriticalHttpFailure(404, false, "https://streamfree.vip/public/static/app.15de130c.js?v=2", iframe, host, "*/*"));

        // Ignore 2xx/3xx and non-critical errors
        assertFalse(PlayerHostPolicy.isCriticalHttpFailure(200, false, iframe, iframe, host, "text/html"));
        assertFalse(PlayerHostPolicy.isCriticalHttpFailure(302, false, iframe, iframe, host, "text/html"));
        assertFalse(PlayerHostPolicy.isCriticalHttpFailure(404, false, "https://streamfree.vip/heatmap/123", iframe, host, "*/*"));
        assertFalse(PlayerHostPolicy.isCriticalHttpFailure(404, false, "https://streamfree.vip/cdn-cgi/rum?foo=1", iframe, host, "*/*"));
        assertFalse(PlayerHostPolicy.isCriticalHttpFailure(404, false, "https://streamfree.vip/favicon.ico", iframe, host, "*/*"));
        assertFalse(PlayerHostPolicy.isCriticalHttpFailure(404, false, "https://www.googletagmanager.com/gtag/js", iframe, host, "*/*"));
        assertFalse(PlayerHostPolicy.isCriticalHttpFailure(404, false, "https://streamfree.vip/public/static/app.css?ver=123", iframe, host, "text/css"));
        assertFalse(PlayerHostPolicy.isCriticalHttpFailure(404, false, "https://streamfree.vip/poster.png?w=300", iframe, host, "image/png"));
    }

    @Test
    public void hlsProviderScriptUrl_matchesOnlyStreamfreeHlsProviderJs() {
        assertTrue(PlayerHostPolicy.isHlsProviderScriptUrl("https://streamfree.vip/public/js/provider.hlsjs.17f0c66f.js"));
        assertTrue(PlayerHostPolicy.isHlsProviderScriptUrl("https://streamfree.vip/public/js/provider.hlsjs.17f0c66f.js?v=2#frag"));
        assertTrue(PlayerHostPolicy.isHlsProviderScriptUrl("https://cdn.streamfree.vip/public/js/provider.hlsjs.js"));
        assertTrue(PlayerHostPolicy.isHlsProviderScriptUrl("https://streamfreevip.vip/public/js/provider.hlsjs.abc.js"));

        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl("https://streamfree.vip/public/static/app.15de130c.js"));
        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl("https://streamfree.vip/public/js/jwplayer.5f8bd87f.js"));
        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl("https://streamfree.vip/embed/vt/UzC1XABG"));
        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl("https://streamfree.vip/public/js/provider.hlsjs.17f0c66f.js.map"));
        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl("https://evil.com/public/js/provider.hlsjs.17f0c66f.js"));
        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl("https://notstreamfree.vip/public/js/provider.hlsjs.17f0c66f.js"));
        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl("ftp://streamfree.vip/public/js/provider.hlsjs.17f0c66f.js"));
        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl("https://streamfree.vip@evil.com/public/js/provider.hlsjs.17f0c66f.js?bad=[1]"));
        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl(""));
        assertFalse(PlayerHostPolicy.isHlsProviderScriptUrl(null));
    }

    @Test
    public void hlsPatchCorsHeaders_handlesOriginCaseInsensitively() {
        Map<String, String> noOrigin = new HashMap<>();
        noOrigin.put("referer", "https://streamfree.vip/embed/vt/UzC1XABG");
        assertEquals("https://streamfree.vip/embed/vt/UzC1XABG",
                PlayerHostPolicy.getHeaderIgnoreCase(noOrigin, "Referer"));
        Map<String, String> wildcardHeaders = PlayerHostPolicy.buildHlsPatchCorsHeaders(noOrigin);
        assertEquals("*", wildcardHeaders.get("Access-Control-Allow-Origin"));
        assertNull(wildcardHeaders.get("Access-Control-Allow-Credentials"));

        Map<String, String> withOrigin = new HashMap<>();
        withOrigin.put("origin", "https://streamfree.vip");
        Map<String, String> originHeaders = PlayerHostPolicy.buildHlsPatchCorsHeaders(withOrigin);
        assertEquals("https://streamfree.vip", originHeaders.get("Access-Control-Allow-Origin"));
        assertEquals("true", originHeaders.get("Access-Control-Allow-Credentials"));
        assertEquals("Origin", originHeaders.get("Vary"));
    }

    @Test
    public void patchHlsProviderScript_capsBuffersWhenTokensMatchAndReturnsNullOtherwise() {
        String sample = "var cfg={initialLiveManifestSize:1,maxBufferLength:30,"
                + "backBufferLength:1/0,frontBufferFlushThreshold:1/0,startOnSegmentBoundary:!1,"
                + "maxBufferSize:6e7,maxMaxBufferLength:600};"
                + "function init(o){o.appendErrorMaxRetry=1,this.hlsjs=new Dl(o)}"
                + "function load(x){if(x)foo();else this.maxBufferLength=25}";

        String patched = PlayerHostPolicy.patchHlsProviderScript(sample);
        assertNotNull(patched);
        assertTrue(patched.contains("o.appendErrorMaxRetry=1,o.lowLatencyMode=!1,o.maxBufferLength=14,"
                + "o.maxMaxBufferLength=22,o.backBufferLength=5,o.frontBufferFlushThreshold=20,"
                + "o.maxBufferSize=48e6,o.capLevelOnFPSDrop=!0,o.capLevelToPlayerSize=!0,this.hlsjs=new Dl(o)"));
        assertTrue(patched.contains("backBufferLength:5,frontBufferFlushThreshold:20"));
        assertTrue(patched.contains("maxBufferLength:14"));
        assertTrue(patched.contains("maxMaxBufferLength:22"));
        assertTrue(patched.contains("maxBufferSize:48e6"));
        assertTrue(patched.contains("else this.maxBufferLength=14"));

        assertFalse(patched.contains("backBufferLength:1/0"));
        assertFalse(patched.contains("frontBufferFlushThreshold:1/0"));
        assertFalse(patched.contains("maxBufferLength:30"));
        assertFalse(patched.contains("maxMaxBufferLength:600"));
        assertFalse(patched.contains("maxBufferSize:6e7"));
        assertFalse(patched.contains("else this.maxBufferLength=25"));

        // Partial match still patches safely
        String partial = "x=1;o.appendErrorMaxRetry=1,this.hlsjs=new Dl(o);y=2;";
        String partialPatched = PlayerHostPolicy.patchHlsProviderScript(partial);
        assertNotNull(partialPatched);
        assertTrue(partialPatched.contains("o.maxBufferSize=48e6"));
        assertTrue(partialPatched.contains("__yanhhEvt"));
        assertTrue(partialPatched.contains("__yanhhCmd"));
        assertTrue(partialPatched.contains("__yanhhNativeManifest"));
        assertTrue(partialPatched.contains("__yanhhResolveFrag"));
        assertTrue(partialPatched.contains("__yanhhFragResolved"));
        assertTrue(partialPatched.contains("o.__yanhhDrm"));
        assertTrue(partialPatched.contains("o.__yanhhFlush"));

        assertTrue(PlayerHostPolicy.isPreservedVideoHost("photos.donghuavip20.com"));
        assertFalse(PlayerHostPolicy.isBlockedTrackerHost("photos.donghuavip20.com"));

        // Unknown / changed upstream bundle returns null to trigger transparent WebView fallback
        assertNull(PlayerHostPolicy.patchHlsProviderScript("console.log('unrelated');"));
        assertNull(PlayerHostPolicy.patchHlsProviderScript(""));
        assertNull(PlayerHostPolicy.patchHlsProviderScript(null));
    }

    @Test
    public void jwPlayerScriptUrl_matchesMainBundleOnly() {
        assertTrue(PlayerHostPolicy.isJwPlayerScriptUrl("https://streamfree.vip/public/js/jwplayer.5f8bd87f.js"));
        assertTrue(PlayerHostPolicy.isJwPlayerScriptUrl("https://streamfree.vip/public/js/jwplayer.js?v=1"));
        assertTrue(PlayerHostPolicy.isJwPlayerScriptUrl("https://streamfreevip.vip/public/js/jwplayer.abc123.js#x"));
        assertTrue(PlayerHostPolicy.isJwPlayerScriptUrl("https://cdn.streamfree.vip/public/js/jwplayer.99aa.js"));

        assertFalse(PlayerHostPolicy.isJwPlayerScriptUrl("https://streamfree.vip/public/js/jwplayer.core.db5acc23.js"));
        assertFalse(PlayerHostPolicy.isJwPlayerScriptUrl("https://streamfree.vip/public/js/jwplayer.controls.d257a636.js"));
        assertFalse(PlayerHostPolicy.isJwPlayerScriptUrl("https://streamfree.vip/public/js/jwplayer.core.controls.html5.05d5bcaa.js"));
        assertFalse(PlayerHostPolicy.isJwPlayerScriptUrl("https://streamfree.vip/public/js/jwplayer.5f8bd87f.js.map"));
        assertFalse(PlayerHostPolicy.isJwPlayerScriptUrl("https://streamfree.vip/public/js/provider.hlsjs.17f0c66f.js"));
        assertFalse(PlayerHostPolicy.isJwPlayerScriptUrl("https://evil.com/public/js/jwplayer.5f8bd87f.js"));
        assertFalse(PlayerHostPolicy.isJwPlayerScriptUrl(""));
        assertFalse(PlayerHostPolicy.isJwPlayerScriptUrl(null));
    }

    @Test
    public void patchJwPlayerScript_enablesAutostartAndReturnsNullOtherwise() {
        String sample = "var l={autoPause:{viewability:!1,pauseAds:!1},autoStartOnStarttime:!0,autostart:!1,allowFullscreen:!0};";
        String patched = PlayerHostPolicy.patchJwPlayerScript(sample);
        assertNotNull(patched);
        assertTrue(patched.contains("autoStartOnStarttime:!0,autostart:!0,allowFullscreen:!0"));
        assertFalse(patched.contains("autostart:!1"));

        String alt = "var l={foo:1,autostart:!1,allowFullscreen:!0};";
        String altPatched = PlayerHostPolicy.patchJwPlayerScript(alt);
        assertNotNull(altPatched);
        assertTrue(altPatched.contains(",autostart:!0,allowFullscreen:!0"));

        assertNull(PlayerHostPolicy.patchJwPlayerScript("var l={autoStartOnStarttime:!0,autostart:!0};"));
        assertNull(PlayerHostPolicy.patchJwPlayerScript("console.log('unrelated');"));
        assertNull(PlayerHostPolicy.patchJwPlayerScript(""));
        assertNull(PlayerHostPolicy.patchJwPlayerScript(null));
    }

    @Test
    public void autoplayEmbedHost_matchesStreamfreeDomainsOnly() {
        assertTrue(PlayerHostPolicy.isAutoplayEmbedHost("streamfree.vip"));
        assertTrue(PlayerHostPolicy.isAutoplayEmbedHost("STREAMFREE.VIP"));
        assertTrue(PlayerHostPolicy.isAutoplayEmbedHost(" cdn.streamfree.vip "));
        assertTrue(PlayerHostPolicy.isAutoplayEmbedHost("streamfree.vip."));
        assertTrue(PlayerHostPolicy.isAutoplayEmbedHost("streamfreevip.vip"));
        assertTrue(PlayerHostPolicy.isAutoplayEmbedHost("edge1.streamfreevip.vip"));

        assertFalse(PlayerHostPolicy.isAutoplayEmbedHost("notstreamfree.vip"));
        assertFalse(PlayerHostPolicy.isAutoplayEmbedHost("streamfree.vip.evil.com"));
        assertFalse(PlayerHostPolicy.isAutoplayEmbedHost("yanhh3d.ee"));
        assertFalse(PlayerHostPolicy.isAutoplayEmbedHost("other-embed.example"));
        assertFalse(PlayerHostPolicy.isAutoplayEmbedHost("."));
        assertFalse(PlayerHostPolicy.isAutoplayEmbedHost(""));
        assertFalse(PlayerHostPolicy.isAutoplayEmbedHost("   "));
        assertFalse(PlayerHostPolicy.isAutoplayEmbedHost(null));
    }
}
