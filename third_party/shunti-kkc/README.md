# shunti-kkc (取り込んだ変換エンジン)

shunti IME のかな漢字変換エンジン (shuntelligence の推論エンジン) のうち、
このアプリで使うソースだけを写したものです。

| 項目 | 内容 |
|---|---|
| 取得元 | https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next |
| ブランチ | `claude/harmonyos-japanese-ime-app-3OaxO` (リポジトリの既定ブランチ) |
| コミット | `aae49a98857718f1bf8345ad67bf0fdc8629dadf` (2026-12-26、タグ `android-v1.4.0`) |
| ライセンス | ソース: MIT (`LICENSE`)。辞書・モデルは下記 |

## 写したファイル

`src/` は取得元の `entry/src/main/cpp/` から、次のファイルを**改変せずに**写しています。

- `engine.cpp` / `engine.h` / `engine_simd.h` — 変換エンジン本体と公開 API (`kkc_*`)
- `glide.cpp` / `glide.h` / `glide_nn.cpp` / `glide_nn.h` — なぞり入力 (engine.cpp が参照するためビルドに必要)
- `pos_voice.h` / `voice_ph.inc` — 音声入力用の表 (engine.cpp が include するため必要)
- `ai_learn.h` — 個人化学習 (将来 JNI から使う予定。現状は未使用)

`src/pos_classes.h` だけは、取得元の PC 版 `desktop/core/pos_classes.h` から**改変せずに**写しています
(品詞 ID ごとの文節の分類の表。mozc の id.def から生成されたもの。JNI で変換の結果を文節にまとめるのに使う)。

`LICENSE` / `THIRD_PARTY_NOTICES.md` / `DATA_SOURCES.md` / `ai_assets.json` も取得元の同じコミットから写しています。

`app/src/main/assets/emoji_table.tsv` (絵文字・顔文字の表) は、取得元の Android 版の
`android/app/src/main/assets/hmos_tables.json` の `EMOJI_MAP`・`KAOMOJI_MAP` から
`tools/gen_emoji_table.ps1` で作っています (読みごとに 1 行にまとめる形に変えただけで、中身は変えていない)。
`app/src/main/assets/keyboard_layout.tsv` (画面のキーボードの配置と記号・絵文字の一覧) も同じ `hmos_tables.json` の
`FLICK_GRID`・`ALPHA_GRID`・`NUM_FLICK_GRID`・`SYM_TABS`・`SYMBOL_CATEGORIES`・`EMOJI_TABS`・`EMOJI_CATEGORIES`・
`DEFAULT_RECENT_SYMBOLS` から `tools/gen_keyboard_layout.ps1` で作っています (中身は変えていない)。
この 2 つは、前に取り込んだコミット `913605be286af133c5612141ff3ec26d226aba0e` (2026-12-15) の `hmos_tables.json` から作ったままです。
`emoji_table.tsv` の元の表は、いまのコミットでも同じです。`keyboard_layout.tsv` は、元の絵文字の一覧が増えていますが、まだ取り込んでいません。

取得元の Android 用 JNI (`android/app/src/main/cpp/jni.cpp`) は写さず、
このアプリ用の JNI (`app/src/main/cpp/kkc_jni.cpp`) を別に書いています。

## 辞書とモデル

辞書とモデルはリポジトリに含めず、`tools/fetch_engine_assets.ps1` で取得元の
GitHub Releases (`shuntelligence-v9`) から `engine-assets/` に取得します (SHA-256 を検証)。

| ファイル | 大きさ | ライセンス |
|---|---|---|
| `kkc_lex.bin` (辞書 shuntorge) | 約 96MB | 全体は CC BY-SA 4.0 (Wikipedia・JMdict 由来の語を含む)。内訳は `DATA_SOURCES.md` |
| `kkc_model.bin` (shuntelligence S9、標準) | 約 8.3MB | MIT |
| `kkc_model_light.bin` (shuntelligence XS6、軽量) | 約 2.7MB | MIT |

アプリ内のライセンス表示は、このフォルダの文書をそのまま使わず、アプリに入っている部分だけを
`app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md` に書いています (ルールは `docs/license-notices.md`)。
このフォルダの `LICENSE`・`THIRD_PARTY_NOTICES.md`・`DATA_SOURCES.md` は取得元の記録で、アプリには入れません。

## 更新するとき

1. 取得元の新しいコミットから同じファイル (`desktop/core/pos_classes.h` を含む) を写し、上の表のコミットを書き換える
2. `ai_assets.json` も写し、`tools/fetch_engine_assets.ps1` で取得し直す。
   絵文字・顔文字の表と画面のキーボードの配置も、取得元の `hmos_tables.json` を渡して
   `tools/gen_emoji_table.ps1 <hmos_tables.json> <コミット>`・`tools/gen_keyboard_layout.ps1 <hmos_tables.json> <コミット>` で作り直す
3. `engine.h` の API に変更がないか確認し、必要なら `app/src/main/cpp/kkc_jni.cpp` を直す
4. 取得元の `THIRD_PARTY_NOTICES.md`・`DATA_SOURCES.md` の差分を見て、アプリのライセンス表示を
   `docs/license-notices.md` に従って直す
