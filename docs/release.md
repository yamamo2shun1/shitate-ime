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

- 一度 Play Console に上げた `versionCode` は、そのリリースを公開しなくても、二度と使えません。
  内部テストに上げ直すたびに (中身の小さな直しでも) 1 つ上げます
- 版の変更は、機能の変更とは別のコミットにします
- [CHANGELOG.md](../CHANGELOG.md) の「未公開」は、ここでは版の見出しに替えません。公開しないまま次の版にまとめることが
  あるので、製品版の公開を確かめてから替えます (手順は [play-listing.md の「製品版に出す」](play-listing.md#製品版に出す))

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
- 署名を確かめるには (`-certs` で署名者も出します。`-J-Duser.language=en` は、出力を英語にして
  文字化けを避けるためのもので、PowerShell では `'` で囲みます):

  ```powershell
  & "C:\Program Files\Android\Android Studio\jbr\bin\jarsigner.exe" '-J-Duser.language=en' -verify -verbose:summary -certs app\build\outputs\bundle\release\app-release.aab
  ```

  「jar verified.」と、署名者にアップロード鍵の名前 (`CN=...`) が出れば正しく署名できています

## 5. Google Play Console に上げる

1. アプリ (パッケージ名 `app.shitate.ime`) の「テストとリリース」から、まず内部テストのトラックを選ぶ
2. 新しいリリースを作り、`app-release.aab` を上げる。初回は Play アプリ署名の利用に同意する
3. リリースノートを書く。言語ごとにタグで囲む:

   ```
   <ja-JP>
   変えたことを 1〜3 行で
   </ja-JP>
   ```

4. 「次へ」で出る警告のうち、次の 2 つはこのアプリでは気にしなくてよい (エラーでなければ「保存して公開」へ進める)
   - 難読化解除ファイル (mapping.txt) が無い: R8 でコードを縮めていない (`isMinifyEnabled = false`) ため
   - ネイティブのデバッグシンボルについての警告: シンボルの表は AAB に入れている (4. を参照)
5. 内部テストのテスターのリストに自分の Google アカウント (Play ストアで使うもの) を入れる
6. 「テスター」の「ウェブで参加」のリンクを端末で開き、「テスターになる」を押す (最初の 1 回だけ)。
   その後、リンクの先の Play ストアのページから入れる
7. 動きを確かめてから、製品版へ進める (掲載情報・申告の答えと製品版に出す手順は [play-listing.md](play-listing.md))

- 公開した直後は、Play ストアで「アイテムが見つかりません」などのエラーになることがある。
  数分〜数十分待ってから開き直す
- 2 回目からは、Play ストアのアプリの更新に出る (出ないときは Play ストアのアプリのページを開き直す)

## 端末に debug 版と Play 版を入れ替えるとき

Play から入れた版は Play アプリ署名の鍵、`assembleDebug` の版は debug の鍵で署名されていて、署名が違います。
署名が違う版は上から入れられない (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) ので、入れ替えるには前の版を消します。
消すと、端末の中の設定・ユーザー辞書・学習も消えます。

- Play 版を入れている端末で試すときは、`versionCode` を上げた AAB を内部テストに上げて、Play から更新するのが早い
- どうしても入れ替えるときは、先に設定の「バックアップを書き出す」で書き出し、入れ替えた後に「バックアップから戻す」で戻す
- Android の自動バックアップ (学習・AI 学習・ユーザー辞書・定型文・ローマ字テーブルとキーバインド設定・設定。res/xml の data_extraction_rules.xml) は、
  Play から入れ直したときには戻るが、adb で入れた debug 版には自動では戻らない。いつ保存されるかも選べないので、入れ替えにはファイルのバックアップを使う

## 端末でリリース版の APK を試すとき

`.\gradlew.bat :app:assembleRelease` でアップロード鍵で署名した APK
(`app/build/outputs/apk/release/app-release.apk`) もできます。
ただし debug 版とは署名が違うので、debug 版を消してから入れる必要があります
(消すと、端末の中の設定・ユーザー辞書・学習も消えます)。
