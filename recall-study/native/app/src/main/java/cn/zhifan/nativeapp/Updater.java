package cn.zhifan.nativeapp;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Manual-only, domestic-friendly update checker using static version.json with GitHub Releases fallback. */
final class Updater {
    static final String REPO_SLUG = "ICbearIC/zhifan";
    static final String DEFAULT_RELEASE_PAGE = "https://github.com/" + REPO_SLUG + "/releases";
    private static final String PREFS = "app";
    private static final String KEY_CUSTOM_URL = "update.customUrl";
    private static final String KEY_LAST_CHECK = "update.lastCheck";
    private static final String KEY_LAST_VERSION = "update.lastVersion";
    private static final String KEY_LAST_CODE = "update.lastCode";
    private static final String KEY_LAST_SOURCE = "update.lastSource";
    private static final String KEY_LAST_HAS_UPDATE = "update.lastHasUpdate";
    private static final String FALLBACK_VERSION_NAME = "2.2.7";
    private static final int FALLBACK_VERSION_CODE = 42;
    private static final int MAX_CHANGELOG_LEN = 2000;

    private Updater() {}

    static final class Source {
        final String label;
        final String url;

        Source(String label, String url) {
            this.label = label;
            this.url = url;
        }
    }

    static final class Response {
        final int code;
        final String body;

        Response(int code, String body) {
            this.code = code;
            this.body = body == null ? "" : body;
        }
    }

    interface Transport {
        Response get(String url, String userAgent) throws Exception;
    }

    static final class ReleaseInfo {
        final String versionName;
        final int versionCode;
        final String publishedAt;
        final String changelog;
        final String downloadUrl;
        final String releaseUrl;
        final String sourceLabel;
        final boolean hasUpdate;
        final String currentVersionName;
        final int currentVersionCode;

        ReleaseInfo(String versionName, int versionCode, String publishedAt, String changelog,
                String downloadUrl, String releaseUrl, String sourceLabel, boolean hasUpdate,
                String currentVersionName, int currentVersionCode) {
            this.versionName = versionName;
            this.versionCode = versionCode;
            this.publishedAt = publishedAt;
            this.changelog = changelog;
            this.downloadUrl = downloadUrl;
            this.releaseUrl = releaseUrl;
            this.sourceLabel = sourceLabel;
            this.hasUpdate = hasUpdate;
            this.currentVersionName = currentVersionName;
            this.currentVersionCode = currentVersionCode;
        }
    }

    static final Transport HTTP_TRANSPORT = new Transport() {
        @Override
        public Response get(String url, String userAgent) throws Exception {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            try {
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Accept", "application/vnd.github+json, application/json");
                conn.setRequestProperty("User-Agent", userAgent);
                conn.setRequestProperty("Cache-Control", "no-cache");
                int code = conn.getResponseCode();
                InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                String body = stream == null ? "" : new String(FilesHub.read(stream, 2), UTF_8);
                return new Response(code, body);
            } finally {
                conn.disconnect();
            }
        }
    };

    static String currentVersionName(Context c) {
        try {
            PackageInfo info = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            if (info.versionName != null && !info.versionName.trim().isEmpty()) {
                return info.versionName.trim();
            }
        } catch (Exception ignored) {}
        return FALLBACK_VERSION_NAME;
    }

    @SuppressWarnings("deprecation")
    static int currentVersionCode(Context c) {
        try {
            PackageInfo info = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) Math.min(Integer.MAX_VALUE, info.getLongVersionCode());
            }
            return info.versionCode;
        } catch (Exception ignored) {}
        return FALLBACK_VERSION_CODE;
    }

    static String customUrl(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CUSTOM_URL, "").trim();
    }

    static void setCustomUrl(Context c, String url) {
        String normalized = normalizeSourceUrl(url);
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CUSTOM_URL, normalized)
                .apply();
    }

    static String normalizeSourceUrl(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        if (!trimmed.toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw new IllegalArgumentException("更新源地址必须以 https:// 开头");
        }
        try {
            URL parsed = new URL(trimmed);
            String host = parsed.getHost();
            if (host == null || host.trim().isEmpty()) {
                throw new IllegalArgumentException("更新源地址格式不正确");
            }
            return trimmed;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("更新源地址格式不正确");
        }
    }

    static boolean isSafeWebUrl(String url) {
        if (url == null) return false;
        String trimmed = url.trim();
        if (trimmed.isEmpty()) return false;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false;
        try {
            URL parsed = new URL(trimmed);
            String host = parsed.getHost();
            return host != null && !host.trim().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    static String hostOf(String url) {
        try {
            String host = new URL(url).getHost();
            if (host != null && !host.trim().isEmpty()) return host;
        } catch (Exception ignored) {}
        return url;
    }

    static String normalizeVersion(String raw) {
        if (raw == null) return "";
        String v = raw.trim();
        while (v.startsWith("v") || v.startsWith("V")) {
            v = v.substring(1).trim();
        }
        int plus = v.indexOf('+');
        if (plus >= 0) v = v.substring(0, plus).trim();
        return v;
    }

    static int compareVersionName(String a, String b) {
        String na = normalizeVersion(a);
        String nb = normalizeVersion(b);
        if (na.equals(nb)) return 0;

        String[] splitA = splitPrerelease(na);
        String[] splitB = splitPrerelease(nb);
        String[] partsA = splitA[0].split("\\.");
        String[] partsB = splitB[0].split("\\.");
        int len = Math.max(partsA.length, partsB.length);
        for (int i = 0; i < len; i++) {
            int va = i < partsA.length ? parseSegment(partsA[i]) : 0;
            int vb = i < partsB.length ? parseSegment(partsB[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }

        String preA = splitA[1];
        String preB = splitB[1];
        if (preA.isEmpty() && !preB.isEmpty()) return 1;
        if (!preA.isEmpty() && preB.isEmpty()) return -1;
        if (!preA.isEmpty()) return preA.toLowerCase(Locale.ROOT).compareTo(preB.toLowerCase(Locale.ROOT));
        return 0;
    }

    private static String[] splitPrerelease(String v) {
        int dash = v.indexOf('-');
        if (dash < 0) return new String[]{v, ""};
        return new String[]{v.substring(0, dash), v.substring(dash + 1)};
    }

    private static int parseSegment(String part) {
        if (part == null || part.isEmpty()) return 0;
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < part.length(); i++) {
            char ch = part.charAt(i);
            if (ch >= '0' && ch <= '9') digits.append(ch);
            else break;
        }
        if (digits.length() == 0) return 0;
        try {
            return Integer.parseInt(digits.toString());
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    static boolean isNewer(String currentName, int currentCode, String remoteName, int remoteCode) {
        String cur = normalizeVersion(currentName);
        String rem = normalizeVersion(remoteName);
        if (!cur.isEmpty() && !rem.isEmpty()) {
            int cmp = compareVersionName(rem, cur);
            if (cmp != 0) return cmp > 0;
            return remoteCode > 0 && currentCode > 0 && remoteCode > currentCode;
        }
        return remoteCode > currentCode;
    }

    static List<Source> buildSources(String customUrl) {
        String trimmed = customUrl == null ? "" : customUrl.trim();
        if (!trimmed.isEmpty()) {
            return Collections.singletonList(new Source(hostOf(trimmed), trimmed));
        }
        List<Source> list = new ArrayList<>(3);
        list.add(new Source("jsDelivr CDN", "https://cdn.jsdelivr.net/gh/" + REPO_SLUG + "@main/version.json"));
        list.add(new Source("Fastly CDN", "https://fastly.jsdelivr.net/gh/" + REPO_SLUG + "@main/version.json"));
        list.add(new Source("GitHub Releases", "https://api.github.com/repos/" + REPO_SLUG + "/releases/latest"));
        return list;
    }

    static ReleaseInfo parse(String body, String sourceLabel, String currentName, int currentCode) throws Exception {
        if (body == null || body.trim().isEmpty()) {
            throw new IllegalArgumentException("返回内容为空");
        }
        JSONObject obj = new JSONObject(body.trim());
        String versionName = "";
        int versionCode = 0;
        String publishedAt = "";
        String changelog = "";
        String downloadUrl = "";
        String releaseUrl = "";

        boolean isManifest = obj.has("versionName") || obj.has("version") || obj.has("versionCode");
        if (isManifest) {
            versionName = normalizeVersion(firstNonEmpty(obj.optString("versionName", ""), obj.optString("version", "")));
            versionCode = Math.max(0, obj.optInt("versionCode", 0));
            publishedAt = shortDate(firstNonEmpty(obj.optString("publishedAt", ""), obj.optString("published_at", "")));
            changelog = cleanChangelog(firstNonEmpty(obj.optString("changelog", ""), obj.optString("notes", "")));
            releaseUrl = firstSafeUrl(obj.optString("releaseUrl", ""), obj.optString("html_url", ""));
            String mirrorFirst = "";
            JSONArray mirrors = obj.optJSONArray("mirrors");
            if (mirrors != null) {
                for (int i = 0; i < mirrors.length(); i++) {
                    String candidate = mirrors.optString(i, "").trim();
                    if (isSafeWebUrl(candidate)) {
                        mirrorFirst = candidate;
                        break;
                    }
                }
            }
            downloadUrl = firstSafeUrl(
                    obj.optString("downloadUrl", ""),
                    mirrorFirst,
                    obj.optString("apkUrl", ""),
                    obj.optString("url", ""),
                    releaseUrl);
        } else if (obj.has("tag_name")) {
            if (obj.optBoolean("draft", false)) {
                throw new IllegalArgumentException("远端版本为草稿状态");
            }
            versionName = normalizeVersion(firstNonEmpty(obj.optString("tag_name", ""), obj.optString("name", "")));
            publishedAt = shortDate(obj.optString("published_at", ""));
            changelog = cleanChangelog(obj.optString("body", ""));
            releaseUrl = firstSafeUrl(obj.optString("html_url", ""));
            String bestApk = pickBestApkUrl(obj.optJSONArray("assets"));
            downloadUrl = firstSafeUrl(bestApk, releaseUrl);
        } else {
            throw new IllegalArgumentException("无法识别的版本信息格式");
        }

        if (versionName.isEmpty() && versionCode <= 0) {
            throw new IllegalArgumentException("缺少有效的版本号字段");
        }
        boolean hasUpdate = isNewer(currentName, currentCode, versionName, versionCode);
        String displayVersionName = versionName.isEmpty() ? ("build " + versionCode) : versionName;
        if (downloadUrl.isEmpty()) {
            downloadUrl = DEFAULT_RELEASE_PAGE;
        }
        if (releaseUrl.isEmpty()) {
            releaseUrl = isSafeWebUrl(downloadUrl) ? downloadUrl : DEFAULT_RELEASE_PAGE;
        }
        return new ReleaseInfo(displayVersionName, versionCode, publishedAt, changelog, downloadUrl, releaseUrl,
                sourceLabel == null ? "" : sourceLabel, hasUpdate, normalizeVersion(currentName), currentCode);
    }

    private static String pickBestApkUrl(JSONArray assets) {
        if (assets == null) return "";
        String fallbackApk = "";
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) continue;
            String name = asset.optString("name", "").trim().toLowerCase(Locale.ROOT);
            String url = asset.optString("browser_download_url", "").trim();
            if (!name.endsWith(".apk") || !isSafeWebUrl(url)) continue;
            if (!name.contains("debug") && !name.contains("test")) {
                return url;
            }
            if (fallbackApk.isEmpty()) {
                fallbackApk = url;
            }
        }
        return fallbackApk;
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }

    private static String firstSafeUrl(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && isSafeWebUrl(candidate)) return candidate.trim();
        }
        return "";
    }

    private static String shortDate(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.length() >= 10 && s.charAt(4) == '-' && s.charAt(7) == '-') {
            return s.substring(0, 10);
        }
        return s;
    }

    private static String cleanChangelog(String raw) {
        if (raw == null) return "";
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').trim();
        if (text.length() > MAX_CHANGELOG_LEN) {
            return text.substring(0, MAX_CHANGELOG_LEN) + "\n…";
        }
        return text;
    }

    static ReleaseInfo check(List<Source> sources, Transport transport, String currentName, int currentCode)
            throws IOException {
        if (sources == null || sources.isEmpty()) {
            throw new IOException("未配置可用的更新源。");
        }
        String ua = "Zhifan-Android/" + normalizeVersion(currentName);
        int notFoundCount = 0;
        int rateLimitCount = 0;
        StringBuilder details = new StringBuilder();
        for (Source source : sources) {
            try {
                Response resp = transport.get(source.url, ua);
                if (resp.code == 200) {
                    return parse(resp.body, source.label, currentName, currentCode);
                }
                if (resp.code == 404) notFoundCount++;
                if (resp.code == 403 || resp.code == 429) rateLimitCount++;
                appendError(details, source.label + "：HTTP " + resp.code);
            } catch (Exception e) {
                String msg = e.getMessage();
                if (msg == null || msg.trim().isEmpty()) msg = e.getClass().getSimpleName();
                appendError(details, source.label + "：" + msg.trim());
            }
        }
        StringBuilder summary = new StringBuilder();
        if (notFoundCount == sources.size()) {
            summary.append("未找到已发布的版本信息（404）。");
            if (sources.size() > 1) {
                summary.append("\n仓库可能尚未公开或还未发布 Release，你也可在下方填入自定义更新源地址。");
            }
        } else if (rateLimitCount == sources.size()) {
            summary.append("更新源请求过于频繁或被限流，请稍后再试。");
        } else {
            summary.append("无法连接更新源，请检查网络或稍后重试。");
            if (details.length() > 0) {
                summary.append("\n\n").append(details);
            }
        }
        throw new IOException(summary.toString());
    }

    private static void appendError(StringBuilder sb, String line) {
        if (sb.length() > 0) sb.append('\n');
        sb.append(line);
    }

    static ReleaseInfo checkNow(Context c) throws IOException {
        String custom = customUrl(c);
        String curName = currentVersionName(c);
        int curCode = currentVersionCode(c);
        return check(buildSources(custom), HTTP_TRANSPORT, curName, curCode);
    }

    static void saveResult(Context c, ReleaseInfo info) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                .putString(KEY_LAST_VERSION, info.versionName == null ? "" : info.versionName)
                .putInt(KEY_LAST_CODE, info.versionCode)
                .putString(KEY_LAST_SOURCE, info.sourceLabel == null ? "" : info.sourceLabel)
                .putBoolean(KEY_LAST_HAS_UPDATE, info.hasUpdate)
                .apply();
    }

    static boolean hasCachedUpdate(Context c) {
        SharedPreferences prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_LAST_HAS_UPDATE, false)) return false;
        String lastVer = prefs.getString(KEY_LAST_VERSION, "");
        int lastCode = prefs.getInt(KEY_LAST_CODE, 0);
        if (isNewer(currentVersionName(c), currentVersionCode(c), lastVer, lastCode)) {
            return true;
        }
        prefs.edit().putBoolean(KEY_LAST_HAS_UPDATE, false).apply();
        return false;
    }

    static String menuSummary(Context c) {
        if (hasCachedUpdate(c)) {
            String lastVer = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_VERSION, "");
            return "有新版本 v" + lastVer;
        }
        return "当前 v" + currentVersionName(c);
    }

    static String lastStatusText(Context c) {
        SharedPreferences prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L);
        if (lastCheck <= 0L) {
            return "尚未检查。点击下方按钮时才会联网请求。";
        }
        String time = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(lastCheck));
        String source = prefs.getString(KEY_LAST_SOURCE, "").trim();
        String suffix = source.isEmpty() ? "" : "（" + source + "）";
        if (hasCachedUpdate(c)) {
            String lastVer = prefs.getString(KEY_LAST_VERSION, "");
            return "上次检查 " + time + "：发现新版本 v" + lastVer + suffix;
        }
        return "上次检查 " + time + "：已是最新版本" + suffix;
    }

    static boolean openUrl(Context c, String url) {
        if (!isSafeWebUrl(url)) return false;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }
}
