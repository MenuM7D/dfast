# Arabic playback controls

Keep the audio player's transport left to right in Arabic: Previous on the left,
Play/Pause in the middle, Next on the right. The Previous and Next icons point
left and right respectively, and the progress bar advances left to right. The
surrounding Arabic content still follows the usual right-to-left layout.

This is intentional. [Material Design](https://m2.material.io/design/usability/bidirectionality.html)
keeps media playback controls and progress left to right. [Spotify's Arabic rollout](https://engineering.atspotify.com/2019/04/right-to-left-the-mirror-world)
reported the same expectation from Arabic speakers. [AndroidX Media3](https://github.com/androidx/media/issues/227)
tracked mirroring the Previous and Next icons as a bug.

The audio disc draws its buttons and handles their taps in the same fixed order:
Shuffle, Previous, Play/Pause, Next, Repeat, from left to right. The outer buttons
are the app's own layout choice; their placement is not a reason to flip the skip
buttons. Do not mirror the icons or swap the actions as part of an RTL cleanup.
This decision does not change the dock or mini-player.
