# Accessibility findings (recorded, not yet actioned)

Found while driving the app with a label-based harness, 2026-12-18. Nothing here is fixed yet; it is written down so it
is not lost. Out of scope for the playback work by the user's instruction.

## 1. The permission rows have identical button labels

The Permissions screen has three rows (Notifications, Unrestricted battery use, Alarms and reminders) and each row's
button is labelled `Allow`. A screen reader announces three buttons called "Allow" with nothing saying which permission
each one grants, so a blind user cannot tell them apart by touch exploration. Distinct labels per row ("Allow
notifications", "Allow battery", "Allow alarms") would fix it.

## 2. A search result and the channel card inside it share one tap region

On the search results list the row that opens the player and the channel card in the results header are adjacent, and
the row itself carries no content description of its own - only the title text inside it. Tapping "the result" by
description is not possible; it has to be found by its title.

## 3. The player screen's dev line has no label

Long-pressing the player title opens the timing list. Nothing announces that the title is long-pressable, and it has no
content description, so it is discoverable only if someone already knows it is there. That is fine for a developer
feature; noted because a harness cannot find it by label either.
