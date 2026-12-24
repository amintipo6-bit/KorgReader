# Korg SET Reader (Android 14+ / API 34-35)

مشروع Android أصلي بلغة Java ومتوافق مع Android 14 وما فوق باستخدام **Storage Access Framework (SAF)** دون أذونات تخزين قديمة، مع مفكّك ترميز **Cp858** مدمج بالكامل (يضمن عمل `0xD5 -> €` حتى على الأجهزة التي لا توفر `Charset.forName("Cp858")`).

## الإصلاحات المطبقة على مشروع KorgSetReader-Android
1. **`LegacyPasswordExtractor.java` — تحويل مفاتيح الجدول الـ 105 من `String` إلى `char`:**
   كان `map.put("â", "A")` يسبب 105 أخطاء ترجمة لأن نوع الخريطة `Map<Character, String>`. تم تحويل جميع المفاتيح إلى `char` (`'â'` ... `'Ô'`) مع كتابة المحرف الخفي U+00AD (المدخل 55 -> `"2"`) بصيغة `'\u00AD'` لمنع تلفه بصرياً.
2. **`LegacyPasswordExtractor.java` — إصلاح محرف NUL:**
   تم تصحيح `encodedLine.indexOf('\\0', 20)` (خطأ `unclosed character literal`) إلى `encodedLine.indexOf('\0', 20)` مع الحفاظ التام على الخوارزمية الأصلية (قراءة 5 أسطر Cp858، استخراج السطر الثالث من الموضع 20 حتى NUL، إزالة `null` و`"darag"`).
3. **`MainActivity.java` — تقوية معالجة أخطاء SAF ودورة الحياة:**
   إضافة التقاط `SecurityException` و`IllegalArgumentException` و`OutOfMemoryError`، التحقق من `null` لنتائج `listFiles()` وأسماء الملفات، وفحص `isFinishing() || isDestroyed()` قبل تحديث الواجهة.
4. **`activity_main.xml` — عرض كلمات السر العربية بشكل صحيح:**
   تغيير `android:textDirection` لحقل كلمة السر إلى `firstStrong` لدعم العربية والإنجليزية والأرقام معاً.

## البناء إلى APK عبر Android Studio
1. فك ضغط المشروع وافتح المجلد في **Android Studio**.
2. انتظر مزامنة Gradle (يتطلب JDK 17 و Android SDK 35).
3. من القائمة: **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

## البناء السحابي بدون Android Studio (GitHub Actions)
1. ارفع محتوى هذا المجلد إلى مستودع GitHub.
2. افتح تبويب **Actions** وشغّل Workflow باسم **Build Debug APK**.
3. حمّل ملف `app-debug.apk` مباشرة من قسم Artifacts.


## V2 (branch `v2`)

- App version: `2.0.0`.
- Large-file handling now scans the input stream with bounded memory: it retains at most a 1 MiB header and a 2 KiB preview instead of loading the entire SET file into RAM.
- The original legacy password algorithm is preserved. Files with an unrecognized header are reported as unsupported rather than showing speculative password guesses.
- Modern/encrypted SET variants still require verified sample files and their known passwords before a compatible decoder can be implemented safely.

- The supplied repository sample begins with the binary signature `Music Studio music` and a `1.4.6` version field, so it is not the line-based legacy format. V2 now identifies this container instead of silently applying the old decoder. Some protected SET files use a PIN tied to the device ID; see the [official PIN explanation](https://www.sofeh.com/about-device-id-and-request-code/).


## ORG 24 SET structural parser (V2 integration)

- Added `OrgSetHeaderParser`, adapted from the MIT-licensed `ohsabry/parse-org-set` project.
- The Android parser reads the ORG 24 SET header as a stream, validates the version, handles the known sample-pool layout, locates the repeated version marker, and reports the instrument count and first-instrument offset.
- The app now tries this format-specific parser before the legacy line-based extractor. A recognized Music Studio file is no longer sent through the legacy password decoder.
- The parser produces a compact JSON fingerprint in memory. Exporting a standalone `.ksr` file and parsing individual instrument/sample records are subsequent steps.
- This is structural inspection, not password cracking or PIN derivation. The upstream project documents support for 1.10 and 1.2.x–1.4.x; the exact 1.4.6 sample still needs an end-to-end validation run.
- Attribution and MIT notice: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).


### Compact fingerprint export

After a Music Studio SET file is recognized, V2 enables **Export compact SET fingerprint (.ksr)**.
The user chooses where to save the small JSON-based `.ksr` sidecar. It contains only parsed
format metadata and explicitly records that no password was extracted. The source SET is not
modified or uploaded.

The parser accepts both documented 32-byte title variants (`Music Studio music` and `Music`)
and allows larger 1.4.x text fields. The exported `.ksr` also records the source file name,
size, and SHA-256 digest so two different SET files can be distinguished reliably. The digest
is calculated while streaming the original file and does not require loading it into memory.
Instrument/sample record extraction is still pending; the upstream format notes that some
bytes and the trailer remain undocumented. If a recognized Music Studio title has an unsupported
or malformed header, it is kept out of the legacy password extractor to avoid speculative results.
