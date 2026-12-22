package io.github.lswlc33.zeehowebnext;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CancellationException;

/** A sparse synthetic file exercises RFCOMM stream boundaries without a radio or a real image. */
public final class MeterBluetoothOtaContract {
    static final String READY = "WSOTA1 READY AE5I WS.2.88 128094208\n";
    static final int SIZE = 128094208;
    static final int BLOCK = 262144;

    static class Peer extends OutputStream implements MeterBluetoothOtaWire.Callback {
        final MessageDigest hash;
        final ByteArrayOutputStream hello = new ByteArrayOutputStream();
        int bytes, progress = -1, deadline;
        boolean cancel;
        Peer() throws Exception { hash = MessageDigest.getInstance("SHA-256"); }

        public void checkCurrent() {
            if (cancel && bytes >= 4096) throw new CancellationException();
        }
        public void deadline(int ms) { deadline = ms; }
        public void progress(int value) {
            assert value >= progress && value < 100 && deadline == 30000;
            progress = value;
        }
        public void write(int b) { throw new AssertionError(); }
        public void write(byte[] b, int off, int count) {
            if (progress < 0) {
                assert deadline == 10000;
                hello.write(b, off, count);
            } else {
                assert count <= 4096;
                hash.update(b, off, count);
                bytes += count;
            }
        }
    }

    static String send(File file, String response, Peer peer) throws Exception {
        return MeterBluetoothOtaWire.push(file, new ByteArrayInputStream(response.getBytes(StandardCharsets.US_ASCII)), peer, peer);
    }

    static void reject(File file, String response, int bytes) throws Exception {
        Peer peer = new Peer();
        try { send(file, response, peer); throw new AssertionError("invalid exchange accepted"); }
        catch (IOException expected) { assert peer.bytes == bytes; }
    }

    public static void main(String[] args) throws Exception {
        File file = Files.createTempFile("spp-ota", ".bin").toFile();
        try (RandomAccessFile image = new RandomAccessFile(file, "rw")) {
            image.setLength(SIZE);
            image.writeBytes("GEMINI");
            image.writeInt(Integer.reverseBytes(SIZE));
            image.seek(64); image.writeBytes("SW.1.01.15");
            image.seek(1024); image.writeBytes("Gemini_ISP_image");
            image.seek(126422016); image.writeBytes("CustomerVersion=\"SW.1.01.15\"\nCustomerPcode=\"AE5I\"\n");
            assert MeterBluetoothOtaWire.compatible(file);
            for (String bad : List.of("", "WSOTA1 ERROR BUSY\n", READY.replace("AE5I", "AE3"),
                    READY.replace("88", "87"), READY.replace("128094208", "128094207"),
                    READY.replace("\n", "\r\n"), "x".repeat(128) + "\n", READY.trim()))
                reject(file, bad, 0);
            reject(file, READY + "WSOTA1 ACK 1\n", BLOCK);
            reject(file, READY + "WSOTA1 ERROR CANCELLED\n", BLOCK);
            Peer cancelled = new Peer();
            cancelled.cancel = true;
            try { send(file, READY, cancelled); throw new AssertionError(); }
            catch (CancellationException expected) { assert cancelled.bytes == 4096; }
            StringBuilder replies = new StringBuilder(READY.replace("2.88", "2.100"));
            for (int bytes = BLOCK; bytes < SIZE; bytes += BLOCK) replies.append("WSOTA1 ACK ").append(bytes).append('\n');
            replies.append("WSOTA1 RECEIVED ");
            reject(file, replies + "0".repeat(64) + "\n", SIZE);
            String hash;
            try (FileInputStream input = new FileInputStream(file)) {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] buffer = new byte[65536];
                for (int n; (n = input.read(buffer)) > 0;) md.update(buffer, 0, n);
                hash = HexFormat.of().formatHex(md.digest());
            }
            Peer peer = new Peer();
            assert send(file, replies + hash + "\n", peer).equals(hash);
            assert peer.hello.toString(StandardCharsets.US_ASCII).equals("WSOTA1\n") && peer.bytes == SIZE;
            assert HexFormat.of().formatHex(peer.hash.digest()).equals(hash) && peer.progress == 99;
            image.seek(64); image.writeBytes("WS.2.88");
            assert !MeterBluetoothOtaWire.compatible(file);
        } finally { Files.deleteIfExists(file.toPath()); }
        System.out.println("PASS WSOTA1 READY, 488 ACKs, exact BIN, SHA-256 receipt, cancellation and invalid frames");
    }
}
