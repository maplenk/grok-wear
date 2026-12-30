<h1 align="center">Grok Wear</h1>

<p align="center">Talk to your Grok Bots from your wrist. Pick up the same chat on your phone.</p>

<p align="center">
  <a href="https://x.com/NAMANKHATOR/status/2137573274741829987"><img src="docs/media/grok-wear-0.9.webp" width="92%" alt="Grok Wear 0.9: pick a Bot on the watch, call it, and read the reply as captions"></a>
  <br><sub><a href="https://x.com/NAMANKHATOR/status/2137573274741829987">Watch with sound</a> · illustrative call</sub>
</p>

<p align="center">
  <img src="docs/media/screenshot-bots.png" width="29%" alt="Home showing Main Bot, with chat, Bot list, call and settings buttons">
  <img src="docs/media/screenshot-call.png" width="34%" alt="Voice call with Main Bot, with mute, audio and hang-up buttons">
  <img src="docs/media/screenshot-bot-page.png" width="29%" alt="Chat with a Bot drafting a summary">
</p>

<p align="center">
  <strong><a href="https://github.com/maplenk/grok-wear/releases/latest">Download APK</a></strong> ·
  <a href="#quick-setup-with-zya">Install on your watch</a> ·
  <a href="docs/GUIDE.md">User guide</a> ·
  <a href="PRIVACY.md">Privacy</a>
</p>

**Wear OS 3+** · Tested on Galaxy Watch, Pixel Watch and the Wear OS emulator. The screens above show the development build with demo Bots.

> **Unofficial project.** Grok Wear is independent and is not affiliated with, endorsed by or sponsored by xAI or Cursor. Grok and Grok Bot are trademarks of xAI. See [NOTICE.md](NOTICE.md).

## Quick setup with Zya

No adb and no wireless debugging. [Zya](https://play.google.com/store/apps/details?id=si.zya.app), our own app for sending files to a watch, delivers Grok Wear over the internet.

1. **On the watch,** install **Zya: APK & File Transfer** from the Play Store. Open it and tap **Receive once** to get an eight-digit code. The code lasts three minutes.
2. **On your phone or computer,** open **[zya.si/grok](https://zya.si/grok)**, choose **Send to watch** and enter the code. The page fetches the latest Grok Wear release.
3. **Compare the six-digit numbers** on both screens. If they match, tap the checkmark on the watch and keep Zya open while the file arrives.
4. **Tap Install** on the watch and confirm. The first time, Zya may show **Check app source**: tap it, allow installs from Zya, then go back and tap **Install**.

To update, send it again the same way. Your sign-in and settings stay.

Prefer adb? Follow the [manual install guide](docs/INSTALL.md).

## Your first conversation

1. Install Grok Wear with the steps above and open it on the watch.
2. Tap **Sign in** on the watch. Scan the QR code with your phone and approve the sign-in in your browser.
3. Turn the crown or swipe up to pick a Bot. Tap the phone button for a hands-free call, or open the chat to dictate or type a question. You can review the text before sending.

## What you can do from your wrist

- **Call a favorite.** Pin a Bot, add a Tile or start a call from your watch face. Turn the crown to adjust the volume.
- **Follow a task.** See which Bots are working, read recent messages and get a buzz when a Bot replies.
- **Answer a question.** Choose a quick reply or review a request and tap **Allow** or **Deny**. Standing permissions stay on your phone.
- **Publish an app.** Ask a Bot to build one, check who will be able to open it (and read any first-time publishing terms on the watch), then tap **Publish**. Scan the code or open it on your phone.

[Explore all features and settings](docs/GUIDE.md)

## Status and limits

This is an experimental client. It talks to Grok Bot's **private, undocumented client API**, reconstructed from the official apps. That API can change or break without notice, and using it may not be permitted by xAI's terms. Use it at your own risk, with an account you are responsible for.

- Calls have no time limit. One where nobody has spoken for ten minutes ends by itself, to spare the battery. A dropped connection is redialled automatically for up to about two minutes.
- The watch needs its own internet connection (Wi-Fi or LTE).
- While Grok Wear is the watch's assistant, "Hey Google" and the watch's own assistant don't answer; choose another assistant in watch settings to switch back.
- Reply alerts cover messages sent from the watch, for up to about two hours while the Bot is still working. After the first ten minutes the watch only checks now and then, so that alert can come some minutes late, or later still if the watch is asleep or offline. Restarting the watch ends it. Grok Bot's own push notifications go to its phone app only; Wear OS can mirror those to the watch, but tapping them opens the phone.

## Privacy and security

- Your sign-in stays on the watch, encrypted with a key held in the Android Keystore. It is sent only to Grok Bot's own servers.
- Audio streams directly between the watch and xAI's realtime voice service. No other server is involved, and no audio is stored.
- The final text of each call is saved to your Bot's history in your Grok account, as the official apps do.
- No analytics, ads or tracking. Screenshots of account screens are blocked unless you allow them in Settings; the sign-in screen is always blocked.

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


## Thanks

Grok Wear is better for everyone who wrote code, tested it on their watch, reported a bug or suggested an idea. Each release's notes thank the people who helped with it, and the app lists everyone in Settings → About.

<!-- ALL-CONTRIBUTORS-LIST:START - Do not remove or modify this section -->
<!-- prettier-ignore-start -->
<!-- markdownlint-disable -->
<table>
  <tbody>
    <tr>
      <td align="center" valign="top" width="14.29%"><a href="https://github.com/hypernova256"><img src="https://avatars.githubusercontent.com/u/82194984?v=4?s=64" width="64px;" alt="Nova"/><br /><sub><b>Nova</b></sub></a><br /><a href="https://github.com/maplenk/grok-wear/commits?author=hypernova256" title="Code">💻</a> <a href="#design-hypernova256" title="Design">🎨</a> <a href="https://github.com/maplenk/grok-wear/commits?author=hypernova256" title="Documentation">📖</a> <a href="https://github.com/maplenk/grok-wear/commits?author=hypernova256" title="Tests">⚠️</a> <a href="#infra-hypernova256" title="Infrastructure (Hosting, Build-Tools, etc)">🚇</a> <a href="https://github.com/maplenk/grok-wear/issues?q=author%3Ahypernova256" title="Bug reports">🐛</a> <a href="#ideas-hypernova256" title="Ideas, Planning, & Feedback">🤔</a></td>
      <td align="center" valign="top" width="14.29%"><a href="https://github.com/luinbytes"><img src="https://avatars.githubusercontent.com/u/42706009?v=4?s=64" width="64px;" alt="luinbytes"/><br /><sub><b>luinbytes</b></sub></a><br /><a href="https://github.com/maplenk/grok-wear/commits?author=luinbytes" title="Code">💻</a> <a href="#ideas-luinbytes" title="Ideas, Planning, & Feedback">🤔</a></td>
      <td align="center" valign="top" width="14.29%"><a href="https://github.com/AnushreeKasturi"><img src="https://avatars.githubusercontent.com/u/219416439?v=4?s=64" width="64px;" alt="anux"/><br /><sub><b>anux</b></sub></a><br /><a href="https://github.com/maplenk/grok-wear/commits?author=AnushreeKasturi" title="Code">💻</a></td>
      <td align="center" valign="top" width="14.29%"><a href="https://github.com/PWBotes"><img src="https://avatars.githubusercontent.com/u/6039925?v=4?s=64" width="64px;" alt="PWBotes"/><br /><sub><b>PWBotes</b></sub></a><br /><a href="https://github.com/maplenk/grok-wear/commits?author=PWBotes" title="Code">💻</a></td>
      <td align="center" valign="top" width="14.29%"><a href="https://github.com/dotgva"><img src="https://avatars.githubusercontent.com/u/113857591?v=4?s=64" width="64px;" alt="DG⚡️𝕏"/><br /><sub><b>DG⚡️𝕏</b></sub></a><br /><a href="https://github.com/maplenk/grok-wear/issues?q=author%3Adotgva" title="Bug reports">🐛</a></td>
      <td align="center" valign="top" width="14.29%"><a href="https://github.com/hyung73-cloud"><img src="https://avatars.githubusercontent.com/u/272755926?v=4?s=64" width="64px;" alt="hyung73-cloud"/><br /><sub><b>hyung73-cloud</b></sub></a><br /><a href="#ideas-hyung73-cloud" title="Ideas, Planning, & Feedback">🤔</a></td>
      <td align="center" valign="top" width="14.29%"><a href="https://github.com/BBollhalder"><img src="https://avatars.githubusercontent.com/u/368594513?v=4?s=64" width="64px;" alt="BBollhalder"/><br /><sub><b>BBollhalder</b></sub></a><br /><a href="https://github.com/maplenk/grok-wear/issues?q=author%3ABBollhalder" title="Bug reports">🐛</a></td>
    </tr>
    <tr>
      <td align="center" valign="top" width="14.29%"><a href="https://github.com/NanQing233"><img src="https://avatars.githubusercontent.com/u/259215807?v=4?s=64" width="64px;" alt="南清"/><br /><sub><b>南清</b></sub></a><br /><a href="#translation-NanQing233" title="Translation">🌍</a></td>
    </tr>
  </tbody>
</table>

<!-- markdownlint-restore -->
<!-- prettier-ignore-end -->

<!-- ALL-CONTRIBUTORS-LIST:END -->

## License

The source code is released under the [MIT License](LICENSE). The Bot avatar design data in `app/src/main/assets/bot-avatar.json` belongs to xAI and is **not** covered by that license; see [NOTICE.md](NOTICE.md).
