#!/usr/bin/env python3
"""The app runs from Android 12 on: no call in it may be newer than that (one was, and closed the app). api.py <app.apk>   Needs BT and PLATFORM."""
import os, re, subprocess, sys
import xml.etree.ElementTree as ET

newer = {(c.get("name"), m.get("name")) for c in ET.parse(os.path.join(os.environ["PLATFORM"], "data", "api-versions.xml")).getroot().iter("class")
         for m in c if m.tag == "method" and int((m.get("since") or c.get("since") or "1").split(".")[0]) > 31}
code = subprocess.run([os.path.join(os.environ["BT"], "dexdump"), "-d", sys.argv[1]], capture_output=True, text=True, check=True).stdout
calls = set(re.findall(r"invoke-\S+ \{[^}]*\}, L([^;]+);\.([^:]+):(\S+)", code))
assert len(calls) > 100 and ("java/io/InputStream", "readAllBytes()[B") in newer, "the check itself does not work"
bad = sorted(c for c in calls if (c[0], c[1] + c[2]) in newer)
print(len(calls), "calls, newer than Android 12:", bad or "none")
sys.exit(bool(bad))
