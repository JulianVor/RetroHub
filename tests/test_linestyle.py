import pytest

from server import linestyle as l

SVG = ('<svg fill="black" text-rendering="auto"><defs id="genericDefs"\n  /><g\n  ><g %s text-rendering="geometricPrecision"\n    ><%s\n    '
       '/></g\n    ><g %s text-rendering="geometricPrecision"\n    ><path d="M22 2" stroke="none"/></g></g></svg>')


@pytest.mark.parametrize("sign,form,ink,expected", [
    ('fill="rgb(226,0,26)"', 'path d="M0 10 L10 0 Z"', 'fill="white"', ["e2001a", "ffffff", "h"]),
    ("", 'path d="M0 10 L10 0 Z"', 'fill="white"', ["000000", "ffffff", "h"]),
    ('fill="rgb(255,221,0)"', 'rect x="0" width="50"', "", ["ffdd00", "000000", "r"]),
    ('fill="rgb(26,150,43)"', 'rect x="0" rx="10"', 'fill="white"', ["1a962b", "ffffff", "p"]),
    ('fill="rgb(0,157,209)"', 'path d="M0 0 L40 0 Z"', 'fill="white"', ["009dd1", "ffffff", "f"]),
    ('fill="rgb(255,255,255)" fill-opacity="0"', 'rect x="0"', "", None)])
def test_parse(sign, form, ink, expected):
    assert l.parse(SVG % (sign, form, ink)) == expected


def test_sources_and_cache(monkeypatch, tmp_path):
    monkeypatch.setenv("RH_DB", str(tmp_path/"s.sqlite"))
    monkeypatch.setattr(l, "missing", {})
    calls = []

    def fetch(name):
        calls.append(name)
        if name == "bad":
            raise OSError()
        return ["e2001a", "ffffff", "h"]
    monkeypatch.setattr(l, "fetch", fetch)
    harburg = dict(place=dict(lat=53.47, lon=9.95))
    for _ in range(2):
        assert l.style(harburg, "146") == ["e2001a", "ffffff", "h"]
        assert l.style(harburg, "bad") is None
    assert calls == ["146", "bad"]
    # Cologne has its own 146.
    assert l.style(dict(place=dict(lat=50.9, lon=6.9), routeColor="E94F26", routeTextColor="ffffff"), "146") == ["e94f26", "ffffff", "o"]
    assert l.style(dict(place={}, routeColor="ffee00"), "1") == ["ffee00", "000000", "o"]
    assert l.style(dict(place={}, routeColor="red;}"), "1") is None
    # An outage keeps the last known style.
    monkeypatch.setattr(l, "FRESH", -1)

    def down(_):
        raise OSError()
    monkeypatch.setattr(l, "fetch", down)
    assert l.style(harburg, "146") == ["e2001a", "ffffff", "h"]
