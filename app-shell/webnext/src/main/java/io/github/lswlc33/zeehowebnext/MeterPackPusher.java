package io.github.lswlc33.zeehowebnext;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

public final class MeterPackPusher {

    public static final int PORT = 10086;

    public static final String REMOTE_NAME = "GEMINI_PACK.BIN";

    private static final int STEP_GAP_MS = 200;

    private static final int FILE_DRAIN_WAIT_MS = 3000;

    private static final int FILENAME_GAP_MS = 2000;

    private static final int OBSERVE_WAIT_MS = 15000;

    private static final int PORT_WAIT_MS = 30000;

    private static final int PORT_RETRY_MS = 500;

    private static final int PORT_CONNECT_TIMEOUT_MS = 1000;

    private static final int CHUNK = 1024 * 1024;

    private MeterPackPusher() {
    }

    // 离线通道没有已核实的安装成功回执，只报告本地发送和实际观察到的响应。
    public enum Result { FAILED, PACK_SENT, FLASH_NO_REPLY, FLASH_DISCONNECTED, FLASH_REPLY }

    public interface Callback {
        void onLog(String line);

        void onProgress(long sent, long total);

        default void onProgressLog(String line) { onLog(line); }

        /** port_wait / connect / data / drain / trigger / wait；页面据此刷新状态文案。 */
        default void onPhase(String phase) {
        }

        default void onConnectAttempt(int attempt, InetAddress local, Exception error, long elapsedMs) {
        }

        default void onFailure(Exception error) {
        }

        default void checkCurrent() throws IOException {
        }
    }

    @FunctionalInterface
    public interface BoundSocket {
        Socket create() throws IOException;
    }

    public static Result push(InetAddress host, BoundSocket bound, File pack, boolean triggerFlash, Callback cb) {
        Socket s = null;
        String stage = "verify";
        long sent = 0;
        try {
            long total = pack.length();
            cb.onLog("push begin; bytes=" + total + "; flash=" + triggerFlash);
            if ((triggerFlash || total == MeterPackVerify.AE7_10061_SIZE) && !recheckPack(pack, cb)) {
                return Result.FAILED;
            }
            stage = "connect";
            cb.onPhase("port_wait");
            long deadline = System.nanoTime() + PORT_WAIT_MS * 1_000_000L;
            int attemptNumber = 0;
            while (s == null) {
                checkCurrent(cb);
                attemptNumber++;
                long startedAt = System.nanoTime();
                Socket attempt = null;
                InetAddress local = null;
                Exception failure = null;
                try {
                    attempt = bound.create();
                    attempt.connect(new InetSocketAddress(host, PORT), PORT_CONNECT_TIMEOUT_MS);
                    s = attempt;
                } catch (IOException | RuntimeException error) {
                    failure = error;
                    if (attempt == null) throw error;
                    local = attempt.getLocalAddress();
                    try { attempt.close(); } catch (Exception ignored) { }
                    if (!(error instanceof IOException)) throw error;
                    if (System.nanoTime() >= deadline) {
                        SocketTimeoutException timeout = new SocketTimeoutException(
                            host.getHostAddress() + ":" + PORT + " · " + error.getClass().getSimpleName() + ": " + error.getMessage());
                        timeout.initCause(error);
                        throw timeout;
                    }
                } finally {
                    cb.onConnectAttempt(attemptNumber, s == null ? local : s.getLocalAddress(), failure,
                            (System.nanoTime() - startedAt) / 1_000_000L);
                }
                if (s == null) Thread.sleep(PORT_RETRY_MS);
            }
            cb.onLog("tcp connected; attempts=" + attemptNumber);
            cb.onPhase("connect");
            s.setTcpNoDelay(true);
            s.setSoTimeout(15000);
            OutputStream os = s.getOutputStream();

            stage = "size";
            checkCurrent(cb);
            os.write(String.valueOf(total).getBytes(StandardCharsets.ISO_8859_1));
            os.flush();
            cb.onLog("size sent; bytes=" + total + "; waitMs=" + STEP_GAP_MS);
            Thread.sleep(STEP_GAP_MS);

            stage = "filename";
            checkCurrent(cb);
            os.write(REMOTE_NAME.getBytes(StandardCharsets.ISO_8859_1));
            os.flush();
            cb.onLog("filename sent; name=" + REMOTE_NAME + "; waitMs=" + FILENAME_GAP_MS);
            Thread.sleep(FILENAME_GAP_MS);

            stage = "data";
            cb.onPhase("data");
            byte[] buf = new byte[CHUNK];
            try (InputStream in = new java.io.FileInputStream(pack)) {
                int n;
                long lastLog = 0;
                while ((n = in.read(buf)) > 0) {
                    checkCurrent(cb);
                    os.write(buf, 0, n);
                    sent += n;
                    if (sent < total || !triggerFlash) cb.onProgress(sent, total);
                    long now = System.currentTimeMillis();
                    if (sent < total && now - lastLog > 2000) {
                        lastLog = now;
                        cb.onProgressLog("→ " + sent + "/" + total + " (" + (sent * 100 / Math.max(1, total)) + "%)");
                    }
                }
            }
            os.flush();
            cb.onLog("→ body done; sent=" + sent + "; expected=" + total);
            if (sent != total) {
                cb.onLog("✖ size mismatch");
                return Result.FAILED;
            }

            stage = "drain";
            if (triggerFlash) cb.onPhase("drain");
            cb.onLog("drain begin; waitMs=" + FILE_DRAIN_WAIT_MS);
            Thread.sleep(FILE_DRAIN_WAIT_MS);
            cb.onLog("drain complete");

            if (!triggerFlash) {
                cb.onLog("→ done (no flash trigger)");
                return Result.PACK_SENT;
            }
            stage = "pre_trigger_check";
            checkCurrent(cb);
            stage = "trigger";
            cb.onPhase("trigger");
            cb.onLog("trigger write begin");
            os.write("OTA".getBytes(StandardCharsets.ISO_8859_1));
            os.flush();
            cb.onLog("→ OTA");
            stage = "wait";
            cb.onPhase("wait");
            cb.onProgress(sent, total);
            return observeFlash(s, cb);
        } catch (Exception e) {
            cb.onFailure(e);
            cb.onLog("push failed; stage=" + stage + "; sent=" + sent + "; error=" + InstrumentSocketDiagnostics.errorCode(e));
            return Result.FAILED;
        } finally {
            try {
                if (s != null) s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void checkCurrent(Callback cb) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        cb.checkCurrent();
    }

    private static Result observeFlash(Socket s, Callback cb) {
        long deadline = System.nanoTime() + OBSERVE_WAIT_MS * 1_000_000L;
        byte[] buf = new byte[4096];
        long received = 0;
        cb.onLog("trigger write complete; responseWaitMs=" + OBSERVE_WAIT_MS);
        try {
            s.setSoTimeout(500);
            InputStream in = s.getInputStream();
            while (System.nanoTime() < deadline) {
                int n;
                try {
                    n = in.read(buf);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                if (n < 0) {
                    cb.onLog("closed by meter; received=" + received);
                    return received > 0 ? Result.FLASH_REPLY : Result.FLASH_DISCONNECTED;
                }
                if (n == 0) continue;
                // 只记录字节数，响应内容可能是文件接收回执或错误，不能证明刷写已开始。
                if (received == 0) cb.onLog("first reply; bytes=" + n);
                received += n;
            }
        } catch (IOException e) {
            cb.onLog("read error=" + InstrumentSocketDiagnostics.errorCode(e) + "; received=" + received);
            return received > 0 ? Result.FLASH_REPLY : Result.FLASH_DISCONNECTED;
        }
        cb.onLog("observation ended; received=" + received);
        return received > 0 ? Result.FLASH_REPLY : Result.FLASH_NO_REPLY;
    }

    private static boolean recheckPack(File pack, Callback cb) {
        cb.onLog("recheck inner pack");
        try {
            MeterPackVerify.Result r = MeterPackVerify.verifyPack(pack, line -> { });
            if (r == null) {
                cb.onLog("✖ no verify result, cancel");
                return false;
            }
            if (!r.allOk()) {
                cb.onLog("✖ pack check failed, cancel");
                return false;
            }
            cb.onLog("✓ pack check ok");
            return true;
        } catch (Throwable t) {
            cb.onLog("verify error=" + t.getClass().getSimpleName());
            return false;
        }
    }

}
