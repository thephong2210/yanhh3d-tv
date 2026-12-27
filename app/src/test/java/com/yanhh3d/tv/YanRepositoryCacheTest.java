package com.yanhh3d.tv;

import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.data.YanRepository;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;

import okhttp3.Cache;
import okhttp3.OkHttpClient;

import static org.junit.Assert.*;

public class YanRepositoryCacheTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @After
    public void tearDown() {
        YanRepository.resetForTest();
    }

    @Test
    public void initCacheDirs_configuresSeparateHtmlAndImageCachesAndUncachedClient() throws Exception {
        File htmlDir = tempFolder.newFolder("http_cache");
        File imgDir = tempFolder.newFolder("img_cache");
        YanRepository.initCacheDir(htmlDir);
        YanRepository.initImageCacheDir(imgDir);

        YanRepository repo = YanRepository.getInstance();
        OkHttpClient htmlClient = repo.getHttpClient();
        Cache htmlCache = htmlClient.cache();
        assertNotNull(htmlCache);
        assertEquals(YanRepository.HTTP_DISK_CACHE_BYTES, htmlCache.maxSize());
        assertEquals(htmlDir, htmlCache.directory());

        OkHttpClient imgClient = repo.getImageHttpClient();
        Cache imgCache = imgClient.cache();
        assertNotNull(imgCache);
        assertEquals(YanRepository.IMAGE_DISK_CACHE_BYTES, imgCache.maxSize());
        assertEquals(imgDir, imgCache.directory());

        assertNull(repo.getSharedHttpClientNoCache().cache());
    }

    @Test
    public void embedResult_tracksAttemptedServers() {
        YanRepository.EmbedResult r = new YanRepository.EmbedResult(
                "https://streamfree.vip/embed/vt/abc",
                "vip4ktm_v2",
                "Thuyết minh 4K V2",
                YanParser.DEFAULT_SERVERS,
                Arrays.asList("vip4ktm", "vip4ktm_v2")
        );
        assertEquals("vip4ktm_v2", r.serverType);
        assertEquals(2, r.attemptedTypes.size());
        assertTrue(r.attemptedTypes.contains("vip4ktm"));
    }
}
