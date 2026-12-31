# Share screen dan gestur video call

Spec: docs/superpowers/specs/2026-12-31-video-call-share-screen-design.md
Pengujian: tidak ada unit test UI di proyek ini; buktinya build release di GitHub dan uji manual di HP.

1. `CallVideoView.kt`, `CallController.java`: seret video kecil (menempel ke sudut), ketuk untuk sembunyikan overlay.
2. Share screen:
   - `tgvoip.cpp`, `TgCallsController.java`: `updateVideoEnabled(ptr, enabled, isScreen)`; capture diganti bila sumber berubah.
   - `VideoCapturerDevice.kt`: `ScreenCapturerAndroid`, ikut rotasi.
   - `CallVideo.java`: `startScreenShare(Intent)`, `stopScreenShare()`; kamera tidak bergantung pada layar, share tetap jalan.
   - `TGCallService.java`, `U.java`, manifest: tipe foreground service `mediaProjection`.
   - `CallController.java`: tombol, izin, tanpa picture-in-picture selama share.
3. Tinjau diff, naikkan `version.app`, tag, push ke `tele`, pantau workflow.

Yang rawan: izin ditolak; share dihentikan dari Android; panggilan berakhir saat share; kamera kembali sesudah share; layar diputar.
