package cn.zhifan.nativeapp;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URL;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

/** Private local store for optional cloud account tokens, sync metadata, and dirty tracking.
 *  Credentials stay strictly inside private SharedPreferences and are never exported by Backup. */
final class AuthStore {
    static final String PREFS = "cloud_auth";
    static final String DEFAULT_BASE_URL = "";

    private static final String KEY_BASE_URL = "baseUrl";
    private static final String KEY_AUTO_SYNC = "autoSync";
    private static final String KEY_USER_ID = "userId";
    private static final String KEY_EMAIL = "email";
    private static final String KEY_NICKNAME = "nickname";
    private static final String KEY_PLAN = "plan";
    private static final String KEY_PLAN_EXPIRES = "planExpiresAt";
    private static final String KEY_QUOTA_BYTES = "storageQuotaBytes";
    private static final String KEY_USED_BYTES = "storageUsedBytes";
    private static final String KEY_COURSE_COUNT = "courseCount";
    private static final String KEY_PROGRESS_COUNT = "progressCount";
    private static final String KEY_MAX_COURSES = "maxCourses";
    private static final String KEY_BILLING_ENFORCED = "billingEnforced";
    private static final String KEY_ACCESS = "accessToken";
    private static final String KEY_ACCESS_EXP = "accessExpiresAt";
    private static final String KEY_REFRESH = "refreshToken";
    private static final String KEY_REFRESH_EXP = "refreshExpiresAt";
    private static final String KEY_LAST_SYNC = "lastSyncAt";
    private static final String KEY_LAST_ERROR = "lastSyncError";
    private static final String KEY_DIRTY = "dirtyCourses";
    private static final String KEY_DIRTY_BANKS = "dirtyBanks";
    private static final String KEY_CLOUD_COURSES = "cloudCourses";
    private static final String KEY_EXCLUDED_BANKS = "cloudExcludedBanks";
    private static final String PREFIX_VERSION = "courseVer.";
    private static final String PREFIX_BANK_HASH = "bankHash.";
    private static final String PREFIX_PENDING_IMAGES = "pendingImages.";
    private static final String PREFIX_META = "syncMeta.";
    private static final long DEFAULT_QUOTA = 100L * 1024L * 1024L;

    private final SharedPreferences prefs;

    AuthStore(Context context) {
        this(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE));
    }

    AuthStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    static String normalizeBaseUrl(String raw) {
        if (raw == null) return DEFAULT_BASE_URL;
        String s = raw.trim();
        if (s.isEmpty()) return DEFAULT_BASE_URL;
        if (!s.startsWith("https://")) {
            throw new IllegalArgumentException("服务器地址必须以 https:// 开头。");
        }
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        try {
            URL url = new URL(s);
            String host = url.getHost();
            if (host == null || host.trim().isEmpty()) {
                throw new IllegalArgumentException("服务器地址缺少有效域名。");
            }
            if (url.getQuery() != null || url.getRef() != null) {
                throw new IllegalArgumentException("服务器地址不应包含查询参数或锚点。");
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("服务器地址格式无效。", e);
        }
        return s;
    }

    synchronized String baseUrl() {
        String raw = prefs.getString(KEY_BASE_URL, "");
        try {
            return normalizeBaseUrl(raw);
        } catch (IllegalArgumentException e) {
            return DEFAULT_BASE_URL;
        }
    }

    synchronized void setBaseUrl(String raw) {
        String normalized = normalizeBaseUrl(raw);
        if (DEFAULT_BASE_URL.equals(normalized)) {
            prefs.edit().remove(KEY_BASE_URL).apply();
        } else {
            prefs.edit().putString(KEY_BASE_URL, normalized).apply();
        }
    }

    synchronized boolean isServerConfigured() {
        return !baseUrl().isEmpty();
    }

    synchronized String hostLabel() {
        String url = baseUrl();
        if (url.isEmpty()) return "未配置";
        try {
            String host = new URL(url).getHost();
            return host == null || host.isEmpty() ? url : host;
        } catch (Exception e) {
            return url;
        }
    }

    synchronized boolean autoSync() {
        return prefs.getBoolean(KEY_AUTO_SYNC, true);
    }

    synchronized void setAutoSync(boolean on) {
        prefs.edit().putBoolean(KEY_AUTO_SYNC, on).apply();
    }

    synchronized boolean isSignedIn() {
        return !email().isEmpty() && !refreshToken().isEmpty();
    }

    synchronized String userId() { return prefs.getString(KEY_USER_ID, ""); }
    synchronized String email() { return prefs.getString(KEY_EMAIL, ""); }
    synchronized String nickname() { return prefs.getString(KEY_NICKNAME, ""); }
    synchronized String plan() { return prefs.getString(KEY_PLAN, "free"); }
    synchronized long planExpiresAt() { return prefs.getLong(KEY_PLAN_EXPIRES, 0L); }
    synchronized long storageQuotaBytes() { return prefs.getLong(KEY_QUOTA_BYTES, DEFAULT_QUOTA); }
    synchronized long storageUsedBytes() { return prefs.getLong(KEY_USED_BYTES, 0L); }
    synchronized int courseCount() { return prefs.getInt(KEY_COURSE_COUNT, 0); }
    synchronized int progressCount() { return prefs.getInt(KEY_PROGRESS_COUNT, 0); }
    synchronized int maxCourses() { return prefs.getInt(KEY_MAX_COURSES, 50); }
    synchronized boolean billingEnforced() { return prefs.getBoolean(KEY_BILLING_ENFORCED, false); }
    synchronized String accessToken() { return prefs.getString(KEY_ACCESS, ""); }
    synchronized long accessExpiresAt() { return prefs.getLong(KEY_ACCESS_EXP, 0L); }
    synchronized String refreshToken() { return prefs.getString(KEY_REFRESH, ""); }
    synchronized long refreshExpiresAt() { return prefs.getLong(KEY_REFRESH_EXP, 0L); }
    synchronized long lastSyncAt() { return prefs.getLong(KEY_LAST_SYNC, 0L); }
    synchronized String lastSyncError() { return prefs.getString(KEY_LAST_ERROR, ""); }

    synchronized boolean isActivePro(long nowMs) {
        return "pro".equals(plan()) && planExpiresAt() > nowMs;
    }

    synchronized void saveAuthResponse(JSONObject resp) {
        if (resp == null) return;
        SharedPreferences.Editor ed = prefs.edit();
        JSONObject user = resp.optJSONObject("user");
        if (user != null) applyUser(ed, user);
        if (resp.has("accessToken")) ed.putString(KEY_ACCESS, resp.optString("accessToken", ""));
        if (resp.has("accessExpiresAt")) ed.putLong(KEY_ACCESS_EXP, resp.optLong("accessExpiresAt", 0L));
        if (resp.has("refreshToken")) ed.putString(KEY_REFRESH, resp.optString("refreshToken", ""));
        if (resp.has("refreshExpiresAt")) ed.putLong(KEY_REFRESH_EXP, resp.optLong("refreshExpiresAt", 0L));
        ed.putString(KEY_LAST_ERROR, "");
        ed.apply();
    }

    synchronized void updateMe(JSONObject resp) {
        if (resp == null) return;
        SharedPreferences.Editor ed = prefs.edit();
        JSONObject user = resp.optJSONObject("user");
        if (user != null) applyUser(ed, user);
        if (resp.has("storageUsedBytes")) ed.putLong(KEY_USED_BYTES, resp.optLong("storageUsedBytes", 0L));
        if (resp.has("courseCount")) ed.putInt(KEY_COURSE_COUNT, resp.optInt("courseCount", 0));
        if (resp.has("progressCount")) ed.putInt(KEY_PROGRESS_COUNT, resp.optInt("progressCount", 0));
        if (resp.has("maxCourses")) ed.putInt(KEY_MAX_COURSES, resp.optInt("maxCourses", 50));
        if (resp.has("billingEnforced")) ed.putBoolean(KEY_BILLING_ENFORCED, resp.optBoolean("billingEnforced", false));
        ed.apply();
    }

    private static void applyUser(SharedPreferences.Editor ed, JSONObject user) {
        if (user.has("id")) ed.putString(KEY_USER_ID, user.optString("id", ""));
        if (user.has("email")) ed.putString(KEY_EMAIL, user.optString("email", ""));
        if (user.has("nickname")) ed.putString(KEY_NICKNAME, user.optString("nickname", ""));
        if (user.has("plan")) ed.putString(KEY_PLAN, user.optString("plan", "free"));
        if (user.has("planExpiresAt")) ed.putLong(KEY_PLAN_EXPIRES, user.optLong("planExpiresAt", 0L));
        if (user.has("storageQuotaBytes")) ed.putLong(KEY_QUOTA_BYTES, user.optLong("storageQuotaBytes", DEFAULT_QUOTA));
        if (user.has("storageUsedBytes")) ed.putLong(KEY_USED_BYTES, user.optLong("storageUsedBytes", 0L));
        if (user.has("courseCount")) ed.putInt(KEY_COURSE_COUNT, user.optInt("courseCount", 0));
        if (user.has("progressCount")) ed.putInt(KEY_PROGRESS_COUNT, user.optInt("progressCount", 0));
    }

    synchronized void setSyncResult(long syncedAtMs, String error) {
        SharedPreferences.Editor ed = prefs.edit();
        if (syncedAtMs > 0L) ed.putLong(KEY_LAST_SYNC, syncedAtMs);
        ed.putString(KEY_LAST_ERROR, error == null ? "" : error.trim());
        ed.apply();
    }

    synchronized void clearSession() {
        SharedPreferences.Editor ed = prefs.edit()
                .remove(KEY_USER_ID)
                .remove(KEY_EMAIL)
                .remove(KEY_NICKNAME)
                .remove(KEY_PLAN)
                .remove(KEY_PLAN_EXPIRES)
                .remove(KEY_QUOTA_BYTES)
                .remove(KEY_USED_BYTES)
                .remove(KEY_COURSE_COUNT)
                .remove(KEY_PROGRESS_COUNT)
                .remove(KEY_MAX_COURSES)
                .remove(KEY_ACCESS)
                .remove(KEY_ACCESS_EXP)
                .remove(KEY_REFRESH)
                .remove(KEY_REFRESH_EXP)
                .remove(KEY_LAST_SYNC)
                .remove(KEY_LAST_ERROR)
                .remove(KEY_CLOUD_COURSES)
                .remove(KEY_DIRTY_BANKS)
                .remove(KEY_EXCLUDED_BANKS);
        for (String key : new HashSet<>(prefs.getAll().keySet())) {
            if (key.startsWith(PREFIX_VERSION) || key.startsWith(PREFIX_BANK_HASH) || key.startsWith(PREFIX_PENDING_IMAGES)) {
                ed.remove(key);
            }
        }
        ed.apply();
    }

    synchronized Set<String> dirtyCourses() {
        Set<String> stored = prefs.getStringSet(KEY_DIRTY, null);
        if (stored == null || stored.isEmpty()) return new LinkedHashSet<>();
        return new LinkedHashSet<>(stored);
    }

    synchronized boolean hasDirty() {
        Set<String> stored = prefs.getStringSet(KEY_DIRTY, null);
        return stored != null && !stored.isEmpty();
    }

    synchronized void markDirty(String courseId) {
        if (courseId == null || courseId.isEmpty()) return;
        Set<String> next = dirtyCourses();
        if (next.add(courseId)) {
            prefs.edit().putStringSet(KEY_DIRTY, new HashSet<>(next)).apply();
        }
    }

    synchronized void clearDirty(String courseId) {
        if (courseId == null || courseId.isEmpty()) return;
        Set<String> next = dirtyCourses();
        if (next.remove(courseId)) {
            prefs.edit().putStringSet(KEY_DIRTY, new HashSet<>(next)).apply();
        }
    }

    synchronized Set<String> dirtyBanks() {
        Set<String> stored = prefs.getStringSet(KEY_DIRTY_BANKS, null);
        if (stored == null || stored.isEmpty()) return new LinkedHashSet<>();
        return new LinkedHashSet<>(stored);
    }

    synchronized boolean hasDirtyBanks() {
        Set<String> stored = prefs.getStringSet(KEY_DIRTY_BANKS, null);
        return stored != null && !stored.isEmpty();
    }

    synchronized boolean hasAnyDirty() {
        return hasDirty() || hasDirtyBanks();
    }

    synchronized void markBankDirty(String courseId) {
        if (courseId == null || courseId.isEmpty()) return;
        Set<String> next = dirtyBanks();
        if (next.add(courseId)) {
            prefs.edit().putStringSet(KEY_DIRTY_BANKS, new HashSet<>(next)).apply();
        }
    }

    synchronized void clearBankDirty(String courseId) {
        if (courseId == null || courseId.isEmpty()) return;
        Set<String> next = dirtyBanks();
        if (next.remove(courseId)) {
            prefs.edit().putStringSet(KEY_DIRTY_BANKS, new HashSet<>(next)).apply();
        }
    }

    synchronized String bankContentHash(String courseId) {
        return courseId == null ? "" : prefs.getString(PREFIX_BANK_HASH + courseId, "");
    }

    synchronized void setBankContentHash(String courseId, String hash) {
        if (courseId == null || courseId.isEmpty()) return;
        if (hash == null || hash.isEmpty()) {
            prefs.edit().remove(PREFIX_BANK_HASH + courseId).apply();
        } else {
            prefs.edit().putString(PREFIX_BANK_HASH + courseId, hash).apply();
        }
    }

    synchronized JSONArray cachedCloudCourses() {
        String raw = prefs.getString(KEY_CLOUD_COURSES, "[]");
        try {
            return new JSONArray(raw == null || raw.isEmpty() ? "[]" : raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    synchronized void saveCloudCourses(JSONArray courses) {
        prefs.edit().putString(KEY_CLOUD_COURSES, courses == null ? "[]" : courses.toString()).apply();
    }

    synchronized Set<String> cloudExcludedBanks() {
        Set<String> stored = prefs.getStringSet(KEY_EXCLUDED_BANKS, null);
        if (stored == null || stored.isEmpty()) return new LinkedHashSet<>();
        return new LinkedHashSet<>(stored);
    }

    synchronized boolean isCloudExcluded(String courseId) {
        return courseId != null && !courseId.isEmpty() && cloudExcludedBanks().contains(courseId);
    }

    synchronized void setCloudExcluded(String courseId, boolean excluded) {
        if (courseId == null || courseId.isEmpty()) return;
        Set<String> next = cloudExcludedBanks();
        boolean changed = excluded ? next.add(courseId) : next.remove(courseId);
        if (changed) {
            prefs.edit().putStringSet(KEY_EXCLUDED_BANKS, new HashSet<>(next)).apply();
        }
    }

    synchronized void clearCourseLocalSync(String courseId, boolean clearProgress) {
        if (courseId == null || courseId.isEmpty()) return;
        Set<String> nextDirtyBanks = dirtyBanks();
        boolean dirtyBanksChanged = nextDirtyBanks.remove(courseId);
        Set<String> nextExcluded = cloudExcludedBanks();
        boolean excludedChanged = nextExcluded.remove(courseId);
        Set<String> nextDirtyCourses = clearProgress ? dirtyCourses() : null;
        boolean dirtyCoursesChanged = clearProgress && nextDirtyCourses.remove(courseId);

        SharedPreferences.Editor ed = prefs.edit()
                .remove(PREFIX_BANK_HASH + courseId)
                .remove(PREFIX_PENDING_IMAGES + courseId);
        if (dirtyBanksChanged) ed.putStringSet(KEY_DIRTY_BANKS, new HashSet<>(nextDirtyBanks));
        if (excludedChanged) ed.putStringSet(KEY_EXCLUDED_BANKS, new HashSet<>(nextExcluded));
        if (clearProgress) {
            ed.remove(PREFIX_META + courseId).remove(PREFIX_VERSION + courseId);
            if (dirtyCoursesChanged) ed.putStringSet(KEY_DIRTY, new HashSet<>(nextDirtyCourses));
        }
        ed.apply();
    }

    synchronized void savePendingImageManifest(String courseId, JSONObject manifest) {
        if (courseId == null || courseId.isEmpty()) return;
        if (manifest == null || manifest.length() == 0) {
            prefs.edit().remove(PREFIX_PENDING_IMAGES + courseId).apply();
        } else {
            prefs.edit().putString(PREFIX_PENDING_IMAGES + courseId, manifest.toString()).apply();
        }
    }

    synchronized JSONObject pendingImageManifest(String courseId) {
        if (courseId == null || courseId.isEmpty()) return null;
        String raw = prefs.getString(PREFIX_PENDING_IMAGES + courseId, "");
        if (raw == null || raw.isEmpty()) return null;
        try {
            JSONObject obj = new JSONObject(raw);
            return obj.length() == 0 ? null : obj;
        } catch (Exception e) {
            return null;
        }
    }

    synchronized boolean hasPendingImages(String courseId) {
        return pendingImageManifest(courseId) != null;
    }

    synchronized void clearPendingImageManifest(String courseId) {
        if (courseId == null || courseId.isEmpty()) return;
        prefs.edit().remove(PREFIX_PENDING_IMAGES + courseId).apply();
    }

    synchronized Set<String> pendingImageCourses() {
        Set<String> out = new LinkedHashSet<>();
        for (String key : new HashSet<>(prefs.getAll().keySet())) {
            if (!key.startsWith(PREFIX_PENDING_IMAGES)) continue;
            String cid = key.substring(PREFIX_PENDING_IMAGES.length());
            if (!cid.isEmpty() && pendingImageManifest(cid) != null) out.add(cid);
        }
        return out;
    }

    synchronized boolean hasCloudCourse(String courseId) {
        if (courseId == null || courseId.isEmpty()) return false;
        JSONArray list = cachedCloudCourses();
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item != null && courseId.equals(item.optString("courseId", ""))) return true;
        }
        return false;
    }

    synchronized int courseVersion(String courseId) {
        return courseId == null ? 0 : prefs.getInt(PREFIX_VERSION + courseId, 0);
    }

    synchronized void setCourseVersion(String courseId, int version) {
        if (courseId == null || courseId.isEmpty()) return;
        prefs.edit().putInt(PREFIX_VERSION + courseId, Math.max(0, version)).apply();
    }

    synchronized JSONObject loadMeta(String courseId) {
        String raw = courseId == null ? "" : prefs.getString(PREFIX_META + courseId, "");
        JSONObject meta;
        try {
            meta = raw == null || raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        } catch (Exception e) {
            meta = new JSONObject();
        }
        try {
            if (meta.optJSONObject("noteTimes") == null) meta.put("noteTimes", new JSONObject());
            if (meta.optJSONObject("savedOps") == null) meta.put("savedOps", new JSONObject());
            if (!meta.has("profileUpdatedAt")) meta.put("profileUpdatedAt", 0L);
            if (!meta.has("timingUpdatedAt")) meta.put("timingUpdatedAt", 0L);
        } catch (Exception ignored) {
            // Standard JSONObject keys cannot fail.
        }
        return meta;
    }

    synchronized void saveMeta(String courseId, JSONObject meta) {
        if (courseId == null || courseId.isEmpty() || meta == null) return;
        prefs.edit().putString(PREFIX_META + courseId, meta.toString()).apply();
    }

    synchronized void recordNoteChange(String courseId, String qid, long timeMs) {
        if (courseId == null || courseId.isEmpty() || qid == null || qid.isEmpty()) return;
        try {
            JSONObject meta = loadMeta(courseId);
            meta.getJSONObject("noteTimes").put(qid, Math.max(1L, timeMs));
            saveMeta(courseId, meta);
        } catch (Exception ignored) {
            // Best-effort timestamp stamp.
        }
        markDirty(courseId);
    }

    synchronized void recordSavedChange(String courseId, String qid, boolean isSaved, long timeMs) {
        if (courseId == null || courseId.isEmpty() || qid == null || qid.isEmpty()) return;
        try {
            JSONObject meta = loadMeta(courseId);
            JSONObject op = new JSONObject().put("saved", isSaved).put("time", Math.max(1L, timeMs));
            meta.getJSONObject("savedOps").put(qid, op);
            saveMeta(courseId, meta);
        } catch (Exception ignored) {
            // Best-effort timestamp stamp.
        }
        markDirty(courseId);
    }

    synchronized void recordProfileChange(String courseId, long timeMs) {
        if (courseId == null || courseId.isEmpty()) return;
        try {
            JSONObject meta = loadMeta(courseId);
            meta.put("profileUpdatedAt", Math.max(1L, timeMs));
            saveMeta(courseId, meta);
        } catch (Exception ignored) {
            // Best-effort timestamp stamp.
        }
        markDirty(courseId);
    }

    synchronized void recordTimingChange(String courseId, long timeMs) {
        if (courseId == null || courseId.isEmpty()) return;
        try {
            JSONObject meta = loadMeta(courseId);
            meta.put("timingUpdatedAt", Math.max(1L, timeMs));
            saveMeta(courseId, meta);
        } catch (Exception ignored) {
            // Best-effort timestamp stamp.
        }
        markDirty(courseId);
    }

    synchronized void touchAllMetaForImport(String courseId, JSONObject state, long timeMs) {
        if (courseId == null || courseId.isEmpty() || state == null) return;
        long ts = Math.max(1L, timeMs);
        try {
            JSONObject meta = loadMeta(courseId);
            JSONObject noteTimes = meta.getJSONObject("noteTimes");
            JSONObject notes = state.optJSONObject("notes");
            if (notes != null) {
                for (Iterator<String> it = notes.keys(); it.hasNext(); ) {
                    noteTimes.put(it.next(), ts);
                }
            }
            JSONObject savedOps = meta.getJSONObject("savedOps");
            JSONArray saved = state.optJSONArray("saved");
            if (saved != null) {
                for (int i = 0; i < saved.length(); i++) {
                    String qid = saved.optString(i, "");
                    if (!qid.isEmpty()) {
                        savedOps.put(qid, new JSONObject().put("saved", true).put("time", ts));
                    }
                }
            }
            meta.put("profileUpdatedAt", ts);
            meta.put("timingUpdatedAt", ts);
            saveMeta(courseId, meta);
        } catch (Exception ignored) {
            // Best-effort metadata update.
        }
        markDirty(courseId);
    }

    synchronized String menuSummary() {
        if (!isSignedIn()) return "未登录 · 仅本机保存";
        String err = lastSyncError();
        if (!err.isEmpty()) return "同步待重试";
        if (hasAnyDirty()) return "待同步";
        long ts = lastSyncAt();
        if (ts <= 0L) return nickname().isEmpty() ? email() : nickname();
        long diffMin = Math.max(0L, (System.currentTimeMillis() - ts) / 60_000L);
        if (diffMin < 1L) return "刚刚已同步";
        if (diffMin < 60L) return diffMin + " 分钟前已同步";
        long diffHours = diffMin / 60L;
        if (diffHours < 24L) return diffHours + " 小时前已同步";
        return (diffHours / 24L) + " 天前已同步";
    }
}
