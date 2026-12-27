# Contributing

Issues and pull requests are welcome.

**New here?** Start with an issue labelled [good first issue](https://github.com/maplenk/grok-wear/labels/good%20first%20issue). They are small, self-contained and don't need a Grok Bot account to work on.

**No code needed:** a [device report](https://github.com/maplenk/grok-wear/issues/new?template=device_report.yml) telling us whether Grok Wear works on your watch is one of the most useful contributions.

## Before you open a pull request

1. Run the unit tests: `./gradlew :app:testDebugUnitTest`.
   On-device tests run on one emulator without Grok Wear installed, since the run uninstalls the app afterwards: `ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest`. The build refuses any other device.
2. Run lint, which CI also runs and fails on errors: `./gradlew :app:lintDebug`.
3. Check a release build still compiles: `./gradlew :app:assembleRelease`.
4. For UI changes, check the screen in the debug preview on a round 438 × 438 emulator, and say what you checked.

## Credit

Everyone who helps is credited, not only people who write code:

- **Release notes** thank the authors and co-authors of every pull request in the release, and the people who reported the issues those pull requests fix (`For #97`, `Fixes #97`).
- **The README and the app** list everyone in [`.all-contributorsrc`](.all-contributorsrc): the README shows it as a table, and Settings → About on the watch reads it at build time. To add someone, comment `@all-contributors please add @username for code, bug` (or `ideas`, `test`, `doc`, `design`; see the [emoji key](https://allcontributors.org/docs/en/emoji-key)) on an issue or pull request, and the All Contributors bot opens a pull request.
- **When a change builds on someone else's work** (a closed pull request, a fork, a patch in an issue), its commit names them with a `Co-authored-by: Name <email>` line, so it counts on their GitHub profile too.

## Ground rules

- **No personal data.** Never commit sign-in tokens, account or Bot identifiers, chat content, audio, logs from a real account, device serials or network addresses. Use synthetic data in tests.
- **Match the official clients' tools.** Calls offer the voice model what the official apps offer: lookups, `stay_silent`, `end_the_call` and `send_task`, all served by the Bot's harness. Don't add other actions (approvals, writes) without a design that shows the user exactly what will happen and needs an explicit confirmation. Outside calls the watch writes only what the official apps do: the end-of-call handoff (`CallHandoff`), pin or unpin, and text messages you review before sending.
- **The microphone opens only after an explicit Talk.** Don't add background listening, wake words or automatic call starts.
- **Trademarks.** Don't add xAI logos or other brand assets. See [NOTICE.md](NOTICE.md).
- **Text people read goes in `strings.xml`,** so it can be translated (#3). A translation goes in `values-<language>/`, for the languages Grok Bot supports (#116). It can be partial: whatever is missing shows in English.
- Keep changes small and match the surrounding code style.
