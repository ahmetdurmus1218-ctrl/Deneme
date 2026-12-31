"""Drives the stand-in engine over its private channel, as Rick does: host.py <toy>. (D169)"""
import os, socket, subprocess, sys, tempfile, time

toy = os.path.abspath(sys.argv[1])
END = 248046
with tempfile.TemporaryDirectory() as d:
    own = os.path.join(d, "own"); os.mkdir(own)
    door = os.path.join(own, "door")
    open(os.path.join(d, "toy.words"), "w").write(f"11 12 13 14 15 {END}\n21 slow slow slow slow slow slow slow 22 {END}\ncrash\n31 32 {END}\n")
    p = subprocess.Popen([toy, "g", "256", "1250", "serve", door], cwd=d, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                         env={"KEEP": "1", "IDLE": "600", "CONTEXT": "4096", "SECRET": "abc", "OWN": own, "LIFE": "0"})
    def join():
        for _ in range(100):
            try:
                s = socket.socket(socket.AF_UNIX); s.connect(door); return s.makefile("rwb", 0)
            except OSError: time.sleep(0.05)
        raise SystemExit("no door")
    def say(f, line): f.write((line + "\n").encode())
    def answer(f, stop_after=None):
        words, read = [], None
        while True:
            line = f.readline().decode().strip()
            if not line: return words, read, "GONE"
            what, *rest = line.split(" ")
            if what == "READ": read = tuple(map(int, rest))
            elif what == "WORDS":
                words += map(int, rest)
                if stop_after and len(words) >= stop_after: say(f, "STOP"); stop_after = None
            elif what in ("DONE", "FAIL"): return words, read, line
            elif what != "LOAD": raise SystemExit("odd line " + line)
    # Somebody without the secret hears nothing.
    f = join(); say(f, "ENGINE1 wrong"); assert f.readline() == b"", "let in without the secret"
    f = join(); say(f, "ENGINE1 abc"); assert f.readline().startswith(b"HELLO {"), "no greeting"
    assert oct(os.stat(door).st_mode & 0o777) == "0o600"
    ids = " ".join(map(str, range(1000, 1300)))
    w, r, end = answer((say(f, f"GEN 100 0 t=0.7 p=0.8 k=20 {ids}"), f)[1]); print(w, r, end)
    assert w == [11, 12, 13, 14, 15, END] and r == (300, 300) and end.startswith("DONE stop")
    # The same text with a little more: what was read stays.
    say(f, f"GEN 100 0 {ids} 5 6 7"); w, r, end = answer(f, stop_after=1); print(w, r, end)
    assert end.startswith("DONE stopped") and w[:1] == [21]
    # The engine falls over in the middle: the app hears it and the next question is answered again.
    say(f, f"GEN 100 0 {ids} 8"); w, r, end = answer(f); print(w, r, end)
    say(f, f"GEN 100 0 {ids} 9"); w, r, end2 = answer(f); print(w, r, end2)
    assert end.startswith("FAIL") or w == [31, 32, END], "a crash was not told"
    # When Rick goes, both programs go.
    here = lambda: subprocess.run(["pgrep", "-f", door], capture_output=True, text=True).stdout.split()  # noqa: E731
    p.stdin.close(); p.wait(5)
    # The one with the model leaves a moment later, so the app has to wait for both (EnginePrograms.kt); after 5 seconds it ends them.
    assert here(), "the stand-in left at once, so this checks nothing"
    until = time.time() + 5
    while here() and time.time() < until: time.sleep(0.05)
    assert not here(), f"left behind: {here()}"
    print(p.stdout.read()); print("ok")
