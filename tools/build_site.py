"""docs/ の md から、サイト (site/) の文書のページを作る。

    python tools/build_site.py           HTML を書き出す
    python tools/build_site.py --check   書き出さずに比べ、ずれとリンク切れがあれば失敗する (CI で使う)

- 作るページは PAGES の表で決める。site/index.html は手で書いたもので、ここでは作らない (リンクは確かめる)
- 使うのは Python の標準ライブラリだけ
- 読める書き方は、見出し・段落・箇条書き (入れ子と番号付きも)・表・コードブロック・コード・太字・リンク・
  裸の URL・\\ での打ち消し。それ以外は、崩れた HTML を黙って作らないように、場所を出して失敗する
- リンクを確かめるのは、README.md・CHANGELOG.md・docs/ 直下の md・site/ の HTML の、リポジトリの中へのもの。
  外の URL は、相手の都合で失敗するので見ない
"""

import html
import re
import sys
from pathlib import Path
from urllib.parse import unquote

ROOT = Path(__file__).resolve().parent.parent
REPO_URL = "https://github.com/yamamo2shun1/shitate-ime"
BLOB_URL = REPO_URL + "/blob/main/"
SITE_URL = "https://shitate.jumbleq.io/"

# (元の md, 出すページ, 上のナビでの名前, 検索や共有のときに出る説明)。ナビには、この順に並ぶ
PAGES = [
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
<nav>{nav}<a href="{repo_url}">GitHub</a></nav>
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
BARE_URL = re.compile(r"https?://[!-;=?-~]+")
# 変換した後に残っていたら、対応していない書き方 (斜体・取り消し線・HTML のタグ・閉じていないコードなど)
UNSUPPORTED = re.compile(r"`|\*|~~|\]\(|<[A-Za-z/!]|(?<!\w)_\S")
UNSUPPORTED_LINE = re.compile(r"\s|>|[*+] |\d+\) |(-{3,}|={3,}|_{3,})\s*$|<")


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

    def items(self, start, end):
        """start から end の前までの行を、1 つの箇条書きにする。"""
        indent, marker, _ = ITEM.fullmatch(self.lines[start]).groups()
        tag = "ul" if marker == "-" else "ol"
        if tag == "ol" and marker != "1.":
            self.fail(start, "番号付きの箇条書きが 1. から始まっていない")
        entries = []  # [最初の行の番号, 文の行, 入れ子の箇条書きの始まり (無ければ None)]
        for i in range(start, end):
            line = self.lines[i]
            m = ITEM.fullmatch(line)
            if m and len(m[1]) <= len(indent):
                if m[1] != indent or (m[2] == "-") != (tag == "ul"):
                    self.fail(i, "箇条書きの字下げか印がそろっていない")
                entries.append([i, [m[3].strip()], None])
            elif entries[-1][2] is not None:
                continue  # 入れ子の中の行は、入れ子の側で読む
            elif m:
                entries[-1][2] = i
            elif FENCE.match(line) or line.lstrip()[0] in "|#>":
                self.fail(i, "箇条書きの中では、文と箇条書きしか使えない")
            else:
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
            rows.append([cell.strip() for cell in re.split(r"(?<!\\)\|", line[1:-1])])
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
        return bool(FENCE.match(line) or HEADING.fullmatch(line) or line.startswith("|") or ITEM.fullmatch(line))

    def body(self):
        lines = self.lines
        blocks = []
        i = 0
        while i < len(lines):
            line = lines[i]
            end = i + 1
            if not line.strip():
                i += 1
                continue
            if line.startswith("```"):
                while end < len(lines) and lines[end].rstrip() != "```":
                    end += 1
                if end == len(lines):
                    self.fail(i, "コードブロックが閉じていない")
                code = html.escape("\n".join(lines[i + 1:end]), quote=False)
                blocks.append(f"<pre><code>{code}</code></pre>")
                end += 1
            elif m := HEADING.fullmatch(line):
                level = len(m[1])
                anchor = next(self.anchors)
                attribute = "" if level == 1 else f' id="{html.escape(anchor)}"'
                blocks.append(f"<h{level}{attribute}>{self.inline(i, m[2].strip())}</h{level}>")
            elif line.startswith("|"):
                while end < len(lines) and lines[end].startswith("|"):
                    end += 1
                blocks.append(self.table(i, end))
            elif UNSUPPORTED_LINE.match(line):
                self.fail(i, f"対応していない書き方: {line.strip()[:20]}")
            elif ITEM.fullmatch(line):
                while end < len(lines) and lines[end].strip():
                    end += 1
                blocks.append(self.items(i, end))
            else:
                while end < len(lines) and lines[end].strip() and not self.starts_block(end):
                    if UNSUPPORTED_LINE.match(lines[end]):
                        self.fail(end, f"対応していない書き方: {lines[end].strip()[:20]}")
                    end += 1
                blocks.append(f"<p>{self.inline(i, self.join([s.strip() for s in lines[i:end]]))}</p>")
            i = end
        return "\n".join(blocks)

    def title(self):
        found = headings(self.text)
        if not found or found[0][0] != 1 or any(level == 1 for level, _ in found[1:]):
            raise BuildError(f"{self.source}: # の見出しは、最初に 1 つだけ書く")
        return plain(found[0][1])


def build(source, page, description):
    doc = Page(source)
    nav = ""
    for _, other, name, _ in PAGES:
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


def check_target(where, target, anchor, errors):
    """リポジトリの中の target (と、その見出し) があるかを見る。"""
    if target is None or not (ROOT / target).exists():
        errors.append(f"{where}: リンクの先が無い: {target or 'リポジトリの外'}")
    elif anchor and target.endswith(".md") and anchor not in github_anchors(read(target)):
        errors.append(f"{where}: リンクの先の見出しが無い: {target}#{anchor}")


def check_md_links(source, errors):
    in_code = False
    for number, line in enumerate(read(source).splitlines(), 1):
        if FENCE.match(line):
            in_code = not in_code
            continue
        if in_code:
            continue
        line = CODE_OR_ESCAPE.sub("", line)
        urls = [m[2] for m in LINK.finditer(line)] + re.findall(r'(?:href|src)="([^"]+)"', line)
        for url in urls:
            if re.match(r"[a-z]+:", url):
                continue
            path, _, anchor = url.partition("#")
            target = resolve(source, path) if path else source
            check_target(f"{source}:{number}", target, unquote(anchor), errors)


def published_images():
    """pages.yml が公開のときに写す画像。(サイトでのパスの正規表現, 元のパスの形) で返す。"""
    copies = re.findall(r"cp (docs/\S+) _site/(\S+)", read(".github/workflows/pages.yml"))
    result = []
    for source, page in copies:
        if page.endswith("/"):
            page += source.rsplit("/", 1)[1]
        result.append((re.escape(page).replace(r"\*", "([^/]+)"), source.replace("*", r"\1")))
    return result


def check_html_links(page, pages, images, errors):
    where = f"site/{page}"
    for url in re.findall(r'\s(?:href|src)="([^"]+)"', pages[page]):
        path, _, anchor = html.unescape(url).partition("#")
        path, anchor = unquote(path), unquote(anchor)
        if path.startswith(BLOB_URL):
            check_target(where, path[len(BLOB_URL):], anchor, errors)
            continue
        if re.match(r"[a-z]+:", path):
            continue
        name = page if not path else "index.html" if path == "./" else path
        if name in pages:
            ids = [html.unescape(i) for i in re.findall(r'\sid="([^"]+)"', pages[name])]
            if anchor and anchor not in ids:
                errors.append(f"{where}: リンクの先の見出しが無い: {url}")
            continue
        origin = next((re.sub(p, s, name) for p, s in images if re.fullmatch(p, name)), f"site/{name}")
        check_target(where, origin, "", errors)


def first_difference(old, new):
    old, new = old.splitlines(), new.splitlines()
    for number, (a, b) in enumerate(zip(old, new), 1):
        if a != b:
            return number
    return min(len(old), len(new)) + 1


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    sys.stderr.reconfigure(encoding="utf-8")
    if sys.argv[1:] not in ([], ["--check"]):
        raise SystemExit(__doc__)
    check = bool(sys.argv[1:])

    errors = []
    built = {}
    for source, page, _, description in PAGES:
        try:
            built[page] = build(source, page, description)
        except BuildError as e:
            errors.append(str(e))
    if not errors:
        # 作るページは、いまのファイルではなく、これから書く中身で確かめる
        pages = {p.name: p.read_text(encoding="utf-8") for p in sorted((ROOT / "site").glob("*.html"))} | built
        images = published_images()
        for source in ["README.md", "CHANGELOG.md", *(f"docs/{p.name}" for p in sorted((ROOT / "docs").glob("*.md")))]:
            check_md_links(source, errors)
        for page in pages:
            check_html_links(page, pages, images, errors)

    for source, page, *_ in PAGES if not errors else []:
        path = ROOT / "site" / page
        # 改行コードはそろえて比べる (Windows の作業ツリーは CRLF、リポジトリは LF)
        old = path.read_bytes().decode("utf-8") if path.exists() else ""
        if old.replace("\r\n", "\n") == built[page]:
            continue
        if check:
            line = first_difference(old, built[page])
            errors.append(f"site/{page}:{line}: {source} とずれている。python tools/build_site.py で作り直す")
        else:
            path.write_text(built[page], encoding="utf-8", newline="\r\n" if "\r\n" in old else "\n")
            print(f"site/{page} を書き出した")

    for error in errors:
        print(error)
    if errors:
        raise SystemExit(1)
    print("サイトの文書は md とそろっていて、リンクも切れていない")


if __name__ == "__main__":
    main()
