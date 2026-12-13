# Grok Wear 0.8.2-pw

This Wear OS build uses upstream v0.8.2 (d9f800b) and the OPPO Watch X changes from PWBotes/grok-wear micfix7 (c414e6c). The original 0.8.0-pw source was unavailable. Additional behavior was reconstructed from that installed APK. The source archive excludes signing keys, watch data and build outputs.

## Audio and display

- Microphone defaults to Auto. It tries voice recognition, plain mic and call audio in order. If a source fails or initially returns digital silence, the next one is tried. A fixed source stays selected.
- Mic boost defaults to Auto. High helps quiet raw microphones. Off bypasses digital gain. The Call source uses platform processing.
- Interrupt by voice defaults to off. With a raw microphone and audible speaker output, the app suppresses echo during playback and for 400 ms afterwards. Tap the face to interrupt. Turn on voice interruption to speak over replies.
- Voice volume defaults to Loud (+9 dB). Max adds 15 dB. Normal removes the boost. The boost applies to watch media playback and switches off for headsets. Silent replies and Match watch sound still control muting.
- Keep screen on defaults to on for foreground calls. This app preference is independent of the Android developer setting for charging.
- The custom launcher icon is white. During calls tap a caption or the Transcript heading below the controls to read the live transcript. Upstream supplies the after-call summary and Last call view.
- At five minutes the microphone stops. A reply in progress can finish playing for up to one extra minute. Interrupted text in shared history may include an estimated prefix marked [interrupted].

## Chat and network behavior

The watch matches sent messages by nonce where available, preserves missing fields in partial roster updates and restores common page positions. It shares connections for sign-in, account and voice requests, clears idle connections on network changes, and staggers retries. Call audio and event queues are bounded. The GrokWearMic diagnostic tag contains numeric level and routing information.

## Building and upgrading

Run `gradlew.bat :app:testDebugUnitTest :app:assembleRelease` with JDK 17 and Android SDK 36. The package is `si.zya.grokwear` with version code 61. Keep the signing key for subsequent upgrades. Without release signing credentials Gradle uses this PC's Android debug key for personal use.

The in-app version check compares against upstream GitHub releases. Those releases omit PW changes and have a different signature. Merge future upstream changes into this branch, increment versionCode and build with the same signing key.

## Watch checks

After sign-in, verify normal speech, interruption by tap and by voice, mute and unmute, speaker and headset switching, vibrate mode, offline recovery, and transcript delivery. Verify the screen returns to its usual timeout after hanging up.
