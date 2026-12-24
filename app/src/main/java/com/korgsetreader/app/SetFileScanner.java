package com.korgsetreader.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Bounded-memory scan for large SET files.
 * Keeps only a short preview and the legacy header needed by the original
 * extractor, while counting and hashing the complete input stream.
 */
public final class SetFileScanner {
    private static final int BUFFER_SIZE = 32 * 1024;
    private static final int MAX_HEADER_BYTES = 1024 * 1024;
    private static final int PREVIEW_BYTES = 2048;

    public static final class ScanResult {
        public final byte[] headerBytes;
        public final byte[] previewBytes;
        public final long totalBytes;
        public final boolean headerComplete;
        public final String sha256;

        private ScanResult(byte[] headerBytes, byte[] previewBytes,
                           long totalBytes, boolean headerComplete, String sha256) {
            this.headerBytes = headerBytes;
            this.previewBytes = previewBytes;
            this.totalBytes = totalBytes;
            this.headerComplete = headerComplete;
            this.sha256 = sha256;
        }
    }

    private SetFileScanner() {}

    public static ScanResult scan(InputStream input) throws IOException {
        if (input == null) throw new IOException("تعذر فتح الملف.");
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IOException("تعذر تهيئة بصمة SHA-256.", ex);
        }

        ByteArrayOutputStream header = new ByteArrayOutputStream(4096);
        ByteArrayOutputStream preview = new ByteArrayOutputStream(PREVIEW_BYTES);
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        int lineBreaks = 0;
        boolean previousWasCr = false;
        boolean complete = false;
        boolean headerOverflow = false;
        int count;

        while ((count = input.read(buffer)) != -1) {
            if (count == 0) continue;
            digest.update(buffer, 0, count);
            total += count;
            for (int i = 0; i < count; i++) {
                int value = buffer[i] & 0xff;
                if (preview.size() < PREVIEW_BYTES) preview.write(value);

                if (!complete && !headerOverflow) {
                    if (header.size() < MAX_HEADER_BYTES) {
                        header.write(value);
                    } else {
                        headerOverflow = true;
                    }

                    if (value == 0 && lineBreaks >= 2) {
                        complete = true;
                    } else if (value == '\r') {
                        lineBreaks++;
                        previousWasCr = true;
                    } else if (value == '\n') {
                        if (!previousWasCr) lineBreaks++;
                        previousWasCr = false;
                    } else {
                        previousWasCr = false;
                    }
                }
            }
        }
        return new ScanResult(header.toByteArray(), preview.toByteArray(),
                total, complete && !headerOverflow, toHex(digest.digest()));
    }

    private static String toHex(byte[] bytes) {
        char[] hex = "0123456789abcdef".toCharArray();
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xff;
            result[i * 2] = hex[value >>> 4];
            result[i * 2 + 1] = hex[value & 0x0f];
        }
        return new String(result);
    }
}
