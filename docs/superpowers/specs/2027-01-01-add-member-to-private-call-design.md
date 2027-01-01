# Rancangan: tambah orang ke panggilan 1-1

Status: disetujui 2027-01-01. Tahap 1 dirilis di 1.0.1870, tahap 2 di 1.0.1871, tahap 3 di 1.0.1872.

## Tujuan

Saat panggilan suara atau video 1-1, pengguna menekan **Add Member**, memilih kontak, dan panggilan
berlanjut sebagai panggilan grup (seperti di Telegram resmi), tanpa menelepon ulang.

Bukan tujuan: share screen di panggilan grup, panggilan berbayar/live story, mengeluarkan peserta.

## Yang sudah ada

- TDLib: `CreateGroupCall`, `JoinGroupCall` (`InputGroupCallLink`/`InputGroupCallMessage`),
  `InviteGroupCallParticipant`, `DeclineGroupCallInvitation`, `EncryptGroupCallData`,
  `DecryptGroupCallData`, `UpdateGroupCallVerificationState`, `CallStateReady.isGroupCallSupported`,
  `CallDiscardReasonUpgradeToGroupCall.inviteLink`, argumen invite link pada `DiscardCall`,
  pesan `MessageGroupCall`.
- tgcalls: `GroupInstanceDescriptor.e2eEncryptDecrypt` dan `isConference`.
- Aplikasi: obrolan video grup (`GroupCallService`, `GroupCallActivity`, `GroupCallController`).

Yang belum ada: enkripsi grup di JNI, panggilan grup tanpa chat, alur pindah dari 1-1, dan dering
undangan.

## Pendekatan

| | Cara | Untung | Rugi |
|---|---|---|---|
| A (disarankan) | Panggilan grup terenkripsi seperti Telegram resmi | Cocok dengan klien resmi, tanpa putus lama | Paling besar, ada kerja native |
| B | Buat grup baru berisi tiga orang lalu mulai obrolan video | Kecil, tanpa enkripsi baru | Membuat grup sampah, orang yang ditambahkan tidak berdering |
| C | Seperti A, tapi hanya membagikan link, tanpa undangan berdering | Sedikit lebih kecil | Tetap butuh semua kerja enkripsi, terasa setengah jadi |

## Rancangan A

### Alur

1. Tombol **Add Member** muncul di `CallController` hanya bila panggilan tersambung dan
   `isGroupCallSupported`.
2. Pilih kontak (`SearchContacts`).
3. `CreateGroupCall` → gabung ke panggilan grup baru.
4. `DiscardCall` panggilan 1-1 dengan `inviteLink` panggilan grup.
5. Lawan bicara menerima `CallDiscardReasonUpgradeToGroupCall` → otomatis `JoinGroupCall` lewat link.
6. `InviteGroupCallParticipant` untuk kontak yang dipilih.

Urutan langkah 3-6 disimpulkan dari API TDLib. Sebelum ditulis, cocokkan dengan sumber Telegram
Android resmi; bila berbeda, ikuti yang resmi.

Bila gagal sebelum langkah 4, panggilan 1-1 tetap berjalan dan pesan error ditampilkan.

### Bagian

- **Native** (`tgvoip.cpp`, `GroupCallController`): isi `e2eEncryptDecrypt`, yang memanggil
  Encrypt/DecryptGroupCallData dari thread media. Harus sinkron; periksa dulu apakah TDLib bisa
  menjalankannya sinkron. Bila tidak, thread media menunggu jawaban dengan batas waktu, dan frame
  dibuang bila lewat. Set `isConference`.
- **GroupCallService**: mendukung panggilan tanpa chat (judul dari peserta, verifikasi emoji dari
  `UpdateGroupCallVerificationState`), bergabung lewat create / link / pesan undangan.
- **Undangan masuk**: `MessageGroupCall` yang masih aktif menampilkan notifikasi berdering dengan
  Jawab (`JoinGroupCall`) dan Tolak (`DeclineGroupCallInvitation`).
- **Layar**: pakai `GroupCallActivity`, ditambah Add Member (kontak) untuk panggilan tanpa chat.

## Tahapan (tiap tahap satu rilis)

1. Enkripsi native dan bergabung ke panggilan grup tanpa chat lewat link atau pesan undangan
   (diuji dengan undangan dari Telegram resmi).
2. Add Member dari panggilan 1-1.
3. Dering undangan masuk saat aplikasi di background atau mati.

Tahap 1 didahulukan karena kalau enkripsi tidak jalan, tahap lain tidak ada gunanya.

## Risiko dan pengujian

- Tidak ada build lokal; kesalahan native baru terlihat di CI (sekitar 20 menit per percobaan).
- CI hanya membuktikan kompilasi. Perlu minimal tiga akun/HP, satu memakai Telegram resmi: suara
  dan video terdengar/terlihat dua arah, emoji verifikasi sama di semua perangkat.
- ToS API: dibaca 2027-01-01, tidak ada pasal khusus panggilan. Pasal 1.3 mensyaratkan fitur dasar
  tetap cocok dengan klien resmi, sehingga pengujian silang wajib.
