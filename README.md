<p align="center"><img src="docs/play/feature-1024x500.png" width="640" alt="Shitate IME: 外付けキーボードを使った日本語入力を、自分仕立てに。"></p>

# Shitate IME

Android で物理キーボードをストレスなく使えるようにすることを最優先に考えた日本語入力 (IME) です。  
ローマ字テーブルとキーバインド設定を自由に細かく設定することが可能で、日本語入力環境を自分専用に仕立て上げることが可能です。  
かな漢字変換には [shunti IME](https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next) の変換エンジンを使っています。

[Google Play](https://play.google.com/store/apps/details?id=app.shitate.ime) で公開しています。

## できること

### 外付けキーボード

- 画面の下に候補の帯だけを出し、アプリの画面を広く使えます。直接入力でも、英単語の予測が出ます
- 日本語キーボードは、JIS 配列を選んで使えます ([選び方](docs/keybindings.md#日本語-jis-キーボードを使う))

### ローマ字テーブルとキーバインド設定

- 「c + 母音でか行」「cya できゃ」のように、ローマ字の組を自由に足し替えできます ([ローマ字テーブルの書き方](docs/romaji-table.md))
- 直接入力・入力前・入力中・変換中の状態ごとに、どのキーで何をするかを決められます ([キーバインド設定の書き方](docs/keybindings.md))
- どちらもファイル (TSV) に書き出して、保存・共有できます

### 変換と学習

- 文節の操作、予測、字の種類の変換、数字・日付・記号の候補、再変換と確定の取り消し
- 選び直した変換を覚えます。変換できない語を分けて 2 回確定すると、その語も覚えます。前の文に合わせて選ぶ AI 学習 (既定はオフ) もあります
- くわしくは [変換と学習](docs/conversion.md) と [ユーザー辞書](docs/user-dictionary.md) を見てください

### 画面のキーボード

- 外付けキーボードが無いときは、12 キーのフリックで打てます。英字・数字の面と、記号・絵文字の一覧もあります
- 配色・高さ・字の大きさや、広い画面での置き場所を選べます。キーを押したときの振動 (既定はオン) と音 (既定はオフ) も切り替えられます
- くわしくは [画面のキーボード](docs/touch-keyboard.md) を見てください

### 定型文とクリップボードの履歴

- コピーした文 (1 時間で消えます) と定型文を、候補の帯の 📋 か Ctrl+Shift+V で入れられます ([定型文とクリップボードの履歴](docs/clipboard.md))

### ランチャー

- 外付けキーボードの Alt+X で、名前を打ってアプリを起動できます。1.1.0 より後の版で使えます ([ランチャー](docs/launcher.md))

### バックアップ

- 学習・辞書・定型文・設定を 1 つのファイルに書き出して戻せます。Android の自動バックアップにも入ります ([困ったときとバックアップ](docs/troubleshooting.md))

## 使い方

1. アプリを入れ、アプリの設定から「キーボードの設定を開く」で Shitate IME を有効にします。
2. 「キーボードを切り替える」で Shitate IME を選びます。
3. ローマ字テーブルとキーバインド設定は、アプリの設定の「ローマ字テーブルとキーバインド設定を編集」で編集します。保存すると、次に入力欄を選んだときから使われます。

### 既定のキー

| 操作 | キー |
|---|---|
| かな入力と直接入力の切り替え | Ctrl+Space、半角/全角、Alt+` |
| かな入力にする・直接入力にする | 変換・かな / 無変換・英数 |
| 変換する | Space、変換 |
| 次の候補・前の候補 | Space・↓・Tab / Shift+Space・↑・Shift+Tab |
| 候補を 10 個ずつ送る・戻す (変換中) | PageDown / PageUp |
| 確定 | Enter、Ctrl+M |
| 選んでいる文節までを確定 | Ctrl+↓ |
| 文節を移る | ← →、Ctrl+B / Ctrl+F |
| 文節を縮める・伸ばす | Shift+← →、Ctrl+I / Ctrl+O |
| 字の種類を変える | F6〜F10 |
| 取り消し | Esc、Ctrl+G |
| 再変換 (入力前) | 変換、Shift+Space |
| ランチャーを開く・閉じる (何も打っていないとき。1.1.0 より後の版) | Alt+X / Esc、Alt+X |
| 確定の取り消し (確定の直後) | 既定は無し (キーバインド設定で `UndoCommit` を割り当てる) |

全体は [keymap_default.tsv](app/src/main/assets/keymap_default.tsv)、ローマ字テーブルは [romaji_default.tsv](app/src/main/assets/romaji_default.tsv) にあります。
キーの割り当ての変え方は [キーバインド設定の書き方](docs/keybindings.md)、ローマ字の変え方は [ローマ字テーブルの書き方](docs/romaji-table.md) を見てください。

## ビルド

必要なもの:

- JDK 17
- Android SDK (compileSdk 36)。NDK 27.2.12479018 と CMake は Gradle が入れます
- PowerShell (辞書とモデルの取得に使います)

対応する端末は Android 12 (API 31) 以降、arm64-v8a と x86_64 です。

```powershell
pwsh tools/fetch_engine_assets.ps1
```

辞書とモデル (約 110 MB) を取得元の GitHub Releases から `engine-assets/` に取り、SHA-256 を確かめます。リポジトリには入っていません。

```powershell
.\gradlew.bat :app:assembleDebug
```

単体テストは `.\gradlew.bat :app:testDebugUnitTest` で走ります。

Google Play 用のリリース版 (署名した AAB) の作り方は [docs/release.md](docs/release.md) に、Play の掲載情報と申告の答えは [docs/play-listing.md](docs/play-listing.md) にあります。

## ディレクトリ

| パス | 内容 |
|---|---|
| `app/` | Android アプリ (IME・設定画面・JNI) |
| `third_party/shunti-kkc/` | 変換エンジンのソースの写し (取得元のコミットは中の README.md) |
| `tools/fetch_engine_assets.ps1` | 辞書とモデルの取得 |
| `tools/engine-cli/` | PC で変換エンジンを試す CLI |
| `tools/gen_english_words.py` | 英単語の予測の一覧 (`assets/english_words.tsv`) を wordfreq から作る |
| `tools/build_site.py` | `docs/` の md から `site/` の文書のページを作る。ずれとリンク切れも確かめる。テストは `tools/test_build_site.py` |
| `icon/` | アプリのアイコンの元データ |
| `CHANGELOG.md` | 版ごとの変更履歴 |
| `docs/license-notices.md` | アプリ内のライセンス表示を保守するルール |
| `docs/release.md` | リリース版 (Google Play 用の AAB) の作り方 |
| `docs/play-listing.md`、`docs/play/` | Google Play の掲載情報・申告の答えと、掲載に使う画像 |
| `docs/privacy-policy.md` | プライバシーポリシーの元。Play とアプリの設定からは、同じ中身のサイトのページ (https://shitate.jumbleq.io/privacy.html) を開く |
| `docs/icon.svg` | 背景付きのアイコン (`icon/icon.svg` に背景を付けたもの。Play のアイコン `docs/play/icon-512.png` の元) |
| `site/` | GitHub Pages のサイト (https://shitate.jumbleq.io/)。`.github/workflows/pages.yml` が main への push で出す。文書のページは `docs/` の md から作るので、直接直さず、md を直したら `python tools/build_site.py` で作り直す |

## ライセンス

Shitate IME 自身のコードは [MIT License](LICENSE) です。打った文字などの扱いは [プライバシーポリシー](docs/privacy-policy.md) を見てください (このアプリは打った文字を外へ送りません)。

次のものはそれぞれのライセンスに従います。

- 変換エンジン shunti-kkc (`third_party/shunti-kkc/`): MIT License
- AI モデル shuntelligence: MIT License
- 辞書 shuntorge: CC BY-SA 4.0 (Wikipedia 日本語版・JMdict などに由来する語を含みます)
- アプリのアイコンの「あ」の字形: Noto Sans JP、SIL Open Font License 1.1
- 英単語の予測の一覧 (`app/src/main/assets/english_words.tsv`): wordfreq のデータから作ったもので CC BY-SA 4.0 (SUBTLEX などに由来します)

アプリに入っているもののライセンス表示の全体は [THIRD_PARTY_NOTICES.md](app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md) にあり、アプリの設定の「ライセンス」でも見られます。
