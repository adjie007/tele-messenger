# Tele Messenger — klien Telegram tidak resmi untuk Android

> **Pemberitahuan:** Tele Messenger adalah aplikasi **tidak resmi** dan **tidak berafiliasi, didukung, atau disetujui oleh Telegram FZ-LLC** maupun tim Telegram X. "Telegram" adalah merek dagang pemiliknya. Aplikasi ini memakai [Telegram API](https://core.telegram.org/api) dengan `api_id` sendiri dan tunduk pada [API Terms of Service](https://core.telegram.org/api/terms) Telegram.
>
> *Unofficial notice: Tele Messenger is an unofficial Telegram client, not affiliated with or endorsed by Telegram.*

Tele Messenger adalah fork dari [Telegram X](https://github.com/TGX-Android/Telegram-X) (berlisensi **GPL-3.0**) yang dibangun di atas [TDLib](https://core.telegram.org/tdlib). Seluruh kode sumber, termasuk perubahan di repo ini, tersedia di sini sesuai lisensi GPL-3.0.

## Fitur tambahan

* **Hidden Chats (Vault):** sembunyikan chat tertentu di perangkat, dibuka dengan PIN dan/atau sidik jari. Data vault dienkripsi (AES-GCM) dan hanya disimpan di perangkat. Tidak ada perubahan di server Telegram.
* **Sembunyikan tab "All"** lewat satu pengaturan; mematikannya meminta PIN/sidik jari saat Vault aktif.
* **Tombol gembok** di halaman depan untuk membuka chat tersembunyi.
* **Update otomatis dari GitHub Releases**, termasuk tombol *Check for updates* di Pengaturan.
* Ikon dan nama baru (Tele Messenger).

## Unduh dan pasang

1. Buka halaman [**Releases**](https://github.com/adjie007/tele-messenger/releases/latest) dan unduh APK `arm64-v8a`.
2. Izinkan "pasang aplikasi dari sumber ini" saat diminta Android.
3. Cocokkan SHA-256 yang tertera di catatan rilis dengan berkas yang Anda unduh.

Pembaruan berikutnya bisa dicek dari dalam aplikasi: **Settings → Check for updates**.

## Atribusi dan lisensi

* Basis kode: [Telegram X](https://github.com/TGX-Android/Telegram-X) © 2014 (tgx-android@pm.me), GPL-3.0. Tautan ke channel, bot, dan toko aplikasi di bagian bawah dokumen ini milik proyek Telegram X, bukan proyek ini.
* Lisensi lengkap: [LICENSE](LICENSE). Pustaka pihak ketiga: [docs/THIRDPARTY.md](docs/THIRDPARTY.md).
* Keamanan dan pelaporan masalah: lihat [docs/SECURITY.md](docs/SECURITY.md) dan [Issues](https://github.com/adjie007/tele-messenger/issues).

Dokumentasi di bawah ini berasal dari proyek Telegram X dan tetap berlaku untuk cara membangun dari sumber. Pada fork ini, build rilis dijalankan oleh [GitHub Actions](.github/workflows/release.yml).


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
