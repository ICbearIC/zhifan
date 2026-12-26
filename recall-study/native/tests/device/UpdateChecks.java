package cn.zhifan.nativeapp;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/** Deterministic offline unit checks for Updater version parsing, fallback, validation, and caching. */
public final class UpdateChecks {
    private static int count;

    private UpdateChecks() {}

    private static void test(boolean ok, String label) {
        if (!ok) throw new AssertionError("UpdateChecks failed: " + label);
        count++;
    }

    public static void checkCore() throws Exception {
        count = 0;

        // 1. normalizeVersion & compareVersionName
        test("2.1.6".equals(Updater.normalizeVersion("v2.1.6")), "strip lowercase v");
        test("2.1.6".equals(Updater.normalizeVersion(" V2.1.6+build12 ")), "strip uppercase V and build metadata");
        test(Updater.compareVersionName("2.1.10", "2.1.6") > 0, "numeric segment 10 > 6");
        test(Updater.compareVersionName("2.2", "2.1.9") > 0, "shorter higher minor");
        test(Updater.compareVersionName("2.2.0", "2.2") == 0, "trailing zero equals");
        test(Updater.compareVersionName("2.2.0", "2.2.0-beta.1") > 0, "stable newer than prerelease");
        test(Updater.compareVersionName("2.2.0-beta.2", "2.2.0-beta.1") > 0, "prerelease ordering");
        test(Updater.compareVersionName("v2.1.6", "2.1.6") == 0, "v prefix equal");

        // 2. isNewer (semver priority + versionCode tie-breaker)
        test(Updater.isNewer("2.1.6", 34, "2.1.7", 34), "newer name wins");
        test(!Updater.isNewer("2.1.6", 34, "2.1.5", 99), "older name loses even with larger code");
        test(Updater.isNewer("2.1.6", 34, "2.1.6", 35), "same name ties broken by code");
        test(!Updater.isNewer("2.1.6", 34, "2.1.6", 34), "same name and code not newer");
        test(Updater.isNewer("", 34, "", 35), "code fallback when name blank");

        // 3. URL validation
        test("".equals(Updater.normalizeSourceUrl("   ")), "blank source resets to default");
        test("https://example.invalid/version.json".equals(
                Updater.normalizeSourceUrl(" https://example.invalid/version.json ")), "valid https source");
        boolean rejectedHttp = false;
        try {
            Updater.normalizeSourceUrl("http://example.invalid/version.json");
        } catch (IllegalArgumentException e) {
            rejectedHttp = true;
        }
        test(rejectedHttp, "reject http custom source");
        boolean rejectedMalformed = false;
        try {
            Updater.normalizeSourceUrl("https://");
        } catch (IllegalArgumentException e) {
            rejectedMalformed = true;
        }
        test(rejectedMalformed, "reject malformed https source");
        test(Updater.isSafeWebUrl("https://example.invalid/a.apk"), "safe https web url");
        test(Updater.isSafeWebUrl("http://example.invalid/a.apk"), "safe http web url");
        test(!Updater.isSafeWebUrl("javascript:alert(1)"), "reject javascript url");
        test(!Updater.isSafeWebUrl("file:///sdcard/a.apk"), "reject file url");
        test(!Updater.isSafeWebUrl("intent://scan/#Intent;end"), "reject intent url");

        // 4. buildSources
        List<Updater.Source> defaults = Updater.buildSources("");
        test(defaults.size() == 3, "three default sources");
        test(defaults.get(0).url.contains("cdn.jsdelivr.net"), "jsDelivr primary");
        test(defaults.get(1).url.contains("fastly.jsdelivr.net"), "Fastly secondary");
        test(defaults.get(2).url.contains("api.github.com"), "GitHub Releases fallback");
        List<Updater.Source> custom = Updater.buildSources("https://example.invalid/version.json");
        test(custom.size() == 1 && "example.invalid".equals(custom.get(0).label), "custom source isolates list");

        // 5. parse version.json manifest
        String manifestJson = "{"
                + "\"versionName\":\"2.2.0\","
                + "\"versionCode\":35,"
                + "\"publishedAt\":\"2026-12-25T10:00:00Z\","
                + "\"changelog\":\"新增检查更新\\n修复若干问题\","
                + "\"downloadUrl\":\"\","
                + "\"mirrors\":[\"javascript:bad\",\"https://mirror.invalid/zhifan.apk\"],"
                + "\"releaseUrl\":\"https://example.invalid/releases/2.2.0\""
                + "}";
        Updater.ReleaseInfo manifest = Updater.parse(manifestJson, "jsDelivr CDN", "2.1.6", 34);
        test(manifest.hasUpdate, "manifest detects update");
        test("2.2.0".equals(manifest.versionName) && manifest.versionCode == 35, "manifest version fields");
        test("2026-12-25".equals(manifest.publishedAt), "manifest short date");
        test("https://mirror.invalid/zhifan.apk".equals(manifest.downloadUrl), "manifest skips unsafe mirror");
        test("https://example.invalid/releases/2.2.0".equals(manifest.releaseUrl), "manifest release url");
        test(manifest.changelog.contains("新增检查更新"), "manifest changelog");

        // 6. parse GitHub Releases API
        String ghJson = "{"
                + "\"tag_name\":\"v2.1.10\","
                + "\"draft\":false,"
                + "\"published_at\":\"2026-12-26T08:30:00Z\","
                + "\"body\":\"优化体验\","
                + "\"html_url\":\"https://github.com/ICbearIC/zhifan/releases/tag/v2.1.10\","
                + "\"assets\":["
                + "  {\"name\":\"zhifan-debug.apk\",\"browser_download_url\":\"https://example.invalid/debug.apk\"},"
                + "  {\"name\":\"zhifan-2.1.10.apk\",\"browser_download_url\":\"https://example.invalid/release.apk\"},"
                + "  {\"name\":\"zhifan-test.apk\",\"browser_download_url\":\"https://example.invalid/test.apk\"}"
                + "]}";
        Updater.ReleaseInfo gh = Updater.parse(ghJson, "GitHub Releases", "2.1.6", 34);
        test(gh.hasUpdate && "2.1.10".equals(gh.versionName), "gh detects update and strips v");
        test("https://example.invalid/release.apk".equals(gh.downloadUrl), "gh skips debug/test apk");
        test("2026-12-26".equals(gh.publishedAt), "gh short date");

        String draftJson = "{\"tag_name\":\"v3.0.0\",\"draft\":true}";
        boolean rejectedDraft = false;
        try {
            Updater.parse(draftJson, "GitHub Releases", "2.1.6", 34);
        } catch (IllegalArgumentException e) {
            rejectedDraft = true;
        }
        test(rejectedDraft, "reject draft release");

        // versionCode-only manifests compare numerically instead of treating "build N" as 0
        Updater.ReleaseInfo codeOnlyNewer = Updater.parse("{\"versionCode\":45}", "Custom", "2.2.5", 40);
        test(codeOnlyNewer.hasUpdate && "build 45".equals(codeOnlyNewer.versionName), "versionCode-only newer manifest detected");
        Updater.ReleaseInfo codeOnlySame = Updater.parse("{\"versionCode\":40}", "Custom", "2.2.5", 40);
        test(!codeOnlySame.hasUpdate, "versionCode-only equal manifest not newer");

        // 7. Multi-source fallback via fake Transport
        List<Updater.Source> testSources = Arrays.asList(
                new Updater.Source("S1", "https://s1.invalid/version.json"),
                new Updater.Source("S2", "https://s2.invalid/version.json"),
                new Updater.Source("S3", "https://s3.invalid/version.json"));
        Updater.Transport fallbackTransport = (url, ua) -> {
            if (url.contains("s1")) throw new IOException("timeout");
            if (url.contains("s2")) return new Updater.Response(404, "");
            return new Updater.Response(200, manifestJson);
        };
        Updater.ReleaseInfo fallbackInfo = Updater.check(testSources, fallbackTransport, "2.1.6", 34);
        test("S3".equals(fallbackInfo.sourceLabel) && fallbackInfo.hasUpdate, "fallback succeeds on S3");

        boolean all404Failed = false;
        try {
            Updater.check(testSources, (url, ua) -> new Updater.Response(404, ""), "2.1.6", 34);
        } catch (IOException e) {
            all404Failed = e.getMessage() != null && e.getMessage().contains("404")
                    && e.getMessage().contains("自定义更新源");
        }
        test(all404Failed, "all 404 yields clear diagnostic");

        // 8. mirrors parsing & direct-link resolution
        String multiMirrorJson = "{"
                + "\"versionName\":\"2.3.0\","
                + "\"versionCode\":45,"
                + "\"downloadUrl\":\"https://github.com/ICbearIC/zhifan/releases/download/v2.3.0/zhifan-native-2.3.0.apk\","
                + "\"mirrors\":[\"javascript:bad\",\"https://mirror1.invalid/z.apk\",\"https://mirror2.invalid/z.apk\",\"https://mirror1.invalid/z.apk\"]"
                + "}";
        Updater.ReleaseInfo multiMirror = Updater.parse(multiMirrorJson, "jsDelivr CDN", "2.2.7", 42);
        test(multiMirror.mirrors.size() == 2
                && "https://mirror1.invalid/z.apk".equals(multiMirror.mirrors.get(0))
                && "https://mirror2.invalid/z.apk".equals(multiMirror.mirrors.get(1)),
                "mirrors list keeps safe unique urls");

        test(Updater.isLoginRedirect("https://github.com/login?return_to=%2FICbearIC%2Fzhifan"), "detect github login redirect");
        test(Updater.isLoginRedirect("https://github.com/session"), "detect github session redirect");
        test(!Updater.isLoginRedirect("https://github.com/ICbearIC/zhifan/releases/download/v2.2.7/zhifan-native-2.2.7.apk"),
                "allow github release download url");
        test(!Updater.isLoginRedirect("https://release-assets.githubusercontent.com/abc/zhifan.apk"),
                "allow release-assets direct url");

        test(Updater.isDirectAssetHost("https://release-assets.githubusercontent.com/abc/zhifan.apk"), "direct host release-assets");
        test(Updater.isDirectAssetHost("https://objects.githubusercontent.com/abc/zhifan.apk"), "direct host objects");
        test(!Updater.isDirectAssetHost("https://github.com/ICbearIC/zhifan/releases/download/v2.2.7/zhifan.apk"),
                "github.com is not direct asset host");

        // Case 1: GitHub 302 -> release-assets resolves immediately in 1 hop
        int[] hopCount = {0};
        String directAsset = "https://release-assets.githubusercontent.com/github-production-release-asset/1/2?sig=xyz";
        Updater.DirectLinkResult ghResolved = Updater.resolveDirectDownload(gh, (url, ua) -> {
            hopCount[0]++;
            return new Updater.RedirectProbe(302, directAsset, "text/html", "");
        });
        test(ghResolved.resolvedDirect && directAsset.equals(ghResolved.url) && hopCount[0] == 1,
                "gh 302 resolves to release-assets in 1 hop");

        // Case 2: Mirror returning binary APK wins before GitHub downloadUrl
        Updater.DirectLinkResult mirrorWon = Updater.resolveDirectDownload(multiMirror, (url, ua) -> {
            if (url.contains("mirror1")) {
                return new Updater.RedirectProbe(200, "", "application/vnd.android.package-archive", "attachment; filename=z.apk");
            }
            throw new AssertionError("Should not probe later candidate when mirror1 succeeds");
        });
        test(mirrorWon.resolvedDirect && "https://mirror1.invalid/z.apk".equals(mirrorWon.url),
                "mirror apk wins before github");

        // Case 3: Login redirect rejected and falls through to next candidate
        Updater.DirectLinkResult skippedLogin = Updater.resolveDirectDownload(multiMirror, (url, ua) -> {
            if (url.contains("mirror1")) {
                return new Updater.RedirectProbe(302, "https://github.com/login?return_to=foo", "text/html", "");
            }
            if (url.contains("mirror2")) {
                return new Updater.RedirectProbe(200, "", "application/octet-stream", "");
            }
            return new Updater.RedirectProbe(404, "", "text/html", "");
        });
        test(skippedLogin.resolvedDirect && "https://mirror2.invalid/z.apk".equals(skippedLogin.url),
                "login redirect skipped in favor of next mirror");

        // Case 4: All probes throw -> graceful fallback with resolvedDirect=false
        Updater.DirectLinkResult fallbackDl = Updater.resolveDirectDownload(gh, (url, ua) -> {
            throw new IOException("network down");
        });
        test(!fallbackDl.resolvedDirect && gh.downloadUrl.equals(fallbackDl.url),
                "all probe failures gracefully fall back");
        System.out.println("UpdateChecks (core): " + count + " passed");
    }

    public static void check(Context c) throws Exception {
        checkCore();
        // 8. Cache & stale invalidation
        SharedPreferences prefs = c.getSharedPreferences("app", Context.MODE_PRIVATE);
        String oldVer = prefs.getString("update.lastVersion", null);
        int oldCode = prefs.getInt("update.lastCode", -1);
        long oldTime = prefs.getLong("update.lastCheck", -1L);
        String oldSrc = prefs.getString("update.lastSource", null);
        boolean oldFlag = prefs.getBoolean("update.lastHasUpdate", false);
        try {
            String curName = Updater.currentVersionName(c);
            int curCode = Updater.currentVersionCode(c);
            Updater.ReleaseInfo newer = new Updater.ReleaseInfo(
                    "99.0.0", curCode + 10, "2026-12-26", "",
                    "https://example.invalid/a.apk", "https://example.invalid/r",
                    "Test", true, curName, curCode);
            Updater.saveResult(c, newer);
            test("有新版本 v99.0.0".equals(Updater.menuSummary(c)), "menu summary shows pending update");
            test(Updater.lastStatusText(c).contains("v99.0.0"), "status text shows pending update");

            Updater.ReleaseInfo stale = new Updater.ReleaseInfo(
                    curName, curCode, "2026-12-26", "",
                    "https://example.invalid/a.apk", "https://example.invalid/r",
                    "Test", true, curName, curCode);
            Updater.saveResult(c, stale);
            test(("当前 v" + curName).equals(Updater.menuSummary(c)), "stale update cache invalidated");
            test(!prefs.getBoolean("update.lastHasUpdate", true), "stale flag cleared");
        } finally {
            SharedPreferences.Editor ed = prefs.edit();
            if (oldVer == null) ed.remove("update.lastVersion"); else ed.putString("update.lastVersion", oldVer);
            if (oldCode < 0) ed.remove("update.lastCode"); else ed.putInt("update.lastCode", oldCode);
            if (oldTime < 0L) ed.remove("update.lastCheck"); else ed.putLong("update.lastCheck", oldTime);
            if (oldSrc == null) ed.remove("update.lastSource"); else ed.putString("update.lastSource", oldSrc);
            ed.putBoolean("update.lastHasUpdate", oldFlag);
            ed.commit();
        }
    }
}
