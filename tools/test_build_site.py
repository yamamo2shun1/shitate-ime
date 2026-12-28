"""build_site.py のテスト。小さな見本の docs/ と site/ を一時フォルダーに作って試す (本物の文書は使わない)。

    python tools/test_build_site.py
"""

import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.dont_write_bytecode = True  # tools/ に __pycache__ を残さない

import build_site

GUIDE = "docs/guide.md"
PAGES = [
    (GUIDE, "guide.html", "説明書", "説明書の説明。"),
    ("docs/privacy-policy.md", "privacy.html", "プライバシー", "ポリシーの説明。"),
]
# 作るページのナビは、トップの「説明書」の見出しを開く
MAIN = '<main id="説明書">'
FILES = {
    "README.md": "# 見本\n\n[説明書](docs/guide.md#使い方)\n",
    "CHANGELOG.md": "# 変更履歴\n",
    GUIDE: "# 説明書\n\nはじめの文。\n\n## 使い方\n\n- 項目\n  - 入れ子\n",
    "docs/privacy-policy.md": "# ポリシー\n\n## 保存する 情報\n\n[説明書](guide.md#使い方) と [元](release.md)\n",
    "docs/release.md": "# 手順\n\n[ページ](../site/privacy.html)\n",
    "docs/icon.svg": "<svg/>",
    "docs/feature.png": "",
    "docs/shots/01.png": "",
    ".github/workflows/pages.yml": (
        "cp docs/icon.svg _site/img/icon.svg\n"
        "cp docs/icon.svg _site/img/apple-touch-icon.png\n"
        "cp docs/shots/*.png _site/img/shots/\n"
    ),
    "site/index.html": MAIN + '<a href="guide.html#使い方">x</a><img src="img/shots/01.png"></main>',
    "site/style.css": "",
    "site/favicon.ico": "",
}


class BuildSiteTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        for name, text in FILES.items():
            self.write(name, text)
        for name, value in (("ROOT", self.root), ("PAGES", PAGES)):
            patch = mock.patch.object(build_site, name, value)
            patch.start()
            self.addCleanup(patch.stop)
        self.assertEqual(build_site.run(check=False), ([], ["guide.html", "privacy.html"]))

    def write(self, name, text):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(text.encode("utf-8"))

    def append(self, name, text):
        self.write(name, (self.root / name).read_text(encoding="utf-8") + text)

    def html(self, page="guide.html"):
        return (self.root / "site" / page).read_text(encoding="utf-8")

    def body(self, markdown):
        self.write(GUIDE, "# 説明書\n\n## 使い方\n\n" + markdown)
        self.assertEqual(build_site.run(check=False)[0], [])
        return self.html().split('<h2 id="使い方">使い方</h2>\n')[1].split("\n</main>")[0]

    def assert_fails(self, *parts):
        """書き出しも --check も、1 つの誤りだけで失敗し、HTML を書かない。"""
        before = {p.name: p.read_bytes() for p in (self.root / "site").iterdir()}
        for check in (True, False):
            errors, written = build_site.run(check)
            self.assertEqual(written, [])
            self.assertEqual(len(errors), 1, errors)
            for part in parts:
                self.assertIn(part, errors[0])
        self.assertEqual(before, {p.name: p.read_bytes() for p in (self.root / "site").iterdir()})

    # --- 書き出しと、ずれの確認 ---

    def test_clean(self):
        self.assertEqual(build_site.run(check=True), ([], []))
        self.assertEqual(build_site.run(check=False), ([], []))

    def test_crlf_is_not_a_difference(self):
        for name in (GUIDE, "site/guide.html"):
            self.write(name, (self.root / name).read_text(encoding="utf-8").replace("\n", "\r\n"))
        self.assertEqual(build_site.run(check=True), ([], []))

    def test_keeps_crlf_when_rewriting(self):
        self.write("site/guide.html", self.html().replace("\n", "\r\n"))
        self.append(GUIDE, "\n足した文。\n")
        build_site.run(check=False)
        raw = (self.root / "site/guide.html").read_bytes()
        self.assertEqual(raw.count(b"\n"), raw.count(b"\r\n"))

    def test_difference_fails_only_in_check(self):
        self.append(GUIDE, "\n足した文。\n")
        errors, _ = build_site.run(check=True)
        self.assertEqual(len(errors), 1)
        self.assertIn("とずれている", errors[0])
        self.assertNotIn("足した文", self.html())
        self.assertEqual(build_site.run(check=False), ([], ["guide.html"]))
        self.assertIn("<p>足した文。</p>", self.html())

    def test_missing_page_is_restored(self):
        # docs/release.md からリンクしているページが無くても、作り直せる
        (self.root / "site/privacy.html").unlink()
        errors, _ = build_site.run(check=True)
        self.assertEqual(len(errors), 1)
        self.assertIn("site/privacy.html: 無い", errors[0])
        self.assertFalse((self.root / "site/privacy.html").exists())
        self.assertEqual(build_site.run(check=False), ([], ["privacy.html"]))
        self.assertEqual(build_site.run(check=True), ([], []))

    # --- 上のナビ ---

    def test_nav(self):
        nav = self.html().split("<nav>")[1].split("</nav>")[0]
        self.assertEqual(
            nav,
            '<a href="./#説明書">使い方</a><a href="guide.html" aria-current="page">説明書</a>'
            f'<a href="privacy.html">プライバシー</a><a href="{build_site.REPO_URL}">GitHub</a>',
        )

    def test_page_without_nav_name(self):
        """ナビでの名前が None のページは、作って確かめるが、どのページのナビにも出さない。"""
        self.write("docs/more.md", "# もっと\n\n[説明書](guide.md#使い方)\n")
        pages = [("docs/more.md", "more.html", None, "もっとの説明。"), *PAGES]
        with mock.patch.object(build_site, "PAGES", pages):
            self.assertEqual(build_site.run(check=False), ([], ["more.html"]))
            for page in ("more.html", "guide.html", "privacy.html"):
                nav = self.html(page).split("<nav>")[1].split("</nav>")[0]
                self.assertNotIn("more.html", nav)
                self.assertNotIn("None", nav)
            self.append("docs/more.md", "\n足した文。\n")
            errors, _ = build_site.run(check=True)
            self.assertEqual(len(errors), 1, errors)
            self.assertIn("site/more.html", errors[0])

    def test_nav_target_must_exist(self):
        """トップの「説明書」の見出しが無くなったら、それを開く全部のページで失敗する。"""
        self.write("site/index.html", "<main></main>")
        for check in (True, False):
            errors, written = build_site.run(check)
            self.assertEqual(written, [])
            self.assertEqual(len(errors), len(PAGES), errors)
            for error, page in zip(errors, ("guide.html", "privacy.html")):
                self.assertIn(f"site/{page}:", error)
                self.assertIn("リンクの先の見出しが無い: site/index.html#説明書", error)

    # --- 読める書き方 ---

    def test_blocks(self):
        cases = {
            "あ\nい\n": "<p>あい</p>",
            "use\nthe key\n": "<p>use the key</p>",
            "**太字** と `a<b` と \\*\n": "<p><strong>太字</strong> と <code>a&lt;b</code> と *</p>",
            "`` ` `` のキー\n": "<p><code>`</code> のキー</p>",
            "```\na < b\n\n> c\n```\n": "<pre><code>a &lt; b\n\n&gt; c</code></pre>",
            "- 一\n  続き\n  - 子\n- 二\n": "<ul><li>一続き<ul><li>子</li></ul></li><li>二</li></ul>",
            "1. 一\n2. 二\n\n- 三\n": "<ol><li>一</li><li>二</li></ol>\n<ul><li>三</li></ul>",
            "https://example.com/a。\n": '<p><a href="https://example.com/a">https://example.com/a</a>。</p>',
            "[上](#使い方) [元](release.md) [`p`](privacy-policy.md#保存する-情報)\n": (
                '<p><a href="#使い方">上</a> <a href="' + build_site.BLOB_URL + 'docs/release.md">元</a> '
                '<a href="privacy.html#保存する-情報"><code>p</code></a></p>'
            ),
            "[ページ](../site/privacy.html#保存する-情報)\n": '<p><a href="privacy.html#保存する-情報">ページ</a></p>',
        }
        for markdown, expected in cases.items():
            with self.subTest(markdown):
                self.assertEqual(self.body(markdown), expected)

    def test_table(self):
        self.assertIn("<td><code>a|b</code></td>", self.body("| 一 | 二 |\n| --- | --- |\n| `a\\|b` | 三 |\n"))

    # --- 動画 ---

    def test_video(self):
        self.write("site/video/a.mp4", "")
        self.write("site/video/a.jpg", "")
        self.assertEqual(
            self.body("[動く & 音](../site/video/a.mp4)\n"),
            '<figure class="video"><video controls preload="none" playsinline poster="video/a.jpg" '
            'aria-label="動く &amp; 音"><source src="video/a.mp4" type="video/mp4">'
            '<a href="video/a.mp4">動く &amp; 音</a></video></figure>',
        )

    def test_video_link_stays_link(self):
        """文の途中のもの、外の URL、site/ の外のものは、埋め込まない。"""
        for name in ("site/video/a.mp4", "site/video/a.jpg", "docs/b.mp4", "docs/b.jpg"):
            self.write(name, "")
        blob = build_site.BLOB_URL + "docs/b.mp4"
        cases = {
            "見る: [x](../site/video/a.mp4)\n": '<p>見る: <a href="video/a.mp4">x</a></p>',
            "[x](../site/video/a.mp4)\n続き\n": '<p><a href="video/a.mp4">x</a>続き</p>',
            "[x](https://example.com/a.mp4)\n": '<p><a href="https://example.com/a.mp4">x</a></p>',
            "[x](https://example.com/site/video/a.mp4)\n": '<p><a href="https://example.com/site/video/a.mp4">x</a></p>',
            "[x](b.mp4)\n": f'<p><a href="{blob}">x</a></p>',
        }
        for markdown, expected in cases.items():
            with self.subTest(markdown):
                self.assertEqual(self.body(markdown), expected)

    def test_video_files_must_exist(self):
        for name, missing in (("a.jpg", "a.mp4"), ("b.mp4", "b.jpg")):
            with self.subTest(missing):
                self.write(f"site/video/{name}", "")
                self.write(GUIDE, f"# 説明書\n\n## 使い方\n\n[x](../site/video/{missing[0]}.mp4)\n")
                errors, written = build_site.run(check=False)
                self.assertEqual(written, [])
                self.assertTrue(errors)
                for error in errors:
                    self.assertIn(f"site/video/{missing}", error)

    # --- 対応していない書き方は、行番号を出して断る ---

    def test_unsupported(self):
        cases = {
            "参照形式のリンク": ("[説明][ref]\n", 1),
            "参照形式のリンクの定義": ("文\n\n[ref]: release.md\n", 3),
            "段落に続く定義": ("文\n[ref]: release.md\n", 2),
            "脚注": ("文[^1]\n", 1),
            "+ の箇条書き": ("+ 一\n", 1),
            "- に続く +": ("- 一\n+ 二\n", 2),
            "- に続く *": ("- 一\n* 二\n", 2),
            "入れ子の +": ("- 一\n  + 二\n", 2),
            "- に続く 1)": ("- 一\n1) 二\n", 2),
            "段落に続く +": ("文\n+ 一\n", 2),
            "- に続く番号": ("- 一\n1. 二\n", 2),
            "タブの箇条書き": ("-\t一\n", 1),
            "印が 2 つ": ("- - 一\n", 1),
            "チェックボックス": ("- [ ] 一\n", 1),
            "中身の無い項目": ("- 一\n-\n", 2),
            "字下げの足りない入れ子": ("- 一\n - 二\n", 2),
            "空行のある箇条書き": ("- 一\n\n- 二\n", 3),
            "途中の番号から": ("3. 一\n", 1),
            "箇条書きの中の引用": ("- 一\n  > 二\n", 2),
            "箇条書きの中のコードブロック": ("- 一\n  ```\n  二\n  ```\n", 2),
            "空行の後の続き": ("- 一\n\n  続き\n", 3),
            "引用": ("> 一\n", 1),
            "段落に続く引用": ("文\n> 一\n", 2),
            "区切り線": ("文\n\n---\n", 3),
            "下線の見出し": ("見出し\n=\n", 2),
            "# の後に空白が無い見出し": ("#見出し\n", 1),
            "# で終わる見出し": ("## 見出し ##\n", 1),
            "| で始まらない表": ("一 | 二\n--- | ---\n", 2),
            "列の数が違う表": ("| 一 | 二 |\n| --- | --- |\n| 三 |\n", 3),
            "行の終わりの空白 2 つ": ("一  \n二\n", 1),
            "行の終わりの \\": ("一\\\n二\n", 1),
            "斜体": ("*一*\n", 1),
            "_ の斜体": ("文 _一_\n", 1),
            "取り消し線": ("~~一~~\n", 1),
            "HTML のタグ": ("一<br>二\n", 1),
            "<URL>": ("<https://example.com>\n", 1),
            "文字参照": ("一&nbsp;二\n", 1),
            "画像": ("![図](icon.svg)\n", 1),
            "題名付きのリンク": ('[一](release.md "題")\n', 1),
            "閉じていないコード": ("`一\n", 1),
            "閉じていないコードブロック": ("```\n一\n", 1),
        }
        for label, (markdown, line) in cases.items():
            with self.subTest(label):
                self.write(GUIDE, "# 説明書\n\n## 使い方\n\n" + markdown)
                self.assert_fails(f"{GUIDE}:{line + 4}: ")

    # --- リンクの確認 ---

    def test_md_links(self):
        cases = {
            "[x](nai.md)": "nai.md",
            "[`x`](nai.md)": "nai.md",
            "前の文 [`x` と `y`](nai.md)": "nai.md",
            "[`x`](docs/guide.md#無い)": "docs/guide.md#無い",
            "[x](docs/release.md#無い)": "docs/release.md#無い",
            "[x](./docs/../docs/guide.md#無い)": "docs/guide.md#無い",
            "[x](#無い)": "README.md#無い",
            "[x](site/privacy.html#無い)": "site/privacy.html#無い",
            "[x](./site/privacy.html#無い)": "site/privacy.html#無い",
            "[x](../nai.md)": "リポジトリの外",
            "[![図](docs/icon.svg)](nai.md)": "nai.md",
            "[![図](nai.png)](docs/guide.md)": "nai.png",
            '<img src="docs/nai.png">': "docs/nai.png",
            "<img src = 'docs/nai.png'>": "docs/nai.png",
            '<img\nsrc="docs/nai.png">': "docs/nai.png",
            '<!-- 注 --> [x](nai.md)': "nai.md",
            '[x](docs/guide.md "題")': "確かめられないリンク",
            "[ref]: nai.md": "参照形式",
        }
        for markdown, expected in cases.items():
            with self.subTest(markdown):
                self.write("README.md", f"# 見本\n\n{markdown}\n")
                self.assert_fails("README.md:3: ", expected)

    def test_good_md_links(self):
        for markdown in (
            "[`x`](docs/guide.md#使い方)",
            "[x](site/privacy.html#保存する-情報)",
            "[x](docs/)",
            "[![図](docs/icon.svg)](docs/guide.md)",
            "[x](https://example.com/nai.md)",
            "例: `[x](nai.md)`",
            "```\n[x](nai.md)\n```",
            '```\n<img src="nai.png">\n```',
            '例: `<img src="nai.png">`',
            '<!-- [x](nai.md)\n<img src="nai.png"> -->',
        ):
            with self.subTest(markdown):
                self.write("README.md", f"# 見本\n\n{markdown}\n")
                self.assertEqual(build_site.run(check=True), ([], []))

    def test_html_links(self):
        blob = build_site.BLOB_URL
        cases = {
            "nai.html": "site/nai.html",
            "privacy.html#無い": "site/privacy.html#無い",
            "./privacy.html#無い": "site/privacy.html#無い",
            "/privacy.html#無い": "site/privacy.html#無い",
            "img/../privacy.html#無い": "site/privacy.html#無い",
            "privacy.html?a=b#無い": "site/privacy.html#無い",
            "#無い": "site/index.html#無い",
            "../README.md": "サイトの外",
            "img/../../README.md": "サイトの外",
            "README.md": "site/README.md",
            "img/shots/nai.png": "docs/shots/nai.png",
            "img/feature.png": "site/img/feature.png",  # docs/ にはあるが、公開のときに写していない
            blob + "nai.md": "nai.md",
            blob + "docs/release.md#無い": "docs/release.md#無い",
        }
        for url, expected in cases.items():
            with self.subTest(url):
                self.write("site/index.html", f'{MAIN}<a href="{url}">x</a></main>')
                self.assert_fails("site/index.html:1: ", expected)

    def test_html_attributes(self):
        """属性の書き方が違っても、本物のタグのリンクは見て、例やコメントの中のものは見ない。"""
        bad = {
            "<a href='privacy.html#無い'>x</a>": "site/privacy.html#無い",
            "<a href=nai.html>x</a>": "site/nai.html",
            '<img src = "img/nai.png">': "site/img/nai.png",
            '<IMG SRC="img/nai.png"/>': "site/img/nai.png",
            '<video poster="video/nai.jpg"></video>': "site/video/nai.jpg",
            '<a\nclass="x"\nhref="nai.html">x</a>': "site/nai.html",
            '<a href="nai.html?a=1&amp;b=2">x</a>': "site/nai.html",
            '<!-- <p id="例"></p> --><a href="#例">x</a>': "site/index.html#例",
            '&lt;p id="例"&gt;<a href="#例">x</a>': "site/index.html#例",
            '<p data-id="例"></p><a href="#例">x</a>': "site/index.html#例",
        }
        good = (
            "<p id='foo'></p><a href=\"#foo\">x</a>",
            "<p id = foo></p><a href='#foo'>x</a>",
            '<p id="a&amp;b"></p><a href="#a&amp;b">x</a>',
            '<!-- <a href="nai.html"><img src="nai.png"></a> -->',
            '<pre>&lt;img src="nai.png"&gt; href="nai.html"</pre>',
            '<a data-href="nai.html">x</a>',
            "<a href>x</a>",
        )
        for markup, expected in bad.items():
            with self.subTest(markup):
                self.write("site/index.html", f"{MAIN}\n{markup}</main>")
                self.assert_fails("site/index.html:2: ", expected)
        for markup in good:
            with self.subTest(markup):
                self.write("site/index.html", f"{MAIN}\n{markup}</main>")
                self.assertEqual(build_site.run(check=True), ([], []))

    def test_html_example_in_generated_page(self):
        for markdown in ('```\n<img src="nai.png">\n<p id="例">\n```\n', '`<a href="nai.html">` と書く\n'):
            with self.subTest(markdown):
                self.body(markdown)
                self.assertEqual(build_site.run(check=True), ([], []))
        # 例の中の id は、リンクの先にならない
        self.write("README.md", "[x](site/guide.html#例)\n")
        self.write(GUIDE, '# 説明書\n\n## 使い方\n\n```\n<p id="例">\n```\n')
        self.assert_fails("README.md:1: ", "site/guide.html#例")

    def test_good_html_links(self):
        for url in (
            "./",
            "/",
            "index.html",
            "./privacy.html#保存する-情報",
            "/guide.html#%E4%BD%BF%E3%81%84%E6%96%B9",
            "./img/shots/01.png",
            "style.css",
            "https://example.com/nai.html",
            "mailto:a@example.com",
            build_site.BLOB_URL + "docs/release.md#手順",
        ):
            with self.subTest(url):
                self.write("site/index.html", f'{MAIN}<a href="{url}">x</a></main>')
                self.assertEqual(build_site.run(check=True), ([], []))


if __name__ == "__main__":
    unittest.main()
