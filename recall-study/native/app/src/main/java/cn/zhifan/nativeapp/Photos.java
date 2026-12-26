package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.ExifInterface;
import android.view.*;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.util.*;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Native photo viewer. Only the requested side of a question is ever in the gallery. */
final class Photos {
    private final MainActivity a;
    private final Map<String,String> bundled = new LinkedHashMap<>();

    Photos(MainActivity a) {
        this.a = a;
        Pattern page = Pattern.compile("slide_0*([1-9][0-9]*)\\.jpg");
        try {
            String[] files = a.getAssets().list("photos");
            if (files != null) for (String name : files) {
                Matcher m = page.matcher(name);
                if (m.matches()) bundled.put(m.group(1), "photos/" + name);
            }
        } catch (IOException ignored) {
            // Text-only builds have no bundled photographs.
        }
    }

    private boolean hasBundle(JSONObject bank) {
        return "photos".equals(bank.optString("photoSet"));
    }

    List<String> ids(JSONObject q, boolean question) {
        Set<String> found = new LinkedHashSet<>();
        JSONObject images = a.bank.optJSONObject("images");
        JSONObject imageIndex = a.bank.optJSONObject("imageIndex");
        boolean builtin = hasBundle(a.bank);
        String[] keys = question ? new String[]{"figureIds"} : new String[]{"imageIds","pages"};
        for (String key : keys) {
            JSONArray refs = q.optJSONArray(key);
            if (refs == null) continue;
            for (int i = 0; i < refs.length(); i++) {
                String id = refs.optString(i);
                if ((builtin && bundled.containsKey(id))
                        || (images != null && images.has(id))
                        || (imageIndex != null && imageIndex.has(id))) found.add(id);
            }
        }
        return new ArrayList<>(found);
    }

    private byte[] asset(String id) throws IOException {
        try (InputStream in = a.getAssets().open(bundled.get(id))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static byte[] readFileBytes(File file) throws IOException {
        try (InputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    // Called on the worker. Re-assembles split disk binaries into standard Base64 JSON format.
    JSONObject exportBank() throws Exception {
        return exportBank(a.bank);
    }
    JSONObject exportBank(JSONObject bank) throws Exception {
        return exportBank(a, bank, bundled);
    }
    static JSONObject exportBank(Context ctx, JSONObject bank, Map<String,String> bundled) throws Exception {
        JSONObject data = new JSONObject();
        for (Iterator<String> it = bank.keys(); it.hasNext();) {
            String k = it.next();
            if (!k.equals("images") && !k.equals("imageIndex") && !k.equals("photoSet")) data.put(k, bank.get(k));
        }
        data = new JSONObject(data.toString());
        JSONObject images = new JSONObject();
        if ("photos".equals(bank.optString("photoSet")) && bundled != null) for (Map.Entry<String,String> e : bundled.entrySet()) {
            try (InputStream in = ctx.getAssets().open(e.getValue());
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                images.put(e.getKey(), "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(out.toByteArray()));
            }
        }
        JSONObject index = bank.optJSONObject("imageIndex");
        if (index != null) {
            String courseId = bank.optString("id");
            for (Iterator<String> it = index.keys(); it.hasNext();) {
                String imgId = it.next();
                if (!BankIO.isValidImageId(imgId)) continue;
                File bin = FilesHub.imageFile(ctx, courseId, imgId);
                if (!bin.isFile()) continue;
                String mime = index.optString(imgId, "image/jpeg");
                images.put(imgId, "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(readFileBytes(bin)));
            }
        }
        JSONObject existing = bank.optJSONObject("images");
        if (existing != null) for (Iterator<String> it = existing.keys(); it.hasNext();) {
            String key = it.next();
            images.put(key, existing.getString(key));
        }
        data.put("images", images);
        return data;
    }

    /** Streams a standard self-contained JSON bank to out, keeping only one image in memory at a time. */
    void writeExportBank(JSONObject bank, OutputStream out) throws Exception {
        writeExportBank(a, bank, bundled, out);
    }
    static void writeExportBank(Context ctx, JSONObject bank, Map<String,String> bundled, OutputStream out) throws Exception {
        BufferedWriter w = new BufferedWriter(new OutputStreamWriter(out, java.nio.charset.StandardCharsets.UTF_8), 65536);
        w.write('{');
        boolean first = true;
        for (Iterator<String> it = bank.keys(); it.hasNext();) {
            String k = it.next();
            if ("images".equals(k) || "imageIndex".equals(k) || "photoSet".equals(k)) continue;
            if (!first) w.write(',');
            first = false;
            w.write(JSONObject.quote(k));
            w.write(':');
            writeJsonValue(w, bank.get(k));
        }
        if (!first) w.write(',');
        w.write("\"images\":{");
        boolean imgFirst = true;
        Set<String> emitted = new HashSet<>();
        JSONObject existing = bank.optJSONObject("images");
        if (existing != null) {
            for (Iterator<String> it = existing.keys(); it.hasNext();) {
                String k = it.next();
                if (!emitted.add(k)) continue;
                if (!imgFirst) w.write(',');
                imgFirst = false;
                w.write(JSONObject.quote(k));
                w.write(':');
                w.write(JSONObject.quote(existing.getString(k)));
            }
        }
        JSONObject index = bank.optJSONObject("imageIndex");
        if (index != null) {
            String courseId = bank.optString("id");
            for (Iterator<String> it = index.keys(); it.hasNext();) {
                String imgId = it.next();
                if (!BankIO.isValidImageId(imgId) || !emitted.add(imgId)) continue;
                File bin = FilesHub.imageFile(ctx, courseId, imgId);
                if (!bin.isFile()) continue;
                String mime = index.optString(imgId, "image/jpeg");
                if (!imgFirst) w.write(',');
                imgFirst = false;
                w.write(JSONObject.quote(imgId));
                w.write(':');
                w.write("\"data:");
                w.write(mime);
                w.write(";base64,");
                w.write(Base64.getEncoder().encodeToString(readFileBytes(bin)));
                w.write('"');
            }
        }
        if ("photos".equals(bank.optString("photoSet")) && bundled != null) {
            for (Map.Entry<String,String> e : bundled.entrySet()) {
                if (!emitted.add(e.getKey())) continue;
                try (InputStream in = ctx.getAssets().open(e.getValue());
                     ByteArrayOutputStream bufOut = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) != -1) bufOut.write(buf, 0, n);
                    if (!imgFirst) w.write(',');
                    imgFirst = false;
                    w.write(JSONObject.quote(e.getKey()));
                    w.write(":\"data:image/jpeg;base64,");
                    w.write(Base64.getEncoder().encodeToString(bufOut.toByteArray()));
                    w.write('"');
                }
            }
        }
        w.write("}}");
        w.flush();
    }
    private static void writeJsonValue(BufferedWriter w, Object v) throws IOException {
        if (v == null || v == JSONObject.NULL) w.write("null");
        else if (v instanceof String) w.write(JSONObject.quote((String) v));
        else w.write(v.toString());
    }

    void show(JSONObject q, boolean question) {
        List<String> list = ids(q, question);
        if (list.isEmpty()) { a.toast("没有可查看的图片"); return; }
        new Gallery(list, question).show();
    }

    private final class Gallery extends Dialog {
        private final JSONObject bank = a.bank;
        private final List<String> list;
        private final boolean question;
        private final Ui ui = new Ui(a, Ui.DARK);
        private final TextView title, hint;
        private final View prev, next;
        private final ZoomImage image;
        private final RevealHost curtain;
        private final ProgressBar busy;
        private int index;
        private Future<?> pending;

        Gallery(List<String> list, boolean question) {
            super(a, android.R.style.Theme_Material_NoActionBar);
            this.list = list;
            this.question = question;
            getWindow().setStatusBarColor(Color.BLACK);
            getWindow().setNavigationBarColor(Color.BLACK);
            LinearLayout root = ui.col();
            root.setBackgroundColor(Color.BLACK);
            LinearLayout top = ui.row();
            ui.pad(top, 18, 14, 18, 12);
            title = ui.text("", 16, Color.WHITE, true);
            title.setGravity(Gravity.CENTER);
            ui.weight(top, title);
            root.addView(top);
            FrameLayout stage = new FrameLayout(a);
            image = new ZoomImage(a, this::move);
            stage.addView(image, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            busy = new ProgressBar(a);
            stage.addView(busy, new FrameLayout.LayoutParams(ui.dp(32), ui.dp(32), Gravity.CENTER));
            root.addView(stage, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
            LinearLayout nav = ui.row();
            nav.setClipChildren(false);
            nav.setClipToPadding(false);
            ui.pad(nav, 16, 10, 16, 19);
            prev = control("上一张", "left", () -> move(-1));
            next = control("下一张", "right", () -> move(1));
            int size = ui.dp(50);
            if (list.size() > 1) {
                nav.addView(prev, size, size);
                nav.addView(ui.space(8));
                nav.addView(next, size, size);
            }
            hint = ui.text("", 13, 0xffbcc2cc, false);
            hint.setGravity(Gravity.CENTER);
            hint.setMinHeight(size);
            ui.pad(hint, 8, 0, 8, 0);
            ui.press(hint, () -> image.toggle(image.getWidth() / 2f, image.getHeight() / 2f));
            ui.weight(nav, hint);
            nav.addView(control("关闭", "close", this::dismiss), ui.dp(54), ui.dp(54));
            root.addView(nav);
            curtain=new RevealHost(a,true);
            curtain.setInitialOrigin(a.lastTouchX(),a.lastTouchY());
            curtain.addView(root,MATCH_PARENT,MATCH_PARENT);
            getWindow().setWindowAnimations(0);
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            setContentView(curtain);
            setOnDismissListener(d -> {
                if (pending != null) pending.cancel(true);
                image.set(null);
            });
        }

        private View control(String label, String icon, Runnable onClick) {
            FrameLayout button = new FrameLayout(a) {
                @Override public CharSequence getAccessibilityClassName() {
                    return Button.class.getName();
                }
            };
            button.setContentDescription(label);
            int size = ui.dp("close".equals(icon) ? 24 : 21);
            button.addView(ui.icon(icon, Color.WHITE, size),
                    new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            if (ui.glass) {
                button.setBackground(new GlassRail(ui, false));
                GlassPress.attach(button, onClick);
            } else {
                button.setBackground(ui.round(ui.surface, 28));
                ui.press(button, onClick);
            }
            return button;
        }

        @Override public void show() {
            super.show();
            getWindow().setLayout(MATCH_PARENT, MATCH_PARENT);
            move(0);
            curtain.openModal();
        }

        @Override public void dismiss(){
            if(!isShowing()||curtain==null||a.isFinishing()||a.isDestroyed())super.dismiss();
            else curtain.closeModal(()->super.dismiss());
        }

        private void move(int delta) {
            int pos = index + delta;
            if (pos < 0 || pos >= list.size()) return;
            index = pos;
            String id = list.get(pos);
            String label = question ? "题目图" : hasBundle(bank) ? "课件原图  P" + id : "参考图";
            title.setText(list.size() > 1 ? label + "     " + (pos + 1) + " / " + list.size() : label);
            image.setContentDescription(title.getText());
            for (View t : new View[]{prev, next}) {
                t.setEnabled(t == prev ? pos > 0 : pos + 1 < list.size());
                t.setAlpha(t.isEnabled() ? 1f : .32f);
            }
            hint.setText("双击或双指缩放");
            image.set(null);
            busy.setVisibility(View.VISIBLE);
            if (pending != null) pending.cancel(true);
            pending = a.worker.submit(() -> {
                Frame loaded = null;
                try {
                    JSONObject images = bank.optJSONObject("images");
                    JSONObject imageIndex = bank.optJSONObject("imageIndex");
                    byte[] bytes;
                    if (images != null && images.has(id)) {
                        String url = images.getString(id);
                        bytes = Base64.getDecoder().decode(url.substring(url.indexOf(',') + 1));
                    } else if (imageIndex != null && imageIndex.has(id)) {
                        bytes = readFileBytes(FilesHub.imageFile(a, bank.optString("id"), id));
                    } else bytes = asset(id);
                    if (Thread.currentThread().isInterrupted()) return;
                    loaded = new Frame(bytes);
                } catch (Exception ignored) { /* The message is shown below. */ }
                if (Thread.currentThread().isInterrupted()) return;
                Frame frame = loaded;
                a.runOnUiThread(() -> {
                    if (a.isDestroyed() || !isShowing() || pos != index) return;
                    busy.setVisibility(View.GONE);
                    if (frame == null) { hint.setText("无法打开图片，请检查原文件"); return; }
                    image.set(frame);
                    image.setAlpha(.2f);
                    image.animate().alpha(1f).setDuration(135).start();
                });
            });
        }
    }

    private static final class Frame {
        final Bitmap bitmap;
        final int rotation, width, height;
        final boolean mirror;

        Frame(byte[] bytes) throws IOException {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) throw new IOException();
            opts.inSampleSize = 1;
            // Bound allocations for very large photographs or panoramic scans.
            while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 4096 ||
                (long)(opts.outWidth / opts.inSampleSize) * (opts.outHeight / opts.inSampleSize) > 6000000)
                opts.inSampleSize *= 2;
            opts.inJustDecodeBounds = false;
            bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bitmap == null) throw new IOException();
            int orientation = 1;
            if ((bytes[0] & 255) == 255 && (bytes[1] & 255) == 216) {
                try {
                    orientation = new ExifInterface(new ByteArrayInputStream(bytes))
                        .getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
                } catch (IOException ignored) { /* Some JPEGs omit EXIF. */ }
            }
            mirror = orientation == 2 || orientation == 4 || orientation == 5 || orientation == 7;
            rotation = orientation == 3 || orientation == 4 ? 180 :
                orientation == 5 || orientation == 6 ? 90 : orientation == 7 || orientation == 8 ? 270 : 0;
            width = rotation % 180 == 0 ? bitmap.getWidth() : bitmap.getHeight();
            height = rotation % 180 == 0 ? bitmap.getHeight() : bitmap.getWidth();
        }
    }

    private static final class ZoomImage extends View {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestures;
        private Frame frame;
        private float zoom = 1f, tx, ty, downX, downY;
        private boolean multi;
        private ValueAnimator animator;

        ZoomImage(Context context, java.util.function.IntConsumer move) {
            super(context);
            setClickable(true);
            setOnClickListener(v -> toggle(getWidth() / 2f, getHeight() / 2f));
            scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    scale(zoom * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                    return true;
                }
            });
            scaleDetector.setQuickScaleEnabled(false);
            gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }
                @Override public boolean onScroll(MotionEvent e, MotionEvent e2, float dx, float dy) {
                    if (zoom > 1 && !scaleDetector.isInProgress()) {
                        tx -= dx; ty -= dy; constrain();
                    }
                    return true;
                }
                @Override public boolean onDoubleTap(MotionEvent e) {
                    multi = true;
                    toggle(e.getX(), e.getY());
                    return true;
                }
            });
            gestures.setIsLongpressEnabled(false);
            setOnTouchListener((view, e) -> {
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    cancel();
                    downX = e.getX(); downY = e.getY(); multi = zoom > 1;
                } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                    cancel(); multi = true;
                }
                scaleDetector.onTouchEvent(e);
                gestures.onTouchEvent(e);
                if (!multi && action == MotionEvent.ACTION_UP) {
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    if (Math.abs(dx) > getWidth() * .15f && Math.abs(dx) > 1.5f * Math.abs(dy))
                        move.accept(dx < 0 ? 1 : -1);
                }
                return true;
            });
        }

        void set(Frame frame) {
            cancel();
            this.frame = frame;
            zoom = 1f; tx = ty = 0;
            invalidate();
        }

        void cancel() { if (animator != null) animator.cancel(); }

        void toggle(float x, float y) {
            if (frame == null) return;
            cancel();
            animator = ValueAnimator.ofFloat(zoom, zoom > 1f ? 1f : 2.6f);
            animator.addUpdateListener(v -> scale((float)v.getAnimatedValue(), x, y));
            animator.setDuration(185);
            animator.start();
        }

        private float factor() {
            return zoom * Math.min(getWidth() / (float)frame.width, getHeight() / (float)frame.height);
        }

        private void scale(float next, float x, float y) {
            if (frame == null) return;
            next = Math.max(1f, Math.min(8f, next));
            float ratio = next / zoom;
            tx = tx * ratio + (x - getWidth() / 2f) * (1 - ratio);
            ty = ty * ratio + (y - getHeight() / 2f) * (1 - ratio);
            zoom = next;
            constrain();
        }

        private void constrain() {
            if (frame == null) return;
            float f = factor();
            float limitX = Math.max(0, (f * frame.width - getWidth()) / 2f);
            float limitY = Math.max(0, (f * frame.height - getHeight()) / 2f);
            tx = Math.max(-limitX, Math.min(limitX, tx));
            ty = Math.max(-limitY, Math.min(limitY, ty));
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { constrain(); }

        @Override protected void onDraw(Canvas canvas) {
            if (frame == null) return;
            float f = factor();
            canvas.save();
            canvas.translate(getWidth() / 2f + tx, getHeight() / 2f + ty);
            canvas.scale(frame.mirror ? -f : f, f);
            canvas.rotate(frame.rotation);
            canvas.drawBitmap(frame.bitmap, -frame.bitmap.getWidth() / 2f, -frame.bitmap.getHeight() / 2f, paint);
            canvas.restore();
        }
    }
}
