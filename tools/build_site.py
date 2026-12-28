"""docs/ の md から、サイト (site/) の文書のページを作る。

    python tools/build_site.py           HTML を書き出す
    python tools/build_site.py --check   書き出さずに比べ、ずれとリンク切れがあれば失敗する (CI で使う)

- 作るページは PAGES の表で決める。site/index.html は手で書いたもので、ここでは作らない (リンクは確かめる)
- 使うのは Python の標準ライブラリだけ
- 読める書き方は、見出し・段落・箇条書き (入れ子と番号付きも)・表・コードブロック・コード・太字・リンク・
  裸の URL・\\ での打ち消し。それ以外は、崩れた HTML を黙って作らないように、場所を出して失敗する
- site/ の中の .mp4 への相対リンクだけの 1 行の段落は、再生ボタンの付いた動画にする (GitHub ではリンクのまま読める)。
  再生する前に出す静止画は、同じ名前の .jpg にする
- リンクを確かめるのは、README.md・CHANGELOG.md・docs/ 直下の md・site/ の HTML の、リポジトリの中へのもの。
  外の URL は、相手の都合で失敗するので見ない
"""

import html
import posixpath
import re
import sys
from functools import lru_cache
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parent.parent
REPO_URL = "https://github.com/yamamo2shun1/shitate-ime"
BLOB_URL = REPO_URL + "/blob/main/"
SITE_URL = "https://shitate.jumbleq.io/"

# (元の md, 出すページ, 上のナビでの名前, 検索や共有のときに出る説明)。ナビには、この順に並ぶ。
# 名前が None のページは、作るがナビには出さない (ナビの「使い方」が開く、トップの説明書の一覧から開く)。
# ナビを変えたら、手で書いている site/index.html のナビも同じにする。
# romaji-table.html・keybindings.html・privacy.html はアプリからも開くので、出すページの名前 (URL) を変えない
PAGES = [
    (
        "docs/conversion.md",
        "conversion.html",
        None,
        "Shitate IME の変換のしかたと学習。文節の操作、予測、再変換、変換の学習、AI 学習、句読点や全角・半角の選び方を説明します。",
    ),
    (
        "docs/user-dictionary.md",
        "user-dictionary.html",
        None,
        "Shitate IME のユーザー辞書の使い方。単語の登録と品詞、パック分け、ファイルでの書き出しと読み込みを説明します。",
    ),
    (
        "docs/touch-keyboard.md",
        "touch-keyboard.html",
        None,
        "Shitate IME の画面のキーボードの使い方。フリック入力、英字・数字の面、変換中のキー、配色や大きさの選び方を説明します。",
    ),
    (
        "docs/clipboard.md",
        "clipboard.html",
        None,
        "Shitate IME の定型文とクリップボードの履歴の使い方。入れ方、残る時間と数、残さないコピー、ファイルの書き方を説明します。",
    ),
    (
        "docs/launcher.md",
        "launcher.html",
        None,
        "Shitate IME のランチャーの使い方。外付けキーボードだけで、名前を打ってアプリを探し、起動できます。",
    ),
    (
        "docs/troubleshooting.md",
        "troubleshooting.html",
        None,
        "Shitate IME がうまく動かないときに確かめることと、バックアップの書き出し・戻し方を説明します。",
    ),
    (
        "docs/romaji-table.md",
        "romaji-table.html",
        "ローマ字テーブル",
        "Shitate IME のローマ字テーブルの書き方。入力と出力の組を足し替えて、自分の打ち方に合わせた表を作れます。",
    ),
    (
        "docs/keybindings.md",
        "keybindings.html",
        "キーバインド設定",
        "Shitate IME のキーバインド設定の書き方。外付けキーボードのどのキーで何をするかを、状態ごとに決められます。",
    ),
    (
        "docs/privacy-policy.md",
        "privacy.html",
        "プライバシー",
        "Shitate IME が扱う情報と、その扱い方。このアプリは打った文字などを外へ送りません。",
    ),
]

TEMPLATE = """\
<!DOCTYPE html>
<html lang="ja">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title} | Shitate IME</title>
<meta name="description" content="{description}">
<link rel="icon" href="favicon.ico" sizes="32x32">
<link rel="icon" href="img/icon.svg" type="image/svg+xml">
<link rel="apple-touch-icon" href="img/apple-touch-icon.png">
<meta name="theme-color" content="#3e3a39">
<link rel="stylesheet" href="style.css">
<meta property="og:type" content="article">
<meta property="og:site_name" content="Shitate IME">
<meta property="og:locale" content="ja_JP">
<meta property="og:title" content="{title}">
<meta property="og:description" content="{description}">
<meta property="og:url" content="{site_url}{page}">
<meta property="og:image" content="{site_url}img/feature.png">
<meta name="twitter:card" content="summary_large_image">
</head>
<body>
<!-- {source} から tools/build_site.py で作ったもの。ここは直接直さず、md を直して作り直す。 -->
<header class="site-head"><div class="wrap">
<a class="brand" href="./"><img src="img/icon.svg" alt="" width="34" height="34">Shitate IME</a>
<nav><a href="./#説明書">使い方</a>{nav}<a href="{repo_url}">GitHub</a></nav>
</div></header>
<main class="wrap doc">
{body}
</main>
<footer class="site-foot"><div class="wrap">
<p><a href="./">Shitate IME</a> · <a href="privacy.html">プライバシーポリシー</a> · <a href="{repo_url}">ソースコード (GitHub)</a> · <a href="{repo_url}/issues">問い合わせ (Issues)</a></p>
<p>© 2026 Shunichi Yamamoto</p>
</div></footer>
</body>
</html>
"""

FENCE = re.compile(r"\s*```")
HEADING = re.compile(r"(#{1,6}) +(.+)")
ITEM = re.compile(r"( *)(-|\d+\.) +(.+)")
# ` をいくつか重ねて囲む形も読む (`` ` `` で ` そのものを書ける)
CODE = r"(?<!`)(?P<ticks>`+)(?!`)(?P<code>.+?)(?<!`)(?P=ticks)(?!`)"
ESCAPE = r"\\(?P<escaped>[!-/:-@\[-`{-~])"
CODE_OR_ESCAPE = re.compile(ESCAPE + "|" + CODE)
LINK = re.compile(r"\[([^\[\]]+)\]\(([^()\s]+)\)")
VIDEO = re.compile(r"\[([^\[\]]+)\]\(([^()\s]+\.mp4)\)")
BARE_URL = re.compile(r"https?://[!-;=?-~]+")
# 変換した後に残っていたら、対応していない書き方 (斜体・取り消し線・HTML のタグ・文字参照・参照形式のリンク・脚注・
# 閉じていないコードなど)。\0 は、できた HTML に替えておいた所
UNSUPPORTED = re.compile(r"`|\*|~|\]\(|\]\s?\[|\[\^|<[A-Za-z/!\0]|&(#\d+|#[xX][0-9A-Fa-f]+|[A-Za-z]\w*);|(?<!\w)_\S")
# 段落や箇条書きの行が、こう始まっていたら対応していない書き方。前の行につなげる前に見る
UNSUPPORTED_LINE = re.compile(
    r"\s|[>|#<]"  # 字下げしたコード、引用、| や # の書き間違い、HTML のタグ
    r"|[-+*]\s|\d+[.)]\s"  # ITEM に合わない箇条書き (+ と *、1) など)
    r"|[-+*=_\s]+$"  # 区切り線、下線で書く見出し、中身の無い項目
    r"|\[[^\]]*\]:"  # 参照形式のリンクの定義
    r"|\[[ xX]\]\s"  # チェックボックス
    r"|:?-+:?\s*\|"  # 行の頭に | の無い表
)
# 行の終わりの改行の印 (空白 2 つか \)
HARD_BREAK = re.compile(r"(\s{2,}|\\)$")
REFERENCE = re.compile(r"\s*\[[^\]]+\]:\s")
COMMENT = re.compile(r"<!--.*?-->", re.DOTALL)


class BuildError(Exception):
    """対応していない書き方や、リンクの誤り。文はそのまま画面に出す。"""


def read(path):
    return (ROOT / path).read_text(encoding="utf-8")


def code_text(match):
    """コードの中身。両端が空白なら、Markdown の決まりどおり 1 つずつ除く。"""
    code = match["code"]
    if len(code) > 2 and code[0] == code[-1] == " ":
        code = code[1:-1]
    return code


def plain(text):
    """見出しの文から、コードと \\ の印を除く。"""
    return CODE_OR_ESCAPE.sub(lambda m: m["escaped"] or code_text(m), text)


def headings(text):
    """md の見出しを (深さ, 文) で返す。コードブロックの中は見ない。"""
    found = []
    in_code = False
    for line in text.splitlines():
        if FENCE.match(line):
            in_code = not in_code
        elif not in_code and (m := HEADING.fullmatch(line)):
            found.append((len(m[1]), m[2].strip()))
    return found


def unique(names):
    """同じ名前の 2 つ目からに -1・-2 を付ける (GitHub と同じ)。"""
    seen = {}
    result = []
    for name in names:
        count = seen.get(name, 0)
        seen[name] = count + 1
        result.append(f"{name}-{count}" if count else name)
    return result


def github_anchors(text):
    """GitHub が見出しに付ける名前。小文字にし、記号を除いて、空白を - にする。"""
    return unique(re.sub(r"[^\w\- ]", "", plain(t).lower()).replace(" ", "-") for _, t in headings(text))


def site_anchors(text):
    """サイトの見出しの id。文のまま、空白だけを - にする。"""
    return unique(plain(t).replace(" ", "-") for _, t in headings(text))


def resolve(source, target):
    """source から見た相対のパスを、リポジトリの直下からのパスにする。リポジトリの外なら None。"""
    path = (ROOT / source).parent / unquote(target)
    try:
        return path.resolve().relative_to(ROOT).as_posix()
    except ValueError:
        return None


class Page:
    """1 つの md を HTML の本文にする。"""

    def __init__(self, source):
        self.source = source
        self.text = read(source)
        self.lines = self.text.splitlines()
        self.anchors = iter(site_anchors(self.text))

    def fail(self, index, message):
        raise BuildError(f"{self.source}:{index + 1}: {message}")

    def href(self, index, url):
        """リンクの先を、サイトのページか GitHub の URL にする。"""
        if re.match(r"https?://", url):
            return url
        path, _, anchor = url.partition("#")
        anchor = unquote(anchor)
        target = resolve(self.source, path) if path else self.source
        if target and target.startswith("site/"):
            # サイトのページへの直接のリンク。先があるかは、できた HTML のリンクと一緒に確かめる
            return target[len("site/"):] + (f"#{anchor}" if anchor else "")
        if target is None or not (ROOT / target).exists():
            self.fail(index, f"リンクの先が無い: {url}")
        page = next((page for source, page, *_ in PAGES if source == target), None)
        if page is None:
            return BLOB_URL + target + (f"#{anchor}" if anchor else "")
        if anchor:
            text = read(target)
            ids = dict(zip(github_anchors(text), site_anchors(text)))
            if anchor not in ids:
                self.fail(index, f"リンクの先の見出しが無い: {url}")
            anchor = "#" + ids[anchor]
        return anchor if target == self.source else page + anchor

    def inline(self, index, text):
        """段落などの中の書き方を HTML にする。できた HTML は番号に替えておき、最後に戻す。"""
        if "\0" in text:
            self.fail(index, "使えない文字がある")
        done = []

        def keep(fragment):
            done.append(fragment)
            return f"\0{len(done) - 1}\0"

        def escape(value):
            return html.escape(value, quote=False)

        def code_or_escape(m):
            return keep(escape(m["escaped"]) if m["escaped"] else f"<code>{escape(code_text(m))}</code>")

        def link(m):
            return keep(f'<a href="{html.escape(self.href(index, m[2]))}">') + m[1] + keep("</a>")

        def bare_url(m):
            url = m[0].rstrip(".,:;!?)")
            return keep(f'<a href="{html.escape(url)}">{escape(url)}</a>') + m[0][len(url):]

        text = CODE_OR_ESCAPE.sub(code_or_escape, text)
        if "![" in text:
            self.fail(index, "対応していない書き方: 画像")
        text = LINK.sub(link, text)
        text = BARE_URL.sub(bare_url, text)
        text = re.sub(r"\*\*(?!\s)([^*]+)(?<!\s)\*\*", lambda m: keep("<strong>") + m[1] + keep("</strong>"), text)
        if m := UNSUPPORTED.search(text):
            around = re.sub("\0\\d+\0", "…", text[max(0, m.start() - 10):m.end() + 10])
            self.fail(index, f"対応していない書き方: {around}")
        return re.sub("\0(\\d+)\0", lambda m: done[int(m[1])], escape(text))

    @staticmethod
    def join(lines):
        """改行した文をつなぐ。日本語に合わせて空白は入れず、両側が半角の字のときだけ入れる。"""
        text = lines[0]
        for line in lines[1:]:
            text += " " + line if text[-1].isascii() and line[0].isascii() else line
        return text

    def check_line(self, index, text):
        """段落や箇条書きの 1 行 (字下げを除いたもの) が、対応している書き方かを見る。"""
        if FENCE.match(text) or UNSUPPORTED_LINE.match(text):
            self.fail(index, f"対応していない書き方: {text.strip()[:20]}")
        if HARD_BREAK.search(text):
            self.fail(index, "対応していない書き方: 行の終わりの改行の印 (空白 2 つか \\)")

    def items(self, start, end):
        """start から end の前までの行を、1 つの箇条書きにする。"""
        indent, marker, _ = ITEM.fullmatch(self.lines[start]).groups()
        tag = "ul" if marker == "-" else "ol"
        if tag == "ol" and marker != "1.":
            self.fail(start, "番号付きの箇条書きが 1. から始まっていない")
        entries = []  # [最初の行の番号, 文の行, 入れ子の箇条書きの始まり (無ければ None)]
        column = 0  # いまの項目の、文の始まる桁。入れ子はここから始まる
        for i in range(start, end):
            line = self.lines[i]
            m = ITEM.fullmatch(line)
            if m and len(m[1]) <= len(indent):
                if m[1] != indent or (m[2] == "-") != (tag == "ul"):
                    self.fail(i, "箇条書きの字下げか印がそろっていない")
                if ITEM.fullmatch(m[3]):
                    self.fail(i, "1 行に箇条書きの印が 2 つある")
                self.check_line(i, m[3])
                entries.append([i, [m[3].strip()], None])
                column = m.start(3)
            elif entries[-1][2] is not None:
                continue  # 入れ子の中の行は、入れ子の側で読む
            elif m:
                if len(m[1]) != column:
                    self.fail(i, f"入れ子の箇条書きの字下げが、上の項目の文 ({column} 字) とそろっていない")
                entries[-1][2] = i
            else:
                self.check_line(i, line.lstrip())
                entries[-1][1].append(line.strip())
        parts = []
        for n, (first, lines, nested) in enumerate(entries):
            stop = entries[n + 1][0] if n + 1 < len(entries) else end
            inner = self.items(nested, stop) if nested is not None else ""
            parts.append(f"<li>{self.inline(first, self.join(lines))}{inner}</li>")
        return f"<{tag}>{''.join(parts)}</{tag}>"

    def table(self, start, end):
        rows = []
        for i in range(start, end):
            line = self.lines[i].strip()
            if len(line) < 2 or not line.endswith("|"):
                self.fail(i, "表の行が | で終わっていない")
            rows.append([cell.strip().replace("\\|", "|") for cell in re.split(r"(?<!\\)\|", line[1:-1])])
            if len(rows[-1]) != len(rows[0]):
                self.fail(i, "表の列の数がそろっていない")
        if len(rows) < 3 or not all(re.fullmatch(r"-{3,}", cell) for cell in rows[1]):
            self.fail(start, "表の 2 行目が区切り (| --- |) でないか、中身が無い")

        def row(i, tag):
            return "<tr>" + "".join(f"<{tag}>{self.inline(start + i, c)}</{tag}>" for c in rows[i]) + "</tr>"

        body = "".join(row(i, "td") for i in range(2, len(rows)))
        return f'<div class="table"><table><thead>{row(0, "th")}</thead><tbody>{body}</tbody></table></div>'

    def starts_block(self, index):
        line = self.lines[index]
        return bool(line.startswith("```") or HEADING.fullmatch(line) or line.startswith("|") or self.starts_list(index))

    def starts_list(self, index):
        m = ITEM.fullmatch(self.lines[index])
        return bool(m and not m[1])

    def body(self):
        lines = self.lines
        blocks = []
        last_list = None  # すぐ上のかたまりが箇条書きなら、その種類
        i = 0
        while i < len(lines):
            line = lines[i]
            end = i + 1
            if not line.strip():
                i += 1
                continue
            above, last_list = last_list, None
            if line.startswith("```"):
                if "`" in line[3:]:
                    self.fail(i, "対応していない書き方: ` が 4 つ以上か、1 行のコードブロック")
                while end < len(lines) and lines[end].rstrip() != "```":
                    end += 1
                if end == len(lines):
                    self.fail(i, "コードブロックが閉じていない")
                code = html.escape("\n".join(lines[i + 1:end]), quote=False)
                blocks.append(f"<pre><code>{code}</code></pre>")
                end += 1
            elif m := HEADING.fullmatch(line):
                level = len(m[1])
                if m[2].rstrip().endswith("#"):
                    self.fail(i, "対応していない書き方: # で終わる見出し")
                anchor = next(self.anchors)
                attribute = "" if level == 1 else f' id="{html.escape(anchor)}"'
                blocks.append(f"<h{level}{attribute}>{self.inline(i, m[2].strip())}</h{level}>")
            elif line.startswith("|"):
                while end < len(lines) and lines[end].startswith("|"):
                    end += 1
                blocks.append(self.table(i, end))
            elif self.starts_list(i):
                last_list = "ul" if line[0] == "-" else "ol"
                if last_list == above:
                    self.fail(i, "箇条書きの間に空行がある")
                while end < len(lines) and lines[end].strip():
                    end += 1
                blocks.append(self.items(i, end))
            else:
                self.check_line(i, line)
                while end < len(lines) and lines[end].strip() and not self.starts_block(end):
                    self.check_line(end, lines[end])
                    end += 1
                if end == i + 1 and (m := VIDEO.fullmatch(line.strip())) and self.in_site(m[2]):
                    blocks.append(self.video(i, m[1], m[2]))
                else:
                    blocks.append(f"<p>{self.inline(i, self.join([s.strip() for s in lines[i:end]]))}</p>")
            i = end
        return "\n".join(blocks)

    def in_site(self, url):
        """公開するサイト (site/) の中のファイルへの、相対のリンクか。"""
        parts = urlsplit(url)
        return not parts.scheme and not parts.netloc and (resolve(self.source, parts.path) or "").startswith("site/")

    def video(self, index, name, url):
        src = html.escape(self.href(index, url))
        poster = src.removesuffix(".mp4") + ".jpg"
        name = html.escape(plain(name))
        return (
            f'<figure class="video"><video controls preload="none" playsinline poster="{poster}" aria-label="{name}">'
            f'<source src="{src}" type="video/mp4"><a href="{src}">{name}</a></video></figure>'
        )

    def title(self):
        found = headings(self.text)
        if not found or found[0][0] != 1 or any(level == 1 for level, _ in found[1:]):
            raise BuildError(f"{self.source}: # の見出しは、最初に 1 つだけ書く")
        return plain(found[0][1])


def build(source, page, description):
    doc = Page(source)
    nav = ""
    for _, other, name, _ in PAGES:
        if name is None:
            continue
        current = ' aria-current="page"' if other == page else ""
        nav += f'<a href="{other}"{current}>{name}</a>'
    return TEMPLATE.format(
        title=html.escape(doc.title()),
        description=html.escape(description),
        page=page,
        source=source,
        nav=nav,
        body=doc.body(),
        repo_url=REPO_URL,
        site_url=SITE_URL,
    )


class Tags(HTMLParser):
    """HTML のタグから、リンクと画像・動画の先 (行の番号, URL) と、id を集める。コメントと、文にした例 (&lt;a …) は拾わない。"""

    def __init__(self, text):
        super().__init__()
        self.urls = []
        self.ids = set()
        self.feed(text)
        self.close()

    def handle_starttag(self, tag, attrs):
        for name, value in attrs:
            if value is None:
                continue
            if name in ("href", "src", "poster"):
                self.urls.append((self.getpos()[0], value))
            elif name == "id":
                self.ids.add(value)


@lru_cache(maxsize=None)
def tags(text):
    return Tags(text)


def check_target(where, target, anchor, pages, errors):
    """リポジトリの中の target (と、その見出し) があるかを見る。作るページは、いまのファイルではなく pages で見る。"""
    page = target[len("site/"):] if target and target.startswith("site/") else None
    if page not in pages and (target is None or not (ROOT / target).exists()):
        errors.append(f"{where}: リンクの先が無い: {target or 'リポジトリの外'}")
        return
    if not anchor:
        return
    if page in pages:
        found = tags(pages[page]).ids
    elif target.endswith(".md"):
        found = github_anchors(read(target))
    else:
        return
    if anchor not in found:
        errors.append(f"{where}: リンクの先の見出しが無い: {target}#{anchor}")


def md_links(line):
    """1 行の中の [文](先) と画像の先を返す。読めない書き方が残っていれば、2 つ目に理由を返す。"""
    urls = []
    # 画像にリンクを付けた [![x](y)](z) も読めるように、内側から順に字に替える
    while m := LINK.search(line):
        urls.append(html.unescape(m[2]))
        line = line[:m.start()] + "x" + line[m.end():]
    if "](" in line:
        return urls, "確かめられないリンクの書き方 (題名付き・括弧や空白の入った URL・行をまたぐものなど)"
    if REFERENCE.match(line):
        return urls, "参照形式のリンクは確かめられない。[文](先) の形で書く"
    return urls, None


def check_md_links(source, pages, errors):
    # 例やコメントの中のリンクは見ない。行の番号が変わらないように、行は残して中身だけを除く
    in_code = False
    lines = []
    for line in read(source).splitlines():
        if FENCE.match(line):
            in_code = not in_code
            line = ""
        # コードは、消してしまうと [`x`](y) の表示名が空になるので、字に替える
        lines.append("" if in_code else CODE_OR_ESCAPE.sub("x", line))
    text = COMMENT.sub(lambda m: "\n" * m[0].count("\n"), "\n".join(lines))

    found = list(tags(text).urls)
    for number, line in enumerate(text.split("\n"), 1):
        urls, problem = md_links(line)
        if problem:
            errors.append(f"{source}:{number}: {problem}")
        found += [(number, url) for url in urls]
    for number, url in sorted(found):
        parts = urlsplit(url)
        if parts.scheme or parts.netloc:
            continue
        target = resolve(source, parts.path) if parts.path else source
        check_target(f"{source}:{number}", target, unquote(parts.fragment), pages, errors)


def published_images():
    """pages.yml が公開のときに写す画像。(サイトでのパスの正規表現, 元のパスの形) で返す。"""
    copies = re.findall(r"cp (docs/\S+) _site/(\S+)", read(".github/workflows/pages.yml"))
    result = []
    for source, page in copies:
        if page.endswith("/"):
            page += source.rsplit("/", 1)[1]
        result.append((re.escape(page).replace(r"\*", "([^/]+)"), source.replace("*", r"\1")))
    return result


def published_file(page, path, images):
    """page にある相対の path が指す、公開されるファイルの元のパス。サイトの外なら None。"""
    name = posixpath.normpath(posixpath.join("/", posixpath.dirname(page), path)).lstrip("/") if path else page
    # normpath は / より上の .. を捨てるので、外へ出ていないかは、/ を付けずに見る
    if not path.startswith("/") and posixpath.normpath(posixpath.join(posixpath.dirname(page), path)).startswith(".."):
        return None
    if path.endswith("/") or not name:
        name = posixpath.join(name, "index.html")
    return next((re.sub(p, s, name) for p, s in images if re.fullmatch(p, name)), f"site/{name}")


def check_html_links(page, pages, images, errors):
    for number, url in tags(pages[page]).urls:
        where = f"site/{page}:{number}"
        if url.startswith(BLOB_URL):
            path, _, anchor = url[len(BLOB_URL):].partition("#")
            check_target(where, unquote(path), unquote(anchor), pages, errors)
            continue
        parts = urlsplit(url)
        if parts.scheme or parts.netloc:
            continue
        origin = published_file(page, unquote(parts.path), images)
        if origin is None:
            errors.append(f"{where}: 公開するサイトの外へのリンク: {url}")
        else:
            check_target(where, origin, unquote(parts.fragment), pages, errors)


def first_difference(old, new):
    old, new = old.splitlines(), new.splitlines()
    for number, (a, b) in enumerate(zip(old, new), 1):
        if a != b:
            return number
    return min(len(old), len(new)) + 1


def run(check):
    """作るか、check なら比べるだけにする。(誤りの一覧, 書き出したページの一覧) を返す。誤りがあれば何も書かない。"""
    errors = []
    built = {}
    for source, page, _, description in PAGES:
        try:
            built[page] = build(source, page, description)
        except BuildError as e:
            errors.append(str(e))
    if errors:
        return errors, []

    # 作るページは、いまのファイルではなく、これから書く中身で確かめる (ファイルが無くても作れる)
    pages = {p.name: p.read_text(encoding="utf-8") for p in sorted((ROOT / "site").glob("*.html"))} | built
    images = published_images()
    for source in ["README.md", "CHANGELOG.md", *(f"docs/{p.name}" for p in sorted((ROOT / "docs").glob("*.md")))]:
        check_md_links(source, pages, errors)
    for page in pages:
        check_html_links(page, pages, images, errors)
    if errors:
        return errors, []

    written = []
    for source, page, *_ in PAGES:
        path = ROOT / "site" / page
        # 改行コードはそろえて比べる (Windows の作業ツリーは CRLF、リポジトリは LF)
        old = path.read_bytes().decode("utf-8") if path.exists() else None
        if old is not None and old.replace("\r\n", "\n") == built[page]:
            continue
        if not check:
            path.write_text(built[page], encoding="utf-8", newline="\r\n" if "\r\n" in (old or "") else "\n")
            written.append(page)
        elif old is None:
            errors.append(f"site/{page}: 無い。python tools/build_site.py で {source} から作る")
        else:
            line = first_difference(old, built[page])
            errors.append(f"site/{page}:{line}: {source} とずれている。python tools/build_site.py で作り直す")
    return errors, written


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    sys.stderr.reconfigure(encoding="utf-8")
    if sys.argv[1:] not in ([], ["--check"]):
        raise SystemExit(__doc__)
    errors, written = run(check=bool(sys.argv[1:]))
    for page in written:
        print(f"site/{page} を書き出した")
    for error in errors:
        print(error)
    if errors:
        raise SystemExit(1)
    print("サイトの文書は md とそろっていて、リンクも切れていない")


if __name__ == "__main__":
    main()
