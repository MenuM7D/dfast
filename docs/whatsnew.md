<!-- whatsnew-for: 1.0.5.37-beta -->
<!-- whatsnew:ar -->
- ساوند كلاود: التشغيل يمر أولاً عبر واجهة الخدمة نفسها، والاستخراج الكامل يبقى بديلاً خلفه. على المحاكي انخفض زمن بدء المقطع من نحو 13 ثانية إلى ما بين 2.5 و5.6 ثانية بحسب المقطع، وما إذا كان معرّف العميل قد جُلب في الجلسة؛ وكل تشغيل بعد الأول في الجلسة نفسها لا يدفع ثمن الجلب البارد.
- لوحة التنزيل: تظهر أعمدة الجودات بأحجامها فور فتح اللوحة بدل انتظار الاستخراج، ثم يؤكدها الاستخراج أو يستبدلها.
- رسائل الفشل صارت ثلاثاً صريحة: مقطع صوتي، فيديو، ومحايدة حين لا يُعرف النوع، في 28 لغة.
- الخدمات التي لا تحمل فيديو، وساوند كلاود أولها، لا تعرض زر الفيديو ولا وضع الفيديو في التنزيل، ورسالة الفشل تقول «مقطع صوتي».
- المقاطع المحمية تبقى على فشلها الصريح، بلا محاولة تجاوز حماية: «تعذّر تشغيل هذا المقطع الصوتي. ما زال بإمكانك تنزيله.»
- ذاكرة مؤقتة لقوائم الجودات مع تحميل مسبق، وإعادة ضبط المحرك عند تبديله، وحماية صفحة الألبوم.
<!-- /whatsnew -->
<!-- whatsnew:en -->
- SoundCloud: playback goes through the service's own interface first, with the full extraction kept behind it as the fallback. On the emulator, time to start went from about 13 seconds to somewhere between 2.5 and 5.6 seconds depending on the track and on whether the client id was already fetched in that session; every play after the first in a session skips the cold fetch.
- The download sheet draws its quality columns with their sizes as soon as it opens instead of waiting for the extraction, which then confirms or replaces them.
- Failure messages are three plain sentences now: audio track, video, and a neutral one when the kind is unknown, in 28 languages.
- Services that carry no video, SoundCloud first among them, no longer show a Video chip or a video download mode, and the failure line says audio track.
- Protected tracks keep their explicit failure with no attempt to get around the protection: "Couldn't play this audio track. You can still download it."
- A cache for quality lists with prefetch, an engine reset when the engine changes, and a guard on the album page.
<!-- /whatsnew -->
