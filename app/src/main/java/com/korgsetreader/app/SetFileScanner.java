package com.korgsetreader.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Bounded-memory scan for large SET files.
 * Keeps only a short preview and the legacy header needed by the original
 * extractor, while counting the complete input stream.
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

        private ScanResult(byte[] headerBytes, byte[] previewBytes,
                           long totalBytes, boolean headerComplete) {
            this.headerBytes = headerBytes;
            this.previewBytes = previewBytes;
            this.totalBytes = totalBytes;
            this.headerComplete = headerComplete;
        }
    }

    private SetFileScanner() {}

    public static ScanResult scan(InputStream input) throws IOException {
        if (input == null) throw new IOException("تعذر فتح الملف.");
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
                total, complete && !headerOverflow);
    }
}
