# ライセンス表示のルール

Shitate IME のアプリ内の「ライセンス」画面に出す、第三者のソフトウェアとデータの
ライセンス表示を保守するためのルールです。
依存やデータを足す・変える・外す実装をするときは、このルールに従ってライセンス表示も
同じ変更の中で直します。

## 表示に使うファイル

| ファイル | 内容 |
|---|---|
| `app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md` | 一覧と、項目ごとの著作権表示・ライセンスの文。手で保守する |
| `app/src/main/assets/licenses/Apache-2.0.txt` | Apache License 2.0 の全文。Apache 2.0 の項目が 1 つでもある間は置いておく |
| `app/src/main/java/app/shitate/ime/LicenseActivity.kt` | 上の 2 つをそのまま表示する。ファイルを足したら `FILES` にも足す |
| `app/src/main/res/values/strings.xml` の `license_intro` | 画面の冒頭の要約 (Shitate IME 自身のライセンスとソースの URL、エンジン・モデル・辞書のライセンス)。自身のライセンスはリポジトリの `LICENSE` と合わせる |

`third_party/shunti-kkc/` の `LICENSE`・`THIRD_PARTY_NOTICES.md`・`DATA_SOURCES.md` は
取得元の記録として残しているだけで、アプリには入れません。
取得元の文書は shunti IME のプロジェクト全体 (HarmonyOS 版・PC 版のフォントや辞書なども含む)
についての記載なので、そのまま表示しないでください。

## 原則

1. **APK に入っているものだけを書く**。入っていないものは書かない。外したものは消す。
2. **APK に入っているものは漏れなく書く**。自分で書いたコード以外は、ライセンスの条件で表示が
   要らないものも一覧には載せる (例: LLVM libc++)。
3. 1 つの項目には、名前・アプリの中のもの (APK の中のパス)・著作権表示・ライセンス名・
   ライセンスの文 (下の「ライセンスごとの書き方」) を書く。
4. 出典が帰属表示の文言を指定していれば、その文言のとおりに書く (例: Wikipedia の
   "Wikipedia contributors, Japanese Wikipedia")。
5. データを加工して入れたときは、加工したことを書く (CC BY / CC BY-SA の条件)。
6. 依存やデータの変更と、ライセンス表示の変更は同じコミットに入れる。

## 見直しが必要になる変更

次のどれかに当たる実装では、ライセンス表示を見直します。

- [ ] `app/build.gradle.kts` などの `implementation` / `runtimeOnly` / `api` の依存を足す・
      上げる・外す (`testImplementation` などの APK に入らない依存は対象外)
- [ ] Gradle や Kotlin のプラグインを上げて、Kotlin 標準ライブラリなど自動で入る依存が変わる
- [ ] `app/src/main/cpp/CMakeLists.txt` にソースや静的ライブラリを足す、NDK の STL の設定を変える
- [ ] `assets/`・`res/`・`engine-assets/` に第三者の辞書・モデル・フォント・画像・音などを足す・替える
- [ ] `third_party/shunti-kkc/` を取り込み直す、辞書やモデルのリリースを替える
      (取得元の `THIRD_PARTY_NOTICES.md`・`DATA_SOURCES.md` の差分のうち、APK に入るもの
      (`libkkc.so` のソース、`kkc_lex.bin`、`kkc_model*.bin`) に関わる部分を反映する。
      取得元のコミットとリリースの名前も一覧の冒頭で直す)
- [ ] 外部のコードの一部をコピーして使う (ファイルの先頭のライセンスの表示も残す)

## 確かめ方

依存やデータを変えたら、ビルドした APK で次を確かめます。

1. APK に入っているファイルを見る。`lib/`・`assets/`・`kotlin/` などで、一覧に無いものが無いか。

   ```powershell
   & "$env:LOCALAPPDATA\Android\Sdk\build-tools\<版>\aapt2.exe" dump badging app\build\outputs\apk\debug\app-debug.apk
   tar -tf app\build\outputs\apk\debug\app-debug.apk
   ```

2. 実行時の依存を見る。出てきたライブラリがすべて一覧にあるか。

   ```powershell
   .\gradlew.bat :app:dependencies --configuration releaseRuntimeClasspath
   ```

3. ネイティブのソースを見る。`CMakeLists.txt` の `add_library` に並ぶソースと、
   リンクする静的ライブラリが一覧にあるか。
4. アプリの設定 →「ライセンス」を開き、足した項目が出ていて、外した項目が消えていることを見る。

## ライセンスごとの書き方

| ライセンス | 書くこと |
|---|---|
| MIT・BSD・ISC など | 著作権表示と許諾の文の全文 |
| Apache License 2.0 | 著作権表示と「全文は下の Apache License 2.0」。取得元に `NOTICE` ファイルがあれば、その内容も載せる |
| CC BY・CC BY-SA | 帰属表示 (作者・題名など出典の指定どおり)、ライセンスの URL、加工したかどうか。全文は URL で足りる |
| パブリックドメイン・CC0 | 表示の義務は無いが、出典として名前と URL を書く |
| 独自の条件 (IPAdic、SCOWL、Unicode など) | その条件の文の全文 |
| GPL・LGPL・AGPL・ライセンスが分からないもの | 入れる前に相談する (アプリ全体の配布の条件に関わるため) |
