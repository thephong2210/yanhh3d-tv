package com.yanhh3d.tv.util;

import okhttp3.OkHttpClient;

public final class LocalHlsProxyTestHelper {
    private LocalHlsProxyTestHelper() {}

    public static LocalHlsProxyServer createLoopbackProxy(OkHttpClient client) {
        return new LocalHlsProxyServer(client, true);
    }

    public static boolean isPeriodCompatibleWithDisplay(long hwNs, long dispNs) {
        return AdaptiveFramePacer.isPeriodCompatibleWithDisplay(hwNs, dispNs);
    }
}
