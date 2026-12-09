# مستودعات الروايات الخارجية

أُضيفت الروابط التالية إلى قائمة المستودعات الخارجية في واجهة إضافة مصادر الروايات:

| المستودع | الرابط المعتمد | الصيغة |
|---|---|---|
| Shosetsu Extensions | https://gitlab.com/shosetsuorg/extensions/-/raw/dev/ | Shosetsu LuaScript، ويكون الفهرس في `/index.json` |
| NovelSourcery | https://raw.githubusercontent.com/NovelSourcery/extensions/repo/index.pb | فهرس Protobuf لإضافات Tsundoku المترجمة |
| IReader Extensions | https://raw.githubusercontent.com/IReaderorg/IReader-extensions/repov2/index.min.json | فهرس إضافات IReader الأصلية |

## التوافق

هذه المستودعات لا تستخدم تنسيق فهرس LNReader JSON ولا واجهة إضافات LNReader JavaScript التي يشغلها `NovelSourceManager` حاليًا. لذلك تُعرض في قسم منفصل مع بيان صيغتها، ولا تُمرر إلى محلل LNReader أو إلى مثبت الإضافات الحالي. عند محاولة تحميل أحدها يدويًا، يعرض التطبيق رسالة توضح عدم توافق الصيغة بدل خطأ JSON مبهم.

- Shosetsu يعرّف مستودعات `index.json` ويعرض إضافات من نوع `LuaScript`.
- NovelSourcery يصف مستودعه بأنه إضافات روايات مترجمة بصيغة Tsundoku.
- IReader يوثق عنوان المستودع الرسمي بالمسار `repov2/index.min.json`. أزيل الجزء `refs/heads/` من الرابط الذي أرسله المستخدم لأن عنوان الفرع في رابط raw الرسمي هو `repov2` مباشرة.

## ملاحظة

إضافة الروابط إلى القائمة لا تعني أن إضافاتها أصبحت قابلة للتشغيل. يتطلب ذلك تنفيذ محرك توافق مستقل لكل صيغة أو محولات موثقة وآمنة.
