# リリース版 (Google Play 用の AAB) の作り方

Google Play には、アップロード鍵で署名した AAB (Android App Bundle) を上げます。
端末に配る APK の署名は、Google Play がアプリ署名鍵で付け直します (Play アプリ署名)。
このリポジトリの設定は、アップロード鍵で AAB に署名するところまでです。

## 1. アップロード鍵を作る (最初の 1 回だけ)

鍵ストアはリポジトリの外に置きます (`.gitignore` で `*.jks`・`*.keystore` は除いていますが、
間違って入れないように外に置きます)。パスワードと名前は keytool が聞いてきます。

```powershell
New-Item -ItemType Directory -Force "$HOME\.android-keys"
```

```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore "$HOME\.android-keys\shitate-upload.jks" -storetype PKCS12 -keyalg RSA -keysize 4096 -validity 10000 -alias upload
```

- 鍵ストアの形式は PKCS12 なので、鍵のパスワードは鍵ストアのパスワードと同じになります
- 鍵ストアとパスワードは、リポジトリとは別の場所 (パスワード管理アプリなど) に控えます。
  アップロード鍵をなくしても、Play Console からアップロード鍵の再設定を頼めますが、時間がかかります

## 2. keystore.properties を作る (最初の 1 回だけ)

リポジトリの直下に `keystore.properties` を作ります。Git には入りません (`.gitignore` 済み)。
パスは `\` ではなく `/` で区切ります (`\` は Properties の書き方で特別な意味になるため)。

```properties
storeFile=C:/Users/<ユーザー名>/.android-keys/shitate-upload.jks
storePassword=<鍵ストアのパスワード>
keyAlias=upload
keyPassword=<鍵ストアのパスワード>
```

`app/build.gradle.kts` がこのファイルを読み、リリース版に署名します。
ファイルが無い・足りないまま AAB を作ろうとすると、`checkReleaseSigning` がビルドを止めます
(debug 版のビルドと単体テストには影響しません)。

## 3. バージョンを上げる

Google Play には、前に上げたものより大きい `versionCode` しか上げられません。
`app/build.gradle.kts` の `defaultConfig` の `versionCode` (整数) を 1 つ上げ、
`versionName` (画面に出す版、例: `0.1.0`) も合わせて直します。

## 4. AAB を作る

辞書とモデル (`engine-assets/`) を取得してから作ります。

```powershell
pwsh tools/fetch_engine_assets.ps1
```

```powershell
.\gradlew.bat :app:bundleRelease
```

できたもの: `app/build/outputs/bundle/release/app-release.aab`

- ネイティブのシンボルの表 (`debugSymbolLevel = "SYMBOL_TABLE"`) も AAB に入ります。
  Google Play のクラッシュの報告で、エンジンの関数名が見えるようになります
- 署名を確かめるには:

  ```powershell
  & "C:\Program Files\Android\Android Studio\jbr\bin\jarsigner.exe" -verify -verbose:summary app\build\outputs\bundle\release\app-release.aab
  ```

## 5. Google Play Console に上げる

1. アプリ (パッケージ名 `app.shitate.ime`) の「テストとリリース」から、まず内部テストのトラックを選ぶ
2. 新しいリリースを作り、`app-release.aab` を上げる。初回は Play アプリ署名の利用に同意する
3. 内部テストのテスターとして自分を登録し、Play ストアから入れて動きを確かめてから、製品版へ進める

## 端末でリリース版の APK を試すとき

`.\gradlew.bat :app:assembleRelease` でアップロード鍵で署名した APK
(`app/build/outputs/apk/release/app-release.apk`) もできます。
ただし debug 版とは署名が違うので、debug 版を消してから入れる必要があります
(消すと、端末の中の設定・ユーザー辞書・学習も消えます)。
