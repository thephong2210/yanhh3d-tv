package com.yanhh3d.tv;

import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.data.YanRepository;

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

    @Test
    public void initCacheDir_configuresBounded8MbHttpCache() throws Exception {
        File cacheDir = tempFolder.newFolder("http_cache");
        YanRepository.initCacheDir(cacheDir);
        OkHttpClient client = YanRepository.getInstance().getHttpClient();
        Cache cache = client.cache();
        assertNotNull(cache);
        assertEquals(8L * 1024L * 1024L, cache.maxSize());
        assertEquals(cacheDir, cache.directory());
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
