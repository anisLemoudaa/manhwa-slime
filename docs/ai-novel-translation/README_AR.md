# ترجمة الروايات بالذكاء الاصطناعي

## مكونات الميزة

- عميل Android: `app/src/main/java/eu/kanade/tachiyomi/mslime/MslAiNovelTranslation.kt`
- Supabase Edge Function: `supabase/functions/ai-translate/index.ts`
- اختبار علامات الفقرات: `supabase/tests/marker-validation-smoke-test.js`

الترجمة منفصلة عن OCR/ML Kit الخاص بترجمة صور المانهوا. يرسل التطبيق طلباً مصادقاً عبر جلسة Supabase، ولا يحتوي APK على مفتاح مزود النموذج.

## عقد الطلب والاستجابة

يرسل التطبيق إلى `POST /functions/v1/ai-translate` الحقول `text`, `workKey`, `chapterKey`, `sourceLanguage`, `targetLanguage`, و`mode`. تعيد وظيفة Supabase استجابة يقرأ منها التطبيق `translatedText`.

تستدعي الوظيفة مزود الاستدلال بعنوان HTTPS، وترسل JSON يحوي `model`, `model_revision`, `source_language`, `target_language`, `mode`, `text`, `glossary`, `required_markers`, و`instructions`. يجب أن يعيد endpoint الخاص بالمزود JSON بحقل نصي `translated_text`. قد يتطلب endpoint الأصلي لمزود النموذج adapter يحول الطلب والاستجابة إلى هذا العقد.

يجب أن يحافظ النموذج على علامات الفقرات من نمط `[[[MSL_P000001]]]` مرة واحدة لكل فقرة وبالترتيب نفسه، من دون نص تمهيدي أو مقاطع فارغة. يرفض الخادم والعميل أي نتيجة تخالف ذلك، ولا يعرض التطبيق ترجمة جزئية عند فشل أي دفعة.

## إعداد أسرار الخادم

تُضبط الأسرار في بيئة Supabase Edge Function فقط، وليس في GitHub أو APK:

- `TRANSLATION_PROVIDER_URL`: عنوان HTTPS للـendpoint المتوافق مع عقد الطلب والاستجابة أعلاه.
- `TRANSLATION_PROVIDER_KEY`: مفتاح المصادقة الذي يتوقعه المزود.
- `TRANSLATION_MODEL_ID`: اختياري؛ الافتراضي `tencent/Hy-MT3-7B`.
- `TRANSLATION_MODEL_REVISION`: اختياري؛ الافتراضي `1`.

وجود اسم النموذج وحده لا يكفي لتشغيل الترجمة؛ يلزم endpoint صالح ومفتاحه. قد تختلف تكلفة الاستدلال أو الاستضافة بحسب المزود.

## المهلات والاختبار

مهلة قراءة طلب الترجمة في Android هي 60 ثانية لتتجاوز زمن استجابة المزود الذي قد يصل إلى 45 ثانية. تبقى المهلة الافتراضية 15 ثانية لبقية استدعاءات Supabase، مع حد آمن للمهلة الاختيارية بين ثانية واحدة و120 ثانية.

شغّل اختبار علامات الفقرات من جذر المستودع:

```sh
node supabase/tests/marker-validation-smoke-test.js
```

يغطي الاختبار الحالات السليمة، والعلامة المفقودة أو المكررة، والترتيب المعكوس، والمقطع الفارغ، والنص التمهيدي قبل أول علامة. نجاحه لا يغني عن بناء Android أو اختبار طلب مصادق فعلي إلى مزود متوافق.

## حالة النشر

وفق التحقق السابق في مشروع Supabase المرتبط، وظيفة `ai-translate` نشطة بالإصدار 2 مع `verify_jwt=true`. يتضمن هذا المستودع مصدر الوظيفة للاحتفاظ به ومراجعته؛ رفع الكود إلى GitHub لا ينشره تلقائياً إلى Supabase. لا تُعد نشر الوظيفة إلا عند قصد تحديث النسخة المستضافة.

قبل الإطلاق العام، أضف حدود استخدام أو quota/rate limiting، وراقب الأخطاء والتكلفة، واختبر فصلاً فعلياً مع مزود متوافق. لا تخفف `verify_jwt` ولا تضع مفتاح المزود في التطبيق.
