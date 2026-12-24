package com.korgsetreader.app;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Identifies known Music Studio container titles without guessing passwords. */
public final class SetFormatDetector {

    private SetFormatDetector() {}

    public static boolean isMusicStudioSet(byte[] preview) {
        return hasKnownTitle(preview);
    }

    public static String describe(byte[] preview) {
        if (hasKnownTitle(preview)) {
            return "تم التعرف على حاوية Music Studio، لكن تعذر إكمال تحليل الترويسة. "
                    + "لم يتم تمرير الملف إلى مستخرج الصيغة القديمة ولم يتم تخمين كلمة السر.";
        }
        return "صيغة الملف غير معروفة لهذا الإصدار؛ لم يتم تخمين كلمة السر.";
    }

    private static boolean hasKnownTitle(byte[] data) {
        if (data == null || data.length < 32) return false;
        int end = 0;
        while (end < 32 && data[end] != 0) end++;
        String title = new String(data, 0, end, StandardCharsets.UTF_8)
                .trim().toLowerCase(Locale.ROOT);
        return "music studio music".equals(title) || "music".equals(title);
    }
}
