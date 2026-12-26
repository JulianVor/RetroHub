"""One frame for all dashboard pages. All assets are local."""
from pathlib import Path

from fastapi.responses import HTMLResponse

STYLE = Path(__file__).with_name("style.css").read_text(encoding="utf8")
MENU = (("/", "Übersicht"), ("/transit", "Abfahrten"), ("/maps", "Karten"), ("/podcasts", "Podcasts"), ("/chatgpt", "ChatGPT"), ("/integrations", "W995 &amp; Konten"))
LOGO = ('<svg viewBox="0 0 38 38" aria-hidden="true"><rect width="38" height="38" rx="11" fill="#154bd9"/>'
        '<path fill="#fff" d="M9 21h5v7H9zm8-5h5v12h-5zm8-6h5v18h-5z"/></svg>')


def page(path, title, intro, body, foot=""):
    """All parts are finished HTML. Values must be escaped by the caller."""
    menu = "".join(f'<a href="{to}"{" aria-current=page" if to == path else ""}>{name}</a>' for to, name in MENU)
    return HTMLResponse(
        '<!doctype html>\n<html lang="de"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
        f'<title>RetroHub · {title}</title><style>{STYLE}</style>'
        f'<header><a class="logo" href="/">{LOGO}RetroHub</a><nav aria-label="Bereiche">{menu}</nav></header>'
        f'<h1>{title}</h1>'+(f"<p>{intro}</p>" if intro else "")+body+(f"<footer>{foot}</footer>" if foot else "")+"</html>")


def pill(text, look=""):
    return f'<span class="pill {look}">{text}</span>'


def confirm(label, question, button):
    """A second click before something is lost. Works without scripts."""
    return f'<details class="ask"><summary>{label}</summary><p>{question}</p>{button}</details>'


def more(label, text):
    return f'<details class="more"><summary>{label}</summary>{text}</details>'
