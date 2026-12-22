# Tele Messenger — an unofficial Telegram client for Android

![Tele Messenger](branding/tele-messenger-icon.svg)

> **Notice:** Tele Messenger is an **unofficial** app. It is **not affiliated with, endorsed by, or supported by Telegram FZ-LLC** or the Telegram X team. "Telegram" is a trademark of its respective owner. The app uses the [Telegram API](https://core.telegram.org/api) with its own `api_id` and is subject to Telegram's [API Terms of Service](https://core.telegram.org/api/terms).

Tele Messenger is a fork of [Telegram X](https://github.com/TGX-Android/Telegram-X) (licensed under **GPL-3.0**), built on top of [TDLib](https://core.telegram.org/tdlib). All source code, including the changes in this repository, is published here under the GPL-3.0 license.

## Additional features

* **1-on-1 video calls:** start one from the *Video Call* item in a user's profile menu, or turn the camera on during a voice call, and switch between the front and rear cameras. The camera works only while the call screen is visible. On Android 8 and newer, leaving the app during a video call keeps it in a picture-in-picture window. Media is end-to-end encrypted, as in Telegram's private calls.
* **Group voice chats (voice only):** join a running voice chat from the chat's ⋮ menu, listen, mute or unmute, and see the participants. Group video, starting a voice chat and admin controls are not included.
* **Hidden Chats (Vault):** hide selected chats on the device and unlock them with a PIN and/or fingerprint. Vault data is encrypted (AES-GCM) and stored only on the device. Nothing changes on Telegram's servers.
* **Hide the "All" tab** with a single setting; turning it off asks for the PIN/fingerprint while the Vault is enabled.
* **Hidden Chats menu item** in the side menu, above Contacts, to open the Vault.
* **Chat export** to HTML with media, shared as a ZIP.
* **Automatic updates from GitHub Releases**, including a *Check for updates* button in Settings.
* New name and icon (Tele Messenger).

## Known issues

* On some phones the app can close when a video call is received. The cause is not found yet.
* The video sometimes does not appear during a video call.
* Releases 0.29.3.1852 and 0.29.3.1853 close when the screen of a video call opens. This is fixed in 0.29.3.1854.

Some flows still need testing on a real device with a logged-in account.

## Download and install

1. Open the [**Releases**](https://github.com/adjie007/tele-messenger/releases/latest) page and download the `arm64-v8a` APK. For calls, use 0.29.3.1854 or newer on both phones.
2. Allow installing apps from this source when Android asks.
3. Compare the SHA-256 in the release notes with the file you downloaded.

Later updates can be checked from inside the app: **Settings → Check for updates**.

## Telegram API compliance

This project follows the [Telegram API Terms of Service](https://core.telegram.org/api/terms):

* **Own API credentials (2.1):** anyone distributing a build must use their own `api_id` / `api_hash` from <https://my.telegram.org/apps>.
* **Transparency (2.2):** the app states that it uses the Telegram API and belongs to the Telegram ecosystem.
* **Naming (2.3):** the app is named **Tele Messenger** and the word "Telegram" is not part of its title.
* **Logo (2.4):** the official Telegram logo is not used in the app, icons or repository.
* **Core behaviour (1.3–1.4):** read receipts, online status, typing status and self-destructing content are not altered.
* **Privacy (1.1, 1.5):** Vault data stays on the device and nothing is sent anywhere except Telegram's servers. No data is used for AI training or scraping.
* **Monetization (3):** there is no advertising or monetization in the app.

## Releases and auto-update

Every APK build on GitHub is a release with a new tag. Do not build through a manual `workflow_dispatch` run, because it produces only an artifact and no GitHub Release.

1. Increase `version.app` in `version.properties` by 1.
2. Commit, then create the tag `v0.29.3.<version.app>`. The last number must equal `version.app`, or the workflow fails at *Check tag matches app version*.
3. Push straight to `main`, with no branch: `git push tele HEAD:main <tag>`. The tag push starts [release.yml](.github/workflows/release.yml), which builds the APK and publishes a GitHub Release with the SHA-256.
4. Push only to the `tele` remote (`adjie007/tele-messenger`), never to `origin` (upstream Telegram X).

The app reads `releases/latest`, compares `tag_name` with the installed version, downloads the APK for the device ABI and installs it. Updates install only over a build signed with the same certificate, so keep the keystore the same.

## Credentials

Do not commit `api_hash`, signing keys or `google-services.json`. Register your own application at <https://my.telegram.org/apps> and store these as GitHub Secrets; the release workflow writes them into the build:

* `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`
* `GOOGLE_SERVICES_JSON`
* `TELEGRAM_API_ID`, `TELEGRAM_API_HASH`

## Attribution and license

* Code base: [Telegram X](https://github.com/TGX-Android/Telegram-X) © 2014 (tgx-android@pm.me), GPL-3.0. The links to channels, bots and app stores further down in this document belong to the Telegram X project, not to this one.
* Full license: [LICENSE](LICENSE). Third-party libraries: [docs/THIRDPARTY.md](docs/THIRDPARTY.md).
* Security and issue reporting: see [docs/SECURITY.md](docs/SECURITY.md) and [Issues](https://github.com/adjie007/tele-messenger/issues).

The documentation below comes from the Telegram X project and still applies to building from source. In this fork, release builds are run by [GitHub Actions](.github/workflows/release.yml).


## Build instructions

### Prerequisites

* Repository must be fetched via `git`
* **JDK** or **[Android Studio](https://developer.android.com/studio/)** (with compatible bundled JDK)
* At least **8GB** of RAM
* At least **7,32GB** of free disk space when cloning with `--shallow-submodules --depth=1`
* At least **2-5x** times more disk space for files generated during build process.

#### macOS

* [Homebrew](https://brew.sh)
* git with LFS: `$ brew install git git-lfs && git lfs install`
* JDK: `$ brew install openjdk@25`
* nasm, which assembles code for x86 and x86_64: `$ brew install nasm`
* [rustup](https://rustup.rs), then Rust of `version.rust` of `version.properties` with targets of Android: `$ scripts/setup-rust.sh`, which prints `rust.dir` for `local.properties`

#### Ubuntu

* git with LFS: `# apt install git git-lfs`
* Run `$ git lfs install` if you just installed `git-lfs`
* JDK: `# apt install openjdk-25-jdk`
* nasm, which assembles code for x86 and x86_64: `# apt install nasm`
* rustup, and gcc to link build scripts of Rust and to build the weights of Opus: `# apt install rustup gcc`, then Rust of `version.rust` of `version.properties` with targets of Android: `$ scripts/setup-rust.sh`, which prints `rust.dir` for `local.properties`. Run it again after a change of `version.rust`
* If multiple JDK versions are installed:<br/>`# update-java-alternatives --list`<br/>`# update-java-alternatives --set java-1.25.0-openjdk-amd64` (or other compatible version)

#### Windows

* [MSYS2](https://www.msys2.org/#installation) (**UCRT64** environment)
* Update packages: `pacman -Syu`
* Run `pacman -S --needed git mingw-w64-ucrt-x86_64-git-lfs mingw-w64-ucrt-x86_64-gcc perl make diffutils nasm`
* Run `git lfs install`
* Run `git config --global core.longpaths true`
* [rustup](https://rustup.rs), then Rust of `version.rust` of `version.properties` with targets of Android: `scripts/setup-rust.sh`, which prints `rust.dir` for `local.properties`
* Clone the repository
* Set `msys2.dir` in `local.properties` after cloning
* Note: you have to use `\\` or `/` as path separator in properties files

### Building

1. `$ git clone --recursive https://github.com/adjie007/tele-messenger tgx`
2. In case you forgot the `--recursive` flag, `cd` into `tgx` directory and run: `$ git submodule update --init --recursive`
3. Open project via **[Android Studio](https://developer.android.com/studio/)** or build manually from the command line: `./gradlew assembleLatestDebug`
4. If build fails, follow the instructions provided in the error message.

#### Publishing

1. [Obtain Telegram API credentials](https://core.telegram.org/api/obtaining_api_id)
2. Create `local.properties` file in the root project folder using any text editor:<br/><pre># Location where you have Android SDK installed
   sdk.dir=YOUR_ANDROID_SDK_FOLDER
   \# Home of rustup with Rust of version.rust, printed by scripts/setup-rust.sh
   rust.dir=YOUR_RUSTUP_HOME_FOLDER
   \# Telegram API credentials obtained at previous step
   telegram.api_id=YOUR_TELEGRAM_API_ID
   telegram.api_hash=YOUR_TELEGRAM_API_HASH</pre>
3. [Setup Firebase](https://firebase.google.com/docs/android/setup) and replace `google-services.json` with the one that's suitable for your `app.id`

### Commands

<details>
<summary>Reference of commands for building and maintenance</summary>

`-Pabi` limits native libraries to given ABIs, separated by commas: `arm64`, `arm32`, `x64` or `x86`. Without it, all ABIs are built. `Latest` in task names can be replaced with another flavor.

#### Building

Set up Android SDK, NDK and `local.properties`, on Windows in MSYS2:
```shell
scripts/setup.sh
```

Check that submodules and Git LFS files are fetched:
```shell
./gradlew :app:validateGitSetup
```

Build and install debug build on connected device:
```shell
./gradlew :app:installLatestDebug -Pabi=arm64
```

Build `legacy` flavor for Android 4.x, which requires older NDK:
```shell
./gradlew :app:assembleLegacyDebug -PuseLegacyNdk=true -Pabi=arm32
```

Build libvpx, FFmpeg and tlottie for all flavors and ABIs, add `-PuseLegacyNdk=true` for `legacy` flavor:
```shell
./gradlew :app:buildLibvpx
./gradlew :app:buildFfmpeg
./gradlew :app:buildTlottie
```

Builds of tlottie for `arm64-v8a` are optimized by the profile of its drawing, `app/jni/tlottie/arm64-v8a.profdata`, and in flavors with branch protection by `arm64-v8a-protected.profdata`, made for the host that builds releases. After updates of tlottie or Rust, builds warn that it doesn't match, and it's made again from animated stickers and emoji on a device of the ABI.

</details>

## Reproducing public builds

In order to verify that there is no additional source code injected inside official APKs, you must use one of the following versions of **Ubuntu**:

* **21.04**: for builds published before [26th May 2023](https://github.com/TGX-Android/Telegram-X/commit/e9a054a0f469a98a13f7e0d751539687fef8759b)
* **22.04.2 LTS**: for builds published before 27th September 2025
* **24.04 LTS**: for builds published before 1st October 2026
* **26.04 LTS**: for any newer releases

And update its configuration:

1. Create user called `vk` with the home directory located at `/home/vk`
2. Clone `tgx` repository to `/home/vk/tgx`
3. Check out the specific commit you want to verify
4. In rare cases of builds that include unmerged pull requests, you must follow actions performed by [Publisher's](https://github.com/TGX-Android/Publisher/blob/main/main.js) `fetchPr` and `squashPr` tasks
5. `cd` into `tgx` folder and install dependencies: `# apt install $(cat reproducible-builds/dependencies.txt)`, then Rust with its targets of Android by `scripts/setup-rust.sh` as in the requirements above
6. Follow up the build instruction from the previous section
7. Run `$ apkanalyzer apk compare --different-only <remote-apk> <reproduced-apk>`
8. If only signature files and metadata differ, build reproduction is successful.

## Verifying side-loaded APKs

If you downloaded **Telegram X** APK from somewhere and would like to simply verify whether it's an original APK without any injected malicious source code, you need to get checksum (`SHA-256`, `SHA-1` or `MD5`) of the downloaded APK file and find whether it corresponds to any known **Telegram X** version.

In order to obtain **SHA-256** of the APK:

* `$ sha256sum <path-to-apk>` on **Ubuntu**
* `$ shasum -a 256 <path-to-apk>` on **macOS**
* `$ certutil -hashfile <path-to-apk> SHA256` on **Windows**

Once obtained, there are three ways to find out the commit for the specific checksum:

* Sending checksum to [`@tgx_bot`](https://t.me/tgx_bot)
* Searching for a checksum in [`@tgx_log`](https://t.me/tgx_log). You can do so without need in installing any Telegram client by using this URL format: [`https://t.me/s/tgx_log?q={checksum}`](https://t.me/s/tgx_log?q=c541ebb0a3ae7bb6e6bd155530f375d567b8aef1761fdd942fb5d69af62e24ae) (click to see in action). Note: unpublished builds cannot be verified this way.

## License

`Telegram X` is licensed under the terms of the GNU General Public License v3.0.

For more information, see [LICENSE](/LICENSE) file.

License of components and third-party dependencies it relies on might differ, check `LICENSE` file in the corresponding folder.

### Third-party dependencies

List of third-party components used in **Telegram X** can be found [here](/docs/THIRDPARTY.md). Additionally you can check the specific commit of the third-party component used, for example, [here](/app/jni/thirdparty) and [here](/thirdparty).

## Contributions

**Telegram X** welcomes contributions. Check out [pull request template](/docs/PULL_REQUEST_TEMPLATE.md), [code style](/docs/CODE_STYLE.md) and [guide for contributors](/docs/GUIDE.md) to learn more about Telegram X internals before creating the first pull request.

If you are a regular user and experience a problem with Telegram X, the best place to look for solution is [Telegram X chat](https://t.me/tgandroidtests) — a community with over 4 thousand members. Please do not use this repository to ask questions: if you have general issue with Telegram, refer to [FAQ](http://telegram.org/faq) or contact [Telegram Support](https://telegram.org/faq#telegram-support).
