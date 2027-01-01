package cn.zhifan.nativeapp;

import android.content.Context;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Zero-dependency HTTPS REST client for Zhifan Cloud API v1.
 *  Uses HttpURLConnection keep-alive, gzip request/response compression,
 *  automatic 401 refresh-and-retry, and a single retry on transient I/O errors. */
final class CloudClient {
    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;
    private static final int GZIP_REQUEST_MIN_BYTES = 1024;
    private static final long REFRESH_SKEW_MS = 60_000L;

    final AuthStore store;
    private final Transport transport;
    private final String deviceName;
    private final Object refreshLock = new Object();

    static final class RawResponse {
        final int status;
        final byte[] bytes;
        final String body;
        final String contentType;

        RawResponse(int status, String body) {
            this.status = status;
            this.body = body == null ? "" : body;
            this.bytes = this.body.getBytes(UTF_8);
            this.contentType = "application/json";
        }

        RawResponse(int status, byte[] bytes, String contentType) {
            this.status = status;
            this.bytes = bytes == null ? new byte[0] : bytes;
            this.contentType = contentType == null ? "" : contentType;
            boolean isImage = this.contentType.toLowerCase(java.util.Locale.ROOT).startsWith("image/");
            this.body = isImage ? "" : new String(this.bytes, UTF_8);
        }
    }

    static final class MediaBlob {
        final byte[] bytes;
        final String mime;

        MediaBlob(byte[] bytes, String mime) {
            this.bytes = bytes == null ? new byte[0] : bytes;
            this.mime = mime == null ? "image/jpeg" : mime;
        }
    }

    interface Transport {
        RawResponse send(String method, String url, Map<String, String> headers, byte[] body) throws IOException;
    }

    static final class CloudException extends Exception {
        final int status;
        final String code;
        final int retryAfterSec;

        CloudException(int status, String code, String message, int retryAfterSec) {
            super(message == null || message.trim().isEmpty() ? "云端请求失败（HTTP " + status + "）" : message.trim());
            this.status = status;
            this.code = code == null ? "unknown" : code;
            this.retryAfterSec = Math.max(0, retryAfterSec);
        }
    }

    CloudClient(Context context, AuthStore store) {
        this(store, new HttpTransport("ZhifanAndroid/" + Updater.currentVersionName(context)),
                defaultDeviceName());
    }

    CloudClient(AuthStore store, Transport transport, String deviceName) {
        this.store = store;
        this.transport = transport;
        this.deviceName = deviceName == null ? "Android" : deviceName;
    }

    private static String defaultDeviceName() {
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "Android" : Build.MODEL.trim();
        String raw = manufacturer.isEmpty() || model.toLowerCase(java.util.Locale.ROOT)
                .startsWith(manufacturer.toLowerCase(java.util.Locale.ROOT))
                ? model : manufacturer + " " + model;
        return raw.length() > 60 ? raw.substring(0, 60) : raw;
    }

    private static byte[] gzip(byte[] raw) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length);
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(raw);
        }
        return out.toByteArray();
    }

    private static byte[] readStreamBytes(InputStream in, boolean isGzip) throws IOException {
        if (in == null) return new byte[0];
        InputStream stream = isGzip ? new GZIPInputStream(in) : in;
        try (InputStream s = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = s.read(buf)) != -1) {
                if (out.size() + n > MAX_RESPONSE_BYTES) {
                    throw new IOException("响应内容超出上限");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    static final class HttpTransport implements Transport {
        private final String userAgent;

        HttpTransport(String userAgent) {
            this.userAgent = userAgent;
        }

        @Override public RawResponse send(String method, String url, Map<String, String> headers, byte[] body) throws IOException {
            if (!url.startsWith("https://")) {
                throw new IOException("仅允许 HTTPS 连接");
            }
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            try {
                conn.setRequestMethod(method);
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setUseCaches(false);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("Connection", "keep-alive");
                if (!headers.containsKey("Accept")) {
                    conn.setRequestProperty("Accept", "application/json");
                }
                conn.setRequestProperty("Accept-Encoding", "gzip");
                conn.setRequestProperty("User-Agent", userAgent);
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
                if (body != null && body.length > 0) {
                    conn.setDoOutput(true);
                    conn.setFixedLengthStreamingMode(body.length);
                    try (OutputStream out = conn.getOutputStream()) {
                        out.write(body);
                    }
                }
                int code = conn.getResponseCode();
                String encoding = conn.getContentEncoding();
                boolean isGzip = encoding != null && encoding.toLowerCase(java.util.Locale.ROOT).contains("gzip");
                InputStream stream = code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream();
                byte[] data = readStreamBytes(stream, isGzip);
                return new RawResponse(code, data, conn.getContentType());
            } finally {
                conn.disconnect();
            }
        }
    }

    private static CloudException parseError(RawResponse resp) {
        String code = "http_" + resp.status;
        String msg = "云端请求失败（HTTP " + resp.status + "）";
        int retryAfter = 0;
        if (resp.body != null && !resp.body.isEmpty()) {
            try {
                JSONObject json = new JSONObject(resp.body);
                if (json.has("error")) code = json.optString("error", code);
                if (json.has("message")) msg = json.optString("message", msg);
                if (json.has("retryAfterSec")) retryAfter = json.optInt("retryAfterSec", 0);
            } catch (Exception ignored) {
                // Non-JSON proxy error page fallback.
            }
        }
        return new CloudException(resp.status, code, msg, retryAfter);
    }

    private String requireBaseUrl() throws CloudException {
        String base = store.baseUrl();
        if (base.isEmpty()) {
            throw new CloudException(0, "server_unconfigured", "请先在账号设置中配置云同步服务器地址（https://）。", 0);
        }
        return base;
    }

    private RawResponse sendRawAuth(
            String method,
            String path,
            String contentType,
            String accept,
            byte[] raw,
            boolean isGzip,
            boolean retryOnIo
    ) throws Exception {
        String url = requireBaseUrl() + path;
        ensureFreshAccessToken();
        boolean refreshedOnce = false;
        while (true) {
            Map<String, String> headers = new LinkedHashMap<>();
            if (raw != null && contentType != null && !contentType.isEmpty()) {
                headers.put("Content-Type", contentType);
            }
            if (accept != null && !accept.isEmpty()) {
                headers.put("Accept", accept);
            }
            if (isGzip) headers.put("Content-Encoding", "gzip");
            String token = store.accessToken();
            if (token.isEmpty()) {
                throw new CloudException(401, "unauthorized", "请先登录。", 0);
            }
            headers.put("Authorization", "Bearer " + token);

            RawResponse resp = executeWithIoRetry(method, url, headers, raw, retryOnIo);
            if (resp.status >= 200 && resp.status < 300) {
                return resp;
            }
            CloudException err = parseError(resp);
            if (!refreshedOnce && resp.status == 401
                    && ("token_expired".equals(err.code) || "unauthorized".equals(err.code))) {
                refreshedOnce = true;
                refreshInternal(token);
                continue;
            }
            throw err;
        }
    }

    private JSONObject sendJson(
            String method,
            String path,
            JSONObject body,
            boolean authRequired,
            boolean allowGzip,
            boolean retryOnIo
    ) throws Exception {
        byte[] raw = body == null ? null : body.toString().getBytes(UTF_8);
        boolean gz = false;
        if (allowGzip && raw != null && raw.length >= GZIP_REQUEST_MIN_BYTES) {
            raw = gzip(raw);
            gz = true;
        }
        if (authRequired) {
            RawResponse resp = sendRawAuth(
                    method, path, raw == null ? null : "application/json; charset=utf-8",
                    "application/json", raw, gz, retryOnIo
            );
            return resp.body.isEmpty() ? new JSONObject() : new JSONObject(resp.body);
        }
        String url = requireBaseUrl() + path;
        Map<String, String> headers = new LinkedHashMap<>();
        if (raw != null) headers.put("Content-Type", "application/json; charset=utf-8");
        if (gz) headers.put("Content-Encoding", "gzip");
        RawResponse resp = executeWithIoRetry(method, url, headers, raw, retryOnIo);
        if (resp.status >= 200 && resp.status < 300) {
            return resp.body.isEmpty() ? new JSONObject() : new JSONObject(resp.body);
        }
        throw parseError(resp);
    }

    private RawResponse executeWithIoRetry(
            String method,
            String url,
            Map<String, String> headers,
            byte[] raw,
            boolean retryOnIo
    ) throws Exception {
        try {
            return transport.send(method, url, headers, raw);
        } catch (IOException first) {
            if (!retryOnIo) {
                throw new CloudException(0, "network_error", "网络连接失败，请检查网络后重试。", 0);
            }
            try {
                return transport.send(method, url, headers, raw);
            } catch (IOException second) {
                throw new CloudException(0, "network_error", "网络连接失败，请检查网络后重试。", 0);
            }
        }
    }

    private void ensureFreshAccessToken() throws Exception {
        long now = System.currentTimeMillis();
        if (!store.accessToken().isEmpty() && store.accessExpiresAt() > now + REFRESH_SKEW_MS) {
            return;
        }
        refreshInternal(null);
    }

    private void refreshInternal(String failedToken) throws Exception {
        synchronized (refreshLock) {
            long now = System.currentTimeMillis();
            String current = store.accessToken();
            boolean freshByClock = !current.isEmpty() && store.accessExpiresAt() > now + REFRESH_SKEW_MS;
            if (freshByClock && (failedToken == null || !failedToken.equals(current))) {
                return;
            }
            String rt = store.refreshToken();
            if (rt.isEmpty()) {
                store.clearSession();
                throw new CloudException(401, "session_expired", "登录状态已失效，请重新登录。", 0);
            }
            JSONObject payload = new JSONObject()
                    .put("refreshToken", rt)
                    .put("deviceName", deviceName);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "application/json; charset=utf-8");
            RawResponse resp = executeWithIoRetry(
                    "POST",
                    requireBaseUrl() + "/v1/auth/refresh",
                    headers,
                    payload.toString().getBytes(UTF_8),
                    false
            );
            if (resp.status >= 200 && resp.status < 300) {
                JSONObject data = new JSONObject(resp.body);
                store.saveAuthResponse(data);
                return;
            }
            CloudException err = parseError(resp);
            if (resp.status == 401) {
                store.clearSession();
                throw new CloudException(401, "session_expired", "登录状态已失效，请重新登录。", 0);
            }
            throw err;
        }
    }

    JSONObject health() throws Exception {
        return sendJson("GET", "/v1/health", null, false, false, true);
    }

    JSONObject sendCode(String email, String purpose, String inviteCode) throws Exception {
        JSONObject payload = new JSONObject()
                .put("email", email)
                .put("purpose", purpose);
        if (inviteCode != null && !inviteCode.trim().isEmpty()) {
            payload.put("inviteCode", inviteCode.trim());
        }
        return sendJson("POST", "/v1/auth/send-code", payload, false, false, false);
    }

    JSONObject register(String email, String password, String nickname, String inviteCode, String code) throws Exception {
        JSONObject payload = new JSONObject()
                .put("email", email)
                .put("password", password)
                .put("deviceName", deviceName);
        if (nickname != null && !nickname.trim().isEmpty()) payload.put("nickname", nickname.trim());
        if (inviteCode != null && !inviteCode.trim().isEmpty()) payload.put("inviteCode", inviteCode.trim());
        if (code != null && !code.trim().isEmpty()) payload.put("code", code.trim());
        JSONObject data = sendJson("POST", "/v1/auth/register", payload, false, false, false);
        store.saveAuthResponse(data);
        return data;
    }

    JSONObject login(String email, String password) throws Exception {
        JSONObject payload = new JSONObject()
                .put("email", email)
                .put("password", password)
                .put("deviceName", deviceName);
        JSONObject data = sendJson("POST", "/v1/auth/login", payload, false, false, false);
        store.saveAuthResponse(data);
        return data;
    }

    JSONObject refresh() throws Exception {
        refreshInternal(null);
        return new JSONObject()
                .put("accessToken", store.accessToken())
                .put("refreshToken", store.refreshToken());
    }

    void logout() {
        String rt = store.refreshToken();
        if (!rt.isEmpty()) {
            try {
                JSONObject payload = new JSONObject().put("refreshToken", rt);
                sendJson("POST", "/v1/auth/logout", payload, false, false, false);
            } catch (Exception ignored) {
                // Local sign-out always succeeds even when offline.
            }
        }
        store.clearSession();
    }

    JSONObject me() throws Exception {
        JSONObject data = sendJson("GET", "/v1/auth/me", null, true, false, true);
        store.updateMe(data);
        return data;
    }

    JSONObject changePassword(String oldPassword, String newPassword) throws Exception {
        JSONObject payload = new JSONObject()
                .put("oldPassword", oldPassword)
                .put("newPassword", newPassword)
                .put("deviceName", deviceName);
        JSONObject data = sendJson("POST", "/v1/auth/password", payload, true, false, false);
        store.saveAuthResponse(data);
        return data;
    }

    JSONObject resetPassword(String email, String code, String newPassword) throws Exception {
        JSONObject payload = new JSONObject()
                .put("email", email)
                .put("code", code)
                .put("newPassword", newPassword)
                .put("deviceName", deviceName);
        JSONObject data = sendJson("POST", "/v1/auth/reset-password", payload, false, false, false);
        store.saveAuthResponse(data);
        return data;
    }

    void deleteAccount(String password) throws Exception {
        JSONObject payload = new JSONObject().put("password", password);
        sendJson("POST", "/v1/auth/account/delete", payload, true, false, false);
        store.clearSession();
    }

    JSONObject summary() throws Exception {
        return sendJson("GET", "/v1/sync/summary", null, true, false, true);
    }

    JSONObject syncProgress(String courseId, JSONObject state, JSONObject meta) throws Exception {
        JSONObject payload = new JSONObject()
                .put("state", state)
                .put("meta", meta == null ? new JSONObject() : meta);
        String encodedId = URLEncoder.encode(courseId, "UTF-8");
        return sendJson("POST", "/v1/progress/" + encodedId + "/sync", payload, true, true, true);
    }

    JSONObject putCourse(String courseId, String title, JSONObject body, JSONObject imageManifest) throws Exception {
        JSONObject payload = new JSONObject()
                .put("title", title)
                .put("body", body)
                .put("imageManifest", imageManifest == null ? new JSONObject() : imageManifest);
        String encodedId = URLEncoder.encode(courseId, "UTF-8");
        return sendJson("PUT", "/v1/courses/" + encodedId, payload, true, true, true);
    }

    JSONObject getCourse(String courseId) throws Exception {
        String encodedId = URLEncoder.encode(courseId, "UTF-8");
        return sendJson("GET", "/v1/courses/" + encodedId, null, true, false, true);
    }

    JSONObject deleteCourse(String courseId) throws Exception {
        String encodedId = URLEncoder.encode(courseId, "UTF-8");
        return sendJson("DELETE", "/v1/courses/" + encodedId, null, true, false, false);
    }

    JSONObject checkMedia(List<String> hashes) throws Exception {
        org.json.JSONArray arr = new org.json.JSONArray();
        for (String h : hashes) arr.put(h);
        JSONObject payload = new JSONObject().put("hashes", arr);
        return sendJson("POST", "/v1/media/check", payload, true, false, true);
    }

    JSONObject uploadMedia(String sha256, String mime, byte[] data) throws Exception {
        String ct = mime == null || mime.trim().isEmpty() ? "application/octet-stream" : mime.trim();
        RawResponse resp = sendRawAuth("PUT", "/v1/media/" + sha256, ct, "application/json", data, false, true);
        return resp.body.isEmpty() ? new JSONObject() : new JSONObject(resp.body);
    }

    MediaBlob downloadMedia(String sha256) throws Exception {
        RawResponse resp = sendRawAuth("GET", "/v1/media/" + sha256, null, "image/*", null, false, true);
        String mime = resp.contentType;
        int semi = mime.indexOf(';');
        if (semi > 0) mime = mime.substring(0, semi);
        mime = mime.trim().toLowerCase(java.util.Locale.ROOT);
        if (!mime.startsWith("image/")) mime = SyncEngine.detectImageMime(resp.bytes, "image/jpeg");
        return new MediaBlob(resp.bytes, mime);
    }
}
