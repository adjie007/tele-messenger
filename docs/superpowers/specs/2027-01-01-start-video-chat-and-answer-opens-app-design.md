# Mulai obrolan video grup, dan Jawab membuka aplikasi

Disetujui pemilik proyek 2027-01-01.

## Tujuan

1. Admin grup bisa memulai obrolan suara/video dari aplikasi, bukan hanya bergabung.
2. Tombol Jawab di notifikasi panggilan masuk membuka layar panggilan.

## Rancangan

- Menu grup (bukan channel) mendapat "Mulai obrolan video" bila belum ada obrolan aktif dan
  pengguna pemilik atau admin dengan `canManageVideoChats`. Aksi: `CreateVideoChat`, lalu buka
  `GroupCallActivity`.
- Notifikasi panggilan masuk (`TGCallService`, `CallManager`): aksi Jawab selalu membuka activity
  (`Intents.valueOfAnswerCall` → `CallActivity`), bukan broadcast. Perilaku saat passcode aplikasi
  terkunci tidak berubah.

## Pendekatan lain

- Tetap broadcast lalu memulai activity dari service: Android 10+ membatasi start dari background.

## Di luar cakupan

- Panggilan beberapa orang di luar grup (butuh enkripsi e2e yang belum ada).
- Mengakhiri obrolan video untuk semua anggota.
