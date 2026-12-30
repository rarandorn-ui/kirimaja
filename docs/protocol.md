# Protokol KirimAja v1

Semua lewat jaringan lokal (Wi-Fi/LAN yang sama). Tanpa server internet.

## Discovery (UDP 47820)

Perangkat yang mode Terima-nya AKTIF mengirim broadcast UDP ke port 47820 tiap 2 detik.
Payload JSON UTF-8:

    {"magic":"KIRIMAJA/1","id":"uuid","name":"Nama Perangkat","type":"phone|tv|desktop","port":47821}

Penerima broadcast mencatat perangkat dan menghapusnya setelah 6 detik tanpa kabar.
Pengirim yang menampilkan daftar perangkat juga boleh mengirim paket yang sama.

## Transfer file (TCP 47821)

Satu koneksi TCP per file. Alur:

1. Pengirim terhubung ke IP perangkat tujuan, port 47821.
2. Pengirim mengirim baris teks UTF-8: KIRIMAJA/1 lalu newline.
3. Pengirim mengirim metadata JSON satu baris: {"name":"foto.jpg","size":12345,"from":"Nama Pengirim"}
4. Penerima langsung menyiapkan file dan membalas satu baris: OK (atau ERR bila gagal).
5. Pengirim mengirim isi file mentah sebanyak size byte, lalu menutup koneksi.
6. Penerima menyimpan ke folder tujuan, menambahkan " (1)" dst bila nama sudah ada.

size = -1 berarti ukuran tidak diketahui; kirim sampai koneksi ditutup.
Batas waktu: 20 detik menunggu header, 30 detik idle saat transfer.

## Web pengirim (HTTP 47822)

Hanya aktif saat mode Terima AKTIF.

- GET / - halaman web pengirim (tarik file, pilih file, pilih folder).
- GET /api/info - {"name":...,"type":...,"folder":...}
- PUT /upload?name=NAMA - body berisi isi file mentah (Content-Length wajib). Balasan 200 bila sukses.

Semua dari dan ke perangkat di jaringan lokal yang sama.
