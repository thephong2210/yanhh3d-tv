package com.yanhh3d.tv.data;

import com.yanhh3d.tv.model.EpisodeItem;
import com.yanhh3d.tv.model.HomeData;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.SeriesDetail;
import com.yanhh3d.tv.model.ServerOption;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class YanParser {

    public static final String BASE_URL = "https://yanhh3d.ee";

    public static final List<ServerOption> DEFAULT_SERVERS = Collections.unmodifiableList(Arrays.asList(
            new ServerOption("vip4ktm_v2", "Thuyết minh 4K V2"),
            new ServerOption("vip4ktm", "Thuyết minh 4K V1"),
            new ServerOption("pro_tm", "Thuyết minh 1080 V2"),
            new ServerOption("tiktm", "Thuyết minh 1080 V1"),
            new ServerOption("vip4k_v2", "VIETSUB 4K V2"),
            new ServerOption("vip4k", "VIETSUB 4K V1"),
            new ServerOption("pro", "VIETSUB 1080 V2"),
            new ServerOption("tiktik", "VIETSUB 1080 V1")
    ));

    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]+>");
    private static final Pattern IMG_SRC_PATTERN = Pattern.compile("<img[^>]+(?:data-src|src)=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern HREF_PATTERN = Pattern.compile("href=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern TITLE_ATTR_PATTERN = Pattern.compile("title=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern ALT_ATTR_PATTERN = Pattern.compile("alt=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern TICK_RATE_PATTERN = Pattern.compile("<div[^>]*class=[\"'][^\"']*tick-rate[^\"']*[\"'][^>]*>(.*?)</div>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TICK_SUB_PATTERN = Pattern.compile("<div[^>]*class=[\"'][^\"']*tick-sub[^\"']*[\"'][^>]*>(.*?)</div>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern H4_PATTERN = Pattern.compile("<h4[^>]*>(.*?)</h4>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern FILM_NAME_LINK_PATTERN = Pattern.compile("<h3[^>]*class=[\"'][^\"']*film-name[^\"']*[\"'][^>]*>\\s*<a[^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern POSTER_A_PATTERN = Pattern.compile("<a[^>]*class=[\"'][^\"']*film-poster-ahref[^\"']*[\"'][^>]*>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern EP_TAG_PATTERN = Pattern.compile("<a\\b([^>]*class=[\"'][^\"']*ep-item[^\"']*[\"'][^>]*)>(.*?)</a>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern DATA_POST_ID_PATTERN = Pattern.compile("data-post-id=[\"'](\\d+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern DATA_FILM_ID_PATTERN = Pattern.compile("data-filmid=[\"'](\\d+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern BODY_POST_ID_PATTERN = Pattern.compile("\\bpostid-(\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DATA_EP_PATTERN = Pattern.compile("data-ep=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern MOVIE_INFO_ID_PATTERN = Pattern.compile("MovieInfo\\s*=\\s*\\{[^}]*?\\bid\\s*:\\s*(\\d+)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern SERVER_BTN_PATTERN = Pattern.compile("class=[\"'][^\"']*btn3dsv[^\"']*[\"'][^>]*data-type=[\"']([^\"']+)[\"'][^>]*>(.*?)</span>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern IFRAME_SRC_PATTERN = Pattern.compile("<iframe[^>]+src=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUM_ENTITY_PATTERN = Pattern.compile("&#(x?[0-9a-fA-F]+);");
    private static final Pattern EP_NUM_PATTERN = Pattern.compile("(\\d+)");

    private YanParser() {}

    public static boolean isErrorPage(String body) {
        if (body == null || body.trim().isEmpty()) {
            return true;
        }
        return body.contains("Error establishing a database connection")
                || body.contains("<h1>Error establishing")
                || body.contains("<title>Database Error</title>");
    }

    public static HomeData parseHome(String html) {
        if (html == null || html.isEmpty()) {
            return new HomeData(null, null, null, null);
        }

        // 1. Hero slider items
        List<MovieItem> heroItems = new ArrayList<>();
        int sliderIdx = html.indexOf("class=\"slider-items\"");
        if (sliderIdx >= 0) {
            int sliderEnd = html.indexOf("<section class=\"block_area", sliderIdx);
            if (sliderEnd < 0) {
                sliderEnd = Math.min(html.length(), sliderIdx + 35000);
            }
            String sliderSection = html.substring(sliderIdx, sliderEnd);
            heroItems = parseSliderItems(sliderSection);
        }

        // 2. Updated items (first .film_list-wrap before schedule)
        List<MovieItem> updatedItems = new ArrayList<>();
        int schedMarker = html.indexOf("schedule-container-ajax");
        int firstWrapIdx = html.indexOf("film_list-wrap");
        if (firstWrapIdx >= 0 && (schedMarker < 0 || firstWrapIdx < schedMarker)) {
            int endIdx = schedMarker > firstWrapIdx ? schedMarker : Math.min(html.length(), firstWrapIdx + 60000);
            updatedItems = parseMovieGrid(html.substring(firstWrapIdx, endIdx));
        }

        // 3. Today's schedule inside .schedule-container-ajax
        List<MovieItem> scheduleItems = new ArrayList<>();
        if (schedMarker >= 0) {
            int schedEnd = html.indexOf("id=\"main-sidebar\"", schedMarker);
            if (schedEnd < 0) {
                schedEnd = Math.min(html.length(), schedMarker + 45000);
            }
            scheduleItems = parseMovieGrid(html.substring(schedMarker, schedEnd));
        }

        // 4. Top Viewed sidebar (#top-viewed-day)
        List<MovieItem> topItems = parseTopRankings(html);

        return new HomeData(heroItems, updatedItems, scheduleItems, topItems);
    }

    private static List<MovieItem> parseSliderItems(String section) {
        List<MovieItem> list = new ArrayList<>();
        String[] parts = section.split("flw-item swiper-slide");
        Set<String> seenUrls = new LinkedHashSet<>();
        for (int i = 1; i < parts.length; i++) {
            String block = parts[i];
            String badge = cleanText(findGroup1(TICK_RATE_PATTERN, block));
            String title = cleanText(findGroup1(H4_PATTERN, block));
            String poster = normalizeUrl(findGroup1(IMG_SRC_PATTERN, block));
            String aTag = findMatch(POSTER_A_PATTERN, block);
            String url = normalizeUrl(findGroup1(HREF_PATTERN, aTag));
            if (title.isEmpty()) {
                title = cleanText(findGroup1(TITLE_ATTR_PATTERN, aTag));
            }
            if (title.isEmpty()) {
                title = cleanText(findGroup1(ALT_ATTR_PATTERN, block));
            }
            if (!url.isEmpty() && !title.isEmpty() && seenUrls.add(url)) {
                list.add(new MovieItem(title, url, poster, badge, "4K", 0));
            }
        }
        return list;
    }

    public static List<MovieItem> parseMovieGrid(String html) {
        List<MovieItem> list = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return list;
        }
        String[] parts = html.split("<div[^>]*class=[\"'][^\"']*flw-item[^\"']*[\"'][^>]*>");
        Set<String> seenUrls = new LinkedHashSet<>();
        for (int i = 1; i < parts.length; i++) {
            String block = parts[i];
            // Bound block before any sidebar or unrelated footer if last item
            int nextLimit = Math.min(block.length(), 3500);
            String chunk = block.substring(0, nextLimit);

            String subBadge = cleanText(findGroup1(TICK_SUB_PATTERN, chunk));
            String badge = cleanText(findGroup1(TICK_RATE_PATTERN, chunk));
            String poster = normalizeUrl(findGroup1(IMG_SRC_PATTERN, chunk));

            String aTag = findMatch(POSTER_A_PATTERN, chunk);
            String url = normalizeUrl(findGroup1(HREF_PATTERN, aTag));
            if (url.isEmpty()) {
                url = normalizeUrl(findGroup1(HREF_PATTERN, chunk));
            }

            String title = cleanText(findGroup1(FILM_NAME_LINK_PATTERN, chunk));
            if (title.isEmpty()) {
                title = cleanText(findGroup1(TITLE_ATTR_PATTERN, aTag));
            }
            if (title.isEmpty()) {
                title = cleanText(findGroup1(H4_PATTERN, chunk));
            }
            if (title.isEmpty()) {
                title = cleanText(findGroup1(ALT_ATTR_PATTERN, chunk));
            }

            if (!url.isEmpty() && !title.isEmpty() && seenUrls.add(url)) {
                list.add(new MovieItem(title, url, poster, badge, subBadge, 0));
            }
        }
        return list;
    }

    public static List<MovieItem> parseTopRankings(String html) {
        List<MovieItem> list = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return list;
        }
        int start = html.indexOf("id=\"top-viewed-day\"");
        String section = start >= 0
                ? html.substring(start, Math.min(html.length(), start + 30000))
                : html;
        String[] parts = section.split("<li[^>]*class=[\"'][^\"']*item-top[^\"']*[\"'][^>]*>");
        for (int i = 1; i < parts.length; i++) {
            String block = parts[i].substring(0, Math.min(parts[i].length(), 2200));
            String rankStr = cleanText(findBetween(block, "<div class=\"film-number\">", "</div>"));
            int rank = i;
            try {
                if (!rankStr.isEmpty()) {
                    rank = Integer.parseInt(rankStr.replaceAll("\\D+", ""));
                }
            } catch (NumberFormatException ignored) {
                rank = i;
            }
            String poster = normalizeUrl(findGroup1(IMG_SRC_PATTERN, block));
            String url = normalizeUrl(findGroup1(HREF_PATTERN, block));
            String title = cleanText(findGroup1(FILM_NAME_LINK_PATTERN, block));
            if (title.isEmpty()) {
                title = cleanText(findGroup1(ALT_ATTR_PATTERN, block));
            }
            String badge = cleanText(findBetween(block, "<span class=\"fdi-item\">", "</span>"));
            if (!url.isEmpty() && !title.isEmpty()) {
                list.add(new MovieItem(title, url, poster, badge, "TOP #" + rank, rank));
            }
        }
        return list;
    }

    public static List<MovieItem> parseLiveSearch(String html) {
        List<MovieItem> list = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return list;
        }
        String[] items = html.split("<li\\b[^>]*>");
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 1; i < items.length; i++) {
            String block = items[i];
            String url = normalizeUrl(findGroup1(HREF_PATTERN, block));
            String poster = normalizeUrl(findGroup1(IMG_SRC_PATTERN, block));
            String title = cleanText(findBetween(block, "<span class=\"title-search\">", "</span>"));
            if (title.isEmpty()) {
                title = cleanText(findGroup1(TITLE_ATTR_PATTERN, block));
            }
            String badge = cleanText(findBetween(block, "<span class=\"ep-search\">", "</span>"));
            if (!url.isEmpty() && !title.isEmpty() && seen.add(url)) {
                list.add(new MovieItem(title, url, poster, badge, "", 0));
            }
        }
        return list;
    }

    public static List<MovieItem> parseScheduleResponse(String body) {
        if (body == null || body.trim().isEmpty() || isErrorPage(body)) {
            return Collections.emptyList();
        }
        String trimmed = body.trim();
        if (trimmed.startsWith("{")) {
            String html = extractJsonField(trimmed, "html");
            if (html != null && !html.isEmpty()) {
                return parseMovieGrid(html);
            }
        }
        return parseMovieGrid(body);
    }

    public static boolean hasNextPage(String html, int currentPage) {
        if (html == null || html.isEmpty()) {
            return false;
        }
        if (html.contains("rel=\"next\"") || html.contains("rel='next'") || html.contains("next page-numbers")) {
            return true;
        }
        String nextPattern = "/page/" + (currentPage + 1) + "(?:[\"'/?#]|$)";
        return Pattern.compile(nextPattern).matcher(html).find();
    }

    public static SeriesDetail parseSeriesDetail(String html, String pageUrl) {
        if (html == null || html.isEmpty()) {
            return new SeriesDetail("", pageUrl, "", "", "", "", "", "", "", null, null, DEFAULT_SERVERS);
        }

        String postId = findGroup1(DATA_FILM_ID_PATTERN, html);
        if (postId.isEmpty()) {
            postId = findGroup1(DATA_POST_ID_PATTERN, html);
        }
        if (postId.isEmpty()) {
            postId = findGroup1(MOVIE_INFO_ID_PATTERN, html);
        }
        if (postId.isEmpty()) {
            postId = findGroup1(BODY_POST_ID_PATTERN, html);
        }

        String title = cleanText(findBetween(html, "<h1 class=\"film-name dynamic-name\">", "</h1>"));
        if (title.isEmpty()) {
            title = cleanText(findRegexGroup(html, "<h1[^>]*class=[\"'][^\"']*film-name[^\"']*[\"'][^>]*>(.*?)</h1>"));
        }
        if (title.isEmpty()) {
            title = cleanText(findRegexGroup(html, "<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)[\"']"));
        }

        String originalTitle = cleanText(findRegexGroup(html, "<h2[^>]*class=[\"'][^\"']*film-name-real[^\"']*[\"'][^>]*>(.*?)</h2>"));

        String posterUrl = "";
        int posterAreaIdx = html.indexOf("anisc-poster");
        if (posterAreaIdx >= 0) {
            String posterChunk = html.substring(posterAreaIdx, Math.min(html.length(), posterAreaIdx + 1200));
            posterUrl = normalizeUrl(findGroup1(IMG_SRC_PATTERN, posterChunk));
        }
        if (posterUrl.isEmpty()) {
            posterUrl = normalizeUrl(findRegexGroup(html, "<meta[^>]+property=[\"']og:image[\"'][^>]+content=[\"']([^\"']+)[\"']"));
        }

        String description = "";
        int descIdx = html.indexOf("film-description");
        if (descIdx >= 0) {
            String descBlock = html.substring(descIdx, Math.min(html.length(), descIdx + 4000));
            description = cleanText(findBetween(descBlock, "<div class=\"text\">", "</div>"));
        }
        if (description.isEmpty()) {
            description = cleanText(findRegexGroup(html, "<meta[^>]+name=[\"']description[\"'][^>]+content=[\"']([^\"']+)[\"']"));
        }

        String duration = "";
        String status = "";
        String schedule = "";
        List<String> genres = new ArrayList<>();

        int infoIdx = html.indexOf("anisc-info");
        if (infoIdx >= 0) {
            String infoBlock = html.substring(infoIdx, Math.min(html.length(), infoIdx + 5000));
            duration = cleanText(findRegexGroup(infoBlock, "Thời lượng:\\s*</span>\\s*<span[^>]*>(.*?)</span>"));
            status = cleanText(findRegexGroup(infoBlock, "Trạng thái:\\s*</span>\\s*<span[^>]*>(.*?)</span>"));
            schedule = cleanText(findRegexGroup(infoBlock, "Lịch chiếu:\\s*</span>\\s*<span[^>]*>(.*?)</span>"));

            int cateIdx = infoBlock.indexOf("item-cate");
            if (cateIdx >= 0) {
                String cateBlock = infoBlock.substring(cateIdx, Math.min(infoBlock.length(), cateIdx + 1200));
                int divEnd = cateBlock.indexOf("</div>");
                if (divEnd > 0) {
                    cateBlock = cateBlock.substring(0, divEnd);
                }
                Matcher gm = Pattern.compile("<a[^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(cateBlock);
                while (gm.find()) {
                    String g = cleanText(gm.group(1));
                    if (!g.isEmpty() && !genres.contains(g)) {
                        genres.add(g);
                    }
                }
            }
        }

        List<EpisodeItem> episodes = parseEpisodes(html, postId);
        if (episodes.isEmpty()) {
            String playHref = normalizeUrl(findRegexGroup(html, "href=[\"']([^\"']+)[\"'][^>]*class=[\"'][^\"']*btn-play[^\"']*[\"']"));
            if (playHref.isEmpty()) {
                playHref = normalizeUrl(findRegexGroup(html, "class=[\"'][^\"']*btn-play[^\"']*[\"'][^>]*href=[\"']([^\"']+)[\"']"));
            }
            if (!playHref.isEmpty()) {
                String slug = extractEpSlugFromUrl(playHref);
                if (!slug.isEmpty()) {
                    episodes.add(new EpisodeItem(postId, slug, "Xem phim", playHref, parseEpNumber(slug)));
                }
            }
        }

        List<ServerOption> servers = parseServers(html);

        return new SeriesDetail(
                postId,
                normalizeUrl(pageUrl),
                title,
                originalTitle,
                posterUrl,
                status,
                duration,
                schedule,
                description,
                genres,
                episodes,
                servers
        );
    }

    public static List<EpisodeItem> parseEpisodes(String html, String fallbackPostId) {
        List<EpisodeItem> list = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return list;
        }
        Set<String> seenKeys = new LinkedHashSet<>();
        Matcher m = EP_TAG_PATTERN.matcher(html);
        while (m.find()) {
            String attrs = m.group(1);
            String inner = cleanText(m.group(2));
            String epPostId = findGroup1(DATA_POST_ID_PATTERN, attrs);
            if (epPostId.isEmpty()) {
                epPostId = fallbackPostId == null ? "" : fallbackPostId;
            }
            String slug = findGroup1(DATA_EP_PATTERN, attrs);
            String url = normalizeUrl(findGroup1(HREF_PATTERN, attrs));
            if (slug.isEmpty() && !url.isEmpty()) {
                slug = extractEpSlugFromUrl(url);
            }
            String title = inner.isEmpty() ? cleanText(findGroup1(TITLE_ATTR_PATTERN, attrs)) : inner;
            if (title.isEmpty()) {
                title = slug;
            }
            String key = slug + "|" + url;
            if (!slug.isEmpty() && !url.isEmpty() && seenKeys.add(key)) {
                list.add(new EpisodeItem(epPostId, slug, title, url, parseEpNumber(slug)));
            }
        }
        return list;
    }

    public static List<ServerOption> parseServers(String html) {
        List<ServerOption> servers = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return servers;
        }
        Set<String> seen = new LinkedHashSet<>();
        Matcher m = SERVER_BTN_PATTERN.matcher(html);
        while (m.find()) {
            String type = cleanText(m.group(1));
            String label = cleanText(m.group(2));
            if (!type.isEmpty() && !label.isEmpty() && seen.add(type)) {
                servers.add(new ServerOption(type, label));
            }
        }
        return servers;
    }

    public static String parseIframeSrc(String playerResponse) {
        if (playerResponse == null || playerResponse.trim().isEmpty()) {
            return null;
        }
        if (playerResponse.contains("not-found.webp") || isErrorPage(playerResponse)) {
            return null;
        }
        Matcher m = IFRAME_SRC_PATTERN.matcher(playerResponse);
        if (m.find()) {
            String src = unescapeHtml(m.group(1).trim());
            if (src.startsWith("//")) {
                src = "https:" + src;
            }
            if (src.startsWith("http://") || src.startsWith("https://")) {
                return src;
            }
        }
        return null;
    }

    public static boolean isNewestFirstOrder(List<EpisodeItem> episodes) {
        if (episodes == null || episodes.size() < 2) {
            return true;
        }
        int firstNonZero = -1;
        int lastNonZero = -1;
        for (EpisodeItem ep : episodes) {
            if (ep != null && ep.number > 0) {
                if (firstNonZero < 0) {
                    firstNonZero = ep.number;
                }
                lastNonZero = ep.number;
            }
        }
        if (firstNonZero >= 0 && lastNonZero >= 0 && firstNonZero != lastNonZero) {
            return firstNonZero > lastNonZero;
        }
        return episodes.get(0).number >= episodes.get(episodes.size() - 1).number;
    }

    public static List<ServerOption> buildCandidateServerOrder(
            List<ServerOption> available,
            String preferredType,
            boolean preferDubbed,
            boolean prefer4k) {
        Map<String, ServerOption> byType = new LinkedHashMap<>();
        if (available != null) {
            for (ServerOption s : available) {
                if (s != null && !s.type.isEmpty() && !byType.containsKey(s.type)) {
                    byType.put(s.type, s);
                }
            }
        }
        if (byType.isEmpty()) {
            for (ServerOption s : DEFAULT_SERVERS) {
                byType.put(s.type, s);
            }
        }

        List<ServerOption> sorted = new ArrayList<>(byType.values());
        sorted.sort((a, b) -> {
            int scoreA = scoreServer(a, preferredType, preferDubbed, prefer4k);
            int scoreB = scoreServer(b, preferredType, preferDubbed, prefer4k);
            return Integer.compare(scoreB, scoreA);
        });
        return sorted;
    }

    public static List<ServerOption> buildRemainingCandidateOrder(
            List<ServerOption> available,
            String preferredType,
            boolean preferDubbed,
            boolean prefer4k,
            Set<String> excludedTypes) {
        Set<String> excluded = excludedTypes == null ? Collections.emptySet() : excludedTypes;
        Map<String, ServerOption> remaining = new LinkedHashMap<>();

        List<ServerOption> primary = buildCandidateServerOrder(available, preferredType, preferDubbed, prefer4k);
        for (ServerOption s : primary) {
            if (s != null && !s.type.isEmpty() && !excluded.contains(s.type) && !remaining.containsKey(s.type)) {
                remaining.put(s.type, s);
            }
        }

        List<ServerOption> fallback = buildCandidateServerOrder(DEFAULT_SERVERS, preferredType, preferDubbed, prefer4k);
        for (ServerOption s : fallback) {
            if (s != null && !s.type.isEmpty() && !excluded.contains(s.type) && !remaining.containsKey(s.type)) {
                remaining.put(s.type, s);
            }
        }
        return new ArrayList<>(remaining.values());
    }

    private static int scoreServer(ServerOption s, String preferredType, boolean preferDubbed, boolean prefer4k) {
        int score = 0;
        if (preferredType != null && !preferredType.isEmpty() && preferredType.equals(s.type)) {
            score += 1000;
        }
        if (s.dubbed == preferDubbed) {
            score += 100;
        }
        if (s.v2) {
            score += 30;
        }
        if (s.ultraHd == prefer4k) {
            score += 20;
        }
        return score;
    }

    public static boolean isUltraHdServer(List<ServerOption> servers, String serverType) {
        if (serverType == null || serverType.trim().isEmpty()) {
            return false;
        }
        String target = serverType.trim();
        if (servers != null) {
            for (ServerOption s : servers) {
                if (s != null && target.equals(s.type)) {
                    return s.ultraHd;
                }
            }
        }
        for (ServerOption s : DEFAULT_SERVERS) {
            if (target.equals(s.type)) {
                return s.ultraHd;
            }
        }
        return target.toLowerCase(Locale.ROOT).contains("4k");
    }

    public static ServerOption findLowerBandwidthFallback(
            List<ServerOption> servers,
            String currentType,
            boolean preferDubbed,
            Set<String> excluded) {
        if (!isUltraHdServer(servers, currentType)) {
            return null;
        }
        String current = currentType.trim();
        List<ServerOption> pool = (servers != null && !servers.isEmpty()) ? servers : DEFAULT_SERVERS;

        Boolean detectedDubbed = null;
        for (ServerOption s : pool) {
            if (s != null && current.equals(s.type)) {
                detectedDubbed = s.dubbed;
                break;
            }
        }
        if (detectedDubbed == null) {
            for (ServerOption s : DEFAULT_SERVERS) {
                if (current.equals(s.type)) {
                    detectedDubbed = s.dubbed;
                    break;
                }
            }
        }
        if (detectedDubbed == null) {
            String lower = current.toLowerCase(Locale.ROOT);
            if (lower.contains("tm")) {
                detectedDubbed = Boolean.TRUE;
            } else if (lower.contains("vip4k")) {
                detectedDubbed = Boolean.FALSE;
            }
        }
        boolean targetDubbed = detectedDubbed != null ? detectedDubbed : preferDubbed;

        ServerOption best = null;
        int bestScore = Integer.MIN_VALUE;
        for (ServerOption s : pool) {
            if (s == null || s.type.isEmpty() || s.ultraHd || current.equals(s.type)) {
                continue;
            }
            if (excluded != null && excluded.contains(s.type)) {
                continue;
            }
            int score = 0;
            if (s.dubbed == targetDubbed) {
                score += 1000;
            }
            if ("pro_tm".equals(s.type) || "pro".equals(s.type)) {
                score += 200;
            } else if ("tiktm".equals(s.type) || "tiktik".equals(s.type)) {
                score += 100;
            }
            if (s.v2) {
                score += 10;
            }
            if (score > bestScore) {
                bestScore = score;
                best = s;
            }
        }
        return best;
    }

    static String extractEpSlugFromUrl(String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        String clean = url;
        int q = clean.indexOf('?');
        if (q >= 0) {
            clean = clean.substring(0, q);
        }
        int slash = clean.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < clean.length()) {
            String last = clean.substring(slash + 1);
            if (last.endsWith(".html")) {
                last = last.substring(0, last.length() - 5);
            }
            return last;
        }
        return "";
    }

    static int parseEpNumber(String slug) {
        if (slug == null || slug.isEmpty()) {
            return 0;
        }
        Matcher m = EP_NUM_PATTERN.matcher(slug);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    public static String normalizeUrl(String raw) {
        if (raw == null) {
            return "";
        }
        String u = unescapeHtml(raw.trim());
        if (u.isEmpty() || u.startsWith("#") || u.startsWith("data:") || u.startsWith("javascript:")) {
            return "";
        }
        if (u.startsWith("//")) {
            return "https:" + u;
        }
        if (u.startsWith("/")) {
            return BASE_URL + u;
        }
        return u;
    }

    public static String cleanText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String noTags = TAG_PATTERN.matcher(raw).replaceAll(" ");
        return unescapeHtml(noTags).replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
    }

    public static String unescapeHtml(String s) {
        if (s == null || s.isEmpty() || !s.contains("&")) {
            return s == null ? "" : s;
        }
        String out = s
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
                .replace("&ndash;", "-")
                .replace("&mdash;", "-")
                .replace("&hellip;", "...");
        Matcher m = NUM_ENTITY_PATTERN.matcher(out);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String code = m.group(1);
            try {
                int cp = code.startsWith("x") || code.startsWith("X")
                        ? Integer.parseInt(code.substring(1), 16)
                        : Integer.parseInt(code, 10);
                m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Exception ignored) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String extractJsonField(String json, String fieldName) {
        String key = "\"" + fieldName + "\"";
        int idx = json.indexOf(key);
        if (idx < 0) {
            return null;
        }
        int colon = json.indexOf(':', idx + key.length());
        if (colon < 0) {
            return null;
        }
        int startQuote = json.indexOf('"', colon + 1);
        if (startQuote < 0) {
            return null;
        }
        StringBuilder raw = new StringBuilder();
        boolean escaped = false;
        for (int i = startQuote + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (escaped) {
                if (c == 'n') raw.append('\n');
                else if (c == 'r') raw.append('\r');
                else if (c == 't') raw.append('\t');
                else if (c == 'u' && i + 4 < json.length()) {
                    String hex = json.substring(i + 1, i + 5);
                    try {
                        raw.append((char) Integer.parseInt(hex, 16));
                        i += 4;
                    } catch (NumberFormatException e) {
                        raw.append("\\u").append(hex);
                        i += 4;
                    }
                } else {
                    raw.append(c);
                }
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '"') {
                return raw.toString();
            } else {
                raw.append(c);
            }
        }
        return raw.toString();
    }

    private static String findGroup1(Pattern p, String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        Matcher m = p.matcher(text);
        return m.find() && m.groupCount() >= 1 ? (m.group(1) == null ? "" : m.group(1)) : "";
    }

    private static String findMatch(Pattern p, String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        Matcher m = p.matcher(text);
        return m.find() ? m.group(0) : "";
    }

    private static String findRegexGroup(String text, String regex) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        Matcher m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(text);
        return m.find() && m.groupCount() >= 1 ? (m.group(1) == null ? "" : m.group(1)) : "";
    }

    private static String findBetween(String text, String open, String close) {
        if (text == null) {
            return "";
        }
        int s = text.indexOf(open);
        if (s < 0) {
            return "";
        }
        s += open.length();
        int e = text.indexOf(close, s);
        return e < 0 ? "" : text.substring(s, e);
    }
}
