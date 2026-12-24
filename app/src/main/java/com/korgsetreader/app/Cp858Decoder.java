package com.korgsetreader.app;

import java.nio.charset.Charset;
import java.nio.charset.UnsupportedCharsetException;

/**
 * Decodes raw Korg SET bytes using IBM Code Page 858 (Cp858).
 * Attempts the platform Charset first and falls back to an embedded,
 * spec-accurate 256-entry Cp858 lookup table so Android 14+ devices
 * missing ICU Cp858 still decode every byte identically (0xD5 -> '€').
 */
public final class Cp858Decoder {

    private static final String CHARSET_NAME = "Cp858";
    private static final char[] HIGH_TABLE = new char[] {
        0x00C7, 0x00FC, 0x00E9, 0x00E2, 0x00E4, 0x00E0, 0x00E5, 0x00E7,
        0x00EA, 0x00EB, 0x00E8, 0x00EF, 0x00EE, 0x00EC, 0x00C4, 0x00C5,
        0x00C9, 0x00E6, 0x00C6, 0x00F4, 0x00F6, 0x00F2, 0x00FB, 0x00F9,
        0x00FF, 0x00D6, 0x00DC, 0x00F8, 0x00A3, 0x00D8, 0x00D7, 0x0192,
        0x00E1, 0x00ED, 0x00F3, 0x00FA, 0x00F1, 0x00D1, 0x00AA, 0x00BA,
        0x00BF, 0x00AE, 0x00AC, 0x00BD, 0x00BC, 0x00A1, 0x00AB, 0x00BB,
        0x2591, 0x2592, 0x2593, 0x2502, 0x2524, 0x00C1, 0x00C2, 0x00C0,
        0x00A9, 0x2563, 0x2551, 0x2557, 0x255D, 0x00A2, 0x00A5, 0x2510,
        0x2514, 0x2534, 0x252C, 0x251C, 0x2500, 0x253C, 0x00E3, 0x00C3,
        0x255A, 0x2554, 0x2569, 0x2566, 0x2560, 0x2550, 0x256C, 0x00A4,
        0x00F0, 0x00D0, 0x00CA, 0x00CB, 0x00C8, 0x20AC, 0x00CD, 0x00CE,
        0x00CF, 0x2518, 0x250C, 0x2588, 0x2584, 0x00A6, 0x00CC, 0x2580,
        0x00D3, 0x00DF, 0x00D4, 0x00D2, 0x00F5, 0x00D5, 0x00B5, 0x00FE,
        0x00DE, 0x00DA, 0x00DB, 0x00D9, 0x00FD, 0x00DD, 0x00AF, 0x00B4,
        0x00AD, 0x00B1, 0x2017, 0x00BE, 0x00B6, 0x00A7, 0x00F7, 0x00B8,
        0x00B0, 0x00A8, 0x00B7, 0x00B9, 0x00B3, 0x00B2, 0x25A0, 0x00A0,
    };

    private static volatile Charset cachedCharset;
    private static volatile boolean charsetChecked;

    private Cp858Decoder() {
    }

    public static String decode(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        return decode(data, 0, data.length);
    }

    public static String decode(byte[] data, int offset, int length) {
        if (data == null || length <= 0 || offset < 0 || offset >= data.length) {
            return "";
        }
        int safeLen = Math.min(length, data.length - offset);
        Charset cp858 = resolvePlatformCharset();
        if (cp858 != null) {
            return new String(data, offset, safeLen, cp858);
        }
        return decodeWithTable(data, offset, safeLen);
    }

    public static String decodeWithTable(byte[] data, int offset, int length) {
        int safeLen = Math.min(length, data.length - offset);
        char[] out = new char[safeLen];
        for (int i = 0; i < safeLen; i++) {
            int b = data[offset + i] & 0xFF;
            if (b < 0x80) {
                out[i] = (char) b;
            } else {
                out[i] = HIGH_TABLE[b - 0x80];
            }
        }
        return new String(out);
    }

    public static byte[] encodeWithTable(String text) {
        if (text == null || text.isEmpty()) {
            return new byte[0];
        }
        byte[] out = new byte[text.length()];
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch < 0x80) {
                out[i] = (byte) ch;
            } else {
                int mapped = '?';
                for (int j = 0; j < HIGH_TABLE.length; j++) {
                    if (HIGH_TABLE[j] == ch) {
                        mapped = j + 0x80;
                        break;
                    }
                }
                out[i] = (byte) mapped;
            }
        }
        return out;
    }

    public static String toPrintablePreview(byte[] data, int maxChars) {
        if (data == null || data.length == 0 || maxChars <= 0) {
            return "";
        }
        int len = Math.min(data.length, maxChars);
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            int b = data[i] & 0xFF;
            if (b == 0x09 || b == 0x0A || b == 0x0D) {
                sb.append((char) b);
            } else if (b < 0x20 || b == 0x7F) {
                sb.append('.');
            } else if (b < 0x80) {
                sb.append((char) b);
            } else {
                sb.append(HIGH_TABLE[b - 0x80]);
            }
        }
        return sb.toString();
    }

    private static Charset resolvePlatformCharset() {
        if (!charsetChecked) {
            synchronized (Cp858Decoder.class) {
                if (!charsetChecked) {
                    try {
                        cachedCharset = Charset.forName(CHARSET_NAME);
                    } catch (UnsupportedCharsetException ignored) {
                        cachedCharset = null;
                    }
                    charsetChecked = true;
                }
            }
        }
        return cachedCharset;
    }

    public static boolean isPlatformCharsetAvailable() {
        return resolvePlatformCharset() != null;
    }
}
