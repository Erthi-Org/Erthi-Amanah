# دليل وصيتي | Wasiyyati guide

## التثبيت والاستخدام

- **التثبيت.** يتطلب التطبيق Android 8.0 أو أحدث. احصل على ملف الاختبار من CI وافحص SHA-256 وشهادة التوقيع في الحزمة. تستخدم نسخة الاختبار معرف `com.erthi.amanah.debug`، ومعرف التطبيق الأساسي `com.erthi.amanah`. يتطلب استبدال تثبيت قائم تطابق المعرّف والتوقيع. احتفظ بنسخة مشفرة قبل تجربة الترقية. [بوابات القبول](RELEASE_GATES.md)
- **الوصايا.** افتح شاشة الوصية، واكتب النص واحفظه كمسودة. افتح زر التعديل في قائمة الوصايا لاستكمالها وابحث بالعنوان أو النص. يسجل التطبيق تاريخ الإنشاء والتعديل. يحتاج الأثر القانوني أو الشرعي للوصية إلى مراجعة محلية مؤهلة.
- **التسجيل والمرفقات.** أذن للميكروفون أو الكاميرا عند استخدام التسجيل. يفتح التطبيق المرفقات عبر منتقي Android. يمكّنك من معاينة الصور المدعومة بعد فك التشفير. سجل صوتًا اصطناعيًا فقط في نسخة الاختبار. [قبول الوسائط](RELEASE_GATES.md)
- **الخزنة.** اختر فئة للسجل وأدخل البيانات أو استخدم مولد كلمة المرور. ابحث باسم الخدمة. اختر إظهار كلمة المرور للوصول إلى خيار النسخ المؤقت. عند السماح بالوصول إلى الحافظة، يحاول التطبيق مسح نسخته بعد 30 ثانية. من الإعدادات، استخدم PIN الحالي لتغيير الرمز.
- **المستفيدون.** أضف جهة اتصال أو عدّل اسمها وبيانات الاتصال. تفضيلات الوصول الحالية محفوظة محليًا. تتطلب الإتاحة بعد الوفاة اعتمادًا مستقلًا. [نموذج التفويض](ACCEPTANCE.md)
- **النسخ الاحتياطي والاستعادة.** اختر نسخة مرتبطة بالجهاز للاستعادة بالمفتاح الأصلي، أو نسخة محمولة بعبارة مرور مستقلة. احفظ العبارة منفصلة عن الأرشيف. راجع بياناتك الحالية قبل استعادة نسخة تحل محلها. إذا كانت النسخة القديمة تتطلب مفتاح الجهاز الأصلي، افتحها هناك ثم أعد التصدير. [الصيغ](BACKUP-FORMAT.md)
- **التخزين السحابي.** يعتمد منتقي Android على مزودي المستندات المثبتين وصلاحيات الحساب. التكامل المباشر مع Google Drive غير مفعّل في مرشح 1.0. احتفظ بالتثبيت السابق إذا كانت نسختك الوحيدة في مجلد Drive الخاص بالتطبيق. صلاحية المزود والحدود والحذف تُدار لدى المزود المختار. [حالة مزودي التخزين](CLOUD-PROVIDERS.md)
- **إمكانية الوصول.** استخدم لغة الجهاز أو منتقي اللغة، وكبّر الخط من إعدادات Android. اختر إظهار كلمة المرور داخل الخزنة عند الحاجة إلى قراءتها. تعتمد نتائج القبول لـTalkBack وSwitch Access ولوحة المفاتيح على الاختبارات البشرية. [خطة الاختبار](ACCEPTANCE.md)
- **حل المشكلات.** عند فقد صلاحية فتح الأرشيف، اختر الملف ثانية من منتقي Android. وفر مساحة في الجهاز ووجهة التصدير ثم أعد المحاولة. عند ظهور استعادة معلقة، أبقِ الملفات كما هي وأعد فتح التطبيق ليعمل التعافي. راجع حدود الاستعادة قبل حذف التطبيق أو إزالة ملف العمل. [الخصوصية](../PRIVACY.md)

## Installation and operation

- **Install and upgrade.** Use Android 8.0 or later. Download the test artifact and verify the package SHA-256 and signing certificate against its provenance. The Debug package is `com.erthi.amanah.debug` and the base package is `com.erthi.amanah`. An in-place replacement requires the matching package and signer. Keep an encrypted backup before testing an upgrade. [Release gates](RELEASE_GATES.md)
- **Wills.** Open the wills screen, enter text, and save a draft. Use Edit on a saved record and search by title or body. Wills store creation and modification times. Legal and religious requirements depend on jurisdiction and circumstance. Obtain local qualified review for formal use.
- **Recording and attachments.** Grant microphone or camera access when recording. The Android picker imports supported attachments and the app opens supported image previews after authentication. Use synthetic recordings in the Debug test candidate. [Media tests](RELEASE_GATES.md)
- **Vault.** Choose a category and enter a credential or generate a password. Search by service name. Reveal a password to copy it to the marked-sensitive Android clipboard. When Android permits access, the app attempts to remove that entry after 30 seconds. Change PIN in Settings with the current PIN.
- **Beneficiaries.** Add or edit a contact and their contact details. Existing will selections are local preferences. Posthumous disclosure requires separate approval. [Approval proposal](ACCEPTANCE.md)
- **Backup and restore.** Choose a same-device archive for the original device key or a portable archive with a separate passphrase. Store the passphrase apart from the archive. Confirm the selected archive before replacing live records. For old device-key-dependent exports, return to the original device and make a fresh portable backup if the original key is still usable. [Backup formats](BACKUP-FORMAT.md)
- **Cloud providers.** Android's picker displays compatible installed document providers. Availability depends on the provider and account. Direct Google Drive is disabled in the 1.0 candidate. Retain the previous installation if its private Drive archive is your only backup. Check provider revocation and destination availability if an operation fails. [Provider status](CLOUD-PROVIDERS.md)
- **Accessibility.** Use the in-app language picker and Android font scaling. Password content remains masked until you choose to show it. The acceptance packet covers pending TalkBack, Switch Access, keyboard, contrast and large-text tests. [Device plan](ACCEPTANCE.md)
- **Troubleshooting.** Re-select a rejected URI in the Android picker and check available space on both device and destination. Reopen the app for a pending restore to trigger recovery. Consult the backup format guide before clearing data, uninstalling or removing a work profile. [Privacy draft](../PRIVACY.md)

## التطوير | Development

Use JDK 17, Android SDK 35 and the checked-in Gradle wrapper. Run `./gradlew testDebugUnitTest assembleDebug lintDebug` and `./gradlew connectedDebugAndroidTest` with a connected emulator. Use Android 26 and 35 installation evidence, synthetic data and the recorded app packages. The checked-in Room migration routes 1→2, 1→3 and 2→3 are independent of APK versionCode. [Testing](../TESTING.md) · [Architecture](../ARCHITECTURE.md) · [Security](../SECURITY.md) · [Performance](PERFORMANCE.md)

**استبدال مرفق | Replace an attachment.** اختر رمز المرفق في بطاقة المستند ثم اختر الملف الجديد. يبقى المستند الحالي متاحًا عند إلغاء الاختيار أو فشل قراءة الملف الجديد. Use the attachment action on the document card to select a replacement. The app checks the encrypted write before changing the record. A cancelled or failed selection keeps the original.

**حذف وصية | Delete a will.** يؤكد المستخدم حذف الوصية قبل تنفيذ العملية. تبقى ملفات التسجيل المشتركة متاحة ما دامت وصية أخرى تشير إليها. Deleting a will asks for confirmation. An attached recording stays available while another will references it.
