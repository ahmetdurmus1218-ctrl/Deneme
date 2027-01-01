#!/usr/bin/env python3
"""Opens one page a brain wrote, offline, does the listed things and prints what happened: page.py <page> <actions.json> <picture>"""
import hashlib, json, os, sys
from playwright.sync_api import sync_playwright

page_file, actions, shot = sys.argv[1:4]
errors, out = [], []
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=os.environ.get("CHROME") or None)
    c = b.new_context(viewport={"width": 800, "height": 640}, offline=True)
    g = c.new_page()
    g.on("pageerror", lambda e: errors.append(str(e)[:300])); g.on("dialog", lambda d: d.dismiss())
    g.set_default_timeout(5000)
    g.goto("file://" + page_file)
    done = False
    for i, (what, *a) in enumerate(json.load(open(actions))):
        try:
            if what == "wait": g.wait_for_timeout(a[0])
            elif what == "key": g.keyboard.press(a[0])
            elif what == "fill": g.fill(a[0], a[1])
            elif what == "click": g.click(a[0])
            elif what == "eval": out.append(g.evaluate(a[0]))
            elif what == "pixels":
                s = g.screenshot(); out.append({"hash": hashlib.md5(s).hexdigest(), "colours": g.evaluate(
                    "()=>{const c=document.querySelector('canvas');if(!c)return document.querySelectorAll('svg *').length;const d=c.getContext('2d').getImageData(0,0,c.width,c.height).data,s=new Set();"
                    "for(let i=0;i<d.length;i+=400)s.add(d[i]+','+d[i+1]+','+d[i+2]);return s.size}"), "seen": g.evaluate(  # how much of the canvas is not background
                    "()=>{const c=document.querySelector('canvas');if(!c)return 1;const d=c.getContext('2d').getImageData(0,0,c.width,c.height).data;let n=0;"
                    "for(let i=0;i<d.length;i+=4)n+=d[i+3]>0&&Math.max(d[i],d[i+1],d[i+2])>70;return n/(d.length/4)}")})
        except Exception as e:  # noqa: BLE001
            errors.append(f"{what} {a}: {str(e)[:200]}"); out.append(None)
        if not done and i >= 3 or what == "pixels": g.screenshot(path=shot); done = True
    if not done: g.screenshot(path=shot)
    canvas = g.evaluate("!!document.querySelector('canvas')")
    b.close()
print(json.dumps({"errors": errors, "out": out, "canvas": canvas}, ensure_ascii=False))
