"""Install and exercise the standalone offline APK on an Android emulator."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "top.jianpushibie.wishplanet.offline"
ACTIVITY = PACKAGE + "/top.jianpushibie.wishplanet.MainActivity"


def adb(*args):
    result = subprocess.run(
        ["adb", *args],
        check=True,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        timeout=45,
    )
    return result.stdout


def dump():
    adb("shell", "uiautomator", "dump", "/sdcard/wish-window.xml")
    raw = adb("shell", "cat", "/sdcard/wish-window.xml")
    start = raw.find("<hierarchy")
    if start < 0:
        raise AssertionError("UIAutomator did not return a hierarchy")
    return ET.fromstring(raw[start:])


def nodes(root):
    return list(root.iter("node"))


def texts(root):
    return [node.get("text", "") for node in nodes(root)]


def wait_for(predicate, description, timeout=35):
    deadline = time.time() + timeout
    last = []
    while time.time() < deadline:
        root = dump()
        last = texts(root)
        if predicate(last):
            return root
        time.sleep(0.6)
    raise AssertionError(description + "; visible text: " + " | ".join(last))


def tap_text(label, timeout=12):
    deadline = time.time() + timeout
    while time.time() < deadline:
        root = dump()
        for node in nodes(root):
            if node.get("text") != label or node.get("visible-to-user") == "false":
                continue
            bounds = re.findall(r"-?\d+", node.get("bounds", ""))
            if len(bounds) == 4:
                x1, y1, x2, y2 = map(int, bounds)
                if x2 > x1 and y2 > y1:
                    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                    time.sleep(0.5)
                    return
        time.sleep(0.5)
    raise AssertionError("Cannot find visible control: " + label)


def balance_from(root):
    all_nodes = nodes(root)
    for index, node in enumerate(all_nodes):
        if node.get("text") in ("本地积分余额", "本地可用积分总额"):
            for following in all_nodes[index + 1:index + 5]:
                value = following.get("text", "")
                if value.isdigit():
                    return int(value)
    raise AssertionError("Cannot read local points balance: " + " | ".join(texts(root)))


def main():
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    root = wait_for(
        lambda value: "心愿乐园" in value and "幸运积分转盘" in value and "随机选择转盘" in value,
        "Offline home screen did not appear",
    )
    assert "完全离线" in texts(root)
    before = balance_from(root)

    tap_text("开始抽取")
    wait_for(lambda value: any(item.startswith("抽中：") for item in value),
             "Weighted points wheel did not finish")
    tap_text("完成")
    home = wait_for(lambda value: "本地可用积分总额" in value and "幸运积分转盘" in value,
                    "Home did not return after the wheel")
    after = balance_from(home)
    assert after > before, "The default points wheel did not add a positive point reward"

    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    reopened = wait_for(lambda value: "本地可用积分总额" in value and "幸运积分转盘" in value,
                        "App did not reopen")
    persisted = balance_from(reopened)
    assert persisted == after, "Local points did not survive an app restart"

    tap_text("积分记录")
    history = wait_for(
        lambda value: "积分记录" in value and any("幸运积分转盘" in item and "奖励积分" in item for item in value),
        "Local points history did not open or contain the spin",
    )

    tap_text("设置")
    settings = wait_for(
        lambda value: "导出本地备份" in value and "导入本地备份" in value,
        "Local backup controls are missing",
    )
    assert any("无联网权限" in value for value in texts(settings)), "Offline status is not shown"

    print("PASS: offline APK launched; weighted wheel spun; points and history persisted; backup controls visible.")
    print("PASS: points before=" + str(before) + ", after spin=" + str(after) + ", after restart=" + str(persisted))


if __name__ == "__main__":
    main()
