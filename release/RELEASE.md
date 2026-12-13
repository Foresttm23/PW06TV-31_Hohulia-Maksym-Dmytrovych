# Підготовка релізу MSE (ГЕС з контролем рівня води)

Документ описує повний цикл: від підпису до публікації в Google Play. Версія: **1.6.0 (versionCode 6)**.

## 1. Варіанти збірки

| Flavor | applicationId | Назва | Призначення |
|---|---|---|---|
| `prod` | `com.example.mse` | MSE | збірка для Google Play |
| `demo` | `com.example.mse.demo` | MSE Demo | внутрішнє тестування, ставиться поруч із prod (`versionName` з суфіксом `-demo`, `BuildConfig.DEMO_MODE = true`) |

Build types: `debug` (покриття JaCoCo для unit- та UI-тестів) і `release` (R8, `shrinkResources`, підпис release-ключем).

## 2. Ключ підпису (keystore)

Ключ створюється **один раз** і зберігається поза репозиторієм:

```powershell
keytool -genkeypair -v -keystore C:/Users/<user>/.android-keystores/mse-release.jks -storetype PKCS12 `
  -alias mse-release -keyalg RSA -keysize 4096 -validity 10000 `
  -dname "CN=Hohulia Maksym, OU=TV-31, O=KPI Igor Sikorsky, L=Kyiv, C=UA"
```

Параметри підпису — у `keystore.properties` у корені проєкту (файл у `.gitignore`):

```properties
storeFile=C:/Users/<user>/.android-keystores/mse-release.jks
storePassword=…
keyAlias=mse-release
keyPassword=…
```

`app/build.gradle.kts` читає цей файл; якщо його немає (CI, свіжий клон), release збирається без підпису, а решта збірки працює.
Резервну копію `.jks` і паролів потрібно зберігати окремо: без ключа неможливо випустити оновлення застосунку.
Для Google Play рекомендовано Play App Signing: цей ключ стає *upload key*, а ключ підпису застосунку зберігає Google.

## 3. Збірка

```powershell
./gradlew pw6Verify                    # unit-тести + звіт покриття
./gradlew assembleProdRelease          # APK  → app/build/outputs/apk/prod/release/app-prod-release.apk
./gradlew bundleProdRelease            # AAB  → app/build/outputs/bundle/prodRelease/app-prod-release.aab
./gradlew assembleDemoRelease          # APK для внутрішнього тестування
```

Перевірка підпису:

```powershell
apksigner verify --print-certs app/build/outputs/apk/prod/release/app-prod-release.apk
jarsigner -verify app/build/outputs/bundle/prodRelease/app-prod-release.aab
```

## 4. Оптимізація та захист від зворотного проєктування

* `isMinifyEnabled = true` — R8 видаляє невикористаний код, перейменовує класи й методи (обфускація) та оптимізує байткод.
* `isShrinkResources = true` — видаляє невикористані ресурси.
* `app/proguard-rules.pro` зберігає лише класи, що читаються рефлексією Gson (DTO, моделі, `JsonCodec`), і `TypeToken`.
* `mapping.txt` (`app/build/outputs/mapping/prodRelease/`) зберігається для кожної версії — без нього стек-трейси з Play Console не розшифрувати.

| Збірка | Розмір APK |
|---|---|
| prodDebug | 25,9 МБ |
| prodRelease без R8 (`-PnoMinify`) | 13,3 МБ |
| **prodRelease з R8** | **2,7 МБ** (−80 % від release без R8) |

## 5. Перевірка після оптимізації

1. Встановити release-APK: `adb install -r app-prod-release.apk`.
2. Вкладка **Task 27: Реліз** → «Запустити перевірку». Самоперевірка проходить реальним кодом Room, Gson, Retrofit,
   PdfDocument, BitmapFactory, DataStore і датчиків — так видно, чи не видалив R8 потрібні класи/поля.
3. Чек-лист на тій самій вкладці підтверджує: release, не debuggable, R8 увімкнено, підпис не debug-ключем, versionCode > 1.
4. Пройти ключові сценарії Task 21–26 вручну; інструментальні тести: `./gradlew connectedProdDebugAndroidTest`.

## 6. Сумісність

* `minSdk 24` (Android 7.0) — `targetSdk 35`. Код не використовує `java.time` (потребує API 26 без desugaring) — дати через `SimpleDateFormat`.
* API, доступні лише на новіших версіях, захищено перевірками `Build.VERSION.SDK_INT` (сертифікат підпису, динамічні кольори).
* Перевірено на емуляторі Medium Phone (API 37, 1080×2400, 420 dpi) у портретній і альбомній орієнтаціях,
  а також на профілі планшета (адаптивні сітки `GridCells.Adaptive`).

## 7. Публікація в Google Play

1. Play Console → *Create app*: назва, мова за замовчуванням — українська, тип — застосунок, безкоштовний.
2. *App content*: політика конфіденційності (`release/privacy-policy.md`, розмістити за публічною URL),
   доступ до застосунку (тестові облікові записи Task 11), реклама — немає, рейтинг вмісту (анкета IARC), цільова аудиторія 18+,
   Data safety: дані не збираються й не передаються третім сторонам (усе зберігається локально).
3. *Store listing*: тексти й графіка з `fastlane/metadata/android/uk-UA/` (назва ≤ 30, короткий опис ≤ 80, повний ≤ 4000 символів,
   іконка 512×512, feature graphic 1024×500, скріншоти телефона 2–8 шт.).
4. *Testing → Internal testing*: завантажити `app-prod-release.aab`, додати тестувальників, нотатки до випуску з `changelogs/6.txt`.
5. Після перевірки — *Closed testing* (обмежена група), далі *Production* з поступовим розгортанням (наприклад, 20 %).
6. Кожен наступний випуск: збільшити `versionCode`/`versionName`, оновити changelog, зберегти `mapping.txt`.
