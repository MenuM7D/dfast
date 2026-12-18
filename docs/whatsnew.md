<!-- whatsnew-for: 1.0.5.44-beta -->
<!-- whatsnew:ar -->
- التشغيل: الفحص الذي يقرّر هل يصل الرابط إلى المشغّل صار يطلب بايتات حقيقية من الرابط، وبنفس العميل والترويسات التي يطلب بها المشغّل نفسه، ويرفض الرابط الذي يبدأ ثم يتوقف. الرابط السيئ يُستبدل قبل أن يصل إليك، بدل أن يظهر لك خطأ التشغيل.
- الفحص السابق كان يثبت أن العنوان يردّ فقط، لا أن المقطع يعمل؛ وهذا هو سبب ما رأيته في 43.
- كل فحص يُسجَّل في سطر التشغيل بنتيجته وبعدد البايتات وسرعتها، وللنصف الذي فشل إن كان المقطع صورة وصوتًا.
<!-- /whatsnew -->
<!-- whatsnew:en -->
- Playback: the check that decides whether a link reaches the player now asks the link for real bytes, with the same client and headers the player itself uses, and refuses a stream that starts and then stalls. A bad link is replaced before it reaches you, instead of showing you a playback error.
- The previous check proved only that the address answered, not that the stream plays. That is what you saw in 43.
- Every check is written on the run's own line with its verdict, the bytes it got and their rate, and which half failed when the song is a picture plus a sound.
<!-- /whatsnew -->
