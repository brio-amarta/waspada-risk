# Waspada · Pemeriksaan risiko transaksi

**Java 21 · Spring Boot · PostgreSQL · Redis · Lua · Docker**

Waspada memeriksa nominal dan frekuensi transfer, mengelola antrean tinjauan, dan menyimpan alasan keputusan serta catatan analis. Angka ambang merupakan contoh untuk demonstrasi.

[Arus Transfer API](https://github.com/brio-amarta/arus-transfer) · [Kubernetes dan Terraform](https://github.com/brio-amarta/arus-transfer/tree/main/deploy) · [Tes integrasi](tests/integration.py)

![Layar tinjauan Waspada](preview.png)

## Jalankan sendiri

Gunakan Docker Compose dengan BuildKit dari folder ini. Port 8082 harus kosong.

```sh
docker compose up -d --build
curl http://localhost:8082/actuator/health
```

Tunggu status `UP`, lalu buka [Waspada](http://localhost:8082) dengan `analyst` dan `demo1234`. Pilih **Simulasi risiko** dan kirim Rp5 juta. Pilih **Tinjau**, masukkan catatan, lalu pilih **Izinkan** atau **Blokir**. Buka **Detail** untuk melihat identitas analis dan waktu keputusan. Simulasi mandiri tidak memindahkan dana. Hentikan stack dengan `docker compose down`.

## Integrasi dengan layanan transfer

[Arus](https://github.com/brio-amarta/arus-transfer#menjalankan-kedua-layanan) menggunakan Waspada untuk memeriksa transaksi sebelum saldo dibukukan. Jalankan mode gabungan dari repositori Arus setelah menghentikan mode mandiri Waspada. ID transaksi yang sama digunakan kedua layanan agar permintaan ulang tidak dihitung sebagai percobaan baru.

```mermaid
flowchart LR
    A[Arus] -->|POST /api/checks| W[Waspada]
    W --> R[(Redis)]
    W --> P[(PostgreSQL)]
    N[Analis] -->|Tinjauan| W
```

## Aturan

[RiskPolicy](src/main/java/id/demo/waspada/RiskPolicy.java) menggunakan daftar aturan berurutan. Aturan pertama yang terpenuhi menentukan hasil.

| Kondisi | Keputusan | Alasan |
| --- | --- | --- |
| Nominal ≥ Rp25 juta | BLOCK | AMOUNT_LIMIT |
| Percobaan ke-6 atau lebih dalam 60 detik | BLOCK | VELOCITY_LIMIT |
| Nominal ≥ Rp5 juta | REVIEW | HIGH_AMOUNT |
| Percobaan ke-4 atau ke-5 dalam 60 detik | REVIEW | RAPID_ATTEMPTS |
| Selain itu | ALLOW | NORMAL |

Frekuensi mencakup semua permintaan valid dengan ID berbeda dari rekening pengirim yang sama, termasuk yang diblokir. Respons mengembalikan frekuensi pada saat pemeriksaan pertama. Hasil tinjauan mengubah keputusan dan mempertahankan alasan awal.

## Kontrak REST

Contoh ini menggunakan Python 3 untuk membuat UUID baru. Masukkan kata sandi demo ketika diminta oleh curl.

```sh
BASE=http://localhost:8082/api/checks
KEY=$(python3 -c 'import uuid; print(uuid.uuid4())')
curl -u analyst "$BASE/$KEY" -H 'Content-Type: application/json' \
  -d '{"fromAccount":"200001","toAccount":"200002","amount":5000000}'
curl -u analyst "$BASE?queue=true"
curl -u analyst "$BASE/$KEY/review" -H 'Content-Type: application/json' \
  -d '{"outcome":"ALLOW","note":"Pengirim sudah dikonfirmasi dalam simulasi."}'
curl -u analyst "$BASE/$KEY"
```

| Rute | Hak akses dan hasil |
| --- | --- |
| POST /api/checks/{id} | Layanan Arus atau analis. Membuat pemeriksaan atau mengambil keputusan terakhir untuk ID dan data yang sama |
| GET /api/checks/{id} | Analis. Mengambil pemeriksaan beserta catatan tinjauan |
| GET /api/checks | Analis. Maksimal 50 hasil terbaru |
| GET /api/checks?queue=true | Analis. Maksimal 50 kasus tertunda, paling lama terlebih dahulu |
| POST /api/checks/{id}/review | Analis. Menerima ALLOW atau BLOCK dengan catatan wajib hingga 240 karakter |

Kedua rekening wajib terdiri dari enam digit dan berbeda. Nominal berupa bilangan bulat 1–1.000.000.000 rupiah. UUID sama dengan data berbeda atau upaya meninjau kasus final menghasilkan 409. Data salah menghasilkan 400, autentikasi gagal 401, akses ditolak 403, kasus hilang 404 dan kegagalan penghitung Redis 503.

## Konsistensi dan batasan

- PostgreSQL menyimpan pemeriksaan dengan primary key UUID. Hanya pembuat baris baru yang memanggil Redis. [Skrip Lua](src/main/resources/velocity.lua) membuang ID lama, menambah ID unik dan menghitung anggota sorted set secara atomik menurut jam Redis.
- [RiskService](src/main/java/id/demo/waspada/RiskService.java) memakai pembaruan bersyarat saat status masih REVIEW. Perubahan dan catatan analis berada di satu transaksi SQL. Dua analis yang berlomba hanya bisa menghasilkan satu keputusan.
- Redis dan PostgreSQL tidak berbagi transaksi. Jika SQL gagal setelah Redis mencatat percobaan, hitungan dapat lebih tinggi hingga 60 detik. Pengulangan ID yang sama dalam jendela tersebut tidak menambah hitungan. Hilangnya data Redis dapat menurunkan hitungan.
- Keputusan tidak memperbarui rekening secara langsung. Dalam mode gabungan, operator perlu melanjutkan transfer dari Arus. Akun demo memakai HTTP Basic lokal. Tidak ada data nasabah nyata atau model prediksi terlatih.

## Pengujian

Docker menjalankan delapan skenario batas aturan melalui JUnit. Dengan database dan Redis uji kosong, jalankan `python3 tests/integration.py` sekali. Skrip memeriksa duplikasi ID, enam percobaan dalam jendela waktu yang sama, isolasi peran, konflik dua keputusan dan catatan audit.
