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
