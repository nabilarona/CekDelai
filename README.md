# CekDelai

**Aplikasi Deteksi Kedelai Sehat dan Rusak Berbasis Android Menggunakan YOLOv8n**

## Deskripsi Proyek

CekDelai merupakan aplikasi Android yang dikembangkan untuk mendeteksi dan mengklasifikasikan biji kedelai ke dalam dua kategori, yaitu kedelai sehat (*healthy-seeds*) dan kedelai rusak (*damaged-seeds*).

Sistem menggunakan model YOLOv8n yang dilatih menggunakan dataset deteksi kerusakan biji kedelai. Model hasil pelatihan dikonversi ke format TensorFlow Lite agar dapat digunakan pada aplikasi Android.

## Teknologi yang Digunakan

- Python
- YOLOv8n (Ultralytics)
- TensorFlow Lite
- Kotlin
- Android Studio
- Google Colab

## Dataset

Dataset yang digunakan berasal dari Roboflow Universe:

[ Soybean Damaged Seeds Detection](https://universe.roboflow.com/rafiullah-7lefe/soybean-damaged-seeds-detection)

Jumlah dataset: **1.511 gambar**

| Pembagian | Jumlah |
|---|---:|
| Training | 1.209 |
| Validation | 151 |
| Testing | 151 |
| **Total** | **1.511** |

## Hasil Pelatihan Model

Model menggunakan YOLOv8n dengan konfigurasi utama:

- Image size: 640 × 640
- Batch size: 16
- Maximum epoch: 100
- Best epoch: 37
- Early stopping patience: 20

### Evaluasi Model

| Metrik | Validation | Testing |
|---|---:|---:|
| Precision | 93,00% | 86,30% |
| Recall | 91,90% | 88,87% |
| mAP@50 | 96,30% | 93,56% |
| mAP@50-95 | 94,20% | 89,63% |

## Struktur Repository

```text
CekDelai/
├── app/
│   └── src/main/
│       ├── assets/
│       │   ├── best.tflite
│       │   └── labels.txt
│       ├── java/
│       └── res/
├── docs/
├── training/
├── results/
├── gradle/
├── .gitignore
├── README.md
├── build.gradle.kts
├── settings.gradle.kts
├── gradlew
└── gradlew.bat
```

## Model

Model deteksi menggunakan YOLOv8n yang telah dikonversi ke format TensorFlow Lite (`.tflite`) untuk integrasi pada aplikasi Android.

## Kelas Deteksi

- `damaged-seeds`: Kedelai rusak.
- `healthy-seeds`: Kedelai sehat.

## Pengujian

Repository ini menyediakan hasil evaluasi model, visualisasi prediksi pada dataset testing, serta hasil pengujian eksternal.

