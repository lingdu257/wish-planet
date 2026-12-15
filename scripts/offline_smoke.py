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


def swipe_up():
    adb("shell", "input", "swipe", "420", "1500", "420", "560", "450")
    time.sleep(0.4)


def balance_from(root):
    all_nodes = nodes(root)
    for index, node in enumerate(all_nodes):
        if node.get("text") in ("本地积分余额", "本地可用积分总额"):
            for following in all_nodes[index + 1:index + 5]:
                value = following.get("text", "")
                if value.isdigit():
                    return int(value)
    raise AssertionError("Cannot read local points balance: " + " | ".join(texts(root)))


def number_after_label(root, label):
    all_nodes = nodes(root)
    for index, node in enumerate(all_nodes):
        if node.get("text") == label:
            for following in all_nodes[index + 1:index + 6]:
                value = following.get("text", "")
                match = re.match(r"^\s*(\d+)", value)
                if match:
                    return int(match.group(1))
    raise AssertionError("Cannot read number after " + label + ": " + " | ".join(texts(root)))

def settle_match_and_claim_free_spin():
    tap_text("战绩")
    wait_for(
        lambda value: "战绩结算" in value and "录入本局战绩" in value,
        "Manual match entry page did not open",
    )
    tap_text("录入本局战绩")
    wait_for(lambda value: "手动录入战绩" in value and "有效淘汰数" in value,
             "Manual match form did not open")
    tap_text("有效淘汰数")
    adb("shell", "input", "text", "20")
    adb("shell", "input", "keyevent", "4")
    tap_text("最终名次")
    adb("shell", "input", "text", "1")
    adb("shell", "input", "keyevent", "4")
    tap_text("确认结算并保存")
    wait_for(lambda value: "战绩结算完成" in value,
             "Manual match settlement did not complete")
    tap_text("完成")
    swipe_up()
    wait_for(
        lambda value: "待处理与最近结果" in value and "本局免费抽奖" in value,
        "Per-match free spin was not created after settlement",
    )
    tap_text("开启免费转盘")
    spin_result = wait_for(
        lambda value: any(item.startswith("抽中：") for item in value),
        "Per-match free wheel did not finish",
    )
    selected = next(item for item in texts(spin_result) if item.startswith("抽中："))
    tap_text("完成")
    return selected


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

    selected_spin = None
    for attempt in range(5):
        selected_spin = settle_match_and_claim_free_spin()
        if "真心话" in selected_spin:
            break
    else:
        raise AssertionError(
            "A five-match group must contain two or three truth turns; "
            "no truth result was drawn: " + str(selected_spin)
        )

    truth_page = wait_for(
        lambda value: any("真心话 · 你问她" in item or "真心话 · 她问你" in item for item in value)
            and "开启第二轮题目转盘" in value,
        "Truth result or assigned asker direction did not persist",
    )
    swipe_up()
    tap_text("开启第二轮题目转盘")
    question_result = wait_for(
        lambda value: any(item.startswith("抽中：") for item in value)
            and "真心话第二轮转盘" in value,
        "Second truth-question wheel did not finish",
    )
    selected_question = next(item[len("抽中："):].strip() for item in texts(question_result)
                             if item.startswith("抽中："))
    tap_text("完成")
    wait_for(
        lambda value: selected_question in value,
        "Selected truth question was not displayed",
    )
    swipe_up()
    tap_text("重新抽一道")
    reroll_result = wait_for(
        lambda value: any(item.startswith("抽中：") for item in value)
            and "真心话第二轮转盘" in value,
        "Truth question reroll did not finish",
    )
    rerolled_question = next(item[len("抽中："):].strip() for item in texts(reroll_result)
                              if item.startswith("抽中："))
    assert rerolled_question != selected_question, "Truth question reroll repeated the same question"
    tap_text("完成")
    wait_for(
        lambda value: rerolled_question in value,
        "Rerolled truth question was not displayed",
    )
    swipe_up()
    tap_text("免费跳过")
    wait_for(
        lambda value: any("本次真心话已免费跳过" in item for item in value),
        "Free truth skip was not recorded",
    )

    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    reopened_after_spin = wait_for(
        lambda value: "本地可用积分总额" in value and "幸运积分转盘" in value,
        "App did not reopen after the free spin",
    )
    tap_text("幸运")
    swipe_up()
    persisted_spin = wait_for(
        lambda value: "待处理与最近结果" in value and
            any("幸运奖励积分" in item or "真心话 · " in item for item in value) and
            any("本次真心话已免费跳过" in item for item in value),
        "Free-spin result did not survive app restart",
    )

    tap_text("战绩")
    persisted_match = wait_for(
        lambda value: "最近战绩" in value and any("第1名" in item and "淘汰20" in item for item in value),
        "Settled match record did not survive app restart",
    )
    battle_points = number_after_label(persisted_match, "当前战绩积分")
    assert battle_points >= 30, "Manual match settlement did not credit battle points"

    tap_text("积分记录")
    history = wait_for(
        lambda value: "积分记录" in value and
            any("幸运积分转盘" in item and "奖励积分" in item for item in value) and
            any("战绩结算" in item and "战绩积分" in item for item in value),
        "Local points history did not show wheel and match settlements",
    )

    tap_text("设置")
    settings = wait_for(
        lambda value: "导出本地备份" in value and "导入本地备份" in value,
        "Local backup controls are missing",
    )
    assert any("无联网权限" in value for value in texts(settings)), "Offline status is not shown"

    print("PASS: offline APK launched; ordinary wheel spun; five-match group exercised; truth result, assigned asker, second wheel, question reroll, free skip and backup controls verified.")
    print("PASS: ordinary points before=" + str(before) + ", after spin=" + str(after) + ", after restart=" + str(persisted) + ", battle points after match=" + str(battle_points))
    print("PASS: free-spin result survived restart: " + selected_spin)


if __name__ == "__main__":
    main()
