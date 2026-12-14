# Third-party notices

The app bundles these open-source libraries. Each is used under its own license.

| Library | Version | License |
|---|---|---|
| [OkHttp](https://github.com/square/okhttp) | 4.12.0 | Apache License 2.0 |
| [Okio](https://github.com/square/okio) (via OkHttp) | 3.6.0 | Apache License 2.0 |
| [Kotlin standard library](https://github.com/JetBrains/kotlin) (via OkHttp and AndroidX) | 1.9.x | Apache License 2.0 |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) (via Wear Complications) | 1.7.x | Apache License 2.0 |
| [ZXing core](https://github.com/zxing/zxing) | 3.5.3 | Apache License 2.0 |
| [AndroidX Core](https://developer.android.com/jetpack/androidx/releases/core) | 1.16.0 | Apache License 2.0 |
| [AndroidX Concurrent Futures](https://developer.android.com/jetpack/androidx/releases/concurrent) | 1.1.0 | Apache License 2.0 |
| [AndroidX Wear Ongoing and Wear Input](https://developer.android.com/jetpack/androidx/releases/wear) | 1.0.0, 1.1.0 | Apache License 2.0 |
| [AndroidX Wear Tiles](https://developer.android.com/jetpack/androidx/releases/wear-tiles) | 1.4.1 | Apache License 2.0 |
| [AndroidX Wear ProtoLayout](https://developer.android.com/jetpack/androidx/releases/wear-protolayout) (with Material) | 1.2.1 | Apache License 2.0 |
| [Protocol Buffers](https://github.com/protocolbuffers/protobuf) (lite runtime, repackaged in ProtoLayout as `protolayout-external-protobuf`) | | BSD 3-Clause (below) |
| [AndroidX Wear Watch Face Complications](https://developer.android.com/jetpack/androidx/releases/wear-watchface) | 1.2.1 | Apache License 2.0 |
| [Guava ListenableFuture](https://github.com/google/guava) (via Wear Tiles) | 1.0 | Apache License 2.0 |
| Other AndroidX libraries these pull in (annotations, collections, lifecycle and others) | | Apache License 2.0 |

The repository also contains the [Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html) (`gradle/wrapper/gradle-wrapper.jar`, Apache License 2.0).

Test-only dependencies are not shipped in the app: [JUnit 4](https://junit.org/junit4/) (Eclipse Public License 1.0) and [JSON-java](https://github.com/stleary/JSON-java) (Public Domain).

The full text of the Apache License 2.0 is available at <https://www.apache.org/licenses/LICENSE-2.0>.

### Protocol Buffers

```text
Copyright 2008 Google Inc.  All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

    * Redistributions of source code must retain the above copyright
notice, this list of conditions and the following disclaimer.
    * Redistributions in binary form must reproduce the above
copyright notice, this list of conditions and the following disclaimer
in the documentation and/or other materials provided with the
distribution.
    * Neither the name of Google Inc. nor the names of its
contributors may be used to endorse or promote products derived from
this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

For the Bot avatar design data, which is not open source, see [NOTICE.md](NOTICE.md).
