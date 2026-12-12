<!-- What changes for someone wearing the watch, and why. Link the issue it closes, if any (Closes #…). -->

## Checked
<!-- Tick what you ran. CI runs the first three again on every pull request. -->
- [ ] Unit tests: `./gradlew :app:testDebugUnitTest`
- [ ] Lint: `./gradlew :app:lintDebug` (no errors)
- [ ] Release build: `./gradlew :app:assembleRelease`
- [ ] UI changes: checked in the debug preview on a round 438 × 438 emulator. Screens checked, with screenshots if the look changed:

## Ground rules ([CONTRIBUTING](https://github.com/maplenk/grok-wear/blob/main/CONTRIBUTING.md#ground-rules))
- [ ] No personal data: tokens, account or Bot identifiers, chat content, audio, real logs, serials or addresses
- [ ] New text people read is in `strings.xml`
- [ ] The microphone still opens only after an explicit Talk, and nothing new is written to the account without the user's review
