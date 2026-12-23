# Tele Messenger

Fork Telegram X. Balas dalam bahasa Indonesia.

## Cek update dari Telegram sebelum mengubah apa pun

Berlaku untuk update fitur maupun perubahan lain. Periksa dulu, laporkan hasilnya, baru mulai mengubah.

1. Telegram X: `git fetch origin`, lalu `git log --oneline HEAD..origin/main`. `origin` hanya dibaca, jangan push ke sana.
2. TDLib: lihat apakah commit baru itu menaikkan submodule `tdlib`.
3. ToS API: baca https://core.telegram.org/api/terms. Patokan yang dibaca 2026-12-23: pasal 1.1–1.5, 2.1–2.4, 3.1–3.3, 4.1–4.2.
4. Update upstream hanya digabung kalau pemilik proyek setuju.

## Rilis

Langkah rilis ada di bagian "Releases and auto-update" pada [README.md](README.md). Jangan commit `app/google-services.json`, keystore, atau rahasia lain.
