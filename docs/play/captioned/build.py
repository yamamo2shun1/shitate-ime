"""Play に上げる見出し付きスクリーンショットを作る。

docs/play/screenshots/ の撮ったままの画面 (1080×2160) から、見出しと説明を付けた
HTML をこのフォルダに書き出す。--render を付けると、Edge (または Chrome) の
ヘッドレスで 1080×2160 の PNG にして docs/play/screenshots-captioned/ に置く。

    python docs/play/captioned/build.py            # HTML だけ作る
    python docs/play/captioned/build.py --render   # HTML を作って PNG に書き出す

見出しの文や拡大する場所を変えるときは、下の SHOTS を直して作り直す。
"""

import argparse
import pathlib
import shutil
import subprocess
import sys
import tempfile

HERE = pathlib.Path(__file__).resolve().parent
PLAY = HERE.parent
RAW = PLAY / "screenshots"
OUT = PLAY / "screenshots-captioned"

W, H = 1080, 2160
K = 700 / 1080  # 端末の枠に入れる画面の縮め方
PX, PY = 190, 654  # 枠の中の画面の左上 (キャンバス上の位置)

CSS = """@font-face{font-family:J;src:local("Noto Sans JP"),url("file:///C:/Windows/Fonts/NotoSansJP-VF.ttf")}
html,body{margin:0;width:1080px;height:2160px;background:#3e3a39;overflow:hidden;font-family:J,sans-serif;position:relative}
.head{position:absolute;left:96px;right:96px;top:120px}
h1{margin:0;color:#fff;font-size:84px;font-weight:700;line-height:1.3;letter-spacing:1px}
.l{width:110px;height:10px;border-radius:5px;background:#f8b62d;margin:36px 0 34px}
p{margin:0;color:#e6e2dc;font-size:42px;font-weight:500;line-height:1.55}
.phone{position:absolute;left:176px;top:640px;width:728px;height:1456px;border-radius:56px;background:#1c1a19;box-shadow:0 24px 60px rgba(0,0,0,.45)}
.screen{position:absolute;left:14px;top:14px;width:700px;height:1400px;border-radius:44px;overflow:hidden}
.screen img{width:700px;height:1400px;display:block}
.call{position:absolute;border:6px solid #f8b62d;border-radius:20px;overflow:hidden;background:#2a2624;box-shadow:0 18px 40px rgba(0,0,0,.5)}
.call img{position:absolute;left:0;top:0;width:1080px;height:2160px;transform-origin:0 0}
.tip{position:absolute;width:0;height:0;border-left:30px solid transparent;border-right:30px solid transparent}
"""

# (ファイル名, 見出し, 説明, 拡大)
# 拡大は (元の画面での x, y, 幅, 高さ, 倍率, キャンバス上の上端) か None
SHOTS = [
    ("01-external-keyboard", "外付けキーボードで、<br>そのまま日本語入力",
     "画面のキーボードは出さずに、<br>候補の帯だけを出します。",
     (0, 1950, 1080, 98, 948 / 1080, 1700)),
    ("02-romaji-table", "ローマ字テーブルを、<br>自分仕立てに",
     "c + 母音で「か行」のように、<br>好きなつづりを足せます。",
     (30, 770, 1020, 320, 0.9, 1450)),
    ("03-key-settings", "キーバインドも、<br>好きなキーに",
     "Ctrl+G でひらがな、Ctrl+C でカタカナ。<br>キーと動作を自由に組み合わせられます。",
     (30, 1040, 1020, 220, 0.9, 1560)),
    ("04-flick-keyboard", "画面では、<br>12 キーのフリック入力",
     "外付けキーボードが無いときも、<br>同じ変換で打てます。",
     None),
    ("05-colors", "配色・大きさ・<br>置き場所を選べる",
     "墨と黄金などの配色に、キーボードの<br>高さや置き場所も変えられます。",
     None),
    ("06-user-dictionary", "ユーザー辞書で、<br>自分の言葉を",
     "登録した単語は、<br>文の途中でも変換されます。",
     (40, 530, 1000, 502, 0.9, 1420)),
    ("07-phrases", "定型文を、<br>すぐに呼び出す",
     "候補の帯の 📋 から。外付けキーボード<br>なら Ctrl+Shift+V で。",
     (40, 530, 1000, 255, 0.9, 1260)),
    ("08-input-style", "句読点・記号・<br>スペースも好みに",
     "「、。」か「，．」か、数字や記号の<br>全角・半角も選べます。",
     None),
]

BROWSERS = [
    r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
    r"C:\Program Files\Microsoft\Edge\Application\msedge.exe",
    r"C:\Program Files\Google\Chrome\Application\chrome.exe",
]


def page(name, h1, sub, call):
    img = f"../screenshots/{name}.png"
    extra = ""
    if call:
        x, y, w, h, s, top = call
        cw, ch = round(w * s), round(h * s)
        left = (W - cw - 12) // 2
        extra += (f'<div class="call" style="left:{left}px;top:{top}px;width:{cw}px;height:{ch}px">'
                  f'<img src="{img}" style="transform:scale({s}) translate({-x}px,{-y}px)"></div>')
        if PY + y * K > top + ch:  # 拡大した所が枠より下にあれば下を指す
            extra += f'<div class="tip" style="left:510px;top:{top + ch + 12}px;border-top:36px solid #f8b62d"></div>'
        else:
            extra += f'<div class="tip" style="left:510px;top:{top - 36}px;border-bottom:36px solid #f8b62d"></div>'
    return (f'<!DOCTYPE html><html><head><meta charset="utf-8"><style>{CSS}</style></head><body>'
            f'<div class="head"><h1>{h1}</h1><div class="l"></div><p>{sub}</p></div>'
            f'<div class="phone"><div class="screen"><img src="{img}"></div></div>{extra}</body></html>\n')


def find_browser(given):
    for p in ([given] if given else BROWSERS):
        if p and pathlib.Path(p).exists():
            return p
    sys.exit("Edge か Chrome が見つかりません。--browser で場所を指定してください。")


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--render", action="store_true", help="PNG にも書き出す")
    ap.add_argument("--browser", help="Edge か Chrome の実行ファイルの場所")
    args = ap.parse_args()

    htmls = []
    for name, h1, sub, call in SHOTS:
        if not (RAW / f"{name}.png").exists():
            sys.exit(f"{RAW / name}.png がありません")
        html = HERE / f"{name}.html"
        html.write_text(page(name, h1, sub, call), encoding="utf-8", newline="\n")
        htmls.append((name, html))
        print("html", html.relative_to(PLAY.parent.parent))

    if not args.render:
        return
    browser = find_browser(args.browser)
    OUT.mkdir(exist_ok=True)
    profile = tempfile.mkdtemp(prefix="shitate-captioned-")
    try:
        for name, html in htmls:
            png = OUT / f"{name}.png"
            subprocess.run([browser, "--headless", "--disable-gpu", "--hide-scrollbars",
                            f"--user-data-dir={profile}", "--force-device-scale-factor=1",
                            f"--window-size={W},{H}", f"--screenshot={png}", html.as_uri()],
                           check=True, capture_output=True)
            print("png ", png.relative_to(PLAY.parent.parent))
    finally:
        shutil.rmtree(profile, ignore_errors=True)


if __name__ == "__main__":
    main()
