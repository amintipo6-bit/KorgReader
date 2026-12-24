package com.korgsetreader.app;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Reads the structural header of ORG 24 .Set files.
 *
 * The binary layout and validation rules are adapted from the MIT-licensed
 * parse-org-set project by ohsabry:
 * https://github.com/ohsabry/parse-org-set
 *
 * This class reports format metadata only. It does not decrypt files or
 * derive passwords/PINs.
 */
public final class OrgSetHeaderParser {
    private static final String SET_TITLE = "music studio music";
    private static final long MAX_TEXT_LENGTH = 64;
    // 1.4.x headers may legitimately contain 8,192 UTF-16 code units.
    private static final long MAX_CHARACTERS = 1_000_000;
    private static final long MAX_POOL_ENTRIES = 100000;
    private static final int MAX_MARKER_SEARCH = 1024 * 1024;
    private static final long POOL_MARKER = 100;

    public static final class Result {
        public final String version;
        public final long instrumentCount;
        public final long firstInstrumentOffset;
        public final long poolEntries;
        public final boolean structureComplete;
        public final String fingerprintJson;

        private Result(String version, long instrumentCount, long firstInstrumentOffset,
                       long poolEntries, boolean structureComplete) {
            this.version = version;
            this.instrumentCount = instrumentCount;
            this.firstInstrumentOffset = firstInstrumentOffset;
            this.poolEntries = poolEntries;
            this.structureComplete = structureComplete;
            this.fingerprintJson = makeFingerprint(version, instrumentCount,
                    firstInstrumentOffset, poolEntries, structureComplete);
        }

        public String toFingerprintJson(String sourceName, long sourceSizeBytes, String sourceSha256) {
            StringBuilder json = new StringBuilder(fingerprintJson.length() + 180);
            json.append(fingerprintJson, 0, fingerprintJson.length() - 1);
            json.append(",\\\"sourceName\\\":\\\"").append(escapeJson(sourceName)).append('\\\"');
            json.append(",\\\"sourceSizeBytes\\\":").append(sourceSizeBytes);
            json.append(",\\\"sourceSha256\\\":\\\"").append(escapeJson(sourceSha256)).append('\\\"');
            json.append(",\\\"hashAlgorithm\\\":\\\"SHA-256\\\"}");
            return json.toString();
        }

        private static String escapeJson(String value) {
            if (value == null) return "";
            StringBuilder escaped = new StringBuilder(value.length() + 16);
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '\\': escaped.append("\\\\"); break;
                    case '"': escaped.append("\\\""); break;
                    case '\\b': escaped.append("\\b"); break;
                    case '\\f': escaped.append("\\f"); break;
                    case '\\n': escaped.append("\\n"); break;
                    case '\\r': escaped.append("\\r"); break;
                    case '\\t': escaped.append("\\t"); break;
                    default:
                        if (c < 0x20) {
                            escaped.append("\\u");
                            String hex = Integer.toHexString(c);
                            for (int pad = hex.length(); pad < 4; pad++) escaped.append('0');
                            escaped.append(hex);
                        } else {
                            escaped.append(c);
                        }
                }
            }
            return escaped.toString();
        }

        public String describe() {
            if (!structureComplete) {
                return "تم التعرف على ملف Music Studio، الإصدار " + version
                        + "، لكن بقية الترويسة لا تطابق بعد البنية المعروفة. "
                        + "تم إنشاء بصمة جزئية للتعرّف على الملف؛ لم يتم استخراج كلمة مرور.";
            }
            return "تم تحليل ترويسة ORG 24 / Music Studio، الإصدار " + version
                    + "، عدد الآلات: " + instrumentCount
                    + "، عناصر مخزن العينات: " + poolEntries
                    + ". تم إنشاء بصمة بنيوية؛ لم يتم استخراج كلمة مرور من هذه الصيغة.";
        }
    }

    private OrgSetHeaderParser() {}

    /**
     * Returns null when the input is not a Music Studio .Set file.
     * A recognized but malformed/unsupported header raises IOException.
     */
    public static Result inspect(InputStream source) throws IOException {
        if (source == null) throw new IOException("تعذر فتح الملف.");
        BufferedInputStream input = new BufferedInputStream(source, 64 * 1024);
        Cursor cursor = new Cursor(input);

        byte[] titleBytes = cursor.readBytes(32);
        int titleEnd = 0;
        while (titleEnd < titleBytes.length && titleBytes[titleEnd] != 0) titleEnd++;
        String title = new String(titleBytes, 0, titleEnd, StandardCharsets.UTF_8)
                .trim().toLowerCase(Locale.ROOT);
        if (!SET_TITLE.equals(title) && !"music".equals(title)) return null;

        long versionLength = cursor.u32();
        if (versionLength < 1 || versionLength > MAX_TEXT_LENGTH) {
            throw new IOException("ترويسة Music Studio معروفة، لكن طول حقل الإصدار غير صالح.");
        }
        byte[] versionBytes = cursor.readBytes((int) versionLength);
        String version = new String(versionBytes, StandardCharsets.US_ASCII)
                .replace("\r", "").replace("\u0000", "").trim();
        if (!version.matches("1\\.(10|[234]\\.\\d+)")) {
            throw new IOException("إصدار Music Studio غير مدعوم حالياً: " + version);
        }

        cursor.skipFully(16);
        long characters = cursor.u32();
        if (characters > MAX_CHARACTERS) {
            return new Result(version, -1, -1, -1, false);
        }
        long bytesPerCharacter = version.startsWith("1.4.") ? 2 : 1;
        cursor.skipFully(characters * bytesPerCharacter);
        cursor.skipFully(134);

        long poolStart = cursor.offset;
        input.mark(MAX_MARKER_SEARCH + 64);
        long poolCount = cursor.u32();
        if (poolCount > MAX_POOL_ENTRIES) {
            // Match the upstream parser's conservative behavior: an implausible
            // pool count is treated as "no recognized pool", and header search
            // resumes at the pool-count field rather than trusting that value.
            input.reset();
            cursor.offset = poolStart;
            poolCount = 0;
        }

        if (poolCount == 0) {
            long marker = cursor.u32();
            if (marker != POOL_MARKER) {
                input.reset();
                cursor.offset = poolStart;
            }
        } else {
            long previousId = -1;
            for (long i = 0; i < poolCount; i++) {
                long id = cursor.u32();
                long size = cursor.u32();
                if (id <= previousId || size == 0 || (size & 1) != 0) {
                    return new Result(version, -1, -1, -1, false);
                }
                cursor.skipFully(size);
                previousId = id;
            }
            if (cursor.u32() != POOL_MARKER) {
                return new Result(version, -1, -1, -1, false);
            }
        }

        byte[] marker = new byte[4 + versionBytes.length + 4];
        putU32(marker, 0, versionBytes.length);
        System.arraycopy(versionBytes, 0, marker, 4, versionBytes.length);
        int suffix = 4 + versionBytes.length;
        marker[suffix] = (byte) 0xff;
        marker[suffix + 1] = (byte) 0xff;
        marker[suffix + 2] = 0;
        marker[suffix + 3] = 0;

        if (!cursor.find(marker, MAX_MARKER_SEARCH)) {
            return new Result(version, -1, -1, -1, false);
        }
        long instrumentCount = cursor.u32();
        if (instrumentCount > 100000) {
            throw new IOException("عدد الآلات في الترويسة غير منطقي.");
        }
        return new Result(version, instrumentCount, cursor.offset, poolCount, true);
    }

    private static void putU32(byte[] target, int offset, long value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
        target[offset + 2] = (byte) (value >>> 16);
        target[offset + 3] = (byte) (value >>> 24);
    }

    private static String makeFingerprint(String version, long instruments,
                                           long firstInstrumentOffset, long poolEntries,
                                           boolean structureComplete) {
        return "{\"format\":\"ORG24_SET\",\"version\":\"" + version
                + "\",\"structureParsed\":" + structureComplete
                + ",\"instrumentCount\":" + (instruments < 0 ? "null" : instruments)
                + ",\"firstInstrumentOffset\":" + (firstInstrumentOffset < 0 ? "null" : firstInstrumentOffset)
                + ",\"samplePoolEntries\":" + (poolEntries < 0 ? "null" : poolEntries)
                + ",\"passwordExtracted\":false}";
    }

    private static final class Cursor {
        private final InputStream input;
        private long offset;

        Cursor(InputStream input) {
            this.input = input;
        }

        int read() throws IOException {
            int value = input.read();
            if (value >= 0) offset++;
            return value;
        }

        byte[] readBytes(int count) throws IOException {
            byte[] result = new byte[count];
            int at = 0;
            while (at < count) {
                int read = input.read(result, at, count - at);
                if (read < 0) throw new IOException("الملف أقصر من الترويسة المتوقعة.");
                if (read == 0) continue;
                at += read;
                offset += read;
            }
            return result;
        }

        long u32() throws IOException {
            int a = read();
            int b = read();
            int c = read();
            int d = read();
            if ((a | b | c | d) < 0) throw new IOException("نهاية غير متوقعة أثناء قراءة الترويسة.");
            return (a & 255L) | ((b & 255L) << 8)
                    | ((c & 255L) << 16) | ((d & 255L) << 24);
        }

        void skipFully(long count) throws IOException {
            if (count < 0) throw new IOException("طول حقل غير صالح.");
            long remaining = count;
            while (remaining > 0) {
                long skipped = input.skip(remaining);
                if (skipped > 0) {
                    offset += skipped;
                    remaining -= skipped;
                } else {
                    if (read() < 0) throw new IOException("الملف مقطوع داخل الترويسة.");
                    remaining--;
                }
            }
        }

        boolean find(byte[] pattern, int limit) throws IOException {
            int[] failure = new int[pattern.length];
            for (int i = 1, j = 0; i < pattern.length; i++) {
                while (j > 0 && pattern[i] != pattern[j]) j = failure[j - 1];
                if (pattern[i] == pattern[j]) j++;
                failure[i] = j;
            }
            int matched = 0;
            for (int scanned = 0; scanned < limit; scanned++) {
                int value = read();
                if (value < 0) return false;
                byte current = (byte) value;
                while (matched > 0 && current != pattern[matched]) matched = failure[matched - 1];
                if (current == pattern[matched]) matched++;
                if (matched == pattern.length) return true;
            }
            return false;
        }
    }
}
