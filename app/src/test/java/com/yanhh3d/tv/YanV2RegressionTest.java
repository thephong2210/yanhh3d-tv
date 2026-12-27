package com.yanhh3d.tv;

import com.yanhh3d.tv.data.SessionEpisodeStore;
import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.model.EpisodeItem;
import com.yanhh3d.tv.model.ServerOption;
import com.yanhh3d.tv.util.ImageLoader;
import com.yanhh3d.tv.util.LocalHlsProxyServer;
import com.yanhh3d.tv.util.LocalHlsProxyTestHelper;
import com.yanhh3d.tv.util.PlayerHostPolicy;
import com.yanhh3d.tv.util.TsStreamUnwrapper;
import com.yanhh3d.tv.util.UiUtils;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class YanV2RegressionTest {

    @Test
    public void serverOption_doesNotFalsePositiveTmOnHtmlOrFastmode() {
        assertFalse(new ServerOption("html", "VIETSUB 1080").dubbed);
        assertFalse(new ServerOption("fastmode", "VIETSUB Fast").dubbed);
        assertTrue(new ServerOption("pro_tm", "Thuyết minh 1080 V2").dubbed);
        assertTrue(new ServerOption("sv_tm", "TM 4K").dubbed);
        assertTrue(new ServerOption("vip4ktm_v2", "Thuyết minh 4K V2").dubbed);
    }

    @Test
    public void yanParser_fixesEpisodeNumberUrlSchemeAndAdIframe() {
        String html = "<a class='ep-item' data-ep='phan-2-tap-1' href='/xem/phan-2-tap-1.html'>Tập 1</a>"
                + "<a class='ep-item' data-ep='3d-tap-10' href='/xem/3d-tap-10.html'>Tập 10</a>";
        List<EpisodeItem> eps = YanParser.parseEpisodes(html, "99");
        assertEquals(2, eps.size());
        assertEquals(1, eps.get(0).number);
        assertEquals(10, eps.get(1).number);

        assertEquals("", YanParser.normalizeUrl("javascript:alert(1)"));
        assertEquals("", YanParser.normalizeUrl("file:///etc/passwd"));
        assertEquals("", YanParser.normalizeUrl("intent://foo"));
        assertEquals("https://cdn.example.com/a.jpg", YanParser.normalizeUrl("//cdn.example.com/a.jpg"));

        String playerHtml = "<iframe src='https://googleads.g.doubleclick.net/pagead/ads'></iframe>"
                + "<iframe src='https://streamfree.vip/embed/vt/real'></iframe>";
        assertEquals("https://streamfree.vip/embed/vt/real", YanParser.parseIframeSrc(playerHtml));

        // JSON schedule parsing with null field and nested "html" text
        String json = "{\"ok\":true,\"note\":null,\"html\":\"<div class='flw-item'><a class='film-poster-ahref' href='/p1' title='Mục Thần Ký'><img src='https://img/a.jpg'></a></div>\"}";
        assertEquals(1, YanParser.parseScheduleResponse(json).size());
        assertEquals("Mục Thần Ký", YanParser.parseScheduleResponse(json).get(0).title);
    }

    @Test
    public void imageLoader_validatesUrlsAndBoundsChunkedStreams() throws Exception {
        assertFalse(ImageLoader.isValidImageUrl("ht tp://broken"));
        assertFalse(ImageLoader.isValidImageUrl("file:///sdcard/a.png"));
        assertTrue(ImageLoader.isValidImageUrl("https://img.example.com/poster.jpg"));

        assertEquals(8, ImageLoader.computeSampleSize(1200, 1800, 340));
        assertEquals(2, ImageLoader.computeSampleSize(240, 360, 340));
        assertEquals(1, ImageLoader.computeSampleSize(240, 320, 340));

        byte[] ok = new byte[1024];
        assertEquals(1024, ImageLoader.readBoundedBytes(new ByteArrayInputStream(ok), 2048).length);
        byte[] tooBig = new byte[2049];
        assertNull(ImageLoader.readBoundedBytes(new ByteArrayInputStream(tooBig), 2048));
    }

    @Test
    public void adaptiveFramePacer_accepts120HzIntegerMultiples() {
        assertTrue(LocalHlsProxyTestHelper.isPeriodCompatibleWithDisplay(16_666_667L, 8_333_333L)); // 60Hz on 120Hz
        assertTrue(LocalHlsProxyTestHelper.isPeriodCompatibleWithDisplay(41_666_667L, 8_333_333L)); // 24Hz on 120Hz
        assertTrue(LocalHlsProxyTestHelper.isPeriodCompatibleWithDisplay(41_666_667L, 20_833_333L)); // 24Hz on 48Hz
        assertFalse(LocalHlsProxyTestHelper.isPeriodCompatibleWithDisplay(20_000_000L, 16_666_667L)); // 50Hz vs 60Hz
    }

    @Test
    public void tsStreamUnwrapper_supportsExtended16KbProbeOffset() {
        int prefix = 6000;
        byte[] buf = new byte[prefix + TsStreamUnwrapper.TS_PACKET_SIZE * 4];
        for (int i = 0; i < 4; i++) {
            buf[prefix + i * TsStreamUnwrapper.TS_PACKET_SIZE] = TsStreamUnwrapper.TS_SYNC_BYTE;
        }
        assertEquals(prefix, TsStreamUnwrapper.findTsSyncOffset(buf, buf.length));
    }

    @Test
    public void proxySecurityAndAes128PlaylistGeneration() {
        assertTrue(LocalHlsProxyServer.isAllowedHostHeader("127.0.0.1:8080", 8080));
        assertTrue(LocalHlsProxyServer.isAllowedHostHeader("localhost:8080", 8080));
        assertFalse(LocalHlsProxyServer.isAllowedHostHeader("evil.com", 8080));

        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://127.0.0.1:9000/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://192.168.1.1/admin", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://169.254.169.254/latest/meta-data", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("file:///etc/passwd", false));

        int token = LocalHlsProxyServer.generateSessionToken();
        assertTrue(token >= 100_000);

        List<LocalHlsProxyServer.SegmentSpec> segs = Arrays.asList(
                new LocalHlsProxyServer.SegmentSpec(0, 6.0, "https://cdn.example.com/0.ts",
                        "AES-128", "https://cdn.example.com/key.bin", "0x0102", false),
                new LocalHlsProxyServer.SegmentSpec(1, 6.0, "https://cdn.example.com/1.ts",
                        "AES-128", "https://cdn.example.com/key.bin", "0x0102", true)
        );
        String m3u8 = LocalHlsProxyServer.buildVodPlaylist(token, 6, segs);
        assertTrue(m3u8.contains("#EXT-X-KEY:METHOD=AES-128,URI=\"/session/" + token + "/key/0\",IV=0x0102"));
        assertTrue(m3u8.contains("#EXT-X-DISCONTINUITY"));
    }

    @Test
    public void playerHostPolicy_patchesRenamedMinifiedConstructor() {
        String renamed = "o.appendErrorMaxRetry=1,this.hlsjs=new Zx(o),foo()";
        String patched = PlayerHostPolicy.patchHlsProviderScript(renamed);
        assertNotNull(patched);
        assertTrue(patched.contains("this.hlsjs=new Zx(o)"));
        assertTrue(patched.contains("__yanhhNativeManifest"));
    }

    @Test
    public void sessionEpisodeStoreAndRemainingTimeHelper() {
        SessionEpisodeStore.clearForTest();
        List<EpisodeItem> list = new ArrayList<>();
        list.add(new EpisodeItem("1", "tap-1", "Tập 1", "https://y/1", 1));
        String tok = SessionEpisodeStore.put(list, Collections.emptyList());
        assertNotNull(SessionEpisodeStore.get(tok));
        assertEquals(1, SessionEpisodeStore.get(tok).episodes.size());
        SessionEpisodeStore.clearForTest();

        assertEquals("Còn 01:30", UiUtils.formatRemainingMs(30_000L, 120_000L));
        assertEquals("", UiUtils.formatRemainingMs(30_000L, 0L));
    }

    @Test
    public void serverOption_detectsVip4ktmAndTiktmWithoutLabelHints() {
        assertTrue(new ServerOption("vip4ktm", "Server 1").dubbed);
        assertTrue(new ServerOption("vip4ktm_v2", "Server 2").dubbed);
        assertTrue(new ServerOption("vip4ktm2", "Server 2b").dubbed);
        assertTrue(new ServerOption("tiktm", "Server 3").dubbed);
        assertTrue(new ServerOption("tiktm2", "Server 3b").dubbed);
        assertTrue(new ServerOption("tm1", "Server 3c").dubbed);
        assertTrue(new ServerOption("sv1", "ThuyetMinh 4K").dubbed);
        assertFalse(new ServerOption("tms", "Server 3d").dubbed);
        assertFalse(new ServerOption("tmp", "Server 3e").dubbed);
        assertFalse(new ServerOption("tmt", "Server 3f").dubbed);
        assertFalse(new ServerOption("item", "Server 4").dubbed);
        assertFalse(new ServerOption("utm_sv", "Server 5").dubbed);
        assertFalse(new ServerOption("atmosphere", "Server 6").dubbed);
        assertEquals("Thuyết minh 4K V2", new ServerOption("vip4ktm_v2", "Thuyết minh 4k V2").label);
    }

    @Test
    public void yanParser_deduplicatesTopRankingsByUrl() {
        String html = "<div id=\"top-viewed-day\">"
                + "<li class=\"item-top\"><div class=\"film-number\">01</div>"
                + "<a href=\"/phim-a\"><img src=\"https://img/a.jpg\"></a>"
                + "<h3 class=\"film-name\"><a>Phim A</a></h3><span class=\"fdi-item\">100</span></li>"
                + "<li class=\"item-top\"><div class=\"film-number\">02</div>"
                + "<a href=\"/phim-a\"><img src=\"https://img/a.jpg\"></a>"
                + "<h3 class=\"film-name\"><a>Phim A Duplicate</a></h3><span class=\"fdi-item\">90</span></li>"
                + "<li class=\"item-top\"><div class=\"film-number\">03</div>"
                + "<a href=\"/phim-b\"><img src=\"https://img/b.jpg\"></a>"
                + "<h3 class=\"film-name\"><a>Phim B</a></h3><span class=\"fdi-item\">80</span></li>"
                + "</div>";
        List<com.yanhh3d.tv.model.MovieItem> ranks = YanParser.parseTopRankings(html);
        assertEquals(2, ranks.size());
        assertEquals("Phim A", ranks.get(0).title);
        assertEquals(1, ranks.get(0).rank);
        assertEquals("Phim B", ranks.get(1).title);
    }

    @Test
    public void playerHostPolicy_escapesHtmlAttrAndAllowsConfiguredMirrorHost() {
        assertEquals("", PlayerHostPolicy.escapeHtmlAttr(null));
        assertEquals("https://s.vip/?a=1&amp;b=&quot;2&quot;&amp;c=&#39;&lt;x&gt;&#39;",
                PlayerHostPolicy.escapeHtmlAttr("https://s.vip/?a=1&b=\"2\"&c='<x>'"));

        assertTrue(PlayerHostPolicy.isAllowedNavigationHost("sub.mirror-yan.org", "streamfree.vip", "mirror-yan.org"));
        assertTrue(PlayerHostPolicy.isAllowedNavigationHost("mirror-yan.org.", "streamfree.vip", "mirror-yan.org."));
        assertFalse(PlayerHostPolicy.isAllowedNavigationHost("evil.com", "streamfree.vip", "mirror-yan.org"));
        assertFalse(PlayerHostPolicy.isAllowedNavigationHost("popads.net", "streamfree.vip", "popads.net"));
        assertTrue(PlayerHostPolicy.isBlockedTrackerHost("doubleclick.net."));
        assertTrue(PlayerHostPolicy.isPreservedVideoHost("streamfree.vip."));
        assertTrue(PlayerHostPolicy.isHttpOrHttpsUrl("https://streamfree.vip/embed/1"));
        assertFalse(PlayerHostPolicy.isHttpOrHttpsUrl("javascript:alert(1)"));
        assertFalse(PlayerHostPolicy.isHttpOrHttpsUrl("data:text/html,<script>alert(1)</script>"));
        assertFalse(PlayerHostPolicy.isHttpOrHttpsUrl("https://streamfree.vip/embed\n1"));
        assertEquals("::1", PlayerHostPolicy.extractHost("http://[::1]:8080/bad path"));
        assertEquals("evil.com", PlayerHostPolicy.extractHost("https://evil.com\\@streamfree.vip/"));
        assertEquals("evil.com", PlayerHostPolicy.extractHost("https://evil.com?x={1}@streamfree.vip"));
        assertEquals("evil.com", PlayerHostPolicy.extractHost("https://evil.com#x={1}@streamfree.vip"));

        // YanParser.setBaseUrl enforces strict HttpUrl origin rules
        try {
            com.yanhh3d.tv.data.YanParser.setBaseUrl("https://mirror.example.org/");
            assertEquals("https://mirror.example.org", com.yanhh3d.tv.data.YanParser.getBaseUrl());
            com.yanhh3d.tv.data.YanParser.setBaseUrl("http://127.0.0.1:8080/");
            assertEquals("http://127.0.0.1:8080", com.yanhh3d.tv.data.YanParser.getBaseUrl());
            com.yanhh3d.tv.data.YanParser.setBaseUrl("https://user:pass@evil.example");
            assertEquals(com.yanhh3d.tv.data.YanParser.BASE_URL, com.yanhh3d.tv.data.YanParser.getBaseUrl());
            com.yanhh3d.tv.data.YanParser.setBaseUrl("https://mirror.example.org?q=1");
            assertEquals(com.yanhh3d.tv.data.YanParser.BASE_URL, com.yanhh3d.tv.data.YanParser.getBaseUrl());
            com.yanhh3d.tv.data.YanParser.setBaseUrl("https://mirror.example.org\nX");
            assertEquals(com.yanhh3d.tv.data.YanParser.BASE_URL, com.yanhh3d.tv.data.YanParser.getBaseUrl());
            com.yanhh3d.tv.data.YanParser.setBaseUrl("ftp://mirror.example.org");
            assertEquals(com.yanhh3d.tv.data.YanParser.BASE_URL, com.yanhh3d.tv.data.YanParser.getBaseUrl());
        } finally {
            com.yanhh3d.tv.data.YanParser.setBaseUrl(com.yanhh3d.tv.data.YanParser.BASE_URL);
        }
    }

    @Test
    public void imageLoader_resolutionUpgradeRulesAndStableIds() {
        assertFalse(ImageLoader.shouldReuseCached(180, 720));
        assertTrue(ImageLoader.shouldReuseCached(300, true, 720));
        assertFalse(ImageLoader.shouldReuseCached(300, false, 720));
        assertTrue(ImageLoader.shouldReuseCached(720, 180));
        assertTrue(ImageLoader.shouldReuseCached(340, 340));
        assertFalse(ImageLoader.shouldReplaceCached(720, 180));
        assertTrue(ImageLoader.shouldReplaceCached(180, 720));
        assertFalse(ImageLoader.shouldReplaceCached(300, true, 720, false));
        assertTrue(ImageLoader.shouldReplaceCached(720, false, 300, true));
        assertTrue(ImageLoader.matchesTaggedUrl("https://x/@a/b@720", "https://x/@a/b"));
        assertFalse(ImageLoader.matchesTaggedUrl("https://x/a@2x.png@720", "https://x/a"));

        assertEquals(-1L, UiUtils.stableId(""));
        assertEquals(-1L, UiUtils.stableId(null));
        long idA = UiUtils.stableId("https://yanhh3d.ee/phim-a");
        long idB = UiUtils.stableId("https://yanhh3d.ee/phim-b");
        assertNotEquals(-1L, idA);
        assertNotEquals(idA, idB);
        assertEquals(idA, UiUtils.stableId("https://yanhh3d.ee/phim-a"));
    }
}
