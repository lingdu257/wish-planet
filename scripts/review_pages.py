"""Capture the offline page inventory on an emulator or a connected vivo."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import time

import review_device_smoke as qa


def selected(root, label):
    return any(n.get("selected") == "true" and qa.text_bounds(n, label)
               for n in root.iter("node"))


def open_page(label, forward=True):
    qa.tap_tab(label, forward)
    assert selected(qa.dump(), label), f"未选中目标页：{label}"


def app_in_front():
    window = qa.shell("dumpsys", "window", "windows")
    assert any("mCurrentFocus=" in line and qa.PACKAGE + "/" in line for line in window.splitlines()), "请让审核包保持前台"


def capture(name):
    app_in_front()
    qa.screenshot(name)


def profile(label, action):
    app_in_front()
    qa.shell("dumpsys", "gfxinfo", qa.PACKAGE, "reset")
    action()
    app_in_front()
    metrics = qa.capture_gfxinfo(label)
    assert metrics.get("total_frames", 0) > 0, "没有采到应用帧：" + label
    (qa.OUT / (label + "-framestats.txt")).write_text(
        qa.shell("dumpsys", "gfxinfo", qa.PACKAGE, "framestats"), encoding="utf-8")


def role_switch(label):
    qa.scroll_until(lambda root: qa.text_bounds(root, label), False)
    qa.tap(label)


def sample_pages():
    pages = "首页 商城 心愿 背包 订单 战绩 费用 计划 挑战 藏宝阁 消息 结算转盘 玩法转盘 积分流水 成长空间 管理中心".split()
    for index, page in enumerate(pages):
        open_page(page)
        capture(f"admin-{index:02}-{page}")
    open_page("首页", False)
    role_switch("切换陪玩端")
    open_page("抽奖")
    capture("player-draw")
    open_page("商城", False)
    # The UI hierarchy supplies coordinates before the measured sequence.
    root = qa.dump()
    content = [n for n in root.iter("node") if n.get("scrollable") == "true"]
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", content[-1].get("bounds")))
    def scroll_shop():
        for _ in range(5):
            qa.shell("input", "swipe", str((x1+x2)//2), str(y1+(y2-y1)*4//5),
                     str((x1+x2)//2), str(y1+(y2-y1)//5), "400")
    profile("shop-continuous-scroll", scroll_shop)
    open_page("结算转盘")
    qa.check_settlement_layout()
    for button, label in (("本地转盘动画预览", "first-wheel"), ("预览第二轮选题", "truth-wheel")):
        qa.scroll_until(lambda r: qa.text_bounds(r, button), button.startswith("预览第二"))
        bounds = qa.text_bounds(qa.dump(), button)
        def spin():
            qa.tap_bounds(bounds)
            time.sleep(2.9)
        profile(label, spin)
        assert qa.visible("完成")
        if label == "truth-wheel":
            assert qa.visible("你最喜欢我们游戏中的哪个瞬间？")
        capture(label)
        qa.tap("完成")
    open_page("首页", False)
    root = qa.dump()
    bounds = [qa.text_bounds(root, page) for page in ("商城", "首页")]
    assert all(bounds)
    def switch_pages():
        for _ in range(6):
            for target in bounds:
                qa.tap_bounds(target)
                time.sleep(0.45)
    profile("repeat-navigation", switch_pages)
    assert selected(qa.dump(), "首页")
    qa.shell("input", "keyevent", "KEYCODE_HOME")
    qa.launch()
    assert selected(qa.dump(), "首页")
    capture("resumed")


def verify_and_install(apk, expected):
    if hashlib.sha256(apk.read_bytes()).hexdigest() != expected.lower():
        raise ValueError("APK SHA-256 不匹配")
    for tool in ("aapt", "apksigner"):
        if not shutil.which(tool):
            raise RuntimeError("请将 Android SDK build-tools 加入 PATH：" + tool)
    badge = subprocess.check_output(["aapt", "dump", "badging", str(apk)], text=True)
    assert badge.startswith("package: name='" + qa.PACKAGE + "'") and "android.permission.INTERNET" not in badge
    subprocess.run(["apksigner", "verify", "--verbose", str(apk)], check=True)
    qa.adb("install", "-r", str(apk))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    target = parser.add_mutually_exclusive_group()
    target.add_argument("--vivo", action="store_true")
    target.add_argument("--compat", action="store_true")
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--sha256")
    parser.add_argument("--out", type=Path, default=Path("vivo-evidence-" + time.strftime("%Y%m%d-%H%M%S")))
    args = parser.parse_args()
    model = {key: qa.shell("getprop", "ro.product." + key).strip() for key in ("manufacturer", "model", "device", "cpu.abi")}
    model["sdk"] = qa.shell("getprop", "ro.build.version.sdk").strip()
    model["product"] = qa.shell("getprop", "ro.vivo.product.model").strip()
    if args.vivo:
        if args.apk is None and args.sha256 is None:
            bundle = Path(__file__).resolve().parents[1]
            relative = Path("android/app/build/outputs/apk/debug/app-debug.apk")
            args.apk = bundle / relative
            args.sha256 = (bundle / "review-apk-sha256.txt").read_text().split()[0]
        if not args.apk or not args.sha256:
            parser.error("指定外部 APK 时需要同时提供 --apk 和 --sha256")
        if (model["manufacturer"].lower() != "vivo" or model["sdk"] != "36"
                or not any("PD2551" in v.upper() for v in model.values())):
            raise RuntimeError("设备与验收目标不符：" + str(model))
        verify_and_install(args.apk, args.sha256)
    elif qa.shell("getprop", "ro.kernel.qemu").strip() != "1" and qa.shell("getprop", "ro.boot.qemu").strip() != "1":
        parser.error("真机须使用 --vivo")
    qa.OUT = args.out
    args.out.mkdir(parents=True, exist_ok=False)
    model["apk_sha256"] = args.sha256
    (args.out / "device.json").write_text(json.dumps(model, ensure_ascii=False, indent=2), encoding="utf-8")
    settings = {key: qa.shell("settings", "get", "system", key).strip()
                for key in ("font_scale", "user_rotation", "accelerometer_rotation")}
    try:
        if not args.compat:
            qa.set_rotation(0)
        qa.shell("settings", "put", "system", "font_scale", "1.0")
        qa.shell("am", "force-stop", qa.PACKAGE)
        qa.launch()
        assert qa.wait_visible_contains("只读预览")
        assert qa.visible("切换陪玩端")
        if args.compat:
            role_switch("切换陪玩端")
            open_page("结算转盘")
            qa.check_settlement_layout()
            qa.tap("本地转盘动画预览")
            assert qa.wait_visible_contains("本地转盘预览完成")
            capture("compat-wheel-result")
            return
        sample_pages()
        if args.vivo:
            open_page("结算转盘")
            qa.set_rotation(1)
            qa.assert_orientation(True)
            assert selected(qa.dump(), "结算转盘")
            capture("landscape-settlement")
            qa.scroll_until(lambda r: qa.text_bounds(r, "你最喜欢我们游戏中的哪个瞬间？"), True)
            capture("landscape-truth")
            qa.set_rotation(0)
            qa.shell("settings", "put", "system", "font_scale", "1.3")
            time.sleep(2)
            qa.check_settlement_layout("large-font")
            open_page("首页", False)
            role_switch("切换管理端")
            open_page("费用")
            qa.scroll_until(lambda r: qa.text_bounds(r, "应付费用（分，100分=1元）"), True)
            field = qa.wait_bounds_contains("应付费用")
            def type_sample():
                qa.tap_bounds(field)
                time.sleep(0.7)
                qa.shell("input", "text", "1234")
                time.sleep(0.5)
            profile("ime", type_sample)
            assert qa.visible_contains("1234")
            capture("ime-open")
            qa.shell("input", "keyevent", "KEYCODE_BACK")
            capture("ime-dismissed")
    finally:
        (args.out / "perf-summary.json").write_text(json.dumps(qa.PERF, indent=2), encoding="utf-8")
        for key, value in settings.items():
            if value == "null":
                qa.shell("settings", "delete", "system", key)
            else:
                qa.shell("settings", "put", "system", key, value)


if __name__ == "__main__":
    main()
