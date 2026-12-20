# KaraOK — Dual-Mic Wireless Karaoke System (Android TV + 2 HP Android)

Paket proyek lengkap aplikasi **KaraOK** (Kotlin Native) yang sudah dioptimalkan untuk **Mi TV Stick (Android 9)**, **duet 2 HP Android**, dan **Speaker Bluetooth**:
1. **`KaraOK` (Versi TV — folder `KarenKaraokeTV`)**:
   - **Bluetooth A2DP Keep-Alive & Adaptive Buffer**: Mengirimkan sinyal PCM kontinu agar koneksi speaker Bluetooth tidak pernah masuk mode tidur (*sniff/suspend*), sehingga suara vokal langsung keluar tanpa jeda bangun (*wake-up lag*), ditambah pemangkasan paket antrean usang (*stale-frame shedding*).
   - **Dual-Channel Real-Time Mixer**: Mendukung duet **Mic 1 (Biru)** dan **Mic 2 (Merah)** bersamaan + Soundboard Efek.
2. **`KaraOK` (Versi HP Mic & Remote — folder `KarenKaraokeMic`)**:
   - Tangkapan mic 48kHz `UNPROCESSED` + **Vocal Presence DSP** agar artikulasi vokal tetap tajam dan responsif di speaker Bluetooth.
   - Pencarian lagu karaoke YouTube lengkap tanpa batas API Key + Antrean Lagu + Soundboard Efek.

---

## Tutorial Lengkap Upload ke GitHub & Download File `.apk` (Tanpa Install Android Studio)

1. **Ekstrak File ZIP:**
   - Ekstrak `KaraOK_FullProject.zip` di komputer atau HP Anda hingga muncul folder `KaraOK_FullProject`.
2. **Buat Akun & Repository di GitHub:**
   - Buka [https://github.com](https://github.com) lalu login (atau klik **Sign up** jika belum punya akun).
   - Klik tombol **`+`** di pojok kanan atas -> pilih **New repository**.
   - Isi **Repository name**, misalnya: `karaok-app`.
   - Pilih **Public** (atau Private), lalu klik tombol hijau **Create repository**.
3. **Upload Semua File Proyek ke Repository:**
   - Di halaman repository baru Anda, klik link **uploading an existing file**.
   - Buka folder `KaraOK_FullProject` hasil ekstrak tadi, blok/pilih **SEMUA** isi di dalamnya (`KarenKaraokeTV`, `KarenKaraokeMic`, `.github`, dan `README_PANDUAN_BUILD.md`), lalu seret (*drag & drop*) ke area upload di browser GitHub.
   - *(Catatan penting: pastikan folder tersembunyi `.github` ikut ter-upload! Jika upload dari HP/Windows Explorer, aktifkan opsi "Show hidden files" terlebih dahulu).*
   - Setelah proses upload semua file selesai, gulir ke bawah dan klik tombol hijau **Commit changes**.
4. **Jalankan Compile Otomatis (GitHub Actions):**
   - Klik tab **Actions** di bagian atas halaman repository Anda.
   - Di panel sebelah kiri, klik **Build KaraOK APKs (TV & HP)**.
   - Klik tombol **Run workflow** -> klik **Run workflow** (tombol hijau).
   - Tunggu sekitar 2–4 menit sampai ikon berubah menjadi **centang hijau**.
5. **Download Kedua File `.apk`:**
   - Klik judul workflow yang sudah centang hijau tersebut.
   - Gulir ke paling bawah ke bagian **Artifacts**, lalu klik untuk mengunduh:
     - **`KaraOK-TV-Android9`** -> ekstrak ZIP-nya untuk mendapatkan `app-debug.apk`, lalu install di **Mi TV Stick**.
     - **`KaraOK-HP-Mic`** -> ekstrak ZIP-nya untuk mendapatkan `app-debug.apk`, lalu install di **kedua HP Android** Anda.
