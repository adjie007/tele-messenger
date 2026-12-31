# Video call: share screen, geser video kecil, ketuk untuk sembunyikan

Disetujui pemilik proyek 2026-12-31.

## Tujuan
Di panggilan video 1:1, pengguna bisa memperlihatkan layarnya, memindahkan videonya sendiri, dan melihat video lawan bicara tanpa tulisan dan tombol.

## Bukan tujuan
Panggilan grup. Berbagi suara HP. Hilangnya tombol secara otomatis.

## Perilaku
- Share screen: tombol di layar panggilan; izin Android diminta setiap kali. Layar menggantikan kamera; kamera kembali saat share berhenti. Share tetap jalan saat layar panggilan tidak terlihat; jendela mengambang tidak dipakai selama share. Berhenti lewat tombol yang sama, lewat Android, atau saat panggilan selesai.
- Video kecil: bisa digeser, menempel ke sudut terdekat saat dilepas, tidak menutupi nama atau tombol.
- Ketuk: menyembunyikan/memunculkan nama, status, emoji, tombol. Hanya saat ada video; video kecil tetap tampil.

## Pendekatan
1. (Dipilih) Layar dikirim lewat jalur video yang sudah ada. Terlihat sebagai video biasa oleh klien lain.
2. Jalur screencast terpisah: tidak tersedia untuk panggilan 1:1 di klien ini tanpa mengubah protokol.
