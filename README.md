# Resim Boyama

Android için çevrimdışı fotoğraf → siyah-beyaz boyama sayfası uygulaması.

- Kamera deliği/sistem çubuğu güvenli alanına uyumlu siyah başlık.
- Eşit boyutlu iki kare önizleme ve hizalı, açık yeşil işlem düğmeleri.
- Fotoğraf seçildiğinde otomatik kontur çıkarma; sunucu, reklam veya internet izni yok.
- Boyama sayfası PNG biçiminde İndirilenler klasörüne kaydedilir (Android 9'da sistem dosya seçicisi kullanılır).
- Min. Android 9 (API 28); Android 15 SDK 35 hedefi.
- Görüntüler oranı korunarak en fazla 2048 piksel uzun kenarla işlenir.

## Derleme

JDK 17, Android SDK 35 ve Gradle 8.9 kullanın:

```sh
gradle testDebugUnitTest assembleDebug
```

GitHub Actions > Android APK iş akışı, testleri çalıştırır ve kurulabilir debug imzalı APK'yı artifact olarak yükler.

Muhammed Yusuf OLGUN
