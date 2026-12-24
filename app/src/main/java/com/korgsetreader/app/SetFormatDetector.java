package com.korgsetreader.app;

import java.nio.charset.StandardCharsets;

/** Identifies known Music Studio container signatures without guessing passwords. */
public final class SetFormatDetector {
    private static final byte[] MUSIC_STUDIO_MAGIC =
            "Music Studio music".getBytes(StandardCharsets.US_ASCII);

    private SetFormatDetector() {}

    public static boolean isMusicStudioSet(byte[] preview) {
        if (preview == null || preview.length < MUSIC_STUDIO_MAGIC.length) return false;
        for (int i = 0; i < MUSIC_STUDIO_MAGIC.length; i++) {
            if (preview[i] != MUSIC_STUDIO_MAGIC[i]) return false;
        }
        return true;
    }

    public static String describe(byte[] preview) {
        if (preview == null || preview.length < MUSIC_STUDIO_MAGIC.length) {
            return "لم يتم التعرف على بنية الملف؛ لا توجد نتيجة موثوقة.";
        }
        for (int i = 0; i < MUSIC_STUDIO_MAGIC.length; i++) {
            if (preview[i] != MUSIC_STUDIO_MAGIC[i]) {
                return "صيغة الملف غير معروفة لهذا الإصدار؛ لم يتم تخمين كلمة السر.";
            }
        }

        String version = findVersion(preview);
        if (version.isEmpty()) {
            return "تم التعرف على حاوية Music Studio، لكن رقم الإصدار غير واضح.";
        }
        return "تم التعرف على ملف Music Studio، الإصدار " + version
                + ". لا تنطبق عليه خوارزمية الاستخراج النصية القديمة.";
    }

    private static String findVersion(byte[] data) {
        int firstCr = -1;
        for (int i = MUSIC_STUDIO_MAGIC.length; i < Math.min(data.length, 64); i++) {
            if ((data[i] & 0xff) == '\r') {
                firstCr = i;
                break;
            }
        }
        if (firstCr < 0) return "";
        int start = firstCr + 1;
        int end = start;
        while (end < data.length && end < 80 && data[end] != '\r' && data[end] != 0) end++;
        if (end <= start) return "";
        String candidate = new String(data, start, end - start, StandardCharsets.US_ASCII);
        return candidate.matches("[0-9]+(?:\\.[0-9]+){1,3}") ? candidate : "";
    }
}
