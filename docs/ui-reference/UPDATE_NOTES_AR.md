# Manhwa Slime — UI update integration notes

## Visual references
- `manhwa_slime_all_screens.html`: approved multi-screen visual reference, including Home, Best Readers, wallet, reading, library, sources, novels, downloads, settings, shop, help, and other screens.
- `manhwa_slime_profile_redesign_v2.html`: approved profile visual reference.

These HTML files are design references only. The Android UI is implemented in Kotlin/Jetpack Compose in the existing application modules; the HTML is not loaded as a WebView.

## Changes in this update
- Kept the existing Home dashboard Best Readers preview and navigation to the full leaderboard screen.
- Removed the Google Play coin-pack purchase UI and the Play Billing client implementation.
- Removed the client-side Play purchase verification path and disabled the purchase BuildConfig switch.
- The wallet's “إضافة عملات” action now opens an ad-reward-only flow.
- The ad reward remains server-authoritative: the app only polls reward status; coins are credited by the signed Unity Ads server-to-server callback.
- Removed daily-login and reading-task coin-claim UI from the Home dashboard.
- Removed coin-prize and award-history panels from the Best Readers screen so the leaderboard is a reading-rank display, not an alternate coin-earning route.
- Preserved the existing bottom navigation and existing manga/novel separation.

## Verification
- Static source checks confirmed the wallet still uses `MslAds.showRewardedWhenReady`.
- No remaining app-source references to `MslPlayBilling`, `verifyPlayPurchase`, or coin-pack UI.
- The Gradle compile task could not be completed in this environment because Gradle 9.8.0 was not cached and `services.gradle.org` could not be resolved (`UnknownHostException`). This is an environment/network limitation, not a successful build result.
- A new ads-only Supabase migration and retired Play purchase Edge Function are included in this source package; they are not active in production until explicitly deployed.

## Follow-up UI implementation
- Updated the active self-profile screen in `MslUnifiedProfile.kt` (the composable actually opened by `ProfileTab`) rather than the legacy profile composable.
- Added the profile-page heading and an enhanced cover treatment with the reference's restrained lime glow and orbit lines. User-selected cover images remain supported.
- Added a real recent-reading preview using the app's manga history state and `NovelHistoryStore`; it shows up to three most recent entries and opens the existing reading-history destination. No sample usernames, counts, titles, or reading times from the HTML mockup are injected.
- Completed the previously inert profile overflow menu and added visible account/settings rows. The rows open the existing account and reader-settings dialogs or navigate to the existing history and app-settings tabs.
- Existing profile editing, avatar/cover upload, follower/following lists, social tabs, favorites, comments, rank data, shop, achievements, VIP, and reader discovery remain connected to their existing implementations.

## Follow-up verification
- Source-level checks confirm balanced Kotlin delimiters and no patch whitespace errors in the edited source.
- A fresh Gradle compile was attempted again, but the wrapper could not download Gradle 9.8.0 because `services.gradle.org` is not resolvable in this environment (`UnknownHostException`). Compilation and APK generation therefore remain unverified.

## Follow-up: ads-only currency policy
- Added `supabase/migrations/20261202090000_ads_only_coin_earning.sql` to disable Play coin purchases, daily-login coin claims, welcome-bonus grants, and reading-task coin claims.
- Disabled the temporary new-account welcome trigger and set reading coin-task definitions inactive. The Best Readers scoring sessions remain enabled; their begin/complete RPCs were intentionally preserved.
- Zeroed future Best Readers coin-prize rules and added a database constraint that prevents non-zero coin prizes from being saved again. VIP-day prizes remain configurable.
- Uncredited competition coin awards are cleared, while awards with an existing matching ledger transaction are preserved as historical records.
- Replaced `verify-play-purchase` with a `410 Gone` response so it can no longer verify or grant a purchase. The Android admin prize editor no longer exposes a coin amount and always submits `p_coin_reward = 0`.
- Existing wallet balances and transaction rows are not deleted or rewritten. The transaction history labels distinguish older non-ad reward entries from currently available earning methods.
- The signed Unity rewarded-ad S2S grant remains unchanged. Download refunds remain enabled because they reverse a prior debit rather than provide an earning route.

### Required production rollout
The Supabase migration and Edge Function file are source changes only until deployed. Apply the migration with `supabase db push`, then deploy the retired endpoint with `supabase functions deploy verify-play-purchase`. Do not remove or replace `unity-ads-s2s`; it is the supported ad-reward path. Verify the migration and deployment in the target Supabase project before releasing the Android update.

## Remaining verification limits
- The Supabase migration has been reviewed statically but has not been applied to a live database in this environment.
- The retired Play verification Edge Function has not been deployed to Supabase from this environment.
- The Android Gradle compile remains unverified: the wrapper requires Gradle 9.8.0, which is not cached locally, and the environment cannot resolve `services.gradle.org`.


## دمج بصري إضافي للشاشات (جولة ديسمبر 2026)

- توحيد خلفيات Material 3 والأسطح والحدود واللون الليموني مع مرجع Manhwa Slime، مع إبقاء مخطط الألوان الفاتح مستقلاً.
- إضافة مقدمة الصفحة وبطاقات إحصاءات ديناميكية إلى الرئيسية، كتالوج المانهوا، المكتبة، التنزيلات، التحديثات، سجل القراءة، البحث، الإشعارات، إدارة المصادر، المحفظة، المتجر، أفضل القراء، الإنجازات، الإعدادات، المساعدة، والروايات المحمّلة.
- تحديث واجهة قسم الروايات وصفحة روايات المجتمع وبطاقات متجر العناصر والمحفظة لتتبع أسطح المرجع وتدرجاته.
- الحفاظ على مصدر بيانات كل شاشة وإجراءاتها الأصلية؛ لا توجد عناوين أو أرقام أعمال تجريبية أضيفت إلى واجهات الإنتاج.
- صفحة تفاصيل المانهوا وقائمة الفصول والقارئ الأصلي تحتفظ بمحرك Mihon القائم، مع ألوان المرجع ومكوّنات تفاصيل العمل والفصول المطبقة مسبقاً. شاشة قراءة الصور تبقى شاشة قراءة غامرة، ولا تستبدل بواجهة عرض HTML ساكنة.
- لا يعني هذا التطابق البكسلي مع HTML على جميع أحجام الأجهزة؛ إنه دمج بصري فعلي داخل مكونات Compose مع الاحتفاظ بسلوك التطبيق الحالي.

## تدقيق وظيفي — متابعة الجولة
- إصلاح أزرار تعديل الرواية وإضافة فصل في `CommunityNovelOpenScreen` عند فتح الرواية من المكتبة أو المفضلة، وربطها بمحررات الرواية والفصل القائمة مع تحديث التفاصيل بعد الحفظ.
- تحميل حالة متابعة المؤلف من الخادم، وعدم تغيير حالة الزر محلياً عند فشل الطلب؛ مع تسجيل الدخول للحسابات الضيفة وإعادة التحقق عند تعذر جلب الحالة، وتحديثها عند عودة التطبيق من تدفق تسجيل الدخول.
- تعطيل زر بدء القراءة عندما لا يوجد فصل منشور، وإزالة callback افتراضي فارغ لتعديل الفصل حتى تمرر الشاشات المستدعية إجراءً صريحاً.
- إضافة إعادة محاولة لفشل تحميل تفاصيل الرواية، وسجل معاملات المحفظة، وحالة عضوية VIP.
- تمييز إشعارات النظام الشخصية عن الإعلانات العامة: مزامنة `read_at` للشخصية فقط، وعدم تعديل حالة الإعلان العام لجميع المستخدمين.
- التحقق من `actor_id` قبل فتح ملف صاحب المتابعة، بما في ذلك رفض القيمة النصية `null`.
- إزالة النص الذي يعد بمكافأة تسجيل 500 عملة؛ نافذة الترحيب توضح الآن أن العملات تُكتسب من إعلان المكافأة بعد تأكيد الخادم.
- هذه الجولة تدقيق على مستوى المصدر وربط Compose؛ اختبار الوحدة والبناء وAPK لا تزال غير مؤكدة لتعذر تنزيل Gradle 9.8.0 من `services.gradle.org`.
