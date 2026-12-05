<!-- whatsnew-for: 1.0.4.3-beta -->
<!-- whatsnew:ar -->
- أسطر الكلمات في وسط الشاشة، والسطر الحالي يبقى بخط عريض وأكبر من غيره.
- مساحة أسفل الكلمات مع تلاشٍ خفيف عند الحافة، فلا يُقطع سطر عند شريط التقدّم أو أزرار التشغيل.
- بطاقة الأغنية في صفحة الكلمات تعرض اسم الأغنية واسم الفنان كما استُخرجا من العنوان، بدل العنوان الخام الذي يحمل الرمز | واسم القناة.
- إصلاح انهيار محتمل عند فتح أغنية والمشغّل متوقف: التطبيق يضع إشعار التشغيل فورًا، فلا يترك خدمة التشغيل بلا إشعار فتوقفها النظام.
- شاشة كلمات جديدة داخل المشغّل: زر الكلمات يفتح صفحة كاملة بكلمات الأغنية التي تشغّلها، والسطر الحالي يبقى قريبًا من منتصف الشاشة مع تقدّم الأغنية.
- الكلمات تُقرأ من الملف الموجود على الهاتف أولًا (ملف .lrc بجانب الأغنية، أو وسم الكلمات داخل الملف)، ثم من lrclib إذا لم تكن هناك.
- الضغط على أي سطر ينقلك إلى موضعه في الأغنية، والتظليل يتوقف عن ملاحقة القائمة إذا مرّرتها بنفسك ثم يعود بعد لحظات.
- الكلمات غير المتزامنة تظهر كنص عادي بلا تظليل، وعند عدم وجود كلمات تظهر رسالة واضحة مع بحث يدوي باسم الأغنية أو الفنان.
- الشاشة للأغاني الموجودة على الهاتف فقط.
- إصلاح في مطابقة كلمات الأغاني: التطبيق الآن لا يقبل إلا الأغنية نفسها، فلا تظهر كلمات أغنية أخرى مكان أغنية تشغّلها.
- لم يعد التطبيق يبحث باسم الفنان أو بسنة الإصدار على أنهما عنوان أغنية، ولم يعد يقبل نتيجة باسم فنان مختلف.
- اسم الفنان يُقرأ من عنوان الفيديو قبل اسم القناة، فلا تُفقد كلمات أغنية صحيحة لأن القناة قناة شركة إنتاج.
- مدة الأغنية أصبحت شرطًا حقيقيًا في المطابقة، ولم يعد الفرق الزمني الكبير يُقبل.
- عند عدم وجود كلمات مطابقة تظهر رسالة "لم يتم العثور على كلمات" بدلًا من كلمات أغنية مختلفة.
- المطابقة موحّدة الآن بين مسار التنزيل ومعاينة الكلمات داخل التطبيق، فلا يختلف ما يُضمَّن في الملف عمّا تراه قبل التنزيل.
- من نسخة 1.0.4.1: تحضير محرك yt-dlp في الخلفية بعد بدء التطبيق، والاحتفاظ ببيانات المشغّل بين التشغيلات.
<!-- /whatsnew -->
<!-- whatsnew:en -->
- The lyric lines are centred, and the current line stays bold and larger than the rest.
- There is room under the words with a soft fade at the edge, so a line is never cut off by the seek bar or the transport buttons.
- The song card on the lyrics page shows the song name and the artist as they were read from the title, instead of the raw title with the pipe and the channel name.
- Fixed a possible crash when a song is opened while the player is paused: the app posts the playback notification at once, so the playback service is never left without one for the system to stop.
- A new lyrics screen inside the player: the lyrics button opens a full page with the words of the song you are playing, and the current line stays near the middle of the screen as the song moves on.
- Lyrics are read from the file on the phone first (a .lrc next to the song, or the lyrics tag inside the file), then from lrclib when there are none.
- Tap any line to jump to that point in the song. The highlight stops following the list while you scroll it yourself and picks up again after a moment.
- Plain lyrics show as text with no highlight, and when there are no lyrics at all the page says so and offers a manual search by song or artist.
- The screen works for songs that are on the phone.
- Lyrics matching is fixed: the app now accepts only the same song, so the lyrics of another song no longer replace the ones for what you are playing.
- The app no longer searches the artist name or the release year as if it were a song title, and it no longer accepts a result by a different artist.
- The artist name is read from the video title before the channel name, so the right lyrics are no longer lost when the channel is a label.
- The track duration is now a real condition in the match, so a large time difference is rejected.
- When nothing matches, the app shows "No lyrics found" instead of the lyrics of a different song.
- Matching is now the same in the download path and in the in-app lyrics preview, so what is written into the file matches what you saw before downloading.
- From 1.0.4.1: a small background step prepares the yt-dlp engine after start-up, and the player data is kept between plays.
<!-- /whatsnew -->
