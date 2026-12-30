# Kozlu Yazıcı

Gainscha GA-F3300 (80 mm, 300 dpi) ağ yazıcısını Android yazdırma menüsüne ekleyen uygulama.
Gelen PDF siyah-beyaz resme çevrilir ve ESC/POS `GS v 0` komutuyla 9100 portuna gönderilir.

Yazıcıya bağlantı, durum sorgusu ve sabit komutlar Gainscha'nın SDK'sıyla (`app/libs/gprinter-sdk.jar`,
EscDemo 3.3.1) yapılır. Resim komutları uygulamada üretilir; SDK'nın `writePDFToEsc` yöntemi kullanılmaz,
çünkü sayfayı tek parça gönderir ve uzun faturalarda anlamsız metin basılmasına yol açar.

Android 7.0 (API 24) ve üstünde çalışır.

## Derleme

JDK 17 veya üstü ile Android SDK 34 gerekir. SDK yolu `local.properties` içindeki `sdk.dir` ile verilir.

```
gradlew assembleDebug
gradlew assembleRelease
```

Release imzası `<kullanıcı klasörü>/keystores/kozlu-print-driver/keystore.properties` dosyasından okunur.
Başka bir yol için `-PkozluKeystoreProperties=<dosya>` kullanılır. Dosyanın içeriği:

```
storeFile=release.p12
storePassword=...
keyAlias=kozlu
```

Anahtar kaybolursa kurulu uygulamalar güncellenemez; güvenli bir yerde yedeklenmelidir.

## Cihaza kurulum

1. `app/build/outputs/apk/release/app-release.apk` dosyasını cihaza kurun.
2. **Kozlu Yazıcı → Ayarlar** ekranından yazıcının IP adresini girin, **Bağlantıyı sına** ile deneyin.
3. Yazdırırken yazıcı listesinden **Kozlu Yazıcı**'yı seçin. Listede yoksa Android ayarlarındaki
   **Yazdırma** bölümünden servisi açın.

Cihazda debug sürümü varsa imza farklı olduğu için önce kaldırılmalıdır.
