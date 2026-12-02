# Ayla Soft — تطبيق شبكة ظهر سند

تطبيق أندرويد يعرض صفحة الهوت سبوت الخاصة بشبكة **ظهر سند اللاسلكية** داخل التطبيق،
بأيقونة وشعار Ayla Soft، ويُبنى تلقائياً إلى ملف APK عبر GitHub Actions.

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

ولإزالته من نسخة المتصفح أيضاً: ارفع الملف `app/src/main/assets/www/js/main.min.js`
(تم حذف سطر `document.write` منه فقط، وباقي الكود كما هو ومُتحقَّق من صحته) إلى مجلد
`hotspot` على الراوتر بدل الملف القديم.

---

## محتويات التطبيق

| العنصر | الوصف |
|---|---|
| الأيقونة | مبنية من `img/logo.png` الخاص بشبكتك (شعار الدرع) بصيغ mdpi → xxxhdpi + أيقونة تكيفية |
| شاشة البداية | شعار الشبكة على خلفية متدرجة (Android 12+) |
| الألوان | `#2B5876` / `#15213B` / `#00ACC1` — نفس ألوان صفحتك |
| صفحة الانقطاع | `assets/offline.html` |
| نسخة صفحتك | محفوظة في `assets/www/` كمرجع/تغليف للتصميم |
| مسح الكارت المحفوظ | القائمة ⋮ — لحذف الكارت والجلسة من الجهاز |
| مسح QR | يعمل داخل التطبيق بطلب إذن الكاميرا |
| التنزيلات | تُحفظ في مجلد Downloads |

---

## 1) ابنِ ملف APK عبر GitHub

جهازك لا يحتوي Git ولا Java، والبناء يتم سحابياً، لذا الأسهل:

### باستخدام GitHub Desktop (بدون أوامر)
1. نزّل [GitHub Desktop](https://desktop.github.com) وسجّل الدخول.
2. **File ← Add local repository** واختر مجلد المشروع هذا.
3. إن ظهرت رسالة أنه ليس مستودعاً اضغط **create a repository** ثم **Publish repository**
   (اختر Private إن أردت).
4. من موقع GitHub: تبويب **Actions** ← تشغيل **Build APK** ← انتظر ٢–٤ دقائق.
5. من **Artifacts** نزّل:

```
AylaSoft-debug-apk.zip  →  app-debug.apk
```

6. انقل الملف للهاتف وثبّته (اسمح بالتثبيت من مصادر غير معروفة).

### أو باستخدام Git CLI
```bash
git init
git add .
git commit -m "Ayla Soft hotspot app"
git branch -M main
git remote add origin https://github.com/<USERNAME>/<REPO>.git
git push -u origin main
```

---

## 2) توقيع إصدار رسمي (اختياري)

حتى تستطيع تحديث التطبيق مستقبلاً دون حذفه، أنشئ مفتاحاً خاصاً بك:

```bash
keytool -genkeypair -v -keystore ayla-release.jks -keyalg RSA -keysize 2048 \
        -validity 10000 -alias ayla -storepass كلمةالسر -keypass كلمةالسر \
        -dname "CN=Ayla Soft, O=Ayla, C=EG"
```

حوّله إلى Base64:
* PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("ayla-release.jks")) | Set-Clipboard`
* Linux/macOS: `base64 -w0 ayla-release.jks | clip`

أضف الأسرار في **Settings ← Secrets and variables ← Actions**:

| Secret | القيمة |
|---|---|
| `KEYSTORE_BASE64` | محتوى الملف بترميز Base64 |
| `KEYSTORE_PASSWORD` | كلمة سر المخزن |
| `KEY_ALIAS` | `ayla` |
| `KEY_PASSWORD` | كلمة سر المفتاح |

سيُنتج البناء بعدها `AylaSoft-release-apk` موقّعاً بمفتاحك.

> احتفظ بـ `ayla-release.jks` في مكان آمن؛ فقدانه يمنع تحديث التطبيق لنفس الحزمة.

---

## 3) تخصيص سريع

| ما تريد تغييره | المكان |
|---|---|
| اسم التطبيق | `res/values/strings.xml` → `app_name` |
| عنوان الهوت سبوت الافتراضي | `MainActivity.java` → `DEFAULT_PORTAL` |
| معرّف الحزمة | `app/build.gradle.kts` → `namespace` + `applicationId` |
| رقم الإصدار | `app/build.gradle.kts` → `versionCode` / `versionName` |
| الأيقونة | `res/mipmap-*/ic_launcher.png` + `res/drawable-nodpi/ic_launcher_foreground.png` |
| أرقام التواصل والأسعار | `assets/offline.html` |
| رقم الدعم في «حول التطبيق» | `MainActivity.java` → `showAboutDialog` |

بعد تغيير `applicationId` احذف النسخة القديمة من الهاتف قبل تثبيت الجديدة.

---

## 4) البناء محلياً (بديل)

المتطلبات: JDK 17 + Android SDK (أو Android Studio).

```bash
gradlew.bat assembleDebug      # Windows
./gradlew assembleDebug        # Linux / macOS
```

الناتج: `app/build/outputs/apk/debug/app-debug.apk`

---

## 5) ملاحظات تقنية

* `usesCleartextTraffic="true"` مطلوب لأن الهوت سبوت يعمل على `http://192.168.0.1`.
* تسجيل الدخول وحالة الباقة والأخطاء كلها تأتي من الراوتر — التطبيق لا يعيد تنفيذها.
* الكارت المحفوظ يُخزَّن في `localStorage` الخاص بأصل `192.168.0.1`، ويُستعاد تلقائياً
  عند فتح التطبيق مرة أخرى (نفس سلوك الصفحة في المتصفح).
* زر الرجوع يتنقل داخل الصفحة أولاً ثم يغلق التطبيق.
* إذا أردت أن يعمل التطبيق على أكثر من شبكة، غيّر العنوان من القائمة لكل شبكة.
