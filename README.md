# KirimAja

Kirim file antar HP, Android TV, dan laptop di Wi-Fi yang sama. Tanpa iklan, tanpa analytics, tanpa billing.

Dibangun ulang dari nol (Kotlin) sebagai alternatif bebas iklan dengan fitur serupa Send Files To TV.

## Fitur v0.1
- Terima otomatis tanpa konfirmasi dan tanpa PIN selama mode Terima aktif (layar aplikasi terbuka).
- Simpan ke folder tujuan pilihan, termasuk kartu SD lewat pemilih folder (SAF).
- Kirim multi-file, folder, APK.
- Cari perangkat otomatis di Wi-Fi yang sama (UDP broadcast 47820).
- Web pengirim dari laptop: buka http://IP-PERANGKAT:47822 di browser, tarik/pilih file atau folder.
- App desktop (Windows/macOS/Linux, Java 17+): kirim dan terima.
- Riwayat transfer.
- UI HP dan Android TV (D-pad).

## Struktur
- android/ - aplikasi Android (Kotlin, tanpa dependensi eksternal)
- desktop/ - aplikasi desktop (Kotlin + Swing)
- docs/protocol.md - detail protokol jaringan
- .github/workflows/ - build APK dan desktop otomatis

## Keamanan
- Tanpa akses internet selain jaringan lokal.
- Tidak ada iklan, Firebase, analytics, billing, atau pelacakan.
- Mode terima hanya menyala saat aplikasi di layar depan.
- Nama file dibersihkan dari karakter berbahaya; penamaan bentrok otomatis " (1)".

## Catatan
- File diterima apa adanya dari jaringan lokal, tanpa PIN. Hanya aktifkan mode Terima di Wi-Fi yang dipercaya.
- Di Android 11+, folder kartu SD dipilih sekali lewat pemilih folder sistem.
- Build pertama ditandatangani debug key. Untuk rilis publik berikutnya perlu keystore sendiri.
