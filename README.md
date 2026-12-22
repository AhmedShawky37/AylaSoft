# Ayla Soft — تطبيق شبكة ظهر سند

تطبيق أندرويد يعرض صفحة الهوت سبوت الخاصة بشبكة **ظهر سند اللاسلكية** داخل التطبيق،
بأيقونة وشعار Ayla Soft، ويُبنى تلقائياً إلى ملف APK موقّع عبر GitHub Actions.

> الإصدار الحالي: **1.3** (`versionCode = 4`) — الحزمة: `com.aylasoft.hotspot` (ثابتة لا تتغير).

---

## كيف يعمل التطبيق (مهم)

صفحتك ليست صفحة HTML عادية، بل **قوالب MikroTik HotSpot**: تحتوي متغيّرات مثل
`$(link-login-only)` و`$(error)` و`$(remain-bytes-total)`، وتسجيل الدخول يتم عبر طلبات
إلى `/login?var=callBack` و`/status?var=callBack` على سيرفر الهوت سبوت.

لذلك لا يمكن تشغيل نسخة الملفات وحدها — يجب أن تُقدَّم من الراوتر. التطبيق يعمل هكذا:

1. يفتح صفحة الشبكة الحقيقية: `http://192.168.0.1/login` (نفس تصميمك ولوجوك وكل الوظائف).
2. إذا لم يستجب الراوتر (لا واي فاي / بعيد عن الشبكة) تظهر صفحة محلية بنفس هوية
   الشبكة: شرح الاتصال + زر إعادة المحاولة + جدول الأسعار + أرقام التواصل.
3. عند الاتصال بالواي فاي أثناء عرض صفحة الانقطاع، يحاول التطبيق فتح الصفحة تلقائياً.

> اشترط أن تكون ملفاتك مرفوعة فعلاً على الراوتر:
> **Files ← hotspot** في MikroTik، وأن `login.html` هو الذي يحوّل إلى `index.html`.

### تغيير عنوان الصفحة
القائمة ⋮ ← **«عنوان الهوت سبوت»** ← أدخل العنوان (مثلاً `http://192.168.0.1`).
يُحفظ العنوان ويُستخدم في المرات القادمة، وزر **«الافتراضي»** يعيد `192.168.0.1/login`.

> ابتداءً من 1.3: أيقونة القلم أُزيلت من الشريط العلوي؛ تعديل العنوان متاح من القائمة (⋮) فقط
> حتى لا يضغط عليه المشترك بالخطأ.

### إصلاح شاشة الحالة (رقم الكرت / المتبقي / الوقت / الاستهلاك)

كانت الخانات تظهر فارغة لسببين في حزمة الصفحة:

1. `index.html` يطلب `/status?var=callBack` ويتوقع **JSON**، لكن `status.html` يرد
   صفحة HTML → يفشل `JSON.parse` ولا تُعبّأ الخانات.
2. خانة «رقم الكرت» تنقصها `id="username"` فلا يمكن لأي كود تعبئتها.

**الحل داخل التطبيق:** يُحقن `assets/status_fix.js` في الصفحة بعد كل تحميل (بنفس أصل
`192.168.0.1`، بدون أي مشاكل CORS)، فيقرأ:

- `/mydata` → `$(remain-bytes-total),$(session-time-left)` للرصيد والوقت المتبقي.
- `/status` → اسم الكرت والاستهلاك (`Bytes up / down`).
- `/status?var=callBack` → JSON إن كانت النسخة على الراوتر مُصلحة.

ويوقف الاستعلام القديم الذي كان يفشل كل ثانية، ويحوّل الأرقام إلى صيغة عربية
(«6 جيجا»، «3 أيام و 4 ساعات»).

**اختياري — إصلاح النسخة التي يراها المتصفح أيضاً:** ارفع الملفين المُصلَحين من
المستودع إلى مجلد `hotspot` على الراوتر (عبر Winbox ← Files):

- `app/src/main/assets/www/status.html` (أُضيف له فرع JSON عندما `var=callBack`)
- `app/src/main/assets/www/index.html` (أُضيف `id="username"`)

> التطبيق يعمل بشكل صحيح حتى بدون رفع هذين الملفين.

### الشريط السفلي «تصميم : MikroTechnique»

النص يُكتب من داخل `js/main.min.js` عبر `document.write` مشفّر، ويظهر أسفل الصفحة
مع رابط تلغرام. التطبيق يحقن كودًا يستبدله بـ **«تصميم: Dr Ahmed Shawky»** فقط.
كما أُضيف إلى نهاية `main.min.js` بلوك ينسّق الرصيد والوقت المتبقي ويحدّثهما في نسخة
المتصفح (بنفس شكل التطبيق) دون الحاجة لأي تعديل في الـ APK.

ولإزالته من نسخة المتصفح أيضاً: ارفع الملف `app/src/main/assets/www/js/main.min.js`
إلى مجلد `hotspot/js` على الراوتر بدل الملف القديم.

### إخفاء زر «حمل التطبيق» داخل التطبيق
داخل التطبيق فقط يُحقن كود يخفي أي زر تحميل يشير إلى `mediafire.com` أو يحتوي على
`AylaSoft` (مع إخفاء الـ `div` الأب المباشر)، ويبقى الزر ظاهراً للمتصفحات العادية على
الراوتر. يوجد `MutationObserver` خفيف يعيد الإخفاء عند تحديث الصفحة دون إعادة تحميل.

---

## الجديد في الإصدار 1.3

| الميزة | التفاصيل |
|---|---|
| إشعار الدخول الذكي | يراقب اتصال الواي فاي (`NetworkCallback` عبر طلب خاص بالواي فاي + `JobScheduler`)، يتأكد أن البوابة تطابق عنوان الهوت سبوت، ثم من هوية الصفحة («Ayla Soft»)، ثم يطلب `generate_204` عبر شبكة الواي فاي نفسها مع `NET_CAPABILITY_CAPTIVE_PORTAL` كإشارة مساعدة؛ إن لم يعد 204 يظهر إشعار «شبكة ظهر سند اللاسلكية» / «أنت متصل بالشبكة — اضغط لتسجيل الدخول». مع منع التكرار 5 دقائق، وتعطيله من القائمة (⋮) ← «إشعار الدخول التلقائي» (مفعّل افتراضياً). |
| أذكار الصباح والمساء | صفحة محلية `assets/adhkar.html` (أوفلاين 100%) داخل `AdhkarActivity`: تبويبان، 16 ذكراً لكل تبويب (156 تكراراً)، عدّاد تنازلي بالضغط، اهتزاز خفيف اختياري، شريط تقدم، إعادة ضبط، وحفظ التقدم لليوم. |
| تذكير الأذكار | تذكير يومي اختياري **معطّل افتراضياً** (6:00 صباحاً و6:00 مساءً) عبر `AlarmManager.setInexactRepeating` (بدون صلاحية المنبّهات الدقيقة) مع إعادة الجدولة بعد إقلاع الجهاز. يُشغّل/يُوقف من صفحة الأذكار أو من القائمة (⋮) ← «تذكير يومي بالأذكار». |
| فحص التحديثات | عبر `version.json` في جذر المستودع: فحص تلقائي مرة كل 24 ساعة عند تأكيد الإنترنت الفعلي فقط وبصمت عند الخطأ، أو يدوياً من القائمة (⋮) ← «التحقق من التحديثات». |
| نافذة «حول التطبيق» | RTL كامل، رقم الدعم `01022434447` قابل للضغط (`ACTION_DIAL`)، وزر واتساب. |
| WebView والنظام | `setTextZoom(100)` لمنع تشوّه الصفحة مع الخط الكبير، ومعالجة `WindowInsets` لحماية السطر السفلي من شريط التنقل. |
| التوقيع الثابت | البناء أصبح **release** موقّعاً بمفتاحك عبر GitHub Secrets فقط (لا debug ولا رجوع تلقائي). |

---

## محتويات التطبيق

| العنصر | الوصف |
|---|---|
| الأيقونة | مبنية من `img/logo.png` الخاص بشبكتك (شعار الدرع) بصيغ mdpi → xxxhdpi + أيقونة تكيفية |
| شاشة البداية | شعار الشبكة على خلفية متدرجة (Android 12+) |
| الألوان | `#2B5876` / `#15213B` / `#00ACC1` — نفس ألوان صفحتك |
| صفحة الانقطاع | `assets/offline.html` (جدول الأسعار وأرقام التواصل كما هي) |
| صفحة الأذكار | `assets/adhkar.html` |
| مسح الكارت المحفوظ | القائمة ⋮ — لحذف الكارت والجلسة من الجهاز |
| مسح QR | يعمل داخل التطبيق بطلب إذن الكاميرا |
| التنزيلات | تُحفظ في مجلد Downloads |

### الصلاحيات المستخدمة
`INTERNET`، `ACCESS_NETWORK_STATE`، `CAMERA`، `POST_NOTIFICATIONS` (أندرويد 13+)،
`VIBRATE` (اهتزاز الأذكار)، `RECEIVE_BOOT_COMPLETED` (إعادة جدولة تذكير الأذكار/فحص الشبكة
بعد إعادة التشغيل).

### ملاحظة حول الإشعارات في الخلفية
- في أندرويد 13+ يطلب التطبيق صلاحية الإشعارات مرة واحدة بلطف. إن رفضتها لن تظهر
  الإشعارات حتى تفعّلها من إعدادات النظام.
- بعض الشركات (Samsung/Xiaomi/Huawei...) تؤخر الإشعارات في الخلفية. عند تفعيل
  «إشعار الدخول التلقائي» يظهر تلميح لفتح **إعدادات تحسين البطارية** واختيار
  «غير مقيّد» لضمان الظهور الفوري.
- تذكير الأذكار يعمل بـ `setInexactRepeating` فقد يتأخر بضع دقائق عن الساعة المحددة
  (وهذا مقصود لعدم الحاجة لصلاحية `SCHEDULE_EXACT_ALARM`).

---

## 1) التوقيع الرسمي الدائم (إلزامي الآن)

### لماذا كان التحديث يفشل سابقاً؟
كان الـ workflow يبني `app-debug.apk` بمفتاح debug مؤقت يتغيّر مع كل تشغيل على خادم
GitHub، فتختلف بصمة التوقيع ولا يقبل النظام التثبيت فوق النسخة القديمة. كما أن مجلد
المستودع **لا يحتوي أي ملف keystore** (تم التحقق: لا `*.jks` ولا `*.keystore` ولا `*.p12`
ولا `keystore.properties`، وهذه الأنواع مُستثناة في `.gitignore`).

### الحل:
1. الـ workflow يبني الآن **`assembleRelease`** فقط، ويفشل فوراً برسالة واضحة إذا كان أي
   سر من الأسرار الأربعة ناقصاً — ولا يعود لمفتاح debug أبداً. كما يرفض البناء إذا وُجد أي
   ملف مفتاح مرفوع إلى Git، ويتحقق من تطابق `versionCode`/`versionName` بين
   `app/build.gradle.kts` و`version.json` قبل البدء.
2. `app/build.gradle.kts` يقرأ التوقيع من متغيرات البيئة فقط (`KEYSTORE_PATH`،
   `KEYSTORE_PASSWORD`، `KEY_ALIAS`، `KEY_PASSWORD`) ولا توجد أي كلمات مرور في المشروع.
3. الناتج اسمه **`AylaSoft-v1.3.apk`** داخل Artifact باسم `AylaSoft-v1.3`.

### إنشاء المفتاح (مرة واحدة فقط)
إن لم يكن لديك JDK على جهازك، استخدم الـ workflow المرفق **`Generate release keystore (one-time)`**:

1. اجعل المستودع **Private** أولاً (مهم جداً).
2. من GitHub: **Actions ← Generate release keystore (one-time) ← Run workflow**.
3. حمّل الـ Artifact `AylaSoft-signing-keystore` (يتضمن `ayla-release.jks` و`KEYSTORE_BASE64.txt`
   و`secrets.txt` بكلمات المرور).
4. احفظها في مكان آمن جداً (لا ترفعها إلى Git). احذف الـ Artifact من GitHub بعد ذلك.

أو أنشئه محلياً إن توفّر JDK:

```bash
keytool -genkeypair -v -keystore ayla-release.jks -storetype PKCS12 -keyalg RSA -keysize 2048 \
        -validity 10000 -alias ayla -storepass كلمةالسر -keypass كلمةالسر \
        -dname "CN=Ayla Soft, O=Ayla Soft, C=EG"

# PowerShell لتحويله إلى Base64:
[Convert]::ToBase64String([IO.File]::ReadAllBytes("ayla-release.jks")) | Set-Clipboard
# Linux/macOS:
base64 -w0 ayla-release.jks | clip
```

### إضافة الأسرار الأربعة
**Settings ← Secrets and variables ← Actions ← New repository secret**:

| Secret | القيمة |
|---|---|
| `KEYSTORE_BASE64` | محتوى `ayla-release.jks` بترميز Base64 (سطر واحد بلا فواصل) |
| `KEYSTORE_PASSWORD` | كلمة سر المخزن |
| `KEY_ALIAS` | `ayla` |
| `KEY_PASSWORD` | كلمة سر المفتاح |

> ⚠️ **مهم جداً لمرة واحدة:** نسخة 1.2 الحالية المثبّتة على الهاتف موقّعة بمفتاح debug.
> أول تثبيت لنسخة **1.3 الموقّعة بالمفتاح الرسمي سيتطلب حذف التطبيق القديم مرة واحدة**،
> وبعدها ستُثبَّت كل التحديثات القادمة فوق بعضها بدون حذف طالما استمررت بنفس المفتاح.

> احتفظ بـ `ayla-release.jks` وكلمات المرور في مكان آمن؛ فقدانها يعني عدم إمكانية تحديث
> التطبيق لنفس الحزمة.

---

## 2) نظام التحقق من التحديثات (`version.json`)

يوجد في جذر المستودع ملف `version.json`:

```json
{
  "versionCode": 4,
  "versionName": "1.3",
  "apkUrl": "",
  "notes": "تحديث 1.3"
}
```

- التطبيق يقرأ هذا الملف من:
  `https://raw.githubusercontent.com/AhmedShawky37/AylaSoft/main/version.json`
  (المتغيّر `VERSION_JSON_URL` في `AylaConfig.java` — عدّله إن تغيّر المستودع).
- الفحص التلقائي: مرة كل 24 ساعة، وعند تأكيد الإنترنت الفعلي فقط، وأي خطأ يُتجاهل بصمت.
- الفحص اليدوي: القائمة (⋮) ← **«التحقق من التحديثات»**.
- لا يظهر التنبيه إلا إذا كان `versionCode` في الملف **أكبر** من `BuildConfig.VERSION_CODE`
  وكان `apkUrl` **غير فارغ**.

### ملء `apkUrl` عند نشر إصدار على GitHub Releases
الـ workflow يرفع الـ APK كـ **Artifact** وليس كـ Release تلقائياً. بعد انتهاء البناء:

1. نزّل `AylaSoft-v1.3.zip` من Artifacts واستخرج `AylaSoft-v1.3.apk`.
2. من GitHub: **Releases ← Draft a new release**:
   - Tag: `v1.3`
   - Title: `AylaSoft v1.3`
   - ارفع الملف `AylaSoft-v1.3.apk` في قسم Attach binaries.
   - Publish release.
3. عدّل `version.json` وضع رابط التحميل المباشر:
   ```json
   "apkUrl": "https://github.com/AhmedShawky37/AylaSoft/releases/download/v1.3/AylaSoft-v1.3.apk"
   ```
   ثم Commit + Push.
4. زر «تحميل التحديث» في التطبيق يفتح هذا الرابط في المتصفح لتنزيل الـ APK.

> إن تركت `apkUrl` فارغاً فلن يظهر أي تنبيه للمستخدمين (وهذا مقصود حتى تجهز الرابط).

---

## 3) خطوات إصدار أي تحديث مستقبلي

1. عدّل الكود.
2. ارفع `versionCode` بمقدار 1 و`versionName` في `app/build.gradle.kts`
   (مثلاً `5` و`"1.4"`).
3. حدّث `version.json` بنفس `versionCode` و`versionName` وضع `apkUrl` رابط الإصدار الجديد
   (يمكن تركه فارغاً حتى تنشر الـ Release ثم تحدّثه).
4. Commit + Push.
5. **Actions** ← انتظر **Build APK** ← Artifacts ← `AylaSoft-v1.4.zip` ← `AylaSoft-v1.4.apk`.
6. (اختياري لكن مطلوب لفحص التحديث التلقائي) أنشئ GitHub Release جديداً وارفع الـ APK فيه.
7. ثبّت الـ APK فوق النسخة القديمة — سيُقبل التحديث لأن المفتاح ثابت.

> لا تغيّر `applicationId` (`com.aylasoft.hotspot`) ولا مفتاح التوقيع وإلا اضطررت لحذف
> التطبيق وتثبيته من جديد.

---

## 4) تخصيص سريع

| ما تريد تغييره | المكان |
|---|---|
| اسم التطبيق | `res/values/strings.xml` → `app_name` |
| عنوان الهوت سبوت الافتراضي | `AylaConfig.java` → `DEFAULT_PORTAL` |
| رابط `version.json` | `AylaConfig.java` → `VERSION_JSON_URL` |
| رقم الدعم / واتساب | `AylaConfig.java` → `SUPPORT_PHONE` / `WHATSAPP_URL` |
| معرّف الحزمة | `app/build.gradle.kts` → `namespace` + `applicationId` |
| رقم الإصدار | `app/build.gradle.kts` → `versionCode` / `versionName` + `version.json` |
| الأيقونة | `res/mipmap-*/ic_launcher.png` + `res/drawable-nodpi/ic_launcher_foreground.png` |
| أرقام التواصل والأسعار | `assets/offline.html` |
| نصوص الأذكار والعدد | `assets/adhkar.html` (مصفوفة `DATA`) |
| مواعيد تذكير الأذكار | `AdhkarReminder.java` → `MORNING_HOUR` / `EVENING_HOUR` |
| نافذة «حول التطبيق» | `res/layout/dialog_about.xml` + `MainActivity.showAboutDialog` |

بعد تغيير `applicationId` احذف النسخة القديمة من الهاتف قبل تثبيت الجديدة.

---

## 5) البناء محلياً (بديل)

المتطلبات: JDK 17 + Android SDK (أو Android Studio).

```bash
# تصدير متغيرات التوقيع (Windows PowerShell):
$env:KEYSTORE_PATH = "C:\path\ayla-release.jks"
$env:KEYSTORE_PASSWORD = "..."
$env:KEY_ALIAS = "ayla"
$env:KEY_PASSWORD = "..."

gradlew.bat assembleRelease      # Windows
./gradlew assembleRelease        # Linux / macOS
```

الناتج: `app/build/outputs/apk/release/app-release.apk`

بدون متغيرات التوقيع سيكون الناتج غير موقّع (`app-release-unsigned.apk`) ولن يكمله
الـ workflow السحابي أصلاً.

---

## 6) ملاحظات تقنية

* `usesCleartextTraffic="true"` مطلوب لأن الهوت سبوت يعمل على `http://192.168.0.1`.
* تسجيل الدخول وحالة الباقة والأخطاء كلها تأتي من الراوتر — التطبيق لا يعيد تنفيذها.
* الكارت المحفوظ يُخزَّن في `localStorage` الخاص بأصل `192.168.0.1`، ويُستعاد تلقائياً
  عند فتح التطبيق مرة أخرى (نفس سلوك الصفحة في المتصفح).
* زر الرجوع يتنقل داخل الصفحة أولاً ثم يغلق التطبيق.
* فحص إشعار الدخول ينفّذ طلبات HTTP عبر `network.openConnection(url)` على شبكة الواي فاي
  نفسها (وليس بيانات الهاتف)، بمهلة 3 ثوانٍ لكل طلب.
* `JobScheduler` (`LoginCheckJobService`) ينفّذ فحصاً دورياً كل 30 دقيقة ويُعاد جدولته بعد
  إعادة التشغيل (`setPersisted(true)` + `RECEIVE_BOOT_COMPLETED`)، ويُطلق فحصاً فورياً عند
  تغيّر شبكة الواي فاي عبر `NetworkCallback` في `NetworkMonitorService`.
* ملاحظة API: `JobInfo` لا يوفّر `NETWORK_TYPE_CONNECTED` (المتاح: `ANY` / `UNMETERED` /
  `NOT_ROAMING` / `CELLULAR` / `METERED` / `NONE`)، لذلك يُستخدم `NETWORK_TYPE_ANY` ثم
  يتحقق `LoginNotifier` بنفسه أن الاتصال عبر الواي فاي فقط وأن البوابة هي شبكة ظهر سند.
* المشروع بلغة **Java** فقط ولا يستخدم أي مكتبات خارجية (فقط WebView النظام و JobScheduler
  و AlarmManager و NetworkCallback)، ومتوافق مع AGP 8.5.2 و JDK 17 و compileSdk 34.
