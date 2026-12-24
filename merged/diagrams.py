# Generates the PR's architecture and gating diagrams as SVG/HTML in light and dark themes.
import sys, html

THEMES = {
    "light": dict(bg="#ffffff", text="#1f2328", muted="#59636e", line="#8c959f", card="#f6f8fa", cardline="#d0d7de",
                  gf="#ecfdf3", gs="#1a7f37", gt="#116329",
                  of="#fff6e8", os="#d97706", ot="#9a4f00",
                  bf="#eef6ff", bs="#0969da", bt="#0550ae",
                  pf="#f6f0ff", ps="#8250df", pt="#6639ba",
                  nf="#f6f8fa", ns="#afb8c1", nt="#57606a", box="#ffffff"),
    "dark": dict(bg="#0d1117", text="#e6edf3", muted="#9198a1", line="#6e7681", card="#161b22", cardline="#30363d",
                 gf="#0d2818", gs="#3fb950", gt="#7ee787",
                 of="#2b1a06", os="#f0883e", ot="#ffa657",
                 bf="#0b1f3a", bs="#58a6ff", bt="#a5d6ff",
                 pf="#1f1638", ps="#a371f7", pt="#d2a8ff",
                 nf="#161b22", ns="#484f58", nt="#9198a1", box="#0d1117"),
}

FONT = "-apple-system, BlinkMacSystemFont, 'Segoe UI', 'Helvetica Neue', Arial, sans-serif"
MONO = "ui-monospace, SFMono-Regular, Menlo, monospace"


def esc(s):
    return html.escape(s, quote=True)


class SVG:
    def __init__(self, w, h, t):
        self.w, self.h, self.t, self.out = w, h, t, []

    def add(self, s):
        self.out.append(s)

    def rect(self, x, y, w, h, fill, stroke, r=14, dash=None, sw=2):
        d = f' stroke-dasharray="{dash}"' if dash else ""
        self.add(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="{fill}" stroke="{stroke}" stroke-width="{sw}"{d}/>')

    def text(self, x, y, s, size=18, fill=None, weight=400, anchor="start", mono=False, italic=False):
        fill = fill or self.t["text"]
        f = MONO if mono else FONT
        st = ' font-style="italic"' if italic else ""
        self.add(f'<text x="{x}" y="{y}" font-family="{f}" font-size="{size}" font-weight="{weight}" fill="{fill}" text-anchor="{anchor}"{st}>{esc(s)}</text>')

    def box(self, x, y, w, h, title, sub, fill, stroke, tcol, chip=None, chipcol=None, sub2=None):
        self.rect(x, y, w, h, fill, stroke, r=12)
        cy = y + h / 2
        if sub2:
            self.text(x + 20, cy - 14, title, 20, tcol, 650)
            self.text(x + 20, cy + 10, sub, 15, self.t["muted"])
            self.text(x + 20, cy + 30, sub2, 15, self.t["muted"])
        else:
            self.text(x + 20, cy - 4, title, 20, tcol, 650)
            self.text(x + 20, cy + 20, sub, 15, self.t["muted"])
        if chip:
            cw = 9 * len(chip) + 26
            self.rect(x + w - cw - 14, y + 14, cw, 28, self.t[chipcol[0]], self.t[chipcol[1]], r=14, sw=1.5)
            self.text(x + w - cw / 2 - 14, y + 33, chip, 13, self.t[chipcol[2]], 600, "middle", mono=True)

    def tag(self, x, y, s, fill, stroke, col):
        w = 7.6 * len(s) + 24
        self.rect(x, y, w, 26, fill, stroke, r=13, sw=1.5)
        self.text(x + w / 2, y + 18, s, 13, col, 600, "middle")
        return w

    def arrow(self, pts, col, dash=None, both=False, sw=2.5, halo=False):
        d = "M" + " L".join(f"{x},{y}" for x, y in pts)
        if halo:
            self.add(f'<path d="{d}" fill="none" stroke="{self.t["bg"]}" stroke-width="{sw + 8}" stroke-linejoin="round"/>')
        ds = f' stroke-dasharray="{dash}"' if dash else ""
        mid = col.strip("#")
        ms = f' marker-start="url(#a{mid})"' if both else ""
        self.add(f'<path d="{d}" fill="none" stroke="{col}" stroke-width="{sw}" stroke-linejoin="round"{ds} marker-end="url(#a{mid})"{ms}/>')

    def render(self, cols):
        defs = "".join(
            f'<marker id="a{c.strip("#")}" viewBox="0 0 10 10" refX="8.5" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">'
            f'<path d="M0,0 L10,5 L0,10 z" fill="{c}"/></marker>' for c in cols)
        return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{self.w}" height="{self.h}" viewBox="0 0 {self.w} {self.h}">'
                f'<defs>{defs}</defs><rect width="{self.w}" height="{self.h}" fill="{self.t["bg"]}"/>' + "".join(self.out) + "</svg>")


def architecture(t):
    s = SVG(1400, 965, t)
    s.text(40, 58, "Watch companion \u00b7 runtime architecture", 28, weight=700)
    s.text(40, 90, "The right-hand column exists only when watchOS is installed and the watch is opened. Without it, only the left column runs, as on main.", 16, t["muted"])
    s.text(40, 136, "ANDROID \u00b7 ONE APP PACKAGE", 14, t["muted"], 700)

    # main process
    s.rect(40, 150, 560, 360, t["gf"], t["gs"], r=18)
    s.text(66, 188, "main process", 21, t["gt"], 700)
    s.tag(232, 168, "unchanged without watchOS", t["box"], t["gs"], t["gt"])
    s.box(66, 212, 508, 86, "MainActivity", "iPhone panel \u00b7 touch \u00b7 audio \u00b7 quick actions", t["box"], t["gs"], t["gt"])
    s.box(66, 398, 508, 86, "ikernel + gpu-host", "iPhone 14 \u00b7 iOS 27.2.1 (24B156)", t["box"], t["gs"], t["gt"])
    s.arrow([(320, 298), (320, 392)], t["gs"])
    s.text(332, 352, "panel link", 15, t["gt"], 600)

    # watch process
    s.rect(800, 150, 560, 360, t["of"], t["os"], r=18, dash="9 6")
    s.text(826, 188, ":watch process", 21, t["ot"], 700)
    s.tag(990, 168, "only when the companion opens", t["box"], t["os"], t["ot"])
    s.box(826, 212, 250, 86, "WatchActivity", "case \u00b7 Crown \u00b7 PiP \u00b7 Remote", t["box"], t["os"], t["ot"])
    s.box(1092, 212, 242, 86, "WatchTimerWake", "wakes a sleeping panel", t["box"], t["os"], t["ot"])
    s.box(826, 398, 250, 86, "ikernel + gpu-host", "Watch7,1 \u00b7 watchOS 27.2", t["box"], t["os"], t["ot"])
    s.box(1092, 398, 242, 86, "Native clock relay", "stopwatch \u00b7 timer \u00b7 alarms*", t["pf"], t["ps"], t["pt"])
    s.arrow([(951, 298), (951, 392)], t["os"])
    s.text(963, 352, "panel link", 15, t["ot"], 600)

    # remote across the gutter
    s.arrow([(604, 255), (794, 255)], t["line"], dash="7 6", both=True, sw=2.2)
    s.text(700, 238, "CompanionRemote", 16, t["text"], 650, "middle")
    s.text(700, 284, "Home \u2192 iPhone", 14, t["muted"], 400, "middle")
    s.text(700, 304, "Crown \u2192 watch", 14, t["muted"], 400, "middle")
    s.text(700, 326, "through the peer's", 13, t["muted"], 400, "middle", italic=True)
    s.text(700, 344, "panel socket", 13, t["muted"], 400, "middle", italic=True)

    # guests
    s.rect(40, 600, 560, 270, t["bf"], t["bs"], r=18)
    s.text(66, 638, "iPhone guest \u00b7 unmodified firmware", 21, t["bt"], 700)
    s.text(66, 666, "launchd \u00b7 SpringBoard \u00b7 apps: as on main", 15, t["muted"])
    s.box(66, 688, 508, 92, "MobileTimer \u00b7 Clock", "DYLD_INSERT into this one app only,", t["box"], t["bs"], t["bt"],
          chip="+ adapter", chipcol=("pf", "ps", "pt"), sub2="and only when watchOS is installed")
    s.text(66, 818, "wcd restored on demand (fwprep job -watch-companion)", 15, t["muted"])
    s.text(66, 842, "only with watchOS installed; otherwise pruned as on main", 15, t["muted"])

    s.rect(800, 600, 560, 270, t["bf"], t["bs"], r=18)
    s.text(826, 638, "watch guest \u00b7 unmodified firmware", 21, t["bt"], 700)
    s.text(826, 666, "its own root, data volume and display", 15, t["muted"])
    s.box(826, 688, 508, 92, "NanoStopwatch \u00b7 NanoTimer", "the watch's own native apps (+ NanoAlarm*)", t["box"], t["bs"], t["bt"],
          chip="+ adapter", chipcol=("pf", "ps", "pt"))
    s.rect(826, 796, 508, 56, t["box"], t["bs"], r=12)
    s.text(846, 830, "mobiletimerd preferences", 18, t["bt"], 650)

    # kernel -> guest
    s.arrow([(180, 484), (180, 594)], t["gs"])
    s.text(192, 530, "Mach / BSD traps", 15, t["gt"], 600)
    s.arrow([(870, 484), (870, 594)], t["os"])
    s.text(882, 530, "Mach / BSD traps", 15, t["ot"], 600)

    # relay sockets
    s.arrow([(1250, 484), (1250, 682)], t["ps"], sw=3)
    s.arrow([(1160, 484), (1160, 560), (480, 560), (480, 682)], t["ps"], sw=3, halo=True)
    s.rect(580, 541, 240, 38, t["box"], t["ps"], r=19, sw=1.5)
    s.text(700, 566, "Unix sockets \u00b7 0600", 15, t["pt"], 650, "middle")
    s.text(700, 604, "/private/var/tmp/", 13, t["pt"], 500, "middle", mono=True)
    s.text(700, 622, "idroid-native-clock.sock", 13, t["pt"], 500, "middle", mono=True)
    s.text(700, 640, "idroid-countdown.sock", 13, t["pt"], 500, "middle", mono=True)
    s.text(700, 658, "idroid-alarm.sock*", 13, t["pt"], 500, "middle", mono=True)

    # timer wake -> prefs
    s.arrow([(1334, 245), (1382, 245), (1382, 824), (1340, 824)], t["os"], dash="6 5", sw=2)

    y = 914
    x = 40
    for label, f, st, c in [("Android main process \u00b7 same as main", "gf", "gs", "gt"),
                             ("companion process \u00b7 opt-in", "of", "os", "ot"),
                             ("guest systems", "bf", "bs", "bt"),
                             ("added by this PR", "pf", "ps", "pt")]:
        s.rect(x, y - 16, 22, 22, t[f], t[st], r=6)
        s.text(x + 32, y, label, 15, t["muted"])
        x += 40 + 8.2 * len(label) + 40
    s.text(40, 948, "* Alarms only with \u201cSync new Apple Watch alarms\u201d, off by default. No Apple pairing, WatchConnectivity messages or network service are involved.", 14, t["muted"], italic=True)
    return s.render([t["gs"], t["os"], t["ps"], t["line"]])


def gating(t):
    s = SVG(1400, 520, t)
    s.text(40, 54, "When each piece turns on", 28, weight=700)
    s.text(40, 86, "Left to right, every step needs the one before it. The first \u201cno\u201d is where an iPhone-only user stops: exactly main.", 16, t["muted"])

    def node(x, y, w, h, title, sub, kind):
        f, st, c = {"start": ("card", "cardline", "text"), "q": ("box", "os", "ot"), "do": ("pf", "ps", "pt"),
                    "same": ("gf", "gs", "gt"), "plain": ("nf", "ns", "nt")}[kind]
        dash = "8 5" if kind == "q" else None
        s.rect(x, y, w, h, t[f], t[st], r=16 if kind != "q" else 26, dash=dash, sw=2.2)
        lines = sub if isinstance(sub, list) else [sub]
        top = y + h / 2 - (len(lines) * 19) / 2 - 2
        s.text(x + w / 2, top, title, 18, t[c], 700, "middle")
        for i, l in enumerate(lines):
            s.text(x + w / 2, top + 24 + i * 19, l, 14, t["muted"], 400, "middle")

    Y, H = 130, 120
    node(40, Y, 170, H, "iPhone boots", ["as today"], "start")
    node(250, Y, 200, H, "watchOS installed?", ["Device.WATCH", ".installed()"], "q")
    node(490, Y, 230, H, "24B156 + 24S118,", ["normal boot?", "not safe mode, no custom", "program or kernel args"], "q")
    node(760, Y, 200, H, "Adapter in Clock", ["DYLD_INSERT: MobileTimer", "wcd on demand"], "do")
    node(1000, Y, 180, H, "Watch opened?", ["quick action, or", "auto-float (off)"], "q")
    node(1220, Y, 150, H, ":watch + relay", ["sync once both", "models agree"], "do")
    for a, b in [(210, 250), (450, 490), (720, 760), (960, 1000), (1180, 1220)]:
        s.arrow([(a + 2, Y + H / 2), (b - 6, Y + H / 2)], t["line"])
    s.text(470, Y + H / 2 - 12, "yes", 14, t["muted"], 600, "middle")
    s.text(740, Y + H / 2 - 12, "yes", 14, t["muted"], 600, "middle")
    s.text(980, Y + H / 2 - 12, "yes", 14, t["muted"], 600, "middle")
    s.text(1200, Y + H / 2 - 12, "yes", 14, t["muted"], 600, "middle")

    # no branches
    Y2 = 330
    s.arrow([(350, Y + H), (350, Y2 - 6)], t["gs"], sw=3)
    s.text(362, Y + H + 40, "no", 15, t["gt"], 700)
    s.rect(40, Y2, 420, 150, t["gf"], t["gs"], r=18, sw=2.5)
    s.text(64, Y2 + 38, "Exactly main", 22, t["gt"], 750)
    for i, l in enumerate(["no adapter, no -watch-companion, no relay",
                           "no watch settings or quick actions",
                           "no :watch process, same registry and caches"]):
        s.text(64, Y2 + 70 + i * 24, "\u2713  " + l, 16, t["text"])

    s.arrow([(605, Y + H), (605, Y2 - 6)], t["ns"], sw=2.5)
    s.text(617, Y + H + 40, "no", 15, t["nt"], 700)
    node(500, Y2, 210, 110, "Companion only", ["watch window and", "remote, no clock sync"], "plain")

    s.arrow([(1090, Y + H), (1090, Y2 - 6)], t["ns"], sw=2.5)
    s.text(1102, Y + H + 40, "no", 15, t["nt"], 700)
    node(985, Y2, 210, 110, "iPhone as usual", ["adapter idle until a", "relay connects"], "plain")

    s.arrow([(1295, Y + H), (1295, Y2 - 6)], t["ps"], sw=2.5)
    s.text(1307, Y + H + 40, "opt-in", 15, t["pt"], 700)
    node(1215, Y2, 160, 110, "+ alarms", ["\u201cSync new Apple", "Watch alarms\u201d"], "do")
    return s.render([t["gs"], t["os"], t["ps"], t["line"], t["ns"]])


if __name__ == "__main__":
    out = sys.argv[1]
    for name, fn in [("architecture", architecture), ("gating", gating)]:
        for th, t in THEMES.items():
            svg = fn(t)
            open(f"{out}/{name}-{th}.svg", "w").write(svg)
            open(f"{out}/{name}-{th}.html", "w").write(
                f'<!doctype html><html><head><style>html,body{{margin:0;background:{t["bg"]}}}</style></head><body>{svg}</body></html>')
