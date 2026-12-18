<!-- whatsnew-for: 1.0.5.45-beta -->
<!-- whatsnew:ar -->
- التشغيل: المقطع الذي يفشل لم يعد يجرف الذي بعده. كل أغنية تبدأ من أول الطرق ومن كامل السلم، والتحميل يعود يظهر كما يجب، بدل أن تبقى الشاشة على الطريق الأضعف بعد فشل واحد.
- الفحص الذي يقرّر هل يصل الرابط إلى المشغّل: رقم السرعة الذي ظهر في 44 كان خطأ في الوحدة فقط (بايت/ثانية معروض ككيلوبايت/ثانية، أي 1024 مرة)، والقياس نفسه صحيح. صار الرقم صحيحًا، والفحص لا يقرأ من ذاكرة مؤقتة، ويطلب 64 كيلوبايت في 800 مللي ثانية بدل 256 كيلوبايت، فصار أخف على سرعة الفتح.
- كل فحص يُسجَّل برمز الرد وعدد البايتات وسرعتها وللنصف الذي فشل.
<!-- /whatsnew -->
<!-- whatsnew:en -->
- Playback: a song that fails no longer drags the ones after it. Every song starts on the full ladder again and the loading state comes back, instead of the screen staying on the weaker path after one failure.
- The check that decides whether a link reaches the player: the speed figure you saw in 44 was a unit error only (bytes per second shown as kilobytes per second, so 1024 times too large); the measurement itself was real. The number is now true, the check never reads from a cache, and it asks for 64 KB inside 800 ms instead of 256 KB, so it costs the start less.
- Every check is recorded with the HTTP code, the bytes it got, their rate, and which half failed.
<!-- /whatsnew -->
