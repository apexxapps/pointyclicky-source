# PointyClicky 1.5.3: source code

PointyClicky is an app for playing classic point-and-click adventure games on
iPhone and Android phones. It is a pixel-art front end over an embedded copy of
ScummVM: players add copies of games they own (from GOG, for example), and two
freeware games, Beneath a Steel Sky and Flight of the Amazon Queen, can be
downloaded in the app. This repository is the source of the apps as built for the
App Store and Google Play; each release is a tag (`v1.5.3` is this one).

## Licence, and ScummVM

PointyClicky is free software under the GNU General Public License, version 3 or
later (see `COPYING`).

It is built on **ScummVM** (https://www.scummvm.org), the work of the ScummVM
team and its many contributors over more than twenty years, and released by them
under the same licence. Every game PointyClicky plays runs in ScummVM's engines;
our changes to ScummVM are the patches in `ScummVMKit/patches/`. The licences of
everything else the apps include (Grim Mouse, the LZMA SDK, the audio libraries,
the fonts and others) are in `PointyClicky/Resources/Licences.txt`, which the
apps show on their Licences page, and Android's own additions (Oboe) in
`android/app/src/main/assets/licences/`.

## What's here

- `PointyClicky/`  the iPhone app (Swift and SwiftUI), its art, fonts, sounds and
  the data files it carries
- `android/`  the Android app (Kotlin and Compose) and its engine module
  (`android/engine`, the JNI shell over ScummVM). It shares the iPhone app's
  resources and native code from `PointyClicky/` and `ScummVMKit/` at build time
- `ScummVMKit/`  the bridge between the apps and ScummVM (`bridge/`, shared by
  both platforms), the ScummVM headers it compiles against (`include/`), our
  patches to ScummVM (`patches/`), the room readers (`rooms/`), Grim Mouse
  (`grim-mouse/`), the engine data the apps carry (`data/`), the list of engines
  (`engines.sh`) and the scripts that build the engine library
- `project.yml`  the Xcode project, for XcodeGen
- `ci_scripts/`  the Xcode Cloud step that generates the project
- `tools/`  the build-phase checks (`uxlint.sh`, `no-roms.sh`; Android's
  is `android/tools/uxlint.sh`) and the two scripts that build the ScummVM
  libraries (`build-scummvmkit.sh`, `build-scummvmkit-android.sh`)

## What isn't

- **The prebuilt ScummVM libraries.** They are built from ScummVM's source and
  the patches here, as below.
- **Google's Play libraries.** The Android app's Google Play build declares three of
  Google's libraries as build dependencies: Play Billing
  (`com.android.billingclient:billing-ktx`, for purchases), In-App Review and Play
  Integrity (`android/gradle/libs.versions.toml`). They are Google's, under Google's
  own terms, and are not part of this source: Gradle fetches them from Google's Maven
  repository when you build. All of our code that uses them is here, under the GPL.
  From 1.5.1 they, and the only code that calls them (`android/store`), run in a process
  of their own, never in the app's process with ScummVM; the two talk only through
  Android's ordinary messages between processes.
- **The online service.** The game list and box art, NudgeAI's hints, hint books,
  downloads of the freeware games, ratings and purchase checks come from a
  separate online service run by the studio. It is not part of the apps, and its
  source is not here. A build from this source points at that service
  (`PointyClicky/Services/AppLinks.swift`), which answers hints only for the
  copies the stores signed; a build of your own needs a service of its own for
  them.
- **Games.** None are included. Beneath a Steel Sky (Revolution Software) and
  Flight of the Amazon Queen (John Passfield and Steve Stamatiadis) are freeware
  from their makers; every other game belongs to its makers.

## Building

A Mac is needed for both platforms (the engine scripts use Xcode's and the
Android NDK's macOS toolchains).

### 1. The ScummVM libraries

`tools/build-scummvmkit.sh` (iPhone) and `tools/build-scummvmkit-android.sh`
(Android) start from a clean ScummVM **v2026.4.0** (the release tarball from
https://github.com/scummvm/scummvm, downloaded if `TARBALL` doesn't point at a
copy, and checked against its sha256), apply every `ScummVMKit/patches/*.patch`
in order, add the room readers (`ScummVMKit/rooms/apply.sh`), build the audio,
image and font libraries ScummVM uses (`ScummVMKit/build-deps.sh`, from pinned,
checksummed releases), and build the engine library with the engines in
`ScummVMKit/engines.sh`. The results go into `ScummVMKit/lib/`.

    tools/build-scummvmkit.sh            # iPhone: device and simulator, arm64
    tools/build-scummvmkit-android.sh    # Android: arm64-v8a

Each takes a work folder that must not exist yet (by default one under
`~/Developer/pointyclicky-build/`). Read each script's header for its settings.
Android needs the Android SDK with NDK 29.0.14206865 (`ANDROID_SDK_ROOT`,
`ANDROID_NDK_ROOT`).

### 2. iPhone

Xcode and XcodeGen (`brew install xcodegen`), then:

    xcodegen generate
    open PointyClicky.xcodeproj      # build the PointyClicky scheme

iOS 18 or later, iPhone only. To run on a device, set your own team, bundle id
and iCloud container in `project.yml` and
`PointyClicky/PointyClicky.entitlements`.

### 3. Android

JDK 17 and the Android SDK (platform 37, NDK 29.0.14206865, CMake 3.31.6):

    cd android && ./gradlew :app:assembleDebug

Android 12 or later, arm64 phones. A release build needs a signing key of your
own.

## Names

"PointyClicky" and its logo are the studio's name and mark and are not licensed
with the code.
