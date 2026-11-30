# تكمّل المشروع على جهاز تاني مع Claude Code

## 1. البرامج اللي تنزّلها مرة واحدة
- **Git**: https://git-scm.com (بيجي معاه Git Bash).
- **Android Studio**: https://developer.android.com/studio. افتحه مرة واحدة عشان ينزّل Android SDK 35، وهو كمان فيه Java جاهزة.
- **Claude Code**: من تطبيق Claude على الكمبيوتر (تاب Code)، أو من الترمنال.

## 2. فك الملفات
1. فك `ProtonDirectDrive-project.zip` في **مسار قصير**، مثلاً `C:\dev\Sagadrive`. المسارات الطويلة بتعمل مشاكل على ويندوز.
2. فك `ProtonDirectDrive-signing.zip` **جوه نفس الفولدر**، يعني يبقى عندك `C:\dev\Sagadrive\signing\`.
   - فيه مفتاح التوقيع. **من غيره مش هتقدر تسطّب التحديثات فوق النسخة اللي على الموبايل.**
   - ماتشاركوش مع حد، وماترفعوش على GitHub. هو متسجّل في `.gitignore` أصلاً.

## 3. ملف الإعدادات المحلي
اعمل ملف `C:\dev\Sagadrive\android\local.properties` وحط فيه مكان الـ SDK على الجهاز الجديد:
```
sdk.dir=C\:\\Users\\اسمك\\AppData\\Local\\Android\\Sdk
MAPS_API_KEY=
```
(لو فتحت فولدر `android` في Android Studio مرة، هو بيعمل الملف ده لوحده.)

## 4. افتح المشروع في Claude Code
- من تطبيق Claude: تاب **Code** ← اختار الفولدر `C:\dev\Sagadrive`.
- أو من الترمنال:
```
cd C:\dev\Sagadrive
claude
```
Claude Code بيقرا ملف `CLAUDE.md` لوحده أول ما يفتح. الملف ده فيه كل اللي اتعمل: بروتوكول شاشة الساجا، المشاكل اللي اتحلّت، قرارات التصميم، وإيه اللي لسه.

أول رسالة مقترحة:
> اقرا CLAUDE.md وشغّل الاختبارات وابني APK موقّع، وقولي لو فيه حاجة ناقصة على الجهاز ده.

## 5. لو عايز تبني بنفسك
```
cd C:\dev\Sagadrive\android
gradlew.bat :app:testReleaseUnitTest
gradlew.bat :app:assembleRelease
```
أول مرة هياخد وقت عشان بينزّل المكتبات من النت.

## 6. حاجات تاخد بالك منها
- تاريخ التعديلات كله موجود في git (`git log`)، من أول الكود الأصلي لحد 1.6.1.
- آخر نسخة: **1.6.1**. لسه ما اتجربتش في العربية. بعد ما تجرّب، ابعت اللوج لـ Claude Code من «الإعدادات ← إرسال اللوج».
