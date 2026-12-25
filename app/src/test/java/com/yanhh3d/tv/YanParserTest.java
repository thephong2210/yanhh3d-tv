package com.yanhh3d.tv;

import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.model.EpisodeItem;
import com.yanhh3d.tv.model.HomeData;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.SeriesDetail;
import com.yanhh3d.tv.model.ServerOption;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class YanParserTest {

    @Test
    public void parseHome_extractsHeroUpdatedScheduleAndTop() {
        String html = "<div class=\"slider-items\"><div class=\"swiper-wrapper custom-slide\">"
                + "<div class=\"col-lg-12-5 flw-item swiper-slide\"><div class=\"film-poster\">"
                + "<div class=\"tick tick-rate\">Tập 170/180 [4K]</div>"
                + "<div class=\"tick ltr\"><h4>Tiên Nghịch</h4></div>"
                + "<img src=\"https://yanhh3d.ee/wp-content/uploads/2025/04/Tien-Nghich-300x450.webp\" alt=\"Tiên Nghịch\" />"
                + "<a href=\"https://yanhh3d.ee/tu-tien/tien-nghich\" class=\"film-poster-ahref\" title=\"Tiên Nghịch\"></a>"
                + "</div></div></div></div>"
                + "<section class=\"block_area block_area_home\"><div class=\"film_list-wrap\">"
                + "<div class=\"flw-item item-qtip\"><div class=\"film-poster\">"
                + "<div class=\"tick ltr\"><div class=\"tick-item tick-sub\">SUB+TM</div></div>"
                + "<div class=\"tick tick-rate\">Tập 203 [4K]</div>"
                + "<img src=\"/wp-content/uploads/2025/04/Pham-Nhan.webp\" alt=\"Phàm Nhân Tu Tiên\" />"
                + "<a class=\"film-poster-ahref\" href=\"/tu-tien/pham-nhan-tu-tien\" title=\"Phàm Nhân Tu Tiên\"></a>"
                + "</div><div class=\"film-detail\"><h3 class=\"film-name\"><a href=\"/tu-tien/pham-nhan-tu-tien\">Phàm Nhân Tu Tiên</a></h3></div></div>"
                + "</div></section>"
                + "<div class=\"schedule-container-ajax\"><div class=\"film_list-wrap\">"
                + "<div class=\"flw-item item-qtip\"><div class=\"film-poster\">"
                + "<div class=\"tick tick-rate\">Tập 21/26 [4K]</div>"
                + "<img src=\"https://yanhh3d.ee/wp-content/uploads/nhat-tram.webp\" />"
                + "<a class=\"film-poster-ahref\" href=\"https://yanhh3d.ee/tu-tien/nhat-tram\" title=\"Nhất Trảm Thương Khung\"></a>"
                + "</div></div></div></div>"
                + "<div id=\"main-sidebar\"><div id=\"top-viewed-day\"><ul>"
                + "<li class=\"item-top\"><div class=\"film-number\"><span>1</span></div>"
                + "<div class=\"film-poster\"><a href=\"https://yanhh3d.ee/tu-tien/tien-nghich\"><img src=\"https://yanhh3d.ee/tn.webp\" /></a></div>"
                + "<div class=\"film-detail\"><h3 class=\"film-name\"><a href=\"https://yanhh3d.ee/tu-tien/tien-nghich\">Tiên Nghịch</a></h3>"
                + "<div class=\"fd-infor\"><span class=\"fdi-item\">Tập 170/180 [4K]</span></div></div></li>"
                + "</ul></div></div>";

        HomeData home = YanParser.parseHome(html);

        assertEquals(1, home.heroItems.size());
        assertEquals("Tiên Nghịch", home.heroItems.get(0).title);
        assertEquals("Tập 170/180 [4K]", home.heroItems.get(0).badge);

        assertEquals(1, home.updatedItems.size());
        assertEquals("Phàm Nhân Tu Tiên", home.updatedItems.get(0).title);
        assertEquals("https://yanhh3d.ee/tu-tien/pham-nhan-tu-tien", home.updatedItems.get(0).url);
        assertEquals("https://yanhh3d.ee/wp-content/uploads/2025/04/Pham-Nhan.webp", home.updatedItems.get(0).posterUrl);
        assertEquals("SUB+TM", home.updatedItems.get(0).subBadge);

        assertEquals(1, home.scheduleItems.size());
        assertEquals("Nhất Trảm Thương Khung", home.scheduleItems.get(0).title);

        assertEquals(1, home.topItems.size());
        assertEquals(1, home.topItems.get(0).rank);
        assertEquals("Tiên Nghịch", home.topItems.get(0).title);
    }

    @Test
    public void parseScheduleResponse_handlesJsonAndDbErrors() {
        String json = "{\"response\":true,\"html\":\"<div class=\\\"film_list-wrap\\\"><div class=\\\"flw-item\\\"><div class=\\\"film-poster\\\"><div class=\\\"tick tick-rate\\\">T\\u1eadp 573\\/580 [4K]<\\/div><img src=\\\"https:\\/\\/yanhh3d.ee\\/a.webp\\\"><a class=\\\"film-poster-ahref\\\" href=\\\"https:\\/\\/yanhh3d.ee\\/a\\\" title=\\\"Ngh\\u1ecbch Thi\\u00ean Ch\\u00ed T\\u00f4n\\\"><\\/a><\\/div><\\/div><\\/div>\"}";
        List<MovieItem> items = YanParser.parseScheduleResponse(json);
        assertEquals(1, items.size());
        assertEquals("Nghịch Thiên Chí Tôn", items.get(0).title);
        assertEquals("Tập 573/580 [4K]", items.get(0).badge);
        assertEquals("https://yanhh3d.ee/a", items.get(0).url);

        String dbErr = "<h1>Error establishing a database connection</h1>";
        assertTrue(YanParser.isErrorPage(dbErr));
        assertTrue(YanParser.parseScheduleResponse(dbErr).isEmpty());
    }

    @Test
    public void parseLiveSearch_extractsResultsAndDeduplicates() {
        String html = "<ul class=\"limit-search\">"
                + "<li><a title=\"Tiên Nghịch\" href=\"https://yanhh3d.ee/tu-tien/tien-nghich\">"
                + "<img src=\"https://yanhh3d.ee/tn.webp\" /><div class=\"item-foot\">"
                + "<span class=\"title-search\">Tiên Nghịch &amp; Ma</span>"
                + "<span class=\"ep-search\">Tập 170/180 [4K]</span></div></a></li>"
                + "<li><a title=\"Tiên Nghịch\" href=\"https://yanhh3d.ee/tu-tien/tien-nghich\">"
                + "<img src=\"https://yanhh3d.ee/tn.webp\" /><div class=\"item-foot\">"
                + "<span class=\"title-search\">Tiên Nghịch &amp; Ma</span></div></a></li>"
                + "</ul>";
        List<MovieItem> items = YanParser.parseLiveSearch(html);
        assertEquals(1, items.size());
        assertEquals("Tiên Nghịch & Ma", items.get(0).title);
        assertEquals("Tập 170/180 [4K]", items.get(0).badge);
    }

    @Test
    public void parseSeriesDetail_extractsMetadataEpisodesAndSingleMovie() {
        String seriesHtml = "<div class=\"anisc-poster\"><div class=\"film-poster\">"
                + "<img src=\"https://yanhh3d.ee/tn.webp\" />"
                + "<div class=\"tools-box-bookmark\" data-filmid=\"1010\"></div></div></div>"
                + "<div class=\"anisc-detail\"><h1 class=\"film-name dynamic-name\">Tiên Nghịch</h1>"
                + "<h2 class=\"film-name-real dynamic-name\">Xian Ni</h2>"
                + "<div class=\"film-description\"><div class=\"text\"><p>Vương Lâm &#8220;tu tiên&#8221;.</p></div></div>"
                + "<div class=\"anisc-info\">"
                + "<div class=\"item\"><span class=\"item-head\">Thời lượng:</span><span class=\"name\">25 Phút/Tập</span></div>"
                + "<div class=\"item\"><span class=\"item-head\">Trạng thái:</span><span class=\"name movie-running\">Đang chiếu</span></div>"
                + "<div class=\"item\"><span class=\"item-head\">Lịch chiếu:</span><span class=\"name\"><strong>Thứ 2</strong></span></div>"
                + "<div class=\"item item-cate\"><a href=\"/tu-tien\">Tu Tiên</a><a href=\"/tien-hiep\">Tiên Hiệp</a></div>"
                + "</div></div>"
                + "<a class=\"ssl-item ep-item active\" data-post-id=\"1010\" data-ep=\"tap-170\" href=\"https://yanhh3d.ee/tu-tien/tien-nghich/tap-170.html\" title=\"Tập 170\">Tập 170</a>"
                + "<a class=\"ssl-item ep-item\" data-post-id=\"1010\" data-ep=\"tap-1\" href=\"https://yanhh3d.ee/tu-tien/tien-nghich/tap-1.html\" title=\"Tập 1\">Tập 1</a>"
                + "<div id=\"list_sv\">"
                + "<span class=\"btn btn3dsv active\" data-type=\"tiktik\">VIETSUB 1080 V1</span>"
                + "<span class=\"btn btn3dsv\" data-type=\"vip4ktm\">Thuyết minh 4k V1</span>"
                + "</div>";

        SeriesDetail d = YanParser.parseSeriesDetail(seriesHtml, "https://yanhh3d.ee/tu-tien/tien-nghich");
        assertEquals("1010", d.postId);
        assertEquals("Tiên Nghịch", d.title);
        assertEquals("Xian Ni", d.originalTitle);
        assertEquals("Vương Lâm \u201Ctu tiên\u201D.", d.description);
        assertEquals("25 Phút/Tập", d.duration);
        assertEquals("Đang chiếu", d.status);
        assertEquals("Thứ 2", d.schedule);
        assertEquals(2, d.genres.size());
        assertEquals(2, d.episodes.size());
        assertEquals(170, d.episodes.get(0).number);
        assertEquals(1, d.episodes.get(1).number);
        assertEquals(2, d.servers.size());
        assertTrue(d.servers.get(1).dubbed);
        assertTrue(d.servers.get(1).ultraHd);
    }

    @Test
    public void parseIframeSrc_rejectsNotFoundAndExtractsValidEmbed() {
        assertNull(YanParser.parseIframeSrc(""));
        assertNull(YanParser.parseIframeSrc("<img src=\"https://yanhh3d.ee/wp-content/themes/yan/not-found.webp\">"));
        assertNull(YanParser.parseIframeSrc("<h1>Error establishing a database connection</h1>"));

        String valid = "<iframe class=\"metaframe rptss\" src=\"https://streamfree.vip/embed/vt/gnSNebiD\" allowfullscreen></iframe>";
        assertEquals("https://streamfree.vip/embed/vt/gnSNebiD", YanParser.parseIframeSrc(valid));
    }

    @Test
    public void paginationAndEmptySafety() {
        assertFalse(YanParser.hasNextPage("", 1));
        assertTrue(YanParser.hasNextPage("<link rel=\"next\" href=\"https://yanhh3d.ee/tu-tien/page/2\" />", 1));
        assertTrue(YanParser.hasNextPage("<a href=\"/tu-tien/page/3\">3</a>", 2));
        assertFalse(YanParser.hasNextPage("<a href=\"/tu-tien/page/2\">2</a>", 2));
        assertFalse(YanParser.hasNextPage("<a href=\"/tu-tien/page/20\">20</a>", 1));
        assertFalse(YanParser.hasNextPage("<a href=\"/tu-tien/page/30\">30</a>", 2));

        assertEquals("", YanParser.normalizeUrl("#"));
        assertEquals("", YanParser.normalizeUrl("#top"));
        assertEquals("", YanParser.normalizeUrl("javascript:void(0)"));

        HomeData empty = YanParser.parseHome(null);
        assertTrue(empty.heroItems.isEmpty());
        assertTrue(empty.updatedItems.isEmpty());
        assertTrue(YanParser.parseMovieGrid(null).isEmpty());
        assertTrue(YanParser.parseEpisodes("", "1").isEmpty());
    }

    @Test
    public void singleMovieAndEpisodeOrderEdgeCases() {
        String singleMovieHtml = "<body class=\"postid-11193\">"
                + "<h1 class=\"film-name dynamic-name\">Tiên Nghịch Movie</h1>"
                + "<a href=\"https://yanhh3d.ee/tu-tien/movie/tap-full.html\" class=\"btn btn-primary btn-play\">Xem Phim</a>"
                + "</body>";
        SeriesDetail single = YanParser.parseSeriesDetail(singleMovieHtml, "https://yanhh3d.ee/tu-tien/movie");
        assertEquals("11193", single.postId);
        assertEquals(1, single.episodes.size());
        assertEquals("tap-full", single.episodes.get(0).slug);
        assertTrue(single.servers.isEmpty());

        List<EpisodeItem> ascWithSpecialTail = java.util.Arrays.asList(
                new EpisodeItem("1", "tap-1", "Tập 1", "https://yanhh3d.ee/a/tap-1.html", 1),
                new EpisodeItem("1", "tap-2", "Tập 2", "https://yanhh3d.ee/a/tap-2.html", 2),
                new EpisodeItem("1", "tap-special", "Đặc Biệt", "https://yanhh3d.ee/a/tap-special.html", 0)
        );
        assertFalse(YanParser.isNewestFirstOrder(ascWithSpecialTail));

        List<EpisodeItem> descWithSpecialTail = java.util.Arrays.asList(
                new EpisodeItem("1", "tap-10", "Tập 10", "https://yanhh3d.ee/a/tap-10.html", 10),
                new EpisodeItem("1", "tap-9", "Tập 9", "https://yanhh3d.ee/a/tap-9.html", 9),
                new EpisodeItem("1", "tap-special", "Đặc Biệt", "https://yanhh3d.ee/a/tap-special.html", 0)
        );
        assertTrue(YanParser.isNewestFirstOrder(descWithSpecialTail));
    }
}
