package cn.zhifan.nativeapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Local-first bidirectional sync engine for Zhifan Cloud API v1.
 *  Handles progress merging, custom question banks, and SHA-256 deduplicated image sync.
 *  All network I/O stays off the main thread; studying sessions are never interrupted. */
final class SyncEngine {
    static final long AUTO_SYNC_COOLDOWN_MS = 30_000L;
    static final long AUTO_PULL_INTERVAL_MS = 300_000L;
    private static final int MEDIA_CONCURRENCY = 2;
    private static final int MEDIA_DOWNLOAD_CONCURRENCY = 4;
    private static final int MEDIA_CHECK_CHUNK = 500;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private static final String[] EPHEMERAL_KEYS = {
            "date", "today", "draft", "dailyDraft", "learnDraft", "todayLearned", "todayMinutes", "sets"
    };

    private final MainActivity a;
    private final AuthStore store;
    private final CloudClient client;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "zhifan-sync");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService mediaExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "zhifan-media-dl");
        t.setDaemon(true);
        return t;
    });
    private final java.util.concurrent.ConcurrentHashMap<String, String> mediaDownloadStatus = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, AtomicBoolean> mediaCancelFlags = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.CopyOnWriteArraySet<Runnable> imageProgressListeners = new java.util.concurrent.CopyOnWriteArraySet<>();
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private volatile long lastAutoAttemptMs;
    private volatile String deferredCourseId;
    private volatile JSONObject deferredState;
    private volatile JSONObject deferredBank;
    private volatile Consumer<String> activeProgressListener;
    private volatile Consumer<SyncResult> activeDoneListener;
    private volatile String lastProgressText = "";

    static final class SyncResult {
        final boolean ok;
        final int syncedCourses;
        final int syncedBanks;
        final int uploadedImages;
        final int downloadedImages;
        final boolean activeUpdated;
        final String message;

        SyncResult(boolean ok, int syncedCourses, boolean activeUpdated, String message) {
            this(ok, syncedCourses, 0, 0, 0, activeUpdated, message);
        }

        SyncResult(
                boolean ok,
                int syncedCourses,
                int syncedBanks,
                int uploadedImages,
                int downloadedImages,
                boolean activeUpdated,
                String message
        ) {
            this.ok = ok;
            this.syncedCourses = syncedCourses;
            this.syncedBanks = syncedBanks;
            this.uploadedImages = uploadedImages;
            this.downloadedImages = downloadedImages;
            this.activeUpdated = activeUpdated;
            this.message = message == null ? "" : message;
        }
    }

    private static final class DownloadResult {
        final JSONObject savedBank;
        final int downloadedImages;
        final int pendingImages;
        final int questionCount;

        DownloadResult(JSONObject savedBank, int downloadedImages, int pendingImages, int questionCount) {
            this.savedBank = savedBank;
            this.downloadedImages = downloadedImages;
            this.pendingImages = pendingImages;
            this.questionCount = questionCount;
        }
    }

    SyncEngine(MainActivity a, AuthStore store, CloudClient client) {
        this.a = a;
        this.store = store;
        this.client = client;
    }

    boolean isBusy() {
        return busy.get();
    }

    String lastProgressText() {
        return lastProgressText;
    }

    boolean isDownloadingImages(String courseId) {
        return courseId != null && mediaDownloadStatus.containsKey(courseId);
    }

    String imageDownloadProgress(String courseId) {
        String s = courseId == null ? null : mediaDownloadStatus.get(courseId);
        return s == null ? "" : s;
    }

    void observeImageProgress(Runnable listener) {
        if (listener != null) imageProgressListeners.add(listener);
    }

    void unobserveImageProgress(Runnable listener) {
        if (listener != null) imageProgressListeners.remove(listener);
    }

    private void notifyImageProgress() {
        a.runOnUiThread(() -> {
            if (a.isFinishing() || a.isDestroyed()) return;
            for (Runnable r : imageProgressListeners) {
                r.run();
            }
        });
    }

    void cancelImageDownload(String courseId) {
        if (courseId == null || courseId.isEmpty()) return;
        AtomicBoolean flag = mediaCancelFlags.get(courseId);
        if (flag != null) flag.set(true);
        if (mediaDownloadStatus.remove(courseId) != null) notifyImageProgress();
    }

    void cancelAllImageDownloads() {
        for (AtomicBoolean flag : mediaCancelFlags.values()) {
            flag.set(true);
        }
        if (!mediaDownloadStatus.isEmpty()) {
            mediaDownloadStatus.clear();
            notifyImageProgress();
        }
    }

    void resumePendingImageDownloads() {
        if (!store.isSignedIn() || mediaExecutor.isShutdown()) return;
        for (String cid : store.pendingImageCourses()) {
            if (a.prefs.contains("course." + cid)) {
                enqueueBackgroundImageDownload(cid);
            } else {
                store.clearPendingImageManifest(cid);
            }
        }
    }

    void observe(Consumer<String> progressCb, Consumer<SyncResult> doneCb) {
        activeProgressListener = progressCb;
        activeDoneListener = doneCb;
    }

    void unobserve(Consumer<SyncResult> doneCb) {
        if (activeDoneListener == doneCb) {
            activeProgressListener = null;
            activeDoneListener = null;
        }
    }

    private void emitProgress(Consumer<String> progressCb, String text) {
        if (text == null) return;
        lastProgressText = text;
        final Consumer<String> observer = activeProgressListener;
        if (progressCb == null && observer == null) return;
        a.runOnUiThread(() -> {
            if (a.isFinishing() || a.isDestroyed()) return;
            if (progressCb != null) progressCb.accept(text);
            if (observer != null && observer != progressCb) observer.accept(text);
        });
    }

    private void emitResult(Consumer<SyncResult> callback, SyncResult result) {
        lastProgressText = "";
        final Consumer<SyncResult> observer = activeDoneListener;
        a.runOnUiThread(() -> {
            if (a.isFinishing() || a.isDestroyed()) return;
            if (callback != null) callback.accept(result);
            if (observer != null && observer != callback) observer.accept(result);
        });
    }

    private static String toHex(byte[] digest) {
        char[] out = new char[digest.length * 2];
        for (int i = 0; i < digest.length; i++) {
            int v = digest[i] & 0xff;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0f];
        }
        return new String(out);
    }

    static String sha256Hex(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(data);
        return toHex(md.digest());
    }

    static String sha256File(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[16384];
        try (FileInputStream in = new FileInputStream(file)) {
            int n;
            while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
        }
        return toHex(md.digest());
    }

    private static byte[] readFileBytes(File file) throws IOException {
        byte[] buf = new byte[16384];
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream((int) Math.min(file.length(), 65536));
        try (FileInputStream in = new FileInputStream(file)) {
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    static String detectImageMime(byte[] data, String fallbackMime) {
        if (data != null) {
            if (data.length >= 3 && (data[0] & 0xff) == 0xff && (data[1] & 0xff) == 0xd8 && (data[2] & 0xff) == 0xff) {
                return "image/jpeg";
            }
            if (data.length >= 8 && (data[0] & 0xff) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G'
                    && data[4] == '\r' && data[5] == '\n' && data[6] == 0x1a && data[7] == '\n') {
                return "image/png";
            }
            if (data.length >= 6 && data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8'
                    && (data[4] == '7' || data[4] == '9') && data[5] == 'a') {
                return "image/gif";
            }
            if (data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                    && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
                return "image/webp";
            }
        }
        return fallbackMime == null || fallbackMime.trim().isEmpty() ? "image/jpeg" : fallbackMime.trim();
    }

    static JSONObject stripBankForUpload(JSONObject localBank) throws Exception {
        JSONObject clean = new JSONObject();
        for (Iterator<String> it = localBank.keys(); it.hasNext(); ) {
            String key = it.next();
            if ("images".equals(key) || "photoSet".equals(key)) continue;
            clean.put(key, localBank.get(key));
        }
        return clean;
    }

    static void validateCloudBank(String courseId, JSONObject body) {
        if (body == null) throw new IllegalArgumentException("云端题库内容为空。");
        String id = body.optString("id", "").trim();
        if (!courseId.equals(id)) {
            throw new IllegalArgumentException("云端题库 ID 与请求不匹配。");
        }
        if (body.optString("title", "").trim().isEmpty()) {
            throw new IllegalArgumentException("云端题库缺少标题。");
        }
        JSONArray topics = body.optJSONArray("topics");
        if (topics == null || topics.length() == 0) {
            throw new IllegalArgumentException("云端题库缺少章节信息。");
        }
        int cards = body.optJSONArray("cards") == null ? 0 : body.optJSONArray("cards").length();
        int quiz = body.optJSONArray("quiz") == null ? 0 : body.optJSONArray("quiz").length();
        if (cards + quiz == 0) {
            throw new IllegalArgumentException("云端题库不包含题目。");
        }
    }

    /** Merge validated remote v1 progress into local state while preserving local ephemeral keys. */
    static JSONObject applyRemoteProgress(
            JSONObject localState,
            JSONObject remoteState,
            JSONObject bank,
            Set<String> validIds
    ) throws Exception {
        JSONObject merged = Backup.parse(remoteState.toString(), bank, validIds);
        if (localState != null) {
            String localDate = localState.optString("date", "");
            String today = Planner.day(System.currentTimeMillis());
            boolean sameDay = !localDate.isEmpty() && localDate.equals(today);
            for (String key : EPHEMERAL_KEYS) {
                if (!localState.has(key)) continue;
                if (!sameDay && !"date".equals(key) && !"sets".equals(key)) continue;
                merged.put(key, localState.get(key));
            }
            if (!merged.has("date") && !localDate.isEmpty()) merged.put("date", localDate);
            if (!remoteState.has("wrongBook") && localState.has("wrongBook")) {
                JSONObject localWb = localState.optJSONObject("wrongBook");
                if (localWb != null) {
                    JSONObject kept = new JSONObject();
                    java.util.Iterator<String> it = localWb.keys();
                    while (it.hasNext()) {
                        String id = it.next();
                        if (validIds.contains(id) && localWb.optJSONObject(id) != null) {
                            kept.put(id, localWb.optJSONObject(id));
                        }
                    }
                    merged.put("wrongBook", kept);
                    if (localState.optBoolean("wrongSeeded")) merged.put("wrongSeeded", true);
                }
            }
        }
        return merged;
    }

    private static Set<String> questionIdsOf(JSONObject bank) {
        Set<String> ids = new HashSet<>();
        if (bank == null) return ids;
        for (String group : new String[]{"cards", "quiz"}) {
            JSONArray list = bank.optJSONArray(group);
            if (list == null) continue;
            for (int i = 0; i < list.length(); i++) {
                JSONObject q = list.optJSONObject(i);
                if (q != null) {
                    String id = q.optString("id", "");
                    if (!id.isEmpty()) ids.add(id);
                }
            }
        }
        return ids;
    }

    private static int bankQuestionCount(JSONObject bank) {
        if (bank == null) return 0;
        int cards = bank.optJSONArray("cards") == null ? 0 : bank.optJSONArray("cards").length();
        int quiz = bank.optJSONArray("quiz") == null ? 0 : bank.optJSONArray("quiz").length();
        return cards + quiz;
    }

    private int uploadMissingImages(
            Map<String, File> fileBySha,
            Map<String, String> mimeBySha,
            List<String> missing,
            Consumer<String> progressCb
    ) throws Exception {
        if (missing.isEmpty()) return 0;
        int total = missing.size();
        AtomicInteger done = new AtomicInteger(0);
        emitProgress(progressCb, "上传图片 0/" + total);
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(MEDIA_CONCURRENCY, total));
        try {
            List<Future<Void>> futures = new ArrayList<>(total);
            for (final String sha : missing) {
                futures.add(pool.submit((Callable<Void>) () -> {
                    File f = fileBySha.get(sha);
                    if (f == null || !f.isFile()) return null;
                    byte[] raw = readFileBytes(f);
                    String mime = detectImageMime(raw, mimeBySha.get(sha));
                    client.uploadMedia(sha, mime, raw);
                    int n = done.incrementAndGet();
                    emitProgress(progressCb, "上传图片 " + n + "/" + total);
                    return null;
                }));
            }
            for (Future<Void> f : futures) {
                f.get();
            }
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw e;
        } finally {
            pool.shutdownNow();
        }
        return done.get();
    }

    private static byte[] readFileHeaderBytes(File file, int maxBytes) {
        byte[] buf = new byte[Math.max(1, maxBytes)];
        try (FileInputStream in = new FileInputStream(file)) {
            int read = 0;
            while (read < buf.length) {
                int n = in.read(buf, read, buf.length - read);
                if (n <= 0) break;
                read += n;
            }
            return read == buf.length ? buf : java.util.Arrays.copyOf(buf, read);
        } catch (IOException e) {
            return new byte[0];
        }
    }

    private int downloadMissingImages(
            String courseId,
            JSONObject manifest,
            JSONObject imageIndex,
            Consumer<String> progressCb,
            AtomicBoolean cancelled
    ) throws Exception {
        if (manifest == null || manifest.length() == 0) return 0;
        if (cancelled != null && cancelled.get()) return 0;
        File dir = FilesHub.imageDir(a, courseId);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("无法创建题库图片目录");
        }
        Map<String, List<String>> idsBySha = new LinkedHashMap<>();
        for (Iterator<String> it = manifest.keys(); it.hasNext(); ) {
            if (cancelled != null && cancelled.get()) return 0;
            String imgId = it.next();
            if (!BankIO.isValidImageId(imgId)) continue;
            String sha = manifest.optString(imgId, "").trim().toLowerCase(Locale.ROOT);
            if (!sha.matches("[0-9a-f]{64}")) continue;
            File localFile = FilesHub.imageFile(a, courseId, imgId);
            if (localFile.isFile()) {
                try {
                    if (sha.equals(sha256File(localFile))) {
                        String existingMime = imageIndex.optString(imgId, "");
                        if (existingMime.isEmpty()) {
                            existingMime = detectImageMime(readFileHeaderBytes(localFile, 16), "image/jpeg");
                        }
                        imageIndex.put(imgId, existingMime);
                        continue;
                    }
                } catch (Exception ignored) {
                    // Re-download corrupted local image.
                }
            }
            List<String> ids = idsBySha.get(sha);
            if (ids == null) {
                ids = new ArrayList<>();
                idsBySha.put(sha, ids);
            }
            ids.add(imgId);
        }
        if (idsBySha.isEmpty()) return 0;

        int total = idsBySha.size();
        AtomicInteger done = new AtomicInteger(0);
        if (progressCb != null) progressCb.accept("下载图片 0/" + total);
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(MEDIA_DOWNLOAD_CONCURRENCY, total));
        try {
            List<Future<Void>> futures = new ArrayList<>(total);
            for (final Map.Entry<String, List<String>> entry : idsBySha.entrySet()) {
                final String sha = entry.getKey();
                final List<String> imgIds = entry.getValue();
                futures.add(pool.submit((Callable<Void>) () -> {
                    if (cancelled != null && cancelled.get()) return null;
                    CloudClient.MediaBlob blob = client.downloadMedia(sha);
                    if (cancelled != null && cancelled.get()) return null;
                    String actual = sha256Hex(blob.bytes);
                    if (!sha.equals(actual)) {
                        throw new IOException("图片校验失败（SHA-256 不一致）");
                    }
                    String mime = detectImageMime(blob.bytes, blob.mime);
                    for (String imgId : imgIds) {
                        if (cancelled != null && cancelled.get()) return null;
                        AtomicFile af = new AtomicFile(FilesHub.imageFile(a, courseId, imgId));
                        FileOutputStream out = af.startWrite();
                        try {
                            out.write(blob.bytes);
                            af.finishWrite(out);
                        } catch (Exception e) {
                            af.failWrite(out);
                            throw e;
                        }
                        synchronized (imageIndex) {
                            imageIndex.put(imgId, mime);
                        }
                    }
                    int n = done.incrementAndGet();
                    if (progressCb != null && (cancelled == null || !cancelled.get())) {
                        progressCb.accept("下载图片 " + n + "/" + total);
                    }
                    return null;
                }));
            }
            for (Future<Void> f : futures) {
                f.get();
            }
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw e;
        } finally {
            pool.shutdownNow();
        }
        return done.get();
    }

    private int uploadBankInternal(String courseId, Consumer<String> progressCb) throws Exception {
        if (courseId == null || courseId.isEmpty() || courseId.equals(a.files.bundledId)) return 0;
        JSONObject localBank = FilesHub.readLocalBank(a, courseId, true);
        if (localBank == null) return 0;

        String title = localBank.optString("title", courseId).trim();
        if (title.isEmpty()) title = courseId;

        JSONObject imageIndex = localBank.optJSONObject("imageIndex");
        JSONObject manifest = new JSONObject();
        Map<String, File> fileBySha = new LinkedHashMap<>();
        Map<String, String> mimeBySha = new LinkedHashMap<>();

        if (imageIndex != null && imageIndex.length() > 0) {
            emitProgress(progressCb, "校验图片指纹...");
            for (Iterator<String> it = imageIndex.keys(); it.hasNext(); ) {
                String imgId = it.next();
                if (!BankIO.isValidImageId(imgId)) continue;
                File bin = FilesHub.imageFile(a, courseId, imgId);
                if (!bin.isFile()) continue;
                String sha = sha256File(bin);
                manifest.put(imgId, sha);
                if (!fileBySha.containsKey(sha)) {
                    fileBySha.put(sha, bin);
                    mimeBySha.put(sha, imageIndex.optString(imgId, "image/jpeg"));
                }
            }
        }

        int uploadedImages = 0;
        if (!fileBySha.isEmpty()) {
            List<String> allHashes = new ArrayList<>(fileBySha.keySet());
            List<String> missing = new ArrayList<>();
            for (int i = 0; i < allHashes.size(); i += MEDIA_CHECK_CHUNK) {
                List<String> chunk = allHashes.subList(i, Math.min(allHashes.size(), i + MEDIA_CHECK_CHUNK));
                JSONObject checkResp = client.checkMedia(chunk);
                JSONArray missArr = checkResp.optJSONArray("missing");
                if (missArr != null) {
                    for (int k = 0; k < missArr.length(); k++) {
                        String h = missArr.optString(k, "").toLowerCase(Locale.ROOT);
                        if (!h.isEmpty()) missing.add(h);
                    }
                }
            }
            if (!missing.isEmpty()) {
                uploadedImages = uploadMissingImages(fileBySha, mimeBySha, missing, progressCb);
            }
        }

        emitProgress(progressCb, "同步题库...");
        JSONObject cleanBody = stripBankForUpload(localBank);
        JSONObject putResp = client.putCourse(courseId, title, cleanBody, manifest);
        String newHash = putResp.optString("contentHash", "");
        if (!newHash.isEmpty()) store.setBankContentHash(courseId, newHash);
        store.clearBankDirty(courseId);
        return uploadedImages;
    }

    private DownloadResult downloadBankInternal(String courseId, Consumer<String> progressCb) throws Exception {
        emitProgress(progressCb, "拉取题库...");
        JSONObject resp = client.getCourse(courseId);
        JSONObject body = resp.optJSONObject("body");
        validateCloudBank(courseId, body);
        body.remove("images");
        body.remove("photoSet");

        JSONObject bodyIndex = body.optJSONObject("imageIndex");
        JSONObject manifest = resp.optJSONObject("imageManifest");
        JSONObject verifiedIndex = new JSONObject();
        Set<String> missingShas = new LinkedHashSet<>();
        if (manifest != null && manifest.length() > 0) {
            for (Iterator<String> it = manifest.keys(); it.hasNext(); ) {
                String imgId = it.next();
                if (!BankIO.isValidImageId(imgId)) continue;
                String sha = manifest.optString(imgId, "").trim().toLowerCase(Locale.ROOT);
                if (!sha.matches("[0-9a-f]{64}")) continue;
                File localFile = FilesHub.imageFile(a, courseId, imgId);
                boolean ok = false;
                if (localFile.isFile()) {
                    try {
                        ok = sha.equals(sha256File(localFile));
                    } catch (Exception ignored) {
                        ok = false;
                    }
                }
                if (ok) {
                    String mime = bodyIndex == null ? "" : bodyIndex.optString(imgId, "");
                    if (mime.isEmpty()) mime = detectImageMime(readFileHeaderBytes(localFile, 16), "image/jpeg");
                    verifiedIndex.put(imgId, mime);
                } else {
                    missingShas.add(sha);
                }
            }
        }

        int pendingImages = missingShas.size();
        JSONObject saved;
        if (manifest == null || manifest.length() == 0 || pendingImages == 0) {
            if (verifiedIndex.length() > 0) body.put("imageIndex", verifiedIndex);
            else body.remove("imageIndex");
            saved = FilesHub.saveLocalBank(a, body);
            store.clearPendingImageManifest(courseId);
        } else {
            body.remove("imageIndex");
            saved = FilesHub.saveLocalBankMetadataOnly(a, body);
            store.savePendingImageManifest(courseId, manifest);
        }

        String title = saved.optString("title", courseId);
        a.prefs.edit().putString("course." + courseId, title).commit();
        String newHash = resp.optString("contentHash", "");
        if (!newHash.isEmpty()) store.setBankContentHash(courseId, newHash);
        store.clearBankDirty(courseId);
        store.setCloudExcluded(courseId, false);
        return new DownloadResult(saved, 0, pendingImages, bankQuestionCount(saved));
    }

    void enqueueBackgroundImageDownload(String courseId) {
        if (courseId == null || courseId.isEmpty() || !store.isSignedIn() || mediaExecutor.isShutdown()) return;
        if (mediaDownloadStatus.putIfAbsent(courseId, "图片后台下载中...") != null) return;
        notifyImageProgress();
        mediaExecutor.execute(() -> {
            AtomicBoolean cancelled = new AtomicBoolean(false);
            mediaCancelFlags.put(courseId, cancelled);
            try {
                JSONObject manifest = store.pendingImageManifest(courseId);
                if (manifest == null || manifest.length() == 0 || !store.isSignedIn() || !a.prefs.contains("course." + courseId)) {
                    return;
                }
                JSONObject imageIndex = new JSONObject();
                downloadMissingImages(courseId, manifest, imageIndex, step -> {
                    if (!cancelled.get()) {
                        mediaDownloadStatus.put(courseId, "后台" + step);
                        notifyImageProgress();
                    }
                }, cancelled);
                if (cancelled.get() || !store.isSignedIn()) return;
                if (!a.prefs.contains("course." + courseId)) {
                    FilesHub.deleteDir(FilesHub.imageDir(a, courseId));
                    store.clearPendingImageManifest(courseId);
                    return;
                }
                // Publish imageIndex only once every valid manifest image exists locally.
                for (Iterator<String> it = manifest.keys(); it.hasNext(); ) {
                    String imgId = it.next();
                    if (!BankIO.isValidImageId(imgId)) continue;
                    String sha = manifest.optString(imgId, "").trim().toLowerCase(Locale.ROOT);
                    if (!sha.matches("[0-9a-f]{64}")) continue;
                    if (!imageIndex.has(imgId) || !FilesHub.imageFile(a, courseId, imgId).isFile()) {
                        return;
                    }
                }
                JSONObject fresh = FilesHub.readLocalBank(a, courseId, false);
                if (fresh == null) return;
                fresh.put("imageIndex", imageIndex);
                FilesHub.saveLocalBank(a, fresh);
                store.clearPendingImageManifest(courseId);
                final String title = fresh.optString("title", courseId);
                final int totalImgs = imageIndex.length();
                final JSONObject readyIndex = imageIndex;
                a.runOnUiThread(() -> {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    a.applyCloudImagesReady(courseId, readyIndex);
                    a.toast("「" + title + "」" + totalImgs + " 张图片已后台下载完成");
                });
            } catch (Exception ignored) {
                // Keep pending manifest persisted for automatic resume on next open/sync.
            } finally {
                mediaDownloadStatus.remove(courseId);
                mediaCancelFlags.remove(courseId);
                notifyImageProgress();
            }
        });
    }

    private void syncOneAuxProgress(
            String cid,
            JSONObject courseBank,
            int cloudVer,
            Set<String> dirtySnapshot
    ) throws Exception {
        int localVer = store.courseVersion(cid);
        boolean needSync = dirtySnapshot.contains(cid) || cloudVer > localVer;
        if (!needSync) return;
        Set<String> validIds = questionIdsOf(courseBank);
        SharedPreferences cp = a.getSharedPreferences("course-" + cid, Context.MODE_PRIVATE);
        String raw = cp.getString("state", "{}");
        JSONObject local = new JSONObject(raw);
        if (!local.has("course")) local.put("course", cid);
        JSONObject export = Backup.export(local);
        JSONObject resp = client.syncProgress(cid, export, store.loadMeta(cid));
        JSONObject merged = applyRemoteProgress(local, resp.getJSONObject("state"), courseBank, validIds);
        cp.edit().putString("state", merged.toString()).commit();
        if (resp.optJSONObject("meta") != null) {
            store.saveMeta(cid, resp.optJSONObject("meta"));
        }
        store.setCourseVersion(cid, resp.optInt("version", 1));
        store.clearDirty(cid);
    }

    private void refreshSummaryAndMe() {
        try {
            JSONObject summ = client.summary();
            store.saveCloudCourses(summ.optJSONArray("courses"));
        } catch (Exception ignored) {
            // Keep existing summary cache.
        }
        try {
            client.me();
        } catch (Exception ignored) {
            // Post-sync quota refresh is best-effort.
        }
    }

    void scheduleAutoSync(boolean force) {
        if (!store.isSignedIn() || !store.autoSync() || a.state == null || a.bank == null) return;
        if (busy.get()) return;
        long now = System.currentTimeMillis();
        long elapsed = now - lastAutoAttemptMs;
        boolean shouldRun = force
                || (store.hasAnyDirty() && elapsed >= AUTO_SYNC_COOLDOWN_MS)
                || elapsed >= AUTO_PULL_INTERVAL_MS;
        if (!shouldRun) return;
        lastAutoAttemptMs = now;
        syncNowAsync(null, null);
    }

    void syncNowAsync(Consumer<SyncResult> callback) {
        syncNowAsync(null, callback);
    }

    void syncNowAsync(Consumer<String> progressCb, Consumer<SyncResult> callback) {
        if (!store.isSignedIn()) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "请先登录账号。")));
            }
            return;
        }
        if (a.state == null || a.bank == null) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "题库尚未加载完成。")));
            }
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "正在同步中，请稍候。")));
            }
            return;
        }
        lastAutoAttemptMs = System.currentTimeMillis();

        final String activeId = a.courseId();
        final JSONObject activeBank = a.bank;
        final Set<String> activeValidIds = new HashSet<>(a.lookup.keySet());
        final String bundledId = a.files.bundledId;
        final JSONObject activeLocalSnapshot;
        final JSONObject activeExport;
        try {
            activeLocalSnapshot = new JSONObject(a.state.toString());
            activeExport = Backup.export(a.state);
        } catch (Exception e) {
            busy.set(false);
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "读取本地记录失败。")));
            }
            return;
        }

        final Set<String> installedIds = new LinkedHashSet<>();
        installedIds.add(activeId);
        if (bundledId != null && !bundledId.isEmpty() && !FilesHub.isBuiltinHidden(a.prefs)) installedIds.add(bundledId);
        for (String key : a.prefs.getAll().keySet()) {
            if (key.startsWith("course.")) installedIds.add(key.substring(7));
        }
        final Set<String> dirtySnapshot = store.dirtyCourses();
        final Set<String> dirtyBanksSnapshot = store.dirtyBanks();

        if (executor.isShutdown()) {
            busy.set(false);
            return;
        }

        executor.execute(() -> {
            try {
                emitProgress(progressCb, "检查云端状态...");
                JSONObject summary = client.summary();
                store.saveCloudCourses(summary.optJSONArray("courses"));

                Map<String, String> cloudBankHashes = new HashMap<>();
                JSONArray courseArr = summary.optJSONArray("courses");
                if (courseArr != null) {
                    for (int i = 0; i < courseArr.length(); i++) {
                        JSONObject item = courseArr.optJSONObject(i);
                        if (item == null) continue;
                        String cid = item.optString("courseId", "");
                        if (!cid.isEmpty()) cloudBankHashes.put(cid, item.optString("contentHash", ""));
                    }
                }

                Map<String, Integer> cloudVersions = new HashMap<>();
                JSONArray progArr = summary.optJSONArray("progress");
                if (progArr != null) {
                    for (int i = 0; i < progArr.length(); i++) {
                        JSONObject item = progArr.optJSONObject(i);
                        if (item == null) continue;
                        String cid = item.optString("courseId", "");
                        if (!cid.isEmpty()) cloudVersions.put(cid, item.optInt("version", 0));
                    }
                }

                int syncedBanks = 0;
                int uploadedImages = 0;
                int downloadedImages = 0;
                JSONObject updatedActiveBank = null;

                // 1. Sync locally installed custom question banks (never upload built-in sample course).
                for (String cid : installedIds) {
                    if (cid == null || cid.isEmpty() || cid.equals(bundledId)) continue;
                    if (store.isCloudExcluded(cid)) continue;
                    String localHash = store.bankContentHash(cid);
                    String cloudHash = cloudBankHashes.get(cid);
                    boolean localDirty = dirtyBanksSnapshot.contains(cid);
                    if (cloudHash == null && !localHash.isEmpty() && !localDirty) {
                        store.setBankContentHash(cid, "");
                        store.setCloudExcluded(cid, true);
                        continue;
                    }
                    if (store.hasPendingImages(cid)) {
                        enqueueBackgroundImageDownload(cid);
                        continue;
                    }
                    boolean shouldUpload = localDirty || cloudHash == null
                            || (localHash.isEmpty() && !cloudHash.isEmpty());
                    boolean shouldDownload = !shouldUpload && !localHash.equals(cloudHash);
                    try {
                        if (shouldUpload) {
                            int up = uploadBankInternal(cid, progressCb);
                            uploadedImages += up;
                            syncedBanks++;
                        } else if (shouldDownload) {
                            DownloadResult dl = downloadBankInternal(cid, progressCb);
                            downloadedImages += dl.downloadedImages;
                            if (dl.pendingImages > 0) enqueueBackgroundImageDownload(cid);
                            syncedBanks++;
                            if (cid.equals(activeId)) updatedActiveBank = dl.savedBank;
                        }
                    } catch (CloudClient.CloudException ex) {
                        if (ex.status == 401 || ex.status == 402 || ex.status == 413) throw ex;
                        // Skip single malformed/missing auxiliary bank without halting progress sync.
                    }
                }

                // 2. Always sync active course progress.
                emitProgress(progressCb, "同步学习进度...");
                JSONObject effectiveActiveBank = updatedActiveBank != null ? updatedActiveBank : activeBank;
                Set<String> effectiveValidIds = updatedActiveBank != null
                        ? questionIdsOf(updatedActiveBank) : activeValidIds;
                JSONObject activeResp = client.syncProgress(activeId, activeExport, store.loadMeta(activeId));
                JSONObject mergedActive = applyRemoteProgress(
                        activeLocalSnapshot,
                        activeResp.getJSONObject("state"),
                        effectiveActiveBank,
                        effectiveValidIds
                );
                if (activeResp.optJSONObject("meta") != null) {
                    store.saveMeta(activeId, activeResp.optJSONObject("meta"));
                }
                store.setCourseVersion(activeId, activeResp.optInt("version", 1));
                store.clearDirty(activeId);
                int syncedProgress = 1;

                String beforeKey = activeExport.toString();
                String afterKey = Backup.export(mergedActive).toString();
                boolean activeUpdated = !beforeKey.equals(afterKey);

                // 3. Sync other locally installed courses whose progress is dirty or behind cloud version.
                for (String cid : installedIds) {
                    if (cid.equals(activeId)) continue;
                    int cloudVer = cloudVersions.containsKey(cid) ? cloudVersions.get(cid) : 0;
                    try {
                        JSONObject courseBank = a.files.existing(cid);
                        if (courseBank == null && cid.equals(bundledId)) {
                            courseBank = new JSONObject(a.files.asset("course.json"));
                        }
                        if (courseBank == null) continue;
                        int beforeVer = store.courseVersion(cid);
                        boolean willSync = dirtySnapshot.contains(cid) || cloudVer > beforeVer;
                        if (!willSync) continue;
                        syncOneAuxProgress(cid, courseBank, cloudVer, dirtySnapshot);
                        syncedProgress++;
                    } catch (CloudClient.CloudException ex) {
                        if (ex.status == 401 || ex.status == 402) throw ex;
                    } catch (Exception ignored) {
                        // Skip corrupted auxiliary bank.
                    }
                }

                // 4. Refresh cloud course summary & account storage quota after writes.
                refreshSummaryAndMe();

                long doneAt = System.currentTimeMillis();
                store.setSyncResult(doneAt, "");
                String msg = buildSyncMessage(syncedBanks, syncedProgress, uploadedImages, downloadedImages, activeUpdated);
                final JSONObject finalActiveState = activeUpdated ? mergedActive : null;
                final JSONObject finalActiveBank = updatedActiveBank;
                final SyncResult result = new SyncResult(
                        true, syncedProgress, syncedBanks, uploadedImages, downloadedImages,
                        activeUpdated || finalActiveBank != null, msg
                );
                a.runOnUiThread(() -> {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    if (finalActiveBank != null) {
                        if (a.isStudyingSessionActive()) {
                            deferredCourseId = activeId;
                            deferredBank = finalActiveBank;
                        } else {
                            a.applyCloudUpdatedBank(activeId, finalActiveBank);
                        }
                    }
                    if (finalActiveState != null) {
                        if (a.isStudyingSessionActive()) {
                            deferredCourseId = activeId;
                            deferredState = finalActiveState;
                        } else {
                            a.applyCloudMergedState(activeId, finalActiveState);
                        }
                    }
                });
                busy.set(false);
                emitResult(callback, result);
            } catch (Exception e) {
                String msg = e.getMessage();
                if (msg == null || msg.trim().isEmpty()) msg = "同步失败，请稍后重试。";
                if (msg.length() > 80) msg = msg.substring(0, 80);
                store.setSyncResult(0L, msg);
                final SyncResult fail = new SyncResult(false, 0, false, msg);
                busy.set(false);
                emitResult(callback, fail);
            } finally {
                busy.set(false);
            }
        });
    }

    private static String buildSyncMessage(
            int syncedBanks,
            int syncedProgress,
            int uploadedImages,
            int downloadedImages,
            boolean activeUpdated
    ) {
        StringBuilder sb = new StringBuilder();
        if (syncedBanks > 0) {
            sb.append("已同步 ").append(syncedBanks).append(" 门题库");
            if (uploadedImages > 0 || downloadedImages > 0) {
                sb.append("（");
                if (uploadedImages > 0) sb.append("上传 ").append(uploadedImages).append(" 张图");
                if (uploadedImages > 0 && downloadedImages > 0) sb.append("，");
                if (downloadedImages > 0) sb.append("下载 ").append(downloadedImages).append(" 张图");
                sb.append("）");
            }
            sb.append("与 ").append(syncedProgress).append(" 门进度");
        } else {
            sb.append("已同步 ").append(syncedProgress).append(" 门进度");
        }
        sb.append(activeUpdated ? "，已合并云端最新记录" : "，当前已是最新");
        return sb.toString();
    }

    void uploadCourseNowAsync(String courseId, Consumer<String> progressCb, Consumer<SyncResult> callback) {
        if (!store.isSignedIn()) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "请先登录账号。")));
            }
            return;
        }
        if (courseId == null || courseId.equals(a.files.bundledId)) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "内置示例仅同步进度。")));
            }
            return;
        }
        if (store.hasPendingImages(courseId)) {
            enqueueBackgroundImageDownload(courseId);
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "图片仍在后台下载中，完成后即可同步。")));
            }
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "正在同步中，请稍候。")));
            }
            return;
        }
        executor.execute(() -> {
            try {
                int up = uploadBankInternal(courseId, progressCb);
                store.setCloudExcluded(courseId, false);
                refreshSummaryAndMe();
                store.setSyncResult(System.currentTimeMillis(), "");
                String msg = up > 0 ? "题库已同步（上传 " + up + " 张新图）" : "题库已同步（图片已去重秒传）";
                SyncResult res = new SyncResult(true, 0, 1, up, 0, false, msg);
                a.runOnUiThread(() -> {
                    if (!a.isFinishing() && !a.isDestroyed() && callback != null) callback.accept(res);
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "题库同步失败。" : e.getMessage();
                if (msg.length() > 80) msg = msg.substring(0, 80);
                store.setSyncResult(0L, msg);
                SyncResult fail = new SyncResult(false, 0, false, msg);
                a.runOnUiThread(() -> {
                    if (!a.isFinishing() && !a.isDestroyed() && callback != null) callback.accept(fail);
                });
            } finally {
                busy.set(false);
            }
        });
    }

    void downloadCloudCourseAsync(String courseId, Consumer<String> progressCb, Consumer<SyncResult> callback) {
        if (!store.isSignedIn()) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "请先登录账号。")));
            }
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "正在同步中，请稍候。")));
            }
            return;
        }
        executor.execute(() -> {
            try {
                DownloadResult dl = downloadBankInternal(courseId, progressCb);
                emitProgress(progressCb, "合并学习记录...");
                int syncedProgress = 0;
                try {
                    Set<String> validIds = questionIdsOf(dl.savedBank);
                    SharedPreferences cp = a.getSharedPreferences("course-" + courseId, Context.MODE_PRIVATE);
                    JSONObject local = new JSONObject(cp.getString("state", "{}"));
                    if (!local.has("course")) local.put("course", courseId);
                    JSONObject resp = client.syncProgress(courseId, Backup.export(local), store.loadMeta(courseId));
                    JSONObject merged = applyRemoteProgress(local, resp.getJSONObject("state"), dl.savedBank, validIds);
                    cp.edit().putString("state", merged.toString()).commit();
                    if (resp.optJSONObject("meta") != null) store.saveMeta(courseId, resp.optJSONObject("meta"));
                    store.setCourseVersion(courseId, resp.optInt("version", 1));
                    store.clearDirty(courseId);
                    syncedProgress = 1;
                } catch (Exception ignored) {
                    // Bank download succeeded even if no remote progress exists yet.
                }
                refreshSummaryAndMe();
                if (dl.pendingImages > 0) enqueueBackgroundImageDownload(courseId);
                String title = dl.savedBank.optString("title", courseId);
                String msg = dl.pendingImages > 0
                        ? "已下载「" + title + "」（" + dl.questionCount + " 题），" + dl.pendingImages + " 张图片正在后台下载"
                        : "已下载「" + title + "」（" + dl.questionCount + " 题）";
                SyncResult res = new SyncResult(true, syncedProgress, 1, 0, dl.downloadedImages, false, msg);
                a.runOnUiThread(() -> {
                    if (!a.isFinishing() && !a.isDestroyed() && callback != null) callback.accept(res);
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "下载云端题库失败。" : e.getMessage();
                if (msg.length() > 80) msg = msg.substring(0, 80);
                SyncResult fail = new SyncResult(false, 0, false, msg);
                a.runOnUiThread(() -> {
                    if (!a.isFinishing() && !a.isDestroyed() && callback != null) callback.accept(fail);
                });
            } finally {
                busy.set(false);
            }
        });
    }

    void deleteCloudCourseAsync(String courseId, Consumer<SyncResult> callback) {
        if (!store.isSignedIn() || courseId == null || courseId.isEmpty()) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "未登录账号。")));
            }
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            if (callback != null) {
                a.runOnUiThread(() -> callback.accept(new SyncResult(false, 0, false, "正在同步中，请稍候。")));
            }
            return;
        }
        executor.execute(() -> {
            try {
                int removedBlobs = 0;
                try {
                    JSONObject resp = client.deleteCourse(courseId);
                    removedBlobs = resp == null ? 0 : resp.optInt("removedBlobs", 0);
                } catch (CloudClient.CloudException ex) {
                    if (ex.status != 404) throw ex;
                }
                store.setBankContentHash(courseId, "");
                store.clearBankDirty(courseId);
                store.setCloudExcluded(courseId, a.prefs.contains("course." + courseId));
                refreshSummaryAndMe();
                String msg = removedBlobs > 0
                        ? "已删除云端备份，释放 " + removedBlobs + " 张图片空间"
                        : "已删除云端题库备份";
                SyncResult res = new SyncResult(true, 0, 0, 0, 0, false, msg);
                a.runOnUiThread(() -> {
                    if (!a.isFinishing() && !a.isDestroyed() && callback != null) callback.accept(res);
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "删除云端题库失败。" : e.getMessage();
                if (msg.length() > 80) msg = msg.substring(0, 80);
                SyncResult fail = new SyncResult(false, 0, false, msg);
                a.runOnUiThread(() -> {
                    if (!a.isFinishing() && !a.isDestroyed() && callback != null) callback.accept(fail);
                });
            } finally {
                busy.set(false);
            }
        });
    }

    void refreshCloudCoursesAsync(Runnable onUpdated) {
        if (!store.isSignedIn() || executor.isShutdown()) return;
        executor.execute(() -> {
            try {
                JSONObject summ = client.summary();
                store.saveCloudCourses(summ.optJSONArray("courses"));
                a.runOnUiThread(() -> {
                    if (!a.isFinishing() && !a.isDestroyed() && onUpdated != null) onUpdated.run();
                });
            } catch (Exception ignored) {
                // Keep cached cloud list when offline.
            }
        });
    }

    void applyDeferredIfReady() {
        if (a.isStudyingSessionActive()) return;
        String cid = deferredCourseId;
        JSONObject nextBank = deferredBank;
        JSONObject merged = deferredState;
        if (cid == null || (merged == null && nextBank == null)) return;
        deferredCourseId = null;
        deferredBank = null;
        deferredState = null;
        if (nextBank != null) a.applyCloudUpdatedBank(cid, nextBank);
        if (merged != null) a.applyCloudMergedState(cid, merged);
    }

    void shutdown() {
        cancelAllImageDownloads();
        mediaExecutor.shutdownNow();
        executor.shutdownNow();
    }
}
