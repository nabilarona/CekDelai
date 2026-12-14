
# Dokumentasi Training YOLOv8 - CekDelai

## 1. Deskripsi

Folder ini berisi dokumentasi dan notebook yang digunakan dalam proses pengembangan model deteksi biji kedelai pada proyek CekDelai.

Model dikembangkan menggunakan algoritma YOLOv8 untuk mendeteksi dan mengklasifikasikan biji kedelai ke dalam dua kategori, yaitu biji kedelai rusak (damaged-seeds) dan biji kedelai sehat (healthy-seeds).

Proses pelatihan dan evaluasi model dilakukan menggunakan Google Colab dengan dukungan GPU NVIDIA Tesla T4. Model terbaik kemudian diekspor ke format TensorFlow Lite agar dapat diintegrasikan ke aplikasi Android CekDelai.

## 2. Dataset

Dataset yang digunakan dalam proses pelatihan diperoleh dari Roboflow Universe.

- Nama dataset: Soybean Damaged Seeds Detection
- Platform: Roboflow Universe
- Sumber: https://universe.roboflow.com/rafiullah-7lefe/soybean-damaged-seeds-detection

Dataset digunakan untuk melatih dan mengevaluasi kemampuan model dalam mengenali kondisi biji kedelai.

### Pembagian Dataset

Berdasarkan konfigurasi dataset yang digunakan:

| Pembagian | Jumlah Gambar | Persentase |
|---|---:|---:|
| Training | 1.209 | 80% |
| Validation | 151 | 10% |
| Testing | 151 | 10% |
| Total | 1.511 | 100% |

Jumlah anotasi objek dalam dataset adalah 14.538, dengan rincian:

- Damaged-seeds: 5.240 anotasi
- Healthy-seeds: 9.298 anotasi

### Kategori Deteksi

| Class ID | Nama Kelas |
|---|---|
| 0 | damaged-seeds |
| 1 | healthy-seeds |

## 3. Konfigurasi Training

Pelatihan model menggunakan konfigurasi berikut:

| Parameter | Nilai |
|---|---|
| Algoritma | YOLOv8 |
| Model | YOLOv8n |
| Epoch maksimum | 100 |
| Epoch terbaik | 37 |
| Image Size | 640 × 640 |
| Batch Size | 16 |
| Patience | 20 |
| Platform | Google Colab |
| GPU | NVIDIA Tesla T4 |

Pelatihan dilakukan dengan memanfaatkan dataset yang telah dibagi menjadi data training, validation, dan testing.

## 4. Evaluasi Model

Evaluasi dilakukan untuk mengetahui kemampuan model dalam mendeteksi dan mengklasifikasikan objek biji kedelai.

### 4.1 Hasil Evaluasi Validation

Hasil evaluasi pada data validation:

| Metrik | Hasil |
|---|---:|
| Precision | 93,0% |
| Recall | 91,9% |
| mAP@0.5 | 96,3% |
| mAP@0.5:0.95 | 94,2% |

### 4.2 Hasil Evaluasi Testing

Hasil evaluasi pada data testing:

| Metrik | Hasil |
|---|---:|
| Precision | 86,30% |
| Recall | 88,87% |
| mAP@0.5 | 93,56% |
| mAP@0.5:0.95 | 89,64% |

Pengujian dilakukan menggunakan 151 gambar dengan total 803 anotasi objek, terdiri atas 266 anotasi damaged-seeds dan 537 anotasi healthy-seeds.

## 5. Pengujian Eksternal

Selain pengujian menggunakan dataset testing, model juga diuji menggunakan 10 foto biji kedelai yang disiapkan secara terpisah.

Pengujian eksternal dilakukan untuk melihat kemampuan model dalam mendeteksi objek pada gambar di luar dataset pengujian.

Foto pengujian mencakup beberapa kondisi, yaitu:
- Campuran biji kedelai sehat dan rusak.
- Biji kedelai dengan posisi dan jarak pengambilan gambar berbeda.
- Gambar yang berisi biji kedelai sehat.
- Gambar yang berisi biji kedelai rusak.

Beberapa foto dilakukan pengambilan ulang untuk memperbaiki kualitas pengujian.

Hasil pengujian eksternal didokumentasikan pada folder results/external_testing/.

## 6. Ekspor Model

Model hasil pelatihan diekspor ke format TensorFlow Lite (TFLite) agar dapat digunakan pada perangkat Android.

File model yang digunakan pada aplikasi:

- best.tflite: model hasil ekspor YOLOv8.
- labels.txt: daftar nama kelas objek.

Model TFLite menggunakan input berukuran 640 × 640 dengan format Float32.

## 7. Implementasi pada Aplikasi Android

Model hasil ekspor diintegrasikan ke aplikasi CekDelai menggunakan TensorFlow Lite.

Aplikasi dikembangkan menggunakan Kotlin dan Android Studio dengan fitur:
- Deteksi biji kedelai melalui kamera secara langsung.
- Deteksi menggunakan gambar dari galeri.
- Menampilkan bounding box pada objek terdeteksi.
- Menghitung jumlah biji kedelai sehat dan rusak.
- Menyimpan gambar hasil deteksi.

## 8. Struktur File

```text
training/
├── Training_YOLOv8_Deteksi_Kedelai.ipynb
└── README.md
```

## 9. Referensi

Dataset:
https://universe.roboflow.com/rafiullah-7lefe/soybean-damaged-seeds-detection

Framework:
https://docs.ultralytics.com/

Platform:
https://colab.research.google.com/
