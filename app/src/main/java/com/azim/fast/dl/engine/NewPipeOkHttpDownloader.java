package com.azim.fast.dl.engine;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import androidx.annotation.NonNull;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

public class NewPipeOkHttpDownloader extends Downloader {

    private static volatile NewPipeOkHttpDownloader sInstance;
    private final OkHttpClient client;

    private NewPipeOkHttpDownloader() {
        this.client = OkHttpClientProvider.get();
    }

    public static NewPipeOkHttpDownloader getInstance() {
        if (sInstance == null) {
            synchronized (NewPipeOkHttpDownloader.class) {
                if (sInstance == null) {
                    sInstance = new NewPipeOkHttpDownloader();
                }
            }
        }
        return sInstance;
    }

    @Override
    public Response execute(@NonNull Request request) throws IOException, ReCaptchaException {
        String httpMethod = request.httpMethod();
        String url = request.url();
        Map<String, List<String>> headers = request.headers();
        byte[] dataToSend = request.dataToSend();

        RequestBody body = null;
        if (dataToSend != null) {
            body = RequestBody.create(dataToSend);
        } else if ("POST".equalsIgnoreCase(httpMethod) || "PUT".equalsIgnoreCase(httpMethod)) {
            body = RequestBody.create(new byte[0]);
        }

        okhttp3.Request.Builder builder = new okhttp3.Request.Builder()
                .method(httpMethod, body)
                .url(url)
                .addHeader("User-Agent", OkHttpClientProvider.DESKTOP_UA);

        if (headers != null) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                String name = entry.getKey();
                List<String> values = entry.getValue();
                if (name == null || values == null || values.isEmpty()) continue;
                builder.removeHeader(name);
                for (String v : values) {
                    if (v != null) {
                        builder.addHeader(name, v);
                    }
                }
            }
        }

        try (okhttp3.Response res = client.newCall(builder.build()).execute()) {
            if (res.code() == 429) {
                throw new ReCaptchaException("reCaptcha Challenge requested", url);
            }
            ResponseBody resBody = res.body();
            String bodyString = resBody != null ? resBody.string() : "";
            return new Response(
                    res.code(),
                    res.message(),
                    res.headers().toMultimap(),
                    bodyString,
                    res.request().url().toString()
            );
        }
    }
}
