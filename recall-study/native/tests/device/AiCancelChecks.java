package cn.zhifan.nativeapp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import static java.nio.charset.StandardCharsets.UTF_8;

/** In-memory transport only. No URL is opened, no model or credentials are used. */
final class AiCancelChecks {
    private static final byte[] BODY = "{}".getBytes(UTF_8);

    private static final class Fake extends HttpURLConnection {
        final ByteArrayOutputStream sent = new ByteArrayOutputStream();
        final CountDownLatch reading = new CountDownLatch(1);
        final CountDownLatch closed = new CountDownLatch(1);
        CountDownLatch block;
        Thread closedBy;
        boolean fail;
        Runnable beforeWrite;

        Fake() throws Exception { super(new URL("https://example.invalid/")); }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { throw new AssertionError("Unexpected network access"); }
        @Override public void disconnect() { closedBy = Thread.currentThread(); closed.countDown(); }
        @Override public OutputStream getOutputStream() {
            if (beforeWrite != null) beforeWrite.run();
            return sent;
        }
        @Override public int getResponseCode() throws IOException {
            reading.countDown();
            if (fail) throw new IOException("test read error");
            try {
                if (block != null && !block.await(8, TimeUnit.SECONDS)) throw new IOException("timeout");
            } catch (InterruptedException ex) { throw new IOException(ex); }
            return 200;
        }
        @Override public InputStream getInputStream() {
            return new ByteArrayInputStream("{\"choices\":[{\"message\":{\"content\":\"done\"}}]}".getBytes(UTF_8));
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void check() throws Exception {
        for (boolean beforeOpen : new boolean[]{true, false}) {
            AiMaker.BatchControl control = new AiMaker.BatchControl();
            Fake conn = new Fake();
            if (beforeOpen) control.cancel();
            else conn.beforeWrite = control::cancel;
            try {
                AiMaker.send(conn, "", BODY, control);
                throw new AssertionError("Request survived cancellation");
            } catch (CancellationException expected) {
                require(conn.sent.size() == 0 && conn.closed.await(3, TimeUnit.SECONDS), "Cancelled upload");
            }
        }
        Fake failed = new Fake();
        failed.fail = true;
        try {
            AiMaker.send(failed, "", BODY, null);
            throw new AssertionError("Read error swallowed");
        } catch (IOException expected) {
            require(failed.closed.getCount() == 0, "Failed request leaked");
        }

        AiMaker.BatchControl control = new AiMaker.BatchControl();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch unblock = new CountDownLatch(1);
        try {
            Fake success = new Fake(), first = new Fake(), second = new Fake();
            Future<String> done = control.submit(pool, () -> AiMaker.send(success, "", BODY, control));
            require("done".equals(done.get(3, TimeUnit.SECONDS)) && success.closed.getCount() == 0, "Successful request");
            // These reads deliberately ignore disconnect. Collection must still finish.
            first.block = second.block = unblock;
            Future<String> one = control.submit(pool, () -> AiMaker.send(first, "", BODY, control));
            Future<String> two = control.submit(pool, () -> AiMaker.send(second, "", BODY, control));
            require(first.reading.await(3, TimeUnit.SECONDS) && second.reading.await(3, TimeUnit.SECONDS), "In-flight requests");
            AtomicBoolean started = new AtomicBoolean();
            Future<String> queued = control.submit(pool, () -> { started.set(true); return ""; });
            control.cancel();
            control.cancel();
            for (Fake conn : new Fake[]{first, second})
                require(conn.closed.await(3, TimeUnit.SECONDS) && conn.closedBy != Thread.currentThread(), "Async disconnect");
            require(one.isCancelled() && two.isCancelled() && queued.isCancelled() && !started.get(), "Pending requests");
            require(control.submit(pool, () -> "").isCancelled(), "Request after stop");
            require("done".equals(done.get(3, TimeUnit.SECONDS)), "Completed reply discarded");
        } finally {
            unblock.countDown();
            pool.shutdownNow();
        }
    }
}
