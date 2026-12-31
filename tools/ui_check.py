#!/usr/bin/env python3
"""公開用と同じ作りのアプリを仮想スマホで開き、人と同じように「選ぶ→圧縮→再生」を操作して確かめる"""
import html, os, re, subprocess, sys, time

APK, VIDEO, SHOTS = sys.argv[1:4]
os.makedirs(SHOTS, exist_ok=True)


def adb(*args, binary=False):
    out = subprocess.run(["adb", *args], capture_output=True, timeout=120).stdout
    return out if binary else out.decode(errors="replace")


def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    found = []
    for tag in re.findall(r"<node [^>]*>", adb("shell", "cat", "/sdcard/ui.xml")):
        get = lambda k: html.unescape(re.search(rf' {k}="([^"]*)"', tag).group(1))
        box = tuple(map(int, re.findall(r"\d+", get("bounds"))))
        found.append((get("text") or get("content-desc"), box))
    return found


def wait(pattern, seconds=60, scroll=False):
    end = time.time() + seconds
    while time.time() < end:
        for text, box in nodes():
            if re.search(pattern, text):
                return text, box
        if scroll:
            adb("shell", "input", "swipe", "540", "1700", "540", "1000", "300")
        time.sleep(1)
    shot("failed")
    print("画面にあるもの:", [t for t, _ in nodes() if t])
    print(adb("logcat", "-d", "-b", "crash"))
    sys.exit(f"見つからない: {pattern}")


def tap(pattern, **kw):
    text, (l, t, r, b) = wait(pattern, **kw)
    adb("shell", "input", "tap", str((l + r) // 2), str((t + b) // 2))
    print("押した:", text)


def shot(name):
    with open(f"{SHOTS}/{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", binary=True))


adb("install", "-r", APK)
adb("push", VIDEO, "/sdcard/Movies/sample.mp4")
adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_file", "--arg", "/sdcard/Movies/sample.mp4")
adb("shell", "am", "start", "-W", "-n", "local.videocompressor/.ui.MainActivity")
tap("^動画を選ぶ$")
tap(r"^(Video|Media) ")
time.sleep(2)
if any(re.search(r"^(Add|Done)", t) for t, _ in nodes()):
    tap(r"^(Add|Done)")
wait("^選んだ動画$")
shot("1_selected")
tap("^圧縮する$")
wait("^(準備|圧縮|保存)して")
shot("2_working")
print("結果:", wait("(減りました|なりました|変わりませんでした)$", seconds=180, scroll=False)[0])
shot("3_result")
print("\n".join(t for t, _ in nodes() if t))
tap("^再生$", scroll=True)
time.sleep(1)
shot("4_playing")
tap("^元の動画$")
time.sleep(2)
shot("5_original")
if any("再生できませんでした" in t for t, _ in nodes()):
    sys.exit("再生できなかった")
files = adb("shell", "ls", "-la", "/sdcard/Movies/動画圧縮/")
print(files)
crash = adb("logcat", "-d", "-b", "crash")
if ".mp4" not in files or "local.videocompressor" in crash:
    sys.exit("保存されていないか、アプリが落ちた\n" + crash)
print("通しの操作：合格")
