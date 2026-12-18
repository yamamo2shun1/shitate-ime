# Shitate IME に含まれる第三者のソフトウェアとデータ

Shitate IME のアプリに入っているものだけを載せています。

- 変換エンジン shunti-kkc (lib/*/libkkc.so) と、ユーザー辞書の品詞の表、絵文字・顔文字の表 (assets/emoji_table.tsv)、画面のキーボードの配置と記号・絵文字の一覧 (assets/keyboard_layout.tsv) — MIT License
- AI モデル shuntelligence (assets/kkc_model.bin、assets/kkc_model_light.bin) — MIT License
- 辞書 shuntorge (assets/kkc_lex.bin) — CC BY-SA 4.0 (内訳は 3.)
- Kotlin 標準ライブラリ — Apache License 2.0
- LLVM libc++ (lib/*/libkkc.so に静的リンク) — Apache License 2.0 with LLVM Exceptions
- フォント Noto Sans JP の「あ」の字形 (アプリのアイコン res/drawable/ic_launcher_foreground.xml、res/drawable/ic_launcher_monochrome.xml) — SIL Open Font License 1.1
- 英単語の予測の一覧 wordfreq (assets/english_words.tsv) — CC BY-SA 4.0 (内訳は 7.)

変換エンジン・モデル・辞書の取得元:
https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next
(コミット 913605be286af133c5612141ff3ec26d226aba0e、辞書とモデルはリリース shuntelligence-v9)

## 1. 変換エンジン shunti-kkc — MIT License

shunti IME のかな漢字変換エンジンのソース (engine.cpp ほか) を改変せずにビルドしたものです。ユーザー辞書の品詞の代表語と活用の語尾の表 (アプリのコードの UserDictionary.kt) は、shunti IME の Android 版 (android/app/src/main/java/com/shunti/japaneseime/UserDict.kt) から取っています。絵文字・顔文字の表 (assets/emoji_table.tsv) は、shunti IME の Android 版の表 (android/app/src/main/assets/hmos_tables.json の EMOJI_MAP と KAOMOJI_MAP) を、読みごとに 1 行にまとめる形に変えたものです。画面のキーボードの配置と記号・絵文字の一覧 (assets/keyboard_layout.tsv) は、同じ表の FLICK_GRID・ALPHA_GRID・NUM_FLICK_GRID・SYM_TABS・SYMBOL_CATEGORIES・EMOJI_TABS・EMOJI_CATEGORIES・DEFAULT_RECENT_SYMBOLS を、中身を変えずに TSV の形にしたものです。品詞の表の一部 (pos_voice.h、pos_classes.h) は mozc の id.def から作られています (mozc の表示は 3. の「mozc」)。

```
MIT License

Copyright (c) 2026 shuntilettuce

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## 2. AI モデル shuntelligence — MIT License

標準 (S9、kkc_model.bin) と軽量 (XS6、kkc_model_light.bin) の 2 つです。著作権表示と許諾の文は 1. と同じです (Copyright (c) 2026 shuntilettuce)。モデルの重みには、学習に使った文章そのものは含まれていません。

## 3. 辞書 shuntorge — CC BY-SA 4.0

辞書のファイル kkc_lex.bin は、Wikipedia 日本語版と JMdict/EDICT に由来する部分を含むため、全体が Creative Commons Attribution-ShareAlike 4.0 International (https://creativecommons.org/licenses/by-sa/4.0/) で配布されています。Shitate IME は辞書を改変せずに使っています。辞書の各部分の出どころとライセンスは次のとおりです。

### mozc — BSD-3-Clause

語・品詞のつながりのコスト、記号・絵文字・顔文字の表 (https://github.com/google/mozc の src/data/)。

```
Copyright 2010-2018, Google Inc.
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

  * Redistributions of source code must retain the above copyright
    notice, this list of conditions and the following disclaimer.
  * Redistributions in binary form must reproduce the above
    copyright notice, this list of conditions and the following disclaimer
    in the documentation and/or other materials provided with the
    distribution.
  * Neither the name of Google Inc. nor the names of its
    contributors may be used to endorse or promote products derived from
    this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

### IPAdic (mozc の辞書に含まれる語) — NAIST / ICOT

```
Copyright 2000, 2001, 2002, 2003 Nara Institute of Science
and Technology.  All Rights Reserved.

Use, reproduction, and distribution of this software is permitted.
Any copy of this software, whether in its original form or modified,
must include both the above copyright notice and the following
paragraphs.

Nara Institute of Science and Technology (NAIST),
the copyright holders, disclaims all warranties with regard to this
software, including all implied warranties of merchantability and
fitness, in no event shall NAIST be liable for
any special, indirect or consequential damages or any damages
whatsoever resulting from loss of use, data or profits, whether in an
action of contract, negligence or other tortuous action, arising out
of or in connection with the use or performance of this software.

A large portion of the dictionary entries
originate from ICOT Free Software.  The following conditions for ICOT
Free Software applies to the current dictionary as well.

Each User may also freely distribute the Program, whether in its
original form or modified, to any third party or parties, PROVIDED
that the provisions of Section 3 ("NO WARRANTY") will ALWAYS appear
on, or be attached to, the Program, which is distributed substantially
in the same form as set out herein and that such intended
distribution, if actually made, will neither violate or otherwise
contravene any of the laws and regulations of the countries having
jurisdiction over the User or the intended distribution itself.

NO WARRANTY

The program was produced on an experimental basis in the course of the
research and development conducted during the project and is provided
to users as so produced on an experimental basis.  Accordingly, the
program is provided without any warranty whatsoever, whether express,
implied, statutory or otherwise.  The term "warranty" used herein
includes, but is not limited to, any warranty of the quality,
performance, merchantability and fitness for a particular purpose of
the program and the nonexistence of any infringement or violation of
any right of any third party.

Each user of the program will agree and understand, and be deemed to
have agreed and understood, that there is no warranty whatsoever for
the program and, accordingly, the entire risk arising from or
otherwise connected with the program is assumed by the user.

Therefore, neither ICOT, the copyright holder, or any other
organization that participated in or was otherwise related to the
development of the program and their respective officials, directors,
officers and other employees shall be held liable for any and all
damages, including, without limitation, general, special, incidental
and consequential damages, arising out of or otherwise in connection
with the use or inability to use the program or any product, material
or result produced or otherwise obtained by using the program,
regardless of whether they have been advised of, or otherwise had
knowledge of, the possibility of such damages at any time during the
project or thereafter.  Each user will be deemed to have agreed to the
foregoing by his or her commencement of use of the program.  The term
"use" as used herein includes, but is not limited to, the use,
modification, copying and distribution of the program and the
production of secondary products from the program.

In the case where the program, whether in its original form or
modified, was distributed or delivered to or received by a user from
any person, organization or entity other than ICOT, unless it makes or
grants independently of ICOT any specific warranty to the user in
writing, such person, organization or entity, will also be exempted
from and not be held liable to the user for any such damages as noted
above as far as the program is concerned.
```

### 沖縄辞書 (mozc の辞書に含まれる語) — パブリックドメイン

```
Public Domain Dataです。使用・変更・配布に関しては一切の制限をつけません。
商品などに組み込むことも自由に行なってください。すでにいくつかの辞書には沖縄辞書が採用されています。
勝手ながら、沖縄辞書に寄贈された辞書も in the Public Domain' 扱いとさせていただきます。
```

出典: http://sourceforge.jp/projects/o-dic/

### Wikipedia 日本語版 — CC BY-SA 4.0

人名・組織・作品などの固有名詞とその読み。2026-10-01 のダンプ (https://dumps.wikimedia.org/jawiki/) の記事の冒頭「題名（よみ）」から、題名と読みを抜き出して加工したものです。
帰属表示: "Wikipedia contributors, Japanese Wikipedia"
ライセンス: https://creativecommons.org/licenses/by-sa/4.0/

### JMdict/EDICT — CC BY-SA 4.0

よくある誤読 (げっきょく → 月極 など) と読みの揺れ (ばえる → 映える など)。電子化辞書研究開発グループ (The Electronic Dictionary Research and Development Group, EDRDG) の JMdict/EDICT を、同グループのライセンスに従って使っています。
https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project
ライセンス: https://www.edrdg.org/edrdg/licence.html
(Creative Commons Attribution-ShareAlike 4.0)

### SudachiDict — Apache License 2.0

語の読み。Copyright 2017-2023 Works Applications Co., Ltd.
https://github.com/WorksApplications/SudachiDict
ライセンスの全文は下の「Apache License 2.0」。

### mecab-ipadic-NEologd — Apache License 2.0

英字の語 (Win・GitHub・Excel など) の読み。
Copyright (C) 2015-2019 Toshinori Sato (@overlast)
https://github.com/neologd/mecab-ipadic-neologd
(mecab-user-dict-seed.20200910。はてなキーワード一覧ファイル (株式会社はてな) ほか、NEologd の COPYING に挙げられた出典の表記と読みを含みます)
ライセンスの全文は下の「Apache License 2.0」。

### SCOWL / ESDB — 英単語の一覧

ローマ字で英字のまま打ったときの英単語 (大きさ 35 の語)。
http://wordlist.aspell.net/

```
Copyright 2000-2026 by Kevin Atkinson

Permission to use, copy, modify, distribute, and sell any part of the English
Speller Database (ESDB, previously known as SCOWLv2), or word lists
created from it, is hereby granted without fee, provided that the above
copyright notice appears in all copies and that both the above copyright
notice and this notice appear in supporting documentation.  Kevin Atkinson
makes no representations about the suitability of this database for any
purpose.  It is provided "as is" without express or implied warranty.
```

### The CEFR-J Wordlist Version 1.5

辞書の英単語の候補が足りているかの確認に使われています。
Compiled by Yukio Tono, Tokyo University of Foreign Studies (copyright Tono Laboratory, TUFS).
https://github.com/openlanguageprofiles/olp-en-cefrj

### 日本郵便 郵便番号データ

郵便番号から住所への変換と、町域名の地名。
https://www.post.japanpost.jp/zipcode/
日本郵便株式会社は、郵便番号データについて著作権を主張しないとしています。

### Unicode CLDR / emoji-test.txt — Unicode License v3

絵文字の名前 (cldr-json 48 の日本語 annotations / annotationsDerived) と並び順 (emoji-test.txt 18.0)。

```
UNICODE LICENSE V3

COPYRIGHT AND PERMISSION NOTICE

Copyright © 1991-2026 Unicode, Inc.

NOTICE TO USER: Carefully read the following legal agreement. BY
DOWNLOADING, INSTALLING, COPYING OR OTHERWISE USING DATA FILES, AND/OR
SOFTWARE, YOU UNEQUIVOCALLY ACCEPT, AND AGREE TO BE BOUND BY, ALL OF THE
TERMS AND CONDITIONS OF THIS AGREEMENT. IF YOU DO NOT AGREE, DO NOT
DOWNLOAD, INSTALL, COPY, DISTRIBUTE OR USE THE DATA FILES OR SOFTWARE.

Permission is hereby granted, free of charge, to any person obtaining a
copy of data files and any associated documentation (the "Data Files") or
software and any associated documentation (the "Software") to deal in the
Data Files or Software without restriction, including without limitation
the rights to use, copy, modify, merge, publish, distribute, and/or sell
copies of the Data Files or Software, and to permit persons to whom the
Data Files or Software are furnished to do so, provided that either (a)
this copyright and permission notice appear with all copies of the Data
Files or Software, or (b) this copyright and permission notice appear in
associated Documentation.

THE DATA FILES AND SOFTWARE ARE PROVIDED "AS IS", WITHOUT WARRANTY OF ANY
KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF
THIRD PARTY RIGHTS.

IN NO EVENT SHALL THE COPYRIGHT HOLDER OR HOLDERS INCLUDED IN THIS NOTICE
BE LIABLE FOR ANY CLAIM, OR ANY SPECIAL INDIRECT OR CONSEQUENTIAL DAMAGES,
OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS,
WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION,
ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THE DATA
FILES OR SOFTWARE.

Except as contained in this notice, the name of a copyright holder shall
not be used in advertising or otherwise to promote the sale, use or other
dealings in these Data Files or Software without prior written
authorization of the copyright holder.
```

### shunti IME 独自の部分 — MIT License

手入れ済みの語、地名、ネットの読み・技術用語・定型など、shunti IME のプロジェクトが作った部分。単独では 1. と同じ MIT License です。

## 4. Kotlin 標準ライブラリ — Apache License 2.0

Copyright JetBrains s.r.o. and Kotlin Programming Language contributors.
https://github.com/JetBrains/kotlin
ライセンスの全文は下の「Apache License 2.0」。

## 5. LLVM libc++ — Apache License 2.0 with LLVM Exceptions

Android NDK の C++ 標準ライブラリを、変換エンジン (libkkc.so) に静的にリンクしています。LLVM Exceptions により、コンパイルされた形で配布するときは表示の義務はありませんが、ここに記載します。
https://llvm.org/LICENSE.txt

## 6. フォント Noto Sans JP — SIL Open Font License 1.1

アプリのアイコンの「あ」は、Noto Sans JP (https://github.com/notofonts/noto-cjk、Google Fonts の配布物 https://github.com/google/fonts/tree/main/ofl/notosansjp) の Bold (太さ 700) の字形をアウトラインにし、大きさと位置を変えてベクター画像にしたものです。フォントのファイルそのものはアプリに入っていません。

```
Copyright 2014-2021 Adobe (http://www.adobe.com/), with Reserved Font Name 'Source'

This Font Software is licensed under the SIL Open Font License, Version 1.1.
This license is copied below, and is also available with a FAQ at:
https://scripts.sil.org/OFL


-----------------------------------------------------------
SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007
-----------------------------------------------------------

PREAMBLE
The goals of the Open Font License (OFL) are to stimulate worldwide
development of collaborative font projects, to support the font creation
efforts of academic and linguistic communities, and to provide a free and
open framework in which fonts may be shared and improved in partnership
with others.

The OFL allows the licensed fonts to be used, studied, modified and
redistributed freely as long as they are not sold by themselves. The
fonts, including any derivative works, can be bundled, embedded, 
redistributed and/or sold with any software provided that any reserved
names are not used by derivative works. The fonts and derivatives,
however, cannot be released under any other type of license. The
requirement for fonts to remain under this license does not apply
to any document created using the fonts or their derivatives.

DEFINITIONS
"Font Software" refers to the set of files released by the Copyright
Holder(s) under this license and clearly marked as such. This may
include source files, build scripts and documentation.

"Reserved Font Name" refers to any names specified as such after the
copyright statement(s).

"Original Version" refers to the collection of Font Software components as
distributed by the Copyright Holder(s).

"Modified Version" refers to any derivative made by adding to, deleting,
or substituting -- in part or in whole -- any of the components of the
Original Version, by changing formats or by porting the Font Software to a
new environment.

"Author" refers to any designer, engineer, programmer, technical
writer or other person who contributed to the Font Software.

PERMISSION & CONDITIONS
Permission is hereby granted, free of charge, to any person obtaining
a copy of the Font Software, to use, study, copy, merge, embed, modify,
redistribute, and sell modified and unmodified copies of the Font
Software, subject to the following conditions:

1) Neither the Font Software nor any of its individual components,
in Original or Modified Versions, may be sold by itself.

2) Original or Modified Versions of the Font Software may be bundled,
redistributed and/or sold with any software, provided that each copy
contains the above copyright notice and this license. These can be
included either as stand-alone text files, human-readable headers or
in the appropriate machine-readable metadata fields within text or
binary files as long as those fields can be easily viewed by the user.

3) No Modified Version of the Font Software may use the Reserved Font
Name(s) unless explicit written permission is granted by the corresponding
Copyright Holder. This restriction only applies to the primary font name as
presented to the users.

4) The name(s) of the Copyright Holder(s) or the Author(s) of the Font
Software shall not be used to promote, endorse or advertise any
Modified Version, except to acknowledge the contribution(s) of the
Copyright Holder(s) and the Author(s) or with their explicit written
permission.

5) The Font Software, modified or unmodified, in part or in whole,
must be distributed entirely under this license, and must not be
distributed under any other license. The requirement for fonts to
remain under this license does not apply to any document created
using the Font Software.

TERMINATION
This license becomes null and void if any of the above conditions are
not met.

DISCLAIMER
THE FONT SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO ANY WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT
OF COPYRIGHT, PATENT, TRADEMARK, OR OTHER RIGHT. IN NO EVENT SHALL THE
COPYRIGHT HOLDER BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
INCLUDING ANY GENERAL, SPECIAL, INDIRECT, INCIDENTAL, OR CONSEQUENTIAL
DAMAGES, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
FROM, OUT OF THE USE OR INABILITY TO USE THE FONT SOFTWARE OR FROM
OTHER DEALINGS IN THE FONT SOFTWARE.
```

## 7. 英単語の予測の一覧 wordfreq — CC BY-SA 4.0

英字の面で打つときの英単語の予測に使う一覧 (assets/english_words.tsv) は、wordfreq 3.1.1 (Robyn Speer、https://github.com/rspeer/wordfreq/) の英語の単語の頻度から、英字だけの語 (アポストロフィ 1 つまでの短縮形を含む) を、よく使う順に上から 30,000 語取り出し、単語と頻度 (Zipf 値の 100 倍) の一覧に加工したものです (一人称の i は I にしています)。wordfreq のデータは Creative Commons Attribution-ShareAlike 4.0 で配布されています。
ライセンス: https://creativecommons.org/licenses/by-sa/4.0/

wordfreq の英語のデータは、次の出典に由来します (wordfreq の README の記載のとおり)。

- Google Books Ngrams (http://books.google.com/ngrams) と Google Books Syntactic Ngrams。Google Books Ngram Viewer を出典として示します。
- Wikipedia, the free encyclopedia (http://www.wikipedia.org)、ParaCrawl (https://paracrawl.eu)、The Leeds Internet Corpus (University of Leeds Centre for Translation Studies、http://corpus.leeds.ac.uk/list.html) — Creative Commons のライセンスの出典
- OPUS OpenSubtitles 2018 (http://opus.nlpl.eu/OpenSubtitles.php)。データは OpenSubtitles (http://www.opensubtitles.org/) に由来します。
- SUBTLEX の単語の一覧 (SUBTLEX-US、SUBTLEX-UK ほか)。Marc Brysbaert らが作成したもので、http://crr.ugent.be/programs-data/subtitle-frequencies で自由に (無償で) 入手できるデータです。
  - Brysbaert, M. & New, B. (2009). Moving beyond Kucera and Francis: A Critical Evaluation of Current Word Frequency Norms and the Introduction of a New and Improved Word Frequency Measure for American English. Behavior Research Methods, 41 (4), 977-990.
  - van Heuven, W. J., Mandera, P., Keuleers, E., & Brysbaert, M. (2014). SUBTLEX-UK: A new and improved word frequency database for British English. The Quarterly Journal of Experimental Psychology, 67(6), 1176-1190.
- NewsCrawl 2014、GlobalVoices、OSCAR などのニュースとウェブの文章、Twitter の統計 (wordfreq の README の「Sources and supported languages」)
