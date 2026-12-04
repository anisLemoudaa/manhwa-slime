# حزمة إضافة ترجمة AI للروايات

## الملف
`app/src/main/java/eu/kanade/tachiyomi/mslime/MslAiNovelTranslation.kt`

هذا الملف يضيف عميل الترجمة فقط. لا يستبدل OCR/ML Kit الخاص بترجمة صور المانهوا، ولا يغير شاشة القارئ تلقائياً.

## المتطلبات
- وجود `MslSupabase.token(context): String?`.
- وجود `MslSupabase.call(method, path, body, token): Pair<Int, String>`.
- وجود Jsoup وKotlin Coroutines ضمن اعتماديات التطبيق.
- أن تعيد Edge Function استجابة JSON تحتوي `translatedText`.

## دمجه في NovelSectionScreen.kt
تم ربط العميل في شاشة قارئ الرواية: يحتفظ بحالة الترجمة للفصل الحالي، ويمسحها عند الانتقال لفصل آخر، ويضيف زرًا للتبديل بين النص الأصلي والمترجم.
يعتمد تشغيل الميزة على وجود Edge Function باسم `ai-translate` وإعداد أسرار مزود الترجمة على الخادم.
للتوسعة، يستدعي القارئ:
`MslAiNovelTranslation.translateHtml(context, sourceId, novelPath, chapter.path, sourceLanguage, html)`
على coroutine scope الخاص بالشاشة. عند الفشل تُعرض رسالة Snackbar، ولا تُعرض ترجمة جزئية إذا فشل أي batch.

## عقد الخادم
الطلب: `text`, `workKey`, `chapterKey`, `sourceLanguage`, `targetLanguage`, `mode`.
الاستجابة: `translatedText`.
يجب على النموذج الحفاظ على علامات الفقرات مثل `[[[MSL_P000001]]]` بنفس الترتيب تماماً. العميل يرفض النتيجة إذا حُذفت العلامات أو تكررت أو تغير ترتيبها.

## ملاحظة تشغيل
وجود نموذج مفتوح لا يجعل الاستدلال السحابي مجانياً. يلزم إعداد:
`TRANSLATION_PROVIDER_URL`, `TRANSLATION_PROVIDER_KEY`, `TRANSLATION_MODEL_ID`, `TRANSLATION_MODEL_REVISION`
في أسرار الخادم فقط، وليس داخل APK.
