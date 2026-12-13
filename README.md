<h1 align="center">Grok Wear 0.8.2-pw</h1>

This branch includes [PW changes for the OPPO Watch X](docs/PW.md). Build this branch for the custom APK. The download below is the upstream release.

<p align="center">Talk to your Grok Bots from your wrist. Pick up the same chat on your phone.</p>

<p align="center">
  <img src="docs/media/screenshot-bots.png" width="29%" alt="Bot list with Research Bot working">
  <img src="docs/media/screenshot-call.png" width="34%" alt="Voice call with Main Bot and microphone and hang-up controls">
  <img src="docs/media/screenshot-bot-page.png" width="29%" alt="Notes Bot answering a question about the next meeting">
</p>

<p align="center">
  <strong><a href="https://github.com/maplenk/grok-wear/releases/latest">Download upstream APK</a></strong> ·
  <a href="docs/INSTALL.md">Install on your watch</a> ·
  <a href="docs/GUIDE.md">User guide</a> ·
  <a href="PRIVACY.md">Privacy</a>
</p>

**Wear OS 3+** · Tested on Galaxy Watch, Pixel Watch and the Wear OS emulator. The screens above show the development build with demo Bots.

> **Unofficial project.** Grok Wear is independent and is not affiliated with, endorsed by or sponsored by xAI or Cursor. Grok and Grok Bot are trademarks of xAI. See [NOTICE.md](NOTICE.md).

## Your first conversation

1. [Install the APK](docs/INSTALL.md) over Wi-Fi. Allow about ten minutes for the first install with a computer.
2. Tap **Sign in** on the watch. Scan the QR code with your phone and approve the sign-in in your browser.
3. Pick a Bot. Tap **Talk** for a hands-free call or **Message** to dictate or type a question. You can review the text before sending.

## What you can do from your wrist

- **Call a favorite.** Pin a Bot, add a Tile or start a call from your watch face. Turn the crown to adjust the volume.
- **Follow a task.** See which Bots are working, read recent messages and get a buzz when a Bot replies.
- **Answer a question.** Choose a quick reply or review a request and tap **Allow** or **Deny**. Standing permissions stay on your phone.

[Explore all features and settings](docs/GUIDE.md)

## Status and limits

This is an experimental client. It talks to Grok Bot's **private, undocumented client API**, reconstructed from the official apps. That API can change or break without notice, and using it may not be permitted by xAI's terms. Use it at your own risk, with an account you are responsible for.

- Calls end after five minutes. A dropped connection is redialled automatically for up to about two minutes.
- The watch needs its own internet connection (Wi-Fi or LTE).
- While Grok Wear is the watch's assistant, "Hey Google" and the watch's own assistant don't answer; choose another assistant in watch settings to switch back.
- Reply alerts cover messages sent from the watch, for up to ten minutes after sending. Grok Bot's own push notifications go to its phone app only; Wear OS can mirror those to the watch, but tapping them opens the phone.

## Privacy and security

- Your sign-in stays on the watch, encrypted with a key held in the Android Keystore. It is sent only to Grok Bot's own servers.
- Audio streams directly between the watch and xAI's realtime voice service. No other server is involved, and no audio is stored.
- The final text of each call is saved to your Bot's history in your Grok account, as the official apps do.
- No analytics, ads or tracking. Screenshots of account screens are blocked.

See [privacy and optional diagnostics](PRIVACY.md) or [report a vulnerability](SECURITY.md).

<details>
<summary>Build from source and preview the app</summary>

Requirements: JDK 17 and the Android SDK (platform 36). The Gradle wrapper pins its own version.

```sh
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. Without a signing configuration it is signed with your local debug key, which is fine for your own watch. To sign with your own key, create `keystore.properties` in the project root (it is git-ignored):

```properties
storeFile=/path/to/your-release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Debug builds include an offline UI preview of every screen, with no account, microphone or network:

```sh
adb shell am start -n si.zya.grokwear/.MainActivity --ez ui_preview true --es preview_screen ready
```

</details>

[Architecture](docs/ARCHITECTURE.md) · [Contributing](CONTRIBUTING.md) · [Third-party notices](THIRD_PARTY_NOTICES.md)


Thanks to everyone who has contributed code, including [@luinbytes](https://github.com/luinbytes) (crown volume, muted calls) and [@hypernova256](https://github.com/hypernova256) (the Material 3 redesign, the full-screen Bot face in calls, desktop sidebar sections with folding and hiding, Reply and Talk on reply alerts, Match watch sound, the Tile and Talk complication, quick replies, silent replies and their reading pace, swipe back over text and buttons, CI, and memory and speed fixes).

## License

The source code is released under the [MIT License](LICENSE). The Bot avatar design data in `app/src/main/assets/bot-avatar.json` belongs to xAI and is **not** covered by that license; see [NOTICE.md](NOTICE.md).
