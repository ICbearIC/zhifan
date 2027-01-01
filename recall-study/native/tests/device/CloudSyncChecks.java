package cn.zhifan.nativeapp;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Offline deterministic unit checks for AuthStore, CloudClient, and SyncEngine. */
public final class CloudSyncChecks {
    private static int count;

    private CloudSyncChecks() {}

    private static void test(boolean ok, String label) {
        if (!ok) throw new AssertionError("CloudSyncChecks failed: " + label);
        count++;
    }

    private static void expectArgError(String raw, String label) {
        try {
            AuthStore.normalizeBaseUrl(raw);
        } catch (IllegalArgumentException e) {
            test(!e.getMessage().isEmpty(), label);
            return;
        }
        throw new AssertionError("CloudSyncChecks expected IllegalArgumentException: " + label);
    }

    public static void check(Context c) throws Exception {
        count = 0;
        // 1. URL normalization
        final String testBase = "https://api.example.com";
        test("".equals(AuthStore.DEFAULT_BASE_URL), "no private default server hardcoded");
        test("".equals(AuthStore.normalizeBaseUrl("")), "empty uses blank");
        test("".equals(AuthStore.normalizeBaseUrl(null)), "null uses blank");
        test(testBase.equals(AuthStore.normalizeBaseUrl("  https://api.example.com///  ")), "https trim slash");
        expectArgError("http://insecure.example.com", "reject http");
        expectArgError("https://api.example.com?x=1", "reject query");
        expectArgError("not-a-url", "reject malformed");

        // 2. AuthStore persistence, metadata, dirty tracking
        SharedPreferences prefs = c.getSharedPreferences("cloud_auth_test", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
        AuthStore store = new AuthStore(prefs);
        test(!store.isServerConfigured() && "未配置".equals(store.hostLabel()), "unconfigured server label");
        store.setBaseUrl(testBase);
        test(store.isServerConfigured() && "api.example.com".equals(store.hostLabel()), "configured server host");
        test(!store.isSignedIn(), "initially signed out");
        test("未登录 · 仅本机保存".equals(store.menuSummary()), "signed-out summary");

        long now = System.currentTimeMillis();
        JSONObject authResp = new JSONObject()
                .put("user", new JSONObject()
                        .put("id", "u1")
                        .put("email", "alice@example.com")
                        .put("nickname", "Alice")
                        .put("plan", "free")
                        .put("planExpiresAt", 0L)
                        .put("storageQuotaBytes", 104857600L))
                .put("accessToken", "old_access")
                .put("accessExpiresAt", now + 3_600_000L)
                .put("refreshToken", "rt_1")
                .put("refreshExpiresAt", now + 86_400_000L);
        store.saveAuthResponse(authResp);
        test(store.isSignedIn(), "signed in after saveAuthResponse");
        test("alice@example.com".equals(store.email()), "email persisted");
        test(!store.isActivePro(now), "free plan is not pro");

        store.recordNoteChange("sample", "q1", 1234L);
        store.recordSavedChange("sample", "q2", false, 5678L);
        store.recordProfileChange("sample", 9999L);
        store.recordTimingChange("sample", 8888L);
        JSONObject meta = store.loadMeta("sample");
        test(meta.getJSONObject("noteTimes").getLong("q1") == 1234L, "noteTimes stamped");
        test(!meta.getJSONObject("savedOps").getJSONObject("q2").getBoolean("saved"), "savedOps tombstone");
        test(meta.getLong("profileUpdatedAt") == 9999L, "profileUpdatedAt stamped");
        test(meta.getLong("timingUpdatedAt") == 8888L, "timingUpdatedAt stamped");
        test(store.hasDirty() && store.dirtyCourses().contains("sample"), "course marked dirty");

        JSONObject imported = new JSONObject()
                .put("notes", new JSONObject().put("q9", "hello"))
                .put("saved", new JSONArray().put("q9"));
        store.touchAllMetaForImport("sample", imported, 20000L);
        JSONObject afterImport = store.loadMeta("sample");
        test(afterImport.getJSONObject("noteTimes").getLong("q9") == 20000L, "import stamps note");
        test(afterImport.getJSONObject("savedOps").getJSONObject("q9").getBoolean("saved"), "import stamps saved");

        store.clearDirty("sample");
        test(!store.hasDirty(), "clearDirty removes course");

        // 3. CloudClient: 401 refresh & retry, 402 preserves session, 429 retryAfterSec,
        //    deleteAccount uses POST /v1/auth/account/delete, transient IO retry, gzip >= 1KB
        List<String> calls = new ArrayList<>();
        boolean[] ioFailedOnce = {false};
        boolean[] sawGzip = {false};
        boolean[] failRefresh = {false};
        CloudClient.Transport mock = (method, url, headers, body) -> {
            String path = url.substring(testBase.length());
            calls.add(method + " " + path);
            if ("POST".equals(method) && "/v1/auth/login".equals(path)) {
                return new CloudClient.RawResponse(200, authResp.toString());
            }
            if ("GET".equals(method) && "/v1/auth/me".equals(path)) {
                if ("Bearer old_access".equals(headers.get("Authorization"))) {
                    return new CloudClient.RawResponse(401, "{\"error\":\"token_expired\",\"message\":\"expired\"}");
                }
                return new CloudClient.RawResponse(200,
                        "{\"user\":{\"id\":\"u1\",\"email\":\"alice@example.com\",\"nickname\":\"Alice\",\"plan\":\"pro\",\"planExpiresAt\":"
                                + (System.currentTimeMillis() + 86400_000L)
                                + ",\"storageQuotaBytes\":524288000},\"storageUsedBytes\":1234,\"courseCount\":2,\"progressCount\":1,\"maxCourses\":50,\"billingEnforced\":true}");
            }
            if ("POST".equals(method) && "/v1/auth/refresh".equals(path)) {
                if (failRefresh[0]) {
                    return new CloudClient.RawResponse(401, "{\"error\":\"invalid_refresh_token\",\"message\":\"revoked\"}");
                }
                long exp = System.currentTimeMillis() + 3_600_000L;
                return new CloudClient.RawResponse(200,
                        "{\"accessToken\":\"new_access\",\"accessExpiresAt\":" + exp
                                + ",\"refreshToken\":\"rt_2\",\"refreshExpiresAt\":" + (exp + 86_400_000L) + "}");
            }
            if ("POST".equals(method) && "/v1/auth/send-code".equals(path)) {
                return new CloudClient.RawResponse(429,
                        "{\"error\":\"code_cooldown\",\"message\":\"wait\",\"retryAfterSec\":42}");
            }
            if ("POST".equals(method) && "/v1/progress/big_bank/sync".equals(path)) {
                if ("gzip".equals(headers.get("Content-Encoding"))) sawGzip[0] = true;
                if (!ioFailedOnce[0]) {
                    ioFailedOnce[0] = true;
                    throw new IOException("simulated transient EOF");
                }
                return new CloudClient.RawResponse(200, "{\"courseId\":\"big_bank\",\"version\":3,\"state\":{},\"meta\":{},\"changed\":false}");
            }
            if ("POST".equals(method) && "/v1/progress/paid_bank/sync".equals(path)) {
                return new CloudClient.RawResponse(402, "{\"error\":\"payment_required\",\"message\":\"pro needed\"}");
            }
            if ("POST".equals(method) && "/v1/auth/account/delete".equals(path)) {
                String reqBody = new String(body, UTF_8);
                if (!reqBody.contains("\"pw123456\"")) {
                    return new CloudClient.RawResponse(401, "{\"error\":\"invalid_credentials\",\"message\":\"bad pw\"}");
                }
                return new CloudClient.RawResponse(200, "{\"ok\":true,\"removedBlobs\":0}");
            }
            return new CloudClient.RawResponse(404, "{\"error\":\"not_found\",\"message\":\"nope\"}");
        };

        CloudClient client = new CloudClient(store, mock, "TestDevice");
        client.login("alice@example.com", "pw123456");
        JSONObject me = client.me();
        test(me.getJSONObject("user").getString("plan").equals("pro"), "me succeeds after 401 refresh");
        test("new_access".equals(store.accessToken()) && "rt_2".equals(store.refreshToken()), "tokens rotated");
        test(store.isActivePro(System.currentTimeMillis()), "active pro updated");
        test(store.storageUsedBytes() == 1234L && store.courseCount() == 2 && store.progressCount() == 1, "quota stats saved");

        try {
            client.sendCode("alice@example.com", "register", "ZF-TEST");
            throw new AssertionError("expected 429");
        } catch (CloudClient.CloudException ex) {
            test(ex.status == 429 && ex.retryAfterSec == 42, "429 retryAfterSec parsed");
        }

        // Gzip + IO retry on syncProgress
        JSONObject bigNotes = new JSONObject();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) sb.append("abcdefghij");
        bigNotes.put("q1", sb.toString());
        JSONObject bigState = new JSONObject().put("v", 1).put("notes", bigNotes);
        JSONObject syncRes = client.syncProgress("big_bank", bigState, new JSONObject());
        test(syncRes.getInt("version") == 3, "syncProgress succeeded after transient IO retry");
        test(sawGzip[0], "large syncProgress body gzip-compressed");

        // 402 must NOT clear session
        try {
            client.syncProgress("paid_bank", new JSONObject().put("v", 1), new JSONObject());
            throw new AssertionError("expected 402");
        } catch (CloudClient.CloudException ex) {
            test(ex.status == 402 && "payment_required".equals(ex.code), "402 payment_required propagated");
            test(store.isSignedIn(), "402 keeps session signed in");
        }

        // Delete account uses POST /v1/auth/account/delete and clears session
        client.deleteAccount("pw123456");
        test(!store.isSignedIn(), "deleteAccount clears session");
        test(calls.contains("POST /v1/auth/account/delete"), "deleteAccount used POST alias");

        // Refresh failure clears session
        store.saveAuthResponse(new JSONObject()
                .put("user", new JSONObject().put("id", "u1").put("email", "alice@example.com"))
                .put("accessToken", "expired_tok")
                .put("accessExpiresAt", 1L)
                .put("refreshToken", "bad_rt")
                .put("refreshExpiresAt", System.currentTimeMillis() + 86_400_000L));
        failRefresh[0] = true;
        try {
            client.me();
            throw new AssertionError("expected 401");
        } catch (CloudClient.CloudException ex) {
            test(ex.status == 401 && "session_expired".equals(ex.code), "refresh 401 throws session_expired");
            test(!store.isSignedIn(), "refresh 401 clears session");
        }

        // 4. SyncEngine.applyRemoteProgress preserves local ephemeral keys & validates FSRS/schema
        JSONObject bank = new JSONObject("{\"id\":\"sample\",\"topics\":[\"一\"]}");
        Set<String> validIds = new HashSet<>(Arrays.asList("a", "b"));
        String today = Planner.day(System.currentTimeMillis());
        JSONObject localState = new JSONObject()
                .put("date", today)
                .put("today", new JSONObject().put("date", today).put("v", 2).put("items", new JSONArray()))
                .put("draft", new JSONObject().put("title", "local"))
                .put("dailyDraft", new JSONObject().put("total", 1))
                .put("learnDraft", new JSONObject().put("chapter", 1))
                .put("todayLearned", new JSONArray().put("a"));
        long ts = 1_798_000_000_000L;
        JSONObject remoteState = new JSONObject()
                .put("v", 1).put("revision", 4).put("goal", 15).put("course", "sample")
                .put("profile", new JSONObject().put("goal", "memory").put("minutes", 20))
                .put("saved", new JSONArray().put("a").put("ghost"))
                .put("records", new JSONObject().put("a", Planner.answer(null, 2, ts)))
                .put("days", new JSONObject().put(today, new JSONObject().put("a", 2)))
                .put("completedDays", new JSONObject())
                .put("notes", new JSONObject().put("a", "remote note"))
                .put("timing", new JSONObject().put("cloze_new", 25));
        JSONObject merged = SyncEngine.applyRemoteProgress(localState, remoteState, bank, validIds);
        test(merged.getJSONObject("records").has("a"), "remote record merged");
        test(merged.getJSONArray("saved").length() == 1 && "a".equals(merged.getJSONArray("saved").getString(0)), "ghost id filtered");
        test("remote note".equals(merged.getJSONObject("notes").getString("a")), "remote note merged");
        test(merged.has("draft") && merged.has("dailyDraft") && merged.has("learnDraft"), "local drafts preserved");
        test(merged.has("today") && merged.has("todayLearned"), "same-day ephemeral keys preserved");

        prefs.edit().clear().commit();

        // 5. Phase 2: bank dirty/hash/cache, SHA-256 helpers, media dedup & course REST client
        store.saveAuthResponse(authResp);
        store.markBankDirty("custom-a");
        test(store.hasDirtyBanks() && store.hasAnyDirty(), "bank marked dirty");
        store.setBankContentHash("custom-a", "abc123");
        test("abc123".equals(store.bankContentHash("custom-a")), "bank content hash saved");
        store.saveCloudCourses(new JSONArray().put(new JSONObject().put("courseId", "custom-a").put("title", "Custom A")));
        test(store.hasCloudCourse("custom-a") && !store.hasCloudCourse("custom-b"), "cloud course cache lookup");
        store.clearBankDirty("custom-a");
        test(!store.hasDirtyBanks(), "bank dirty cleared");
        store.setCloudExcluded("custom-a", true);
        test(store.isCloudExcluded("custom-a") && store.cloudExcludedBanks().contains("custom-a"), "cloud excluded bank tracked");
        store.recordNoteChange("custom-a", "q1", 111L);
        store.setCourseVersion("custom-a", 5);
        store.clearCourseLocalSync("custom-a", false);
        test(store.bankContentHash("custom-a").isEmpty() && !store.isCloudExcluded("custom-a") && !store.hasDirtyBanks(), "clearCourseLocalSync(false) clears bank sync keys");
        test(store.courseVersion("custom-a") == 5 && store.loadMeta("custom-a").getJSONObject("noteTimes").getLong("q1") == 111L && store.dirtyCourses().contains("custom-a"), "clearCourseLocalSync(false) preserves progress sync keys");
        store.markBankDirty("custom-a");
        store.setBankContentHash("custom-a", "abc123");
        store.setCloudExcluded("custom-a", true);
        store.clearCourseLocalSync("custom-a", true);
        test(store.bankContentHash("custom-a").isEmpty() && !store.isCloudExcluded("custom-a") && !store.hasDirtyBanks() && store.courseVersion("custom-a") == 0 && !store.loadMeta("custom-a").getJSONObject("noteTimes").has("q1") && !store.dirtyCourses().contains("custom-a"), "clearCourseLocalSync(true) clears bank and progress sync keys");
        store.setCloudExcluded("custom-b", true);
        store.clearSession();
        test(!store.hasCloudCourse("custom-a") && store.bankContentHash("custom-a").isEmpty() && !store.isCloudExcluded("custom-b"), "clearSession clears bank cache, hashes, and exclusions");

        store.saveAuthResponse(authResp);
        JSONObject manifest = new JSONObject().put("1", "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");
        store.savePendingImageManifest("custom-p", manifest);
        test(store.hasPendingImages("custom-p") && store.pendingImageCourses().contains("custom-p"), "pending image manifest persisted");
        test(store.pendingImageManifest("custom-p") != null && store.pendingImageManifest("custom-p").has("1"), "pending image manifest readable");
        store.clearPendingImageManifest("custom-p");
        test(!store.hasPendingImages("custom-p") && !store.pendingImageCourses().contains("custom-p"), "clearPendingImageManifest clears entry");
        store.savePendingImageManifest("custom-p2", manifest);
        store.clearCourseLocalSync("custom-p2", false);
        test(!store.hasPendingImages("custom-p2"), "clearCourseLocalSync clears pending image manifest");
        store.savePendingImageManifest("custom-p3", manifest);
        store.clearSession();
        test(!store.hasPendingImages("custom-p3") && store.pendingImageCourses().isEmpty(), "clearSession clears pending image manifests");

        byte[] tinyPng = new byte[]{
                (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'
        };
        String tinySha = SyncEngine.sha256Hex(tinyPng);
        test(tinySha.length() == 64 && tinySha.matches("[0-9a-f]{64}"), "sha256 hex length & format");
        test("image/png".equals(SyncEngine.detectImageMime(tinyPng, "image/jpeg")), "detect PNG magic");
        test("image/jpeg".equals(SyncEngine.detectImageMime(new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0}, "image/png")), "detect JPEG magic");
        test("image/gif".equals(SyncEngine.detectImageMime("GIF89a".getBytes(UTF_8), "image/png")), "detect GIF magic");
        test("image/webp".equals(SyncEngine.detectImageMime("RIFFxxxxWEBP".getBytes(UTF_8), "image/png")), "detect WebP magic");

        JSONObject rawBank = new JSONObject()
                .put("id", "custom-a")
                .put("title", "Custom A")
                .put("photoSet", "photos")
                .put("topics", new JSONArray().put("第一章"))
                .put("cards", new JSONArray().put(new JSONObject().put("id", "c1").put("q", "Q").put("a", "A")))
                .put("quiz", new JSONArray())
                .put("imageIndex", new JSONObject().put("1", "image/png"))
                .put("images", new JSONObject().put("1", "data:image/png;base64,AAAA"));
        JSONObject stripped = SyncEngine.stripBankForUpload(rawBank);
        test(!stripped.has("images") && !stripped.has("photoSet") && stripped.has("imageIndex"), "stripBankForUpload strips images/photoSet");
        SyncEngine.validateCloudBank("custom-a", stripped);
        test(true, "validateCloudBank accepts valid bank");

        List<String> phase2Calls = new ArrayList<>();
        boolean[] putSawNoInline = {false};
        boolean[] uploadSawRawMime = {false};
        CloudClient.Transport phase2Mock = (method, url, headers, body) -> {
            String path = url.substring(testBase.length());
            phase2Calls.add(method + " " + path);
            if ("POST".equals(method) && "/v1/media/check".equals(path)) {
                return new CloudClient.RawResponse(200, "{\"missing\":[\"" + tinySha + "\"],\"existing\":[]}");
            }
            if ("PUT".equals(method) && ("/v1/media/" + tinySha).equals(path)) {
                if ("image/png".equals(headers.get("Content-Type"))
                        && !headers.containsKey("Content-Encoding")
                        && Arrays.equals(body, tinyPng)) {
                    uploadSawRawMime[0] = true;
                }
                return new CloudClient.RawResponse(200, "{\"sha256\":\"" + tinySha + "\",\"mime\":\"image/png\",\"size\":" + tinyPng.length + ",\"created\":true}");
            }
            if ("GET".equals(method) && ("/v1/media/" + tinySha).equals(path)) {
                return new CloudClient.RawResponse(200, tinyPng, "image/png");
            }
            if ("PUT".equals(method) && "/v1/courses/custom-a".equals(path)) {
                if (!headers.containsKey("Content-Encoding") || "gzip".equals(headers.get("Content-Encoding"))) {
                    putSawNoInline[0] = true;
                }
                return new CloudClient.RawResponse(200, "{\"courseId\":\"custom-a\",\"contentHash\":\"hash_v1\",\"questionCount\":1,\"imageCount\":1}");
            }
            if ("GET".equals(method) && "/v1/courses/custom-a".equals(path)) {
                try {
                    return new CloudClient.RawResponse(200, new JSONObject()
                            .put("courseId", "custom-a")
                            .put("contentHash", "hash_v1")
                            .put("body", stripped)
                            .put("imageManifest", new JSONObject().put("1", tinySha))
                            .toString());
                } catch (Exception e) {
                    throw new IOException(e);
                }
            }
            if ("DELETE".equals(method) && "/v1/courses/custom-a".equals(path)) {
                return new CloudClient.RawResponse(200, "{\"ok\":true,\"removedBlobs\":1}");
            }
            return new CloudClient.RawResponse(404, "{\"error\":\"not_found\",\"message\":\"nope\"}");
        };

        store.setBaseUrl(testBase);
        store.saveAuthResponse(authResp);
        CloudClient p2Client = new CloudClient(store, phase2Mock, "TestDevice");
        JSONObject chk = p2Client.checkMedia(Arrays.asList(tinySha));
        test(chk.getJSONArray("missing").length() == 1, "checkMedia returns missing list");
        p2Client.uploadMedia(tinySha, "image/png", tinyPng);
        test(uploadSawRawMime[0], "uploadMedia sends raw image bytes with image/png without gzip");
        CloudClient.MediaBlob dl = p2Client.downloadMedia(tinySha);
        test(Arrays.equals(dl.bytes, tinyPng) && "image/png".equals(dl.mime), "downloadMedia returns exact binary & mime");
        JSONObject putRes = p2Client.putCourse("custom-a", "Custom A", stripped, new JSONObject().put("1", tinySha));
        test("hash_v1".equals(putRes.getString("contentHash")) && putSawNoInline[0], "putCourse succeeds");
        JSONObject getRes = p2Client.getCourse("custom-a");
        test(tinySha.equals(getRes.getJSONObject("imageManifest").getString("1")), "getCourse returns manifest");
        JSONObject delRes = p2Client.deleteCourse("custom-a");
        test(delRes.getInt("removedBlobs") == 1 && phase2Calls.contains("DELETE /v1/courses/custom-a"), "deleteCourse uses DELETE and parses removedBlobs");

        prefs.edit().clear().commit();
        System.out.println("CloudSyncChecks: " + count + " passed");
    }
}
