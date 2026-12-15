"""Exercise only the isolated, offline review package on an Android emulator."""
import json
import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "top.jianpushibie.wishplanet.review"
ACTIVITY = PACKAGE + "/top.jianpushibie.wishplanet.MainActivity"
OUT = pathlib.Path("review-evidence")
PERF = {}


def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=40)


def shell(*args):
    return adb("shell", *args).decode(errors="replace")


def dump():
    raw = adb("exec-out", "uiautomator", "dump", "/dev/tty")
    start, end = raw.find(b"<hierarchy"), raw.rfind(b"</hierarchy>")
    if start < 0 or end < start:
        raise RuntimeError("Unable to read the active Android UI hierarchy")
    return ET.fromstring(raw[start:end + len(b"</hierarchy>")])


def visible(label):
    return any(
        n.get("text") == label or n.get("content-desc") == label
        for n in dump().iter("node")
    )


def visible_contains(label):
    return any(
        label in n.get("text", "") or label in n.get("content-desc", "")
        for n in dump().iter("node")
    )

def visible_in_viewport(label):
    root = dump()
    size = shell("wm", "size")
    match = re.findall(r"(\d+)x(\d+)", size)
    if not match:
        raise AssertionError("Cannot read emulator display size")
    screen_w, screen_h = map(int, match[-1])
    for node in root.iter("node"):
        value = node.get("text", "") + " " + node.get("content-desc", "")
        if label not in value or node.get("visible-to-user") == "false":
            continue
        bounds = re.findall(r"\d+", node.get("bounds", ""))
        if len(bounds) != 4:
            continue
        x1, y1, x2, y2 = map(int, bounds)
        if x2 > 0 and y2 > 0 and x1 < screen_w and y1 < screen_h:
            return True
    return False




def wait_visible_contains(label, timeout=6):
    deadline = time.time() + timeout
    while time.time() < deadline:
        if visible_contains(label):
            return True
        time.sleep(0.4)
    return False


def wait_bounds_contains(label, timeout=8):
    deadline = time.time() + timeout
    while time.time() < deadline:
        root = dump()
        for node in root.iter("node"):
            value = node.get("text", "") + " " + node.get("content-desc", "")
            if label in value:
                bounds = re.findall(r"\d+", node.get("bounds", ""))
                if len(bounds) == 4:
                    return tuple(map(int, bounds))
        time.sleep(0.3)
    raise AssertionError("No bounds found for visible text: " + label)


def tap_bounds(bounds):
    x1, y1, x2, y2 = bounds
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))

def tap(label):
    for n in dump().iter("node"):
        if n.get("text") == label or n.get("content-desc") == label:
            bounds = re.findall(r"\d+", n.get("bounds", ""))
            if len(bounds) != 4:
                continue
            x1, y1, x2, y2 = map(int, bounds)
            shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            time.sleep(0.8)
            return
    raise AssertionError("Missing visible control: " + label)


def tap_contains(label):
    for n in dump().iter("node"):
        if label in n.get("text", "") or label in n.get("content-desc", ""):
            bounds = re.findall(r"\d+", n.get("bounds", ""))
            if len(bounds) != 4:
                continue
            x1, y1, x2, y2 = map(int, bounds)
            shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            time.sleep(0.8)
            return
    raise AssertionError("Missing visible text containing: " + label)


def tap_fast(label):
    for n in dump().iter("node"):
        if n.get("text") == label or n.get("content-desc") == label:
            bounds = re.findall(r"\d+", n.get("bounds", ""))
            if len(bounds) != 4:
                continue
            x1, y1, x2, y2 = map(int, bounds)
            shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            return
    raise AssertionError("Missing visible control: " + label)


def tap_if_visible(label):
    for n in dump().iter("node"):
        if n.get("text") == label or n.get("content-desc") == label:
            bounds = re.findall(r"\d+", n.get("bounds", ""))
            if len(bounds) != 4:
                continue
            x1, y1, x2, y2 = map(int, bounds)
            shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            time.sleep(0.8)
            return True
    return False


def tap_tab(label, forward):
    for _ in range(10):
        root = dump()
        rows = []
        for node in root.iter("node"):
            if node.get("scrollable") != "true":
                continue
            x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds", "")))
            if x2 - x1 > 2 * (y2 - y1) and y2 > y1:
                rows.append((y1, x1, x2, y2, node))
        if not rows:
            raise AssertionError("Horizontal tab row not found while locating tab: " + label)
        y1, x1, x2, y2, row = min(rows, key=lambda candidate: candidate[0])
        bounds = text_bounds(row, label)
        if bounds:
            tap_bounds(bounds)
            time.sleep(0.8)
            return
        y = (y1 + y2) // 2
        if forward:
            start_x, end_x = x2 - 50, x1 + 50
        else:
            start_x, end_x = x1 + 50, x2 - 50
        shell("input", "swipe", str(start_x), str(y), str(end_x), str(y), "350")
        time.sleep(0.5)
    raise AssertionError("Tab not reachable after horizontal scrolling: " + label)


def swipe_largest_scrollable_up():
    root = dump()
    candidates = []
    for node in root.iter("node"):
        if node.get("scrollable") != "true":
            continue
        bounds = re.findall(r"\d+", node.get("bounds", ""))
        if len(bounds) != 4:
            continue
        x1, y1, x2, y2 = map(int, bounds)
        area = max(0, x2 - x1) * max(0, y2 - y1)
        if area > 0:
            candidates.append((area, x1, y1, x2, y2))
    if not candidates:
        raise AssertionError("No scrollable content container found")
    _, x1, y1, x2, y2 = max(candidates)
    x = (x1 + x2) // 2
    height = y2 - y1
    start_y = y2 - max(60, min(100, int(height * 0.16)))
    end_y = y1 + max(60, min(120, int(height * 0.25)))
    shell("input", "swipe", str(x), str(start_y), str(x), str(end_y), "450")
    time.sleep(0.8)


def swipe_vertical_scrollable(up, distance=300):
    root = dump()
    candidates = []
    for node in root.iter("node"):
        if node.get("scrollable") != "true":
            continue
        bounds = re.findall(r"\d+", node.get("bounds", ""))
        if len(bounds) != 4:
            continue
        x1, y1, x2, y2 = map(int, bounds)
        width, height = x2 - x1, y2 - y1
        if height >= 120 and not any(child.get("selected") == "true" for child in node.iter("node")):
            candidates.append((width * height, x1, y1, x2, y2))
    if candidates:
        _, x1, y1, x2, y2 = max(candidates)
    else:
        # The content fits after the header collapses. LazyColumn can still
        # dispatch drag deltas although accessibility exposes no scroll action.
        row = next((n for n in root.iter("node") if n.get("scrollable") == "true"
                    and any(c.get("selected") == "true" for c in n.iter("node"))), None)
        if row is None:
            raise AssertionError("No navigation or vertical scroll region")
        x1, _, x2, y1 = map(int, re.findall(r"-?\d+", row.get("bounds")))
        _, _, _, y2 = map(int, re.findall(r"-?\d+", next(root.iter("node")).get("bounds")))
    x = (x1 + x2) // 2
    margin = max(50, min(90, int((y2 - y1) * 0.12)))
    if up:
        start_y = y2 - margin
        end_y = max(y1 + margin, start_y - distance)
    else:
        start_y = y1 + margin
        end_y = min(y2 - margin, start_y + distance)
    shell("input", "swipe", str(x), str(start_y), str(x), str(end_y), "300")
    time.sleep(0.45)


def text_bounds(root, label):
    for node in root.iter("node"):
        if node.get("text") != label or node.get("visible-to-user") == "false":
            continue
        bounds = tuple(map(int, re.findall(r"-?\d+", node.get("bounds", ""))))
        if len(bounds) == 4 and bounds[2] > bounds[0] and bounds[3] > bounds[1]:
            return bounds
    return None


def scroll_until(predicate, up):
    for attempt in range(9):
        root = dump()
        if predicate(root):
            return root
        if attempt < 8:
            swipe_vertical_scrollable(up, distance=900)
    screenshot("scroll-target-failure")
    raise AssertionError("Page did not reach the requested scroll position")


def check_settlement_layout(variant="portrait"):
    title = "幸运结算转盘"
    tab = "结算转盘"
    # Offline fixture has question index 11, independent of role.
    question = "你最喜欢我们游戏中的哪个瞬间？"
    header = ("心愿乐园", "只读预览", "刷新")
    expanded = scroll_until(lambda r: all(text_bounds(r, t) for t in (*header, title, tab)), False)
    # Scrolling to the absolute start removes any retained list offset
    # after a font change, even when part of the header was already visible.
    swipe_vertical_scrollable(False, distance=1000)
    expanded = dump()
    first_tab = text_bounds(expanded, tab)
    assert text_bounds(expanded, title)[1] >= first_tab[3]
    screenshot(variant + "-settlement-expanded")
    collapsed = scroll_until(lambda r: all(text_bounds(r, t) is None for t in header), True)
    pinned = text_bounds(collapsed, tab)
    assert pinned and pinned[1] < first_tab[1], "Tab did not move into the collapsed header space"
    screenshot(variant + "-settlement-collapsed")
    truth = scroll_until(lambda r: all(text_bounds(r, t) for t in (question, "结束交流", "结束互动")), True)
    assert text_bounds(truth, tab) == pinned, "Tab moved as the truth card scrolled"
    q = text_bounds(truth, question)
    assert pinned[3] <= q[1] and q[3] <= text_bounds(truth, "结束交流")[1]
    screenshot(variant + "-settlement-truth")
    restored = scroll_until(lambda r: all(text_bounds(r, t) for t in (*header, title, tab)), False)
    swipe_vertical_scrollable(False, distance=1000)
    restored = dump()
    # The selected text can shift horizontally as the scrollable tab strip
    # recenters. Compare its top edge and the independent header anchors.
    assert abs(text_bounds(restored, tab)[1] - first_tab[1]) <= 3
    assert all(abs(text_bounds(restored, t)[1] - text_bounds(expanded, t)[1]) <= 3 for t in header)
    screenshot(variant + "-settlement-restored")


def screenshot(name):
    (OUT / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
    (OUT / (name + ".xml")).write_text(
        ET.tostring(dump(), encoding="unicode"), encoding="utf-8"
    )


def assert_alive():
    assert shell("pidof", PACKAGE).strip(), "App not running"
    assert PACKAGE in shell("dumpsys", "activity", "activities"), "No app activity"


def launch():
    shell("am", "start", "-W", "-n", ACTIVITY)
    time.sleep(2)


def wait_for_review_home(timeout=30):
    deadline = time.time() + timeout
    recoveries = 0
    stable_hits = 0
    last_texts = []
    while time.time() < deadline:
        root = dump()
        last_texts = [
            node.get("text", "").strip()
            for node in root.iter("node")
            if node.get("text", "").strip()
        ]
        if any("切换陪玩端" in value for value in last_texts):
            stable_hits += 1
            if stable_hits >= 3:
                return True
            time.sleep(0.5)
            continue
        stable_hits = 0
        if any("Pixel Launcher isn't responding" in value for value in last_texts):
            screenshot("00-launcher-anr")
            ET.ElementTree(root).write(OUT / "00-launcher-anr.xml", encoding="unicode")
            if not (OUT / "logcat-launcher-anr.txt").exists():
                (OUT / "logcat-launcher-anr.txt").write_text(
                    shell("logcat", "-d", "-t", "400"), encoding="utf-8"
                )
            action = "Close app" if recoveries == 0 else "Wait"
            try:
                if action in last_texts:
                    tap(action)
            except Exception as exc:
                (OUT / "launcher-recovery-error.txt").write_text(str(exc), encoding="utf-8")
                shell("input", "keyevent", "KEYCODE_BACK")
            if action == "Close app":
                try:
                    shell("am", "force-stop", "com.google.android.apps.nexuslauncher")
                except Exception:
                    pass
            recoveries += 1
            shell("am", "start", "-n", ACTIVITY)
            time.sleep(2)
            continue
        time.sleep(0.4)
    (OUT / "00-launch-failure.txt").write_text(
        " | ".join(last_texts[:80]), encoding="utf-8"
    )
    return False


def set_rotation(rotation):
    shell("settings", "put", "system", "accelerometer_rotation", "0")
    shell("settings", "put", "system", "user_rotation", str(rotation))
    shell("wm", "user-rotation", "lock", str(rotation))
    time.sleep(3)


def assert_orientation(landscape):
    root = dump()
    display = next(root.iter("node"), None)
    bounds = re.findall(r"\d+", display.get("bounds", "") if display is not None else "")
    if len(bounds) != 4:
        raise AssertionError(
            "Cannot read emulator display bounds; hierarchy rotation="
            + str(root.get("rotation"))
        )
    x1, y1, x2, y2 = map(int, bounds)
    width, height = x2 - x1, y2 - y1
    assert (width > height) == landscape, (
        "Emulator orientation mismatch: expected "
        + ("landscape" if landscape else "portrait")
        + f", actual display bounds {width}x{height}, rotation={root.get('rotation')}"
    )


def capture_gfxinfo(label):
    raw = shell("dumpsys", "gfxinfo", PACKAGE)
    (OUT / ("gfxinfo-" + label + ".txt")).write_text(raw, encoding="utf-8")
    metrics = {"label": label}
    patterns = {
        "total_frames": r"Total frames rendered:\s*(\d+)",
        "janky_frames": r"Janky frames:\s*(\d+)",
        "janky_percent": r"Janky frames:\s*\d+\s*\(([\d.]+)%\)",
        "p50_ms": r"50th percentile:\s*(\d+)ms",
        "p90_ms": r"90th percentile:\s*(\d+)ms",
        "p95_ms": r"95th percentile:\s*(\d+)ms",
        "p99_ms": r"99th percentile:\s*(\d+)ms",
    }
    for key, pattern in patterns.items():
        match = re.search(pattern, raw)
        if match:
            value = match.group(1)
            metrics[key] = float(value) if "." in value else int(value)
    PERF[label] = metrics
    return metrics


def main():
    set_rotation(0)
    shell("settings", "put", "system", "font_scale", "1.0")
    launch()
    assert_alive()
    if not wait_for_review_home(timeout=25):
        screenshot("00-launch-failure")
        root = dump()
        texts = [
            n.get("text", "") for n in root.iter("node")
            if n.get("text", "").strip()
        ]
        raise AssertionError(
            "Review admin entry missing after launcher recovery; visible texts: "
            + " | ".join(texts[:80])
        )
    screenshot("01-admin")

    shell("dumpsys", "gfxinfo", PACKAGE, "reset")
    tap_contains("切换陪玩端")
    assert visible("切换管理端"), "Role switch did not update"
    capture_gfxinfo("role-switch")
    screenshot("02-player")

    shell("dumpsys", "gfxinfo", PACKAGE, "reset")
    tap("商城")
    capture_gfxinfo("shop-navigation")
    screenshot("03-shop")

    size = shell("wm", "size")
    w, h = map(int, re.findall(r"(\d+)x(\d+)", size)[-1])
    shell("dumpsys", "gfxinfo", PACKAGE, "reset")
    for _ in range(5):
        shell(
            "input", "swipe", str(w // 2), str(int(h * 0.80)),
            str(w // 2), str(int(h * 0.42)), "350"
        )
        time.sleep(0.25)
    capture_gfxinfo("shop-scroll")
    screenshot("04-scroll")

    shell("input", "keyevent", "KEYCODE_HOME")
    launch()
    assert_alive()
    screenshot("05-resume")

    # The page header must collapse with vertical content scrolling; only the tab row stays pinned.
    tap_tab("首页", forward=False)
    for _ in range(6):
        if visible_in_viewport("心愿乐园"):
            break
        swipe_vertical_scrollable(up=False, distance=900)
    assert visible_in_viewport("心愿乐园"), "Expanded app header is not visible after scrolling back to the top"
    screenshot("05b-header-expanded")
    for _ in range(6):
        if not visible_in_viewport("心愿乐园"):
            break
        swipe_vertical_scrollable(up=True, distance=900)
    assert not visible_in_viewport("心愿乐园"), "App header remained fixed after upward scrolling"
    assert visible_in_viewport("首页"), "Navigation tab row should remain pinned while the header collapses"
    screenshot("05c-header-collapsed")

    # Exercise both unified wheel surfaces and the actual result animation.
    tap_tab("结算转盘", forward=True)
    check_settlement_layout()
    assert wait_visible_contains("本地转盘动画预览", timeout=4), "Review-only wheel preview control missing"
    preview_bounds = wait_bounds_contains("本地转盘动画预览", timeout=8)
    screenshot("06-wheel-button-before")
    recorder = subprocess.Popen(
        [
            "adb", "shell", "screenrecord", "--time-limit", "6",
            "--size", "720x1600", "/sdcard/wheel-animation.mp4"
        ],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL
    )
    time.sleep(0.35)
    if recorder.poll() is not None:
        raise AssertionError("Android screenrecord failed to start")
    tap_bounds(preview_bounds)
    try:
        recorder.wait(timeout=12)
    except subprocess.TimeoutExpired:
        recorder.terminate()
        raise AssertionError("Wheel animation screenrecord timed out")
    assert recorder.returncode == 0, "Android screenrecord exited unsuccessfully"
    adb("pull", "/sdcard/wheel-animation.mp4", str(OUT / "wheel-animation.mp4"))
    dialog_root = dump()
    ET.ElementTree(dialog_root).write(OUT / "06-wheel-dialog-open.xml", encoding="unicode")
    if not any(
        "幸运转盘" in n.get("text", "") or "幸运转盘" in n.get("content-desc", "")
        for n in dialog_root.iter("node")
    ):
        (OUT / "logcat-wheel-dialog-failure.txt").write_text(
            shell("logcat", "-d", "-t", "500"), encoding="utf-8"
        )
        texts = [
            n.get("text", "") for n in dialog_root.iter("node")
            if n.get("text", "").strip()
        ]
        raise AssertionError(
            "Wheel result dialog did not open; visible texts: "
            + " | ".join(texts[:80])
        )
    assert wait_visible_contains("本地转盘预览完成", timeout=4), "Wheel animation did not complete"
    screenshot("06b-wheel-animation-complete")
    tap("完成")

    # Replay the same 2.4s animation without screenrecord or UI polling during motion.
    perf_bounds = wait_bounds_contains("本地转盘动画预览", timeout=8)
    shell("dumpsys", "gfxinfo", PACKAGE, "reset")
    tap_bounds(perf_bounds)
    time.sleep(2.8)
    capture_gfxinfo("wheel-animation-unrecorded")
    frame_stats = shell("dumpsys", "gfxinfo", PACKAGE, "framestats")
    (OUT / "gfxinfo-wheel-animation-framestats.txt").write_text(frame_stats, encoding="utf-8")
    assert wait_visible_contains("本地转盘预览完成", timeout=2), "Unrecorded wheel animation did not complete"
    screenshot("06d-wheel-animation-unrecorded")
    tap("完成")

    # Capture a separate Perfetto trace to identify UI-thread and scheduler stalls.
    trace_bounds = wait_bounds_contains("本地转盘动画预览", timeout=8)
    trace_device = "/data/misc/perfetto-traces/wish-wheel-animation.pftrace"
    perfetto_started = False
    try:
        trace_output = shell(
            "perfetto", "--background-wait", "-o", trace_device, "-t", "6s",
            "--app", PACKAGE, "sched", "freq", "idle", "am", "wm", "gfx",
            "view", "binder_driver", "hal", "dalvik"
        )
        trace_pid = trace_output.strip().splitlines()[-1]
        if not trace_pid.isdigit():
            raise AssertionError("Unexpected Perfetto start response: " + trace_output)
        perfetto_started = True
        (OUT / "perfetto-wheel-start.txt").write_text(trace_output, encoding="utf-8")
    except Exception as exc:
        (OUT / "perfetto-wheel-unavailable.txt").write_text(str(exc), encoding="utf-8")
    if perfetto_started:
        time.sleep(0.3)
        tap_bounds(trace_bounds)
        time.sleep(6.3)
        try:
            adb("pull", trace_device, str(OUT / "wheel-animation.pftrace"))
        except Exception as exc:
            (OUT / "perfetto-wheel-pull-failure.txt").write_text(str(exc), encoding="utf-8")
        assert wait_visible_contains("本地转盘预览完成", timeout=2), "Perfetto wheel animation did not complete"
        screenshot("06e-wheel-animation-perfetto")
        tap("完成")

    set_rotation(1)
    assert_orientation(True)
    assert visible("结算转盘") and visible_contains("幸运结算转盘"), "Rotation lost the settlement page"
    screenshot("landscape-settlement")
    question = "你最喜欢我们游戏中的哪个瞬间？"
    scroll_until(lambda r: text_bounds(r, question) and text_bounds(r, "结算转盘"), True)
    screenshot("landscape-truth")
    set_rotation(0)
    assert_orientation(False)
    shell("settings", "put", "system", "font_scale", "1.3")
    time.sleep(2)
    assert visible("结算转盘"), "Font change lost the settlement page"
    check_settlement_layout("large-font")
    shell("settings", "put", "system", "font_scale", "1.0")
    time.sleep(2)

    tap_tab("玩法转盘", forward=True)
    screenshot("06c-choice-wheel")
    assert visible_contains("百变玩法转盘"), "Choice wheel page did not render"
    tap_tab("首页", forward=False)

    # The fee editor belongs to the admin role. Switch explicitly now that
    # activity recreation preserves the review role.
    scroll_until(lambda r: text_bounds(r, "切换管理端"), False)
    tap("切换管理端")
    set_rotation(1)
    assert_orientation(True)
    assert_alive()
    screenshot("06-landscape")

    # Exercise a real editable field while the software keyboard is visible.
    tap("费用")
    time.sleep(1.2)
    screenshot("07-fee-after-tab")
    if not wait_visible_contains("陪玩费与心愿本金", timeout=4):
        # A retained LazyColumn offset can place the first item above the viewport.
        shell("input", "swipe", "1200", "250", "1200", "900", "350")
        time.sleep(0.8)
        screenshot("07-fee-after-scroll-to-top")
    if not wait_visible_contains("陪玩费与心愿本金", timeout=4):
        root = dump()
        texts = [
            n.get("text", "") for n in root.iter("node")
            if n.get("text", "").strip()
        ]
        raise AssertionError(
            "Fee page content not visible after tab selection; visible texts: "
            + " | ".join(texts[:60])
        )
    if not wait_visible_contains("应付费用", timeout=2):
        for attempt in range(1, 4):
            swipe_largest_scrollable_up()
            screenshot("07b-fee-form-scroll-" + str(attempt))
            if wait_visible_contains("应付费用", timeout=2):
                break
    assert visible_contains("应付费用"), "Fee amount field is not reachable in landscape"
    tap_contains("应付费用")
    ime = shell("dumpsys", "input_method")
    ime_visible = bool(
        re.search(r"(mInputShown|mShowRequested)\s*=\s*true", ime, re.IGNORECASE)
        or re.search(r"mImeWindowVis=.*SHOW_IME", ime, re.IGNORECASE)
    )
    assert ime_visible, "Software keyboard did not become visible"
    assert visible_contains("应付费用"), "Focused fee field is covered while keyboard is open"
    screenshot("08-keyboard-open")
    shell("input", "text", "1234")
    time.sleep(0.5)
    assert_alive()
    assert visible_contains("1234"), "Typed fee amount is not visible"
    screenshot("08b-keyboard-typed")
    shell("input", "keyevent", "KEYCODE_BACK")
    time.sleep(0.8)
    capture_gfxinfo("keyboard-interaction")
    ime_after_back = shell("dumpsys", "input_method")
    ime_still_visible = bool(
        re.search(r"(mInputShown|mShowRequested)\s*=\s*true", ime_after_back, re.IGNORECASE)
        or re.search(r"mImeWindowVis=.*SHOW_IME", ime_after_back, re.IGNORECASE)
    )
    screenshot("09-keyboard-dismissed-before-scroll")
    assert not ime_still_visible, "Software keyboard remained visible after Back"
    assert visible_contains("1234"), "Fee amount was lost after keyboard dismissal"
    if not wait_visible_contains("创建账单", timeout=2):
        for attempt in range(1, 4):
            swipe_largest_scrollable_up()
            screenshot("09b-fee-submit-scroll-" + str(attempt))
            if wait_visible_contains("创建账单", timeout=2):
                break
    assert visible_contains("创建账单"), "Fee submit button is not reachable after scrolling the fee content"
    screenshot("09-keyboard-dismissed")

    set_rotation(0)
    assert_orientation(False)
    shell("settings", "put", "system", "font_scale", "1.3")
    time.sleep(3)
    assert_alive()
    screenshot("10-font-scale")
    (OUT / "perf-summary.json").write_text(
        json.dumps(PERF, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    print(
        "PASS: offline launch, role switch, shop navigation, scrolling, resume, "
        "landscape, recorded and unrecorded wheel animation, choice wheel, fee-field keyboard open/type/dismiss, and font scale. "
        "Emulator gfxinfo is diagnostic only; physical-device FPS and visual "
        "acceptance remain separate."
    )


if __name__ == "__main__":
    OUT.mkdir(exist_ok=True)
    try:
        main()
    except Exception:
        screenshot("last-failure")
        raise
    finally:
        shell("input", "keyevent", "KEYCODE_BACK")
        shell("settings", "put", "system", "font_scale", "1.0")
        shell("wm", "user-rotation", "lock", "0")
        shell("settings", "put", "system", "user_rotation", "0")
