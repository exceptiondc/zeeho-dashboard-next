package io.github.lswlc33.zeehowebnext;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public final class MeterPackPusherRouteContract {
    public static void main(String[] args) throws Exception {
        InetAddress address = InetAddress.getByName("192.0.2.1");
        File file = new File(args[0], "synthetic.bin");
        Files.writeString(file.toPath(), "fixture");
        if (args.length == 2) {
            checkFlash(address, file, "disconnect", MeterPackPusher.Result.FLASH_DISCONNECTED);
            checkFlash(address, file, "reply", MeterPackPusher.Result.FLASH_REPLY);
            checkFlash(address, file, "route-change", MeterPackPusher.Result.FAILED);
            checkFlash(address, file, "timeout", MeterPackPusher.Result.FLASH_NO_REPLY);
            return;
        }
        if (MeterPackPusher.push(address, () -> { throw new AssertionError("Invalid package opened a socket"); },
                file, true, new MeterPackPusher.Callback() {
                    public void onLog(String line) { }
                    public void onProgress(long sent, long total) { }
                }) != MeterPackPusher.Result.FAILED) throw new AssertionError("Invalid package was accepted");
        Attempt refused = new Attempt(address, true);
        Attempt accepted = new Attempt(address, false);
        List<String> diagnostics = new ArrayList<>();
        MeterPackPusher.Callback callback = new MeterPackPusher.Callback() {
            public void onLog(String line) { }
            public void onProgress(long sent, long total) { }
            public void onConnectAttempt(int attempt, InetAddress local, Exception error, long elapsedMs) {
                diagnostics.add(attempt + ":" + (error == null ? "ok" : error.getClass().getSimpleName()));
            }
            public void checkCurrent() throws IOException {
                if (accepted.connected) throw new IOException("Synthetic route changed");
            }
        };
        MeterPackPusher.Result pushed = MeterPackPusher.push(address, () -> refused.closed ? accepted : refused, file, false, callback);
        if (pushed != MeterPackPusher.Result.FAILED || !refused.closed || !accepted.connected || !accepted.closed || accepted.body.size() != 0) {
            throw new AssertionError("Retry must use the bound factory and recheck the selected route before sending");
        }
        if (!diagnostics.equals(List.of("1:ConnectException", "2:ok"))) {
            throw new AssertionError("Report each TCP attempt before transfer");
        }
        System.out.println("PASS OTA bound socket retry and route change before transfer");
    }

    private static void checkFlash(InetAddress address, File file, String mode, MeterPackPusher.Result expected) {
        Attempt socket = new Attempt(address, false);
        if (mode.equals("reply")) socket.input = new ByteArrayInputStream("ERROR".getBytes(StandardCharsets.US_ASCII));
        if (mode.equals("timeout")) socket.input = new InputStream() {
            @Override public int read() throws IOException {
                try { Thread.sleep(500); } catch (InterruptedException e) { throw new IOException(e); }
                throw new SocketTimeoutException();
            }
        };
        List<String> events = new ArrayList<>();
        List<String> logs = new ArrayList<>();
        MeterPackPusher.Result result = MeterPackPusher.push(address, () -> socket, file, true, new MeterPackPusher.Callback() {
            public void onLog(String line) {
                logs.add(line);
                if (line.equals("→ OTA")) events.add(line);
                if (line.contains("no reply (normal)")) throw new AssertionError("Silence is not an acknowledgment");
            }
            public void onProgress(long sent, long total) { if (sent == total) events.add("100%"); }
            public void onPhase(String phase) { events.add(phase); }
            public void checkCurrent() throws IOException {
                if (mode.equals("route-change") && events.contains("drain")) throw new IOException("Lost before trigger");
            }
        });
        String body = "7GEMINI_PACK.BINfixture";
        boolean interrupted = mode.equals("route-change");
        List<String> sequence = new ArrayList<>(List.of("port_wait", "connect", "data", "drain"));
        if (!interrupted) sequence.addAll(List.of("trigger", "→ OTA", "wait", "100%"));
        if (!socket.closed || result != expected || !events.equals(sequence) ||
                !socket.body.toString(StandardCharsets.US_ASCII).equals(interrupted ? body : body + "OTA")) {
            throw new AssertionError(mode + ": " + result + " " + events + " " + socket.body);
        }
        List<String> expectedLog = new ArrayList<>(List.of("push begin; bytes=7; flash=true", "✓ pack check ok",
                "tcp connected; attempts=1", "size sent; bytes=7; waitMs=200",
                "filename sent; name=GEMINI_PACK.BIN; waitMs=2000", "→ body done; sent=7; expected=7",
                "drain begin; waitMs=3000", "drain complete"));
        if (interrupted) {
            expectedLog.add("push failed; stage=pre_trigger_check; sent=7; error=IOException");
            if (logs.contains("trigger write begin")) throw new AssertionError("Stale route attempted trigger");
        } else {
            expectedLog.addAll(List.of("trigger write begin", "→ OTA", "trigger write complete; responseWaitMs=15000"));
            if (mode.equals("reply")) expectedLog.add("first reply; bytes=5");
            expectedLog.add(mode.equals("timeout") ? "observation ended; received=0" :
                    "closed by meter; received=" + (mode.equals("reply") ? 5 : 0));
        }
        if (!logs.stream().filter(expectedLog::contains).toList().equals(expectedLog))
            throw new AssertionError(mode + ": incomplete or out-of-order log " + logs);
        for (String secret : List.of("ERROR", "Lost before trigger", address.getHostAddress(), "fixture", file.getPath())) {
            if (logs.toString().contains(secret)) throw new AssertionError("Raw data in offline log");
        }
        System.out.println("PASS offline OTA " + mode + " -> " + result + " " + events);
    }

    private static final class Attempt extends Socket {
        final InetAddress address;
        final boolean refuse;
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        InputStream input = InputStream.nullInputStream();
        @Override public InputStream getInputStream() { return input; }
        boolean connected;
        boolean closed;

        Attempt(InetAddress address, boolean refuse) {
            this.address = address;
            this.refuse = refuse;
        }

        @Override public void connect(SocketAddress target, int timeout) throws IOException {
            if (!new InetSocketAddress(address, 10086).equals(target)) throw new AssertionError("Wrong OTA endpoint");
            if (refuse) throw new ConnectException("Synthetic refusal");
            connected = true;
        }
        @Override public void setTcpNoDelay(boolean enabled) { }
        @Override public void setSoTimeout(int timeout) { }
        @Override public ByteArrayOutputStream getOutputStream() { return body; }
        @Override public void close() { closed = true; }
    }
}
