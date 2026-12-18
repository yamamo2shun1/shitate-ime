"""
英単語の予測に使う一覧 (app/src/main/assets/english_words.tsv) を wordfreq から作る。

    python tools/gen_english_words.py app/src/main/assets/english_words.tsv

wordfreq (https://github.com/rspeer/wordfreq/、pip install wordfreq) の入った Python で実行する。
英字だけの語 (アポストロフィ 1 つまでの短縮形を含む) を、よく使う順に上から COUNT 語取り出し、
「単語 TAB 頻度」の行にする。頻度は Zipf 値 (10 億語あたりの出現回数の常用対数) の 100 倍の整数。
一人称の i (i'm など) は I にする。それ以外は wordfreq のとおり小文字。
"""
import importlib.metadata
import re
import sys

import wordfreq

COUNT = 30000
WORD = re.compile(r"[a-z]+(?:'[a-z]+)?")

# 1 文字の語は a と i だけを残す (ほかは略字や記号のかけら)
SINGLE = {"a", "i"}


def main(out_path: str) -> None:
    words = []
    for w in wordfreq.top_n_list("en", COUNT * 2):
        if not WORD.fullmatch(w):
            continue
        if len(w) == 1 and w not in SINGLE:
            continue
        words.append(w)
        if len(words) == COUNT:
            break
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("# 英単語の予測に使う一覧 (tools/gen_english_words.py で作る。手で直さない)\n")
        f.write(f"# 取得元: wordfreq {importlib.metadata.version('wordfreq')} "
                "(https://github.com/rspeer/wordfreq/) の英語の上位 "
                f"{COUNT} 語 (英字だけの語)\n")
        f.write("# データのライセンス: CC BY-SA 4.0 (SUBTLEX の作者の表示を含む。アプリのライセンス画面を参照)\n")
        f.write("# 形式: 単語 TAB 頻度 (Zipf 値の 100 倍)\n")
        for w in words:
            zipf = wordfreq.zipf_frequency(w, "en")
            shown = "I" + w[1:] if w == "i" or w.startswith("i'") else w
            f.write(f"{shown}\t{round(zipf * 100)}\n")


if __name__ == "__main__":
    main(sys.argv[1])
