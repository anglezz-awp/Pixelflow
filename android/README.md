# Pixelflow Android

Android-версия VPN-клиента Pixelflow на базе Xray-core (`libv2ray`) и `hevtunnel`.

## Стек
- Kotlin 2.3.20 + Jetpack Compose + Material 3 (`material-kolor`)
- Xray-core (`app/libs/libv2ray.aar`), `hevtunnel`, OkHttp, SnakeYAML, ZXing

## Требования и сборка
- **JDK:** 17
- **Android SDK:** API 37 (`compileSdk = 37`, `minSdk = 26`)
- Укажите путь к SDK в `local.properties` (`sdk.dir=...`), убедитесь, что `app/libs/libv2ray.aar` на месте, и запустите:
```bash
./gradlew :app:assembleRelease
```
