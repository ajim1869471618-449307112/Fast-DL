package com.azim.fast.dl.engine;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.ConnectionPool;
import okhttp3.Dispatcher;
import okhttp3.Dns;
import okhttp3.OkHttpClient;

public final class OkHttpClientProvider {

    public static final String MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36";

    public static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";

    private static volatile OkHttpClient sClient;

    private OkHttpClientProvider() {}

    public static OkHttpClient get() {
        if (sClient == null) {
            synchronized (OkHttpClientProvider.class) {
                if (sClient == null) {
                    Dispatcher dispatcher = new Dispatcher();
                    dispatcher.setMaxRequests(48);
                    dispatcher.setMaxRequestsPerHost(16);

                    // Prefer IPv4 first to prevent multi-second hangs/timeouts on mobile carriers with broken IPv6
                    Dns ipv4FirstDns = hostname -> {
                        List<InetAddress> all = Dns.SYSTEM.lookup(hostname);
                        List<InetAddress> v4 = new ArrayList<>();
                        List<InetAddress> other = new ArrayList<>();
                        for (InetAddress addr : all) {
                            if (addr instanceof Inet4Address) {
                                v4.add(addr);
                            } else {
                                other.add(addr);
                            }
                        }
                        v4.addAll(other);
                        if (v4.isEmpty()) {
                            throw new UnknownHostException("Unable to resolve host: " + hostname);
                        }
                        return v4;
                    };

                    sClient = new OkHttpClient.Builder()
                            .dispatcher(dispatcher)
                            .dns(ipv4FirstDns)
                            .connectionPool(new ConnectionPool(16, 5, TimeUnit.MINUTES))
                            .connectTimeout(20, TimeUnit.SECONDS)
                            .readTimeout(45, TimeUnit.SECONDS)
                            .writeTimeout(45, TimeUnit.SECONDS)
                            .callTimeout(0, TimeUnit.SECONDS)
                            .followRedirects(true)
                            .followSslRedirects(true)
                            .retryOnConnectionFailure(true)
                            .build();
                }
            }
        }
        return sClient;
    }
}
