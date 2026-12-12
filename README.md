# PDFKu — Aplikasi Android View & Edit PDF

Aplikasi Android ringan dan modern (Kotlin + Jetpack Compose Material 3) untuk membaca, mencari, menganotasi, menandatangani, serta mengelola halaman dokumen PDF.

## Download & Install APK

Unduh APK terbaru langsung dari halaman GitHub Releases:
- **Latest Release:** https://github.com/ibrahimachmadyamin/PDF_ANDROID/releases/latest
- Pilih file `PDFKu-latest.apk`, lalu instal di perangkat Android (Android 7.0+ / API 24+).

## Fitur Utama

### Mode View
- **Buka File Fleksibel**: Storage Access Framework (SAF), *Open With* dari aplikasi lain, dan *Share Intent*.
- **Scroll & Zoom HD:** Scroll vertikal mulus, *pinch-to-zoom* (hingga 5x) dengan render vektor ulang HD tajam, *double-tap* zoom, dan mode **Layar Penuh (Fullscreen)** dengan ketuk layar.
- **Navigasi Halaman Cepat**: Indikator `Halaman X / Y`, dialog lompat ke halaman tertentu, dan *slider* cepat di tepi kanan layar.
- **Ingat Posisi Terakhir**: Otomatis melanjutkan ke halaman terakhir yang dibaca saat file dibuka ulang.
- **Daftar File Terbaru (Recent)**: Layar awal menampilkan dokumen yang baru dibuka beserta posisi halaman terakhir.
- **Pencarian Teks**: Cari kata di seluruh dokumen, sorot hasil pencarian, dan lompat antar hasil.
- **Mode Baca**: Normal, Gelap (*Invert Color*), dan Sepia.
- **PDF Berpassword**: Dialog input kata sandi untuk membuka PDF terenkripsi.
- **Bagikan & Cetak**: Bagikan PDF atau cetak langsung melalui sistem Android Print.
- **Daftar Isi & Thumbnail**: Navigasi lewat *Outline/TOC* dokumen maupun grid thumbnail halaman.

### Mode Edit (Anotasi)
- **Markup Teks**: Highlight, Underline, dan Strikethrough (otomatis menempel ke teks PDF atau area seret).
- **Coretan Bebas (Pen)**: Pilihan warna dan ketebalan garis.
- **Tambah Teks**: Tambahkan kotak teks di posisi mana saja dengan pilihan warna dan ukuran huruf.
- **Tanda Tangan (Signature)**: Gambar tanda tangan, simpan untuk dipakai ulang, dan tempel ke halaman.
- **Penghapus & Undo/Redo**: Hapus anotasi serta dukungan penuh Undo/Redo.
- **Simpan Aman**: Simpan sebagai salinan baru (default aman) atau timpa file asli.

### Manajemen Halaman
- Putar halaman 90°
- Hapus halaman
- Urutkan ulang halaman
- Gabung (*Merge*) beberapa file PDF
- Pisah (*Split*) / ekstrak halaman tertentu

## Build Otomatis
Setiap push ke branch `main` secara otomatis memicu GitHub Actions (`.github/workflows/build-apk.yml`) untuk membuild APK release dan mempublikasikannya ke GitHub Releases.

