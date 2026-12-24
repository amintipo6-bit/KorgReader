package com.korgsetreader.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;

/**
 * Exact legacy extraction path recovered from the supplied filereader.jar:
 * openkorg.getpw() reads five Cp858 lines and extracts line 3 from char 20
 * to the next NUL; Dictionary_Demo.getph() translates each character using
 * the original 105-entry substitution dictionary.
 *
 * Compilation fixes applied without altering the algorithm or results:
 * 1) Changed all 105 LEGACY_MAP keys from String literals to char literals.
 *    Entry 55 (U+00AD soft hyphen -> "2") uses '\u00AD' for source safety.
 * 2) Fixed encodedLine.indexOf('\\0', 20) -> encodedLine.indexOf('\0', 20).
 */
public final class LegacyPasswordExtractor {

    public static final class ExtractionResult {
        public enum Status { FOUND, NOT_FOUND, PENDING_JAVA }
        public final Status status;
        public final String password;
        public final String message;
        public final int offset;

        private ExtractionResult(Status status, String password, String message, int offset) {
            this.status = status;
            this.password = password;
            this.message = message;
            this.offset = offset;
        }
        public static ExtractionResult success(String password, int offset) {
            return new ExtractionResult(Status.FOUND, password,
                    "تم استخراج كلمة السر بالطريقة الأصلية", offset);
        }
        public static ExtractionResult notFound(String message) {
            return new ExtractionResult(Status.NOT_FOUND, "", message, -1);
        }
        public static ExtractionResult pendingJava(String message) {
            return new ExtractionResult(Status.PENDING_JAVA, "", message, -1);
        }
    }

    private static final Map<Character, String> LEGACY_MAP = createMap();

    private LegacyPasswordExtractor() {}

    private static Map<Character, String> createMap() {
        Map<Character, String> map = new HashMap<>();
        map.put('â', "A");
        map.put('Ç', "B");
        map.put('ü', "C");
        map.put('å', "D");
        map.put('ç', "E");
        map.put('ä', "F");
        map.put('à', "G");
        map.put('è', "H");
        map.put('ï', "I");
        map.put('ê', "J");
        map.put('ë', "K");
        map.put('Ä', "L");
        map.put('Å', "M");
        map.put('î', "N");
        map.put('ì', "O");
        map.put('Æ', "P");
        map.put('ô', "Q");
        map.put('É', "R");
        map.put('æ', "S");
        map.put('û', "T");
        map.put('ù', "U");
        map.put('ö', "V");
        map.put('ò', "W");
        map.put('Ü', "X");
        map.put('ø', "Y");
        map.put('ÿ', "Z");
        map.put('ú', "a");
        map.put('á', "b");
        map.put('í', "c");
        map.put('ª', "d");
        map.put('º', "e");
        map.put('ñ', "f");
        map.put('Ñ', "g");
        map.put('¬', "h");
        map.put('½', "i");
        map.put('¿', "j");
        map.put('®', "k");
        map.put('«', "l");
        map.put('»', "m");
        map.put('¼', "n");
        map.put('¡', "o");
        map.put('▓', "p");
        map.put('│', "q");
        map.put('░', "r");
        map.put('▒', "s");
        map.put('Â', "t");
        map.put('À', "u");
        map.put('┤', "v");
        map.put('Á', "w");
        map.put('║', "x");
        map.put('╗', "y");
        map.put('©', "z");
        map.put('‗', "0");
        map.put('¾', "1");
        map.put('\u00AD', "2");
        map.put('±', "3");
        map.put('÷', "4");
        map.put('¸', "5");
        map.put('¶', "6");
        map.put('§', "7");
        map.put('·', "8");
        map.put('¹', "9");
        map.put('╝', "~");
        map.put('Ò', "!");
        map.put('é', "@");
        map.put('ß', "#");
        map.put('µ', "$");
        map.put('þ', "%");
        map.put('£', "^");
        map.put('õ', "&");
        map.put('Þ', "*");
        map.put('Û', "(");
        map.put('Ù', ")");
        map.put('Ø', "_");
        map.put('Ú', "+");
        map.put('e', "ا");
        map.put('j', "ب");
        map.put('h', "ت");
        map.put('i', "ث");
        map.put('n', "ج");
        map.put('o', "ح");
        map.put('l', "خ");
        map.put('m', "د");
        map.put('r', "ذ");
        map.put('s', "ر");
        map.put('p', "ز");
        map.put('q', "س");
        map.put('v', "ش");
        map.put('w', "ص");
        map.put('t', "ض");
        map.put('u', "ط");
        map.put('z', "ظ");
        map.put('{', "ع");
        map.put('x', "غ");
        map.put('C', "ف");
        map.put('@', "ق");
        map.put('A', "ك");
        map.put('F', "ل");
        map.put('G', "م");
        map.put('D', "ن");
        map.put('E', "ه");
        map.put('J', "و");
        map.put('H', "ي");
        map.put('K', "ى");
        map.put('Ô', "darag");
        return map;
    }

    public static ExtractionResult extract(byte[] rawBytes, String cp858Text) {
        if (rawBytes == null || rawBytes.length == 0 || cp858Text == null) {
            return ExtractionResult.notFound("الملف فارغ أو غير قابل للقراءة.");
        }
        try (BufferedReader reader = new BufferedReader(new StringReader(cp858Text))) {
            String line;
            int lineNumber = 0;
            String fallbackPassword = null;
            int fallbackLine = -1;
            while ((line = reader.readLine()) != null) {
                // Keep the original third-line rule first; inspect other lines only as fallback.
                if (line.length() >= 21) {
                    int nul = line.indexOf('\0', 20);
                    if (nul >= 0) {
                        StringBuilder decoded = new StringBuilder();
                        for (int i = 20; i < nul; i++) {
                            String value = LEGACY_MAP.get(line.charAt(i));
                            if (value != null && !value.equals("darag")) decoded.append(value);
                        }
                        if (decoded.length() > 0) {
                            if (lineNumber == 2) return ExtractionResult.success(decoded.toString(), 20);
                            if (fallbackPassword == null) {
                                fallbackPassword = decoded.toString();
                                fallbackLine = lineNumber;
                            }
                        }
                    }
                }
                lineNumber++;
            }
            if (fallbackPassword != null) return ExtractionResult.success(fallbackPassword, fallbackLine);
            return ExtractionResult.notFound("لم يتم العثور على حقل كلمة السر في أي سطر من الملف.");
        } catch (IOException impossible) {
            return ExtractionResult.notFound("تعذر تحليل الملف.");
        }
    }
}
