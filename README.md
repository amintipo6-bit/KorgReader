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
- GitHub Actions runs the unit tests before building the debug APK.
- Modern/encrypted SET variants still require verified sample files and their known passwords before a compatible decoder can be implemented safely.

- The supplied repository sample begins with the binary signature `Music Studio music` and a `1.4.6` version field, so it is not the line-based legacy format. V2 now identifies this container instead of silently applying the old decoder. Some protected SET files use a PIN tied to the device ID; see the [official PIN explanation](https://www.sofeh.com/about-device-id-and-request-code/).
