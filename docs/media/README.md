# Launch media

Captured from Grok Wear 0.4.1 (`reply-alert.mp4` from 0.5.1; the README screenshots and sign-in screen from the redesigned development build at native resolution) on a round 454 × 454 Wear OS emulator (Android Studio's "Wear OS Large Round" profile, API 36). The debug build's preview mode supplies synthetic demo Bots and messages, so no account, names or real content appear.

| File | Shows |
| --- | --- |
| `screenshot-bots.png`, `screenshot-bot-page.png`, `screenshot-call.png` | The README's three screenshots (black-and-white look): the Bot list, a Bot answering in chat, and a call |
| `screenshot-welcome.png` | The sign-in screen, in INSTALL.md |
| `social-preview.png` | The repository's social preview image (set in GitHub's settings) |
| `hero-voice.gif` | The animated call from the earlier README |
| `bot-list.png` | Bot list: a pumpkin Bot working, an unread badge |
| `review-before-send.png` | Review before sending a text message |
| `send-message.mp4` (13 s) | Open a Bot, Message, review, Send, then Sending…, Sent and the Bot's reply |
| `talk-listening.mp4` (10 s) | Talk, then Listening and live captions |
| `reply-alert.mp4` (10 s) | Send, swipe out of the app, the reply alert arrives, open it, and the chat shows the reply |

Recorded with `adb shell screenrecord`, then held on the last frame and converted to constant 30 fps H.264.

In the preview, typing is skipped (the review screen opens with demo text), and sending and the call are simulated. The call reaches Listening 1.3 s after Talk, matching the measured warm time on the emulator; replies and captions are demo text. The demo reply alert goes through the app's real notification code, 4.2 s after Send (measured on real sends: 3.7–4.2 s). The emulator has no vibrator, so it arrives as the notification dot instead of a buzz.
