<p align="center"><img src="docs/icon.svg" width="128" alt="Shitate IME のアイコン"></p>

# Shitate IME

外付けキーボードでの入力を中心にした、Android の日本語入力 (IME) です。
ローマ字表とキー設定を自分で仕立てて使えます。
かな漢字変換には [shunti IME](https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next) の変換エンジンを使っています。

開発中です (v0.1.0)。

## できること

- **外付けキーボードでの入力**: 物理キーボードで打つと、画面の下に候補の帯だけを出します。押している修飾キーと Caps Lock も帯に出ます。
- **画面のキーボード**: 外付けキーボードが無いときは、12 キーのフリックで打てます。英字・数字の面、記号・絵文字の一覧もあります。かな入力の数字の面で打った数字は読みに入り、かなと一緒に変換できます (かなの面の「あa1」の上フリックで、読みを残したまま数字の面へ)。キーを押すと上下左右にフリックで入る字が出て、フリックした向きの字の色が変わります。変換中は ◀▶ で文節を移り、◀ の下フリックで文節を縮め、▶ の上フリックで伸ばせます。候補の帯の右端の ⚙ から設定を開けます。候補があるときは右端が ▾ になり、押すとキーボードの場所に候補を一覧で出します。英字の面では、打ちかけの英単語から英単語の予測を出します (wordfreq の上位 3 万語と、確定した英単語の学習から)。英字の面の a/A は、押すと打った最後の字の大文字・小文字を替え (打ちかけが無ければ次の 1 字を大文字)、上フリックでずっと大文字 (もう一度上フリックするまで) を入り切りします。
- **ローマ字表の編集**: 「c + 母音でか行」「cya できゃ」のように、入力と出力の組を自由に足し替えできます。
- **キー設定の編集**: 状態 (直接入力・入力前・入力中・変換中) ごとに、キーと動作の組を設定できます。Ctrl + 任意のキーにも割り当てられます。
- **ファイルへの書き出しと読み込み**: ローマ字表とキー設定を TSV のファイルで保存・共有できます (UTF-8 / UTF-16 / Shift_JIS を読めます)。
- **変換**: 文節の移動と区切り直し、選んでいる文節までの確定、F6〜F10 の字の種類の変換 (ひらがな・カタカナ・半角カタカナ・全角英数・半角英数)、入力中の予測変換、変換の学習、ユーザー辞書、記号・絵文字・顔文字の候補 (「やじるし」「かっこ」「おこる」など)、数字の候補 (2026 → 2,026・二千二十六・２０２６、12 → ⑫・Ⅻ・壱拾弐、3.14 → ３．１４・三・一四、「きょう」「いま」で日付・時刻。数字を全角にする設定でも半角・漢数字の候補を出します)。
- **再変換と確定の取り消し**: 選んだ文字列 (選んでいなければ直前に確定した文字列) を変換し直せます。読みが分かるのは、その入力欄で確定した文字列と、かなだけの文字列です。確定の直後なら、確定を取り消して変換中に戻せます。
- **定型文とクリップボードの履歴**: 何も打っていないときに候補の帯の 📋 を押すと、コピーした文 (1 時間で消えます。長押しで固定・定型文に登録・削除) と定型文を出し、押して入れられます。外付けキーボードでは帯に並べ、Ctrl+Shift+V でも出せます (矢印・Tab で選び、Enter か数字で入れる)。機密の印が付いたコピーと、パスワードなどの欄でのコピーは残しません。定型文は設定で追加・直し・並べ替えができ、ファイルに書き出し・読み込みできます。
- **設定**: 句読点の組 (、。／，．など) と数字・記号・スペースの全角・半角、画面のキーボードの配色 (標準・壁紙の色・墨と黄金・ライト・ダーク・カスタムの 5 色) と高さ (80〜130%)、画面のキーボードの字の出し方 (キーの真ん中の字だけか、上下左右の字も出すか)・押したときの上下左右の字の表示と振動、画面のテーマ (端末に合わせる・ライト・ダーク)、クリップボードの履歴の入り切りと消去、学習の入り切りとリセット、ライセンスの表示。

## 使い方

1. アプリを入れ、アプリの設定から「キーボードの設定を開く」で Shitate IME を有効にします。
2. 「キーボードを切り替える」で Shitate IME を選びます。
3. ローマ字表とキー設定は、アプリの設定の「ローマ字表とキー設定を編集」で編集します。保存すると次の入力から使われます。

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
| 確定の取り消し (確定の直後) | 既定は無し (キー設定で `UndoCommit` を割り当てる) |

全体は [keymap_default.tsv](app/src/main/assets/keymap_default.tsv)、ローマ字表は [romaji_default.tsv](app/src/main/assets/romaji_default.tsv) にあります。

## ビルド

必要なもの:

- JDK 17
- Android SDK (compileSdk 36)。NDK 27.2.12479018 と CMake は Gradle が入れます
- PowerShell (辞書とモデルの取得に使います)

対応する端末は Android 8.0 (API 26) 以降、arm64-v8a と x86_64 です。

```powershell
pwsh tools/fetch_engine_assets.ps1
```

辞書とモデル (約 110 MB) を取得元の GitHub Releases から `engine-assets/` に取り、SHA-256 を確かめます。リポジトリには入っていません。

```powershell
.\gradlew.bat :app:assembleDebug
```

単体テストは `.\gradlew.bat :app:testDebugUnitTest` で走ります。

Google Play 用のリリース版 (署名した AAB) の作り方は [docs/release.md](docs/release.md) にあります。

## ディレクトリ

| パス | 内容 |
|---|---|
| `app/` | Android アプリ (IME・設定画面・JNI) |
| `third_party/shunti-kkc/` | 変換エンジンのソースの写し (取得元のコミットは中の README.md) |
| `tools/fetch_engine_assets.ps1` | 辞書とモデルの取得 |
| `tools/engine-cli/` | PC で変換エンジンを試す CLI |
| `tools/gen_english_words.py` | 英単語の予測の一覧 (`assets/english_words.tsv`) を wordfreq から作る |
| `icon/` | アプリのアイコンの元データ |
| `docs/license-notices.md` | アプリ内のライセンス表示を保守するルール |
| `docs/release.md` | リリース版 (Google Play 用の AAB) の作り方 |
| `docs/icon.svg` | README に出すアイコン (`icon/icon.svg` に背景を付けたもの) |

## ライセンス

Shitate IME 自身のコードは [MIT License](LICENSE) です。

次のものはそれぞれのライセンスに従います。

- 変換エンジン shunti-kkc (`third_party/shunti-kkc/`): MIT License
- AI モデル shuntelligence: MIT License
- 辞書 shuntorge: CC BY-SA 4.0 (Wikipedia 日本語版・JMdict などに由来する語を含みます)
- アプリのアイコンの「あ」の字形: Noto Sans JP、SIL Open Font License 1.1
- 英単語の予測の一覧 (`app/src/main/assets/english_words.tsv`): wordfreq のデータから作ったもので CC BY-SA 4.0 (SUBTLEX などに由来します)

アプリに入っているもののライセンス表示の全体は [THIRD_PARTY_NOTICES.md](app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md) にあり、アプリの設定の「ライセンス」でも見られます。
