#!/usr/bin/env python3
"""Runs on a GitHub runner (full internet). Verifies every blocklist URL and the DNS/YouTube endpoints the app uses."""
import json, os, re, sys, time, urllib.request

out = sys.argv[1] if len(sys.argv) > 1 else "probe"
os.makedirs(out, exist_ok=True)
HAGEZI = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/"
urls = {
  "adguard": "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt",
  "hagezi_pro": HAGEZI + "pro.txt",
  "hagezi_tif": HAGEZI + "tif.txt",
  "hagezi_popup": HAGEZI + "popupads.txt",
  "hagezi_proplus": HAGEZI + "pro.plus.txt",
  "peter_lowe": "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
  "stevenblack": "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
  "tv_xiaomi": HAGEZI + "native.xiaomi.txt",
  "tv_samsung": HAGEZI + "native.samsung.txt",
  "tv_lg": HAGEZI + "native.lgwebos.txt",
  "tv_amazon": HAGEZI + "native.amazon.txt",
  "tv_huawei": HAGEZI + "native.huawei.txt",
  "tiktok": HAGEZI + "native.tiktok.txt",
  "sponsorblock": "https://sponsor.ajay.app/api/skipSegments/dQw4?categories=%5B%22sponsor%22%5D",
  "doh_cloudflare": "https://cloudflare-dns.com/dns-query",
  "doh_adguard_unf": "https://unfiltered.adguard-dns.com/dns-query",
  "yt_home": "https://www.youtube.com/",
  "yt_innertube": "https://www.youtube.com/youtubei/v1/player",
}
lines = []
for k, u in urls.items():
    t = time.time()
    try:
        req = urllib.request.Request(u, headers={"User-Agent": "KravosStit-probe/1.0"})
        with urllib.request.urlopen(req, timeout=40) as r:
            body = r.read()
            n = len(body)
            text = body.decode("utf-8", "replace")
            rules = sum(1 for l in text.splitlines() if l and l[0] not in "#![")
            lines.append(f"{r.status} {k} bytes={n} rules~{rules} etag={r.headers.get('ETag','')} {u}")
            open(f"{out}/{k}.head.txt", "w").write(text[:1500])
    except Exception as e:
        code = getattr(e, "code", "ERR")
        lines.append(f"{code} {k} {type(e).__name__}: {e} {u}")
    lines[-1] += f" ({time.time()-t:.1f}s)"
open(f"{out}/index.txt", "w").write("\n".join(lines) + "\n")
print("\n".join(lines))
