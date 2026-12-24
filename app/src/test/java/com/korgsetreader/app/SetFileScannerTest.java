package com.korgsetreader.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class SetFileScannerTest {
    @Test
    public void capturesLegacyHeaderThroughNulWithCrLf() throws Exception {
        byte[] source = "first\r\nsecond\r\n01234567890123456789ENCODED\u0000remaining"
                .getBytes(StandardCharsets.ISO_8859_1);

        SetFileScanner.ScanResult result =
                SetFileScanner.scan(new ByteArrayInputStream(source));

        assertTrue(result.headerComplete);
        assertArrayEquals(source, 0, result.headerBytes.length,
                java.util.Arrays.copyOf(source, result.headerBytes.length), 0,
                result.headerBytes.length);
        assertEquals(source.length, result.totalBytes);
    }

    @Test
    public void scansLargeInputWithoutRetainingWholeFile() throws Exception {
        byte[] prefix = "a\nb\n01234567890123456789x\u0000".getBytes(StandardCharsets.ISO_8859_1);
        byte[] source = new byte[3 * 1024 * 1024];
        System.arraycopy(prefix, 0, source, 0, prefix.length);

        SetFileScanner.ScanResult result =
                SetFileScanner.scan(new ByteArrayInputStream(source));

        assertTrue(result.headerComplete);
        assertEquals(source.length, result.totalBytes);
        assertEquals(2048, result.previewBytes.length);
        assertTrue(result.headerBytes.length < source.length);
    }
}
