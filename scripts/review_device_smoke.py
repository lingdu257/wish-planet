"""Exercise only the isolated, offline review package on an Android emulator."""
import os
import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "top.jianpushibie.wishplanet.review"
ACTIVITY = PACKAGE + "/top.jianpushibie.wishplanet.MainActivity"
OUT = pathlib.Path("review-evidence")
OUT.mkdir(exist_ok=True)
def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=40)
def shell(*args):
    return adb("shell", *args).decode(errors="replace")
def dump():
    shell("uiautomator", "dump", "/sdcard/review-window.xml")
    return ET.fromstring(shell("cat", "/sdcard/review-window.xml"))
def visible(label):
    return any(n.get("text")==label or n.get("content-desc")==label for n in dump().iter("node"))
def tap(label):
    for n in dump().iter("node"):
        if n.get("text")==label or n.get("content-desc")==label:
            x1,y1,x2,y2=map(int,re.findall(r"\d+",n.get("bounds","")))
            shell("input","tap",str((x1+x2)//2),str((y1+y2)//2))
            time.sleep(0.8)
            return
    raise AssertionError("Missing visible control: "+label)
def screenshot(name):
    (OUT/(name+".png")).write_bytes(adb("exec-out","screencap","-p"))
    (OUT/(name+".xml")).write_text(ET.tostring(dump(),encoding="unicode"))
def assert_alive():
    assert shell("pidof",PACKAGE).strip(), "App not running"
    assert PACKAGE in shell("dumpsys","activity","activities"), "No app activity"
def launch():
    shell("am","start","-W","-n",ACTIVITY)
    time.sleep(2)
def main():
    shell("settings","put","system","accelerometer_rotation","0")
    shell("settings","put","system","user_rotation","0")
    shell("settings","put","system","font_scale","1.0")
    launch()
    assert_alive()
    assert visible("切换陪玩端"), "Review admin entry missing"
    screenshot("01-admin")
    shell("dumpsys","gfxinfo",PACKAGE,"reset")
    tap("切换陪玩端")
    assert visible("切换管理端")
    screenshot("02-player")
    tap("商城")
    screenshot("03-shop")
    size=shell("wm","size")
    w,h=map(int,re.findall(r"(\d+)x(\d+)",size)[-1])
    for _ in range(5):
        shell("input","swipe",str(w//2),str(int(h*.80)),str(w//2),str(int(h*.42)),"350")
    screenshot("04-scroll")
    shell("input","keyevent","KEYCODE_HOME")
    launch()
    assert_alive()
    screenshot("05-resume")
    shell("settings","put","system","user_rotation","1")
    time.sleep(3)
    assert_alive()
    screenshot("06-landscape")
    shell("settings","put","system","user_rotation","0")
    shell("settings","put","system","font_scale","1.3")
    time.sleep(3)
    assert_alive()
    screenshot("07-font-scale")
    (OUT/"gfxinfo.txt").write_text(shell("dumpsys","gfxinfo",PACKAGE))
    print("PASS: offline launch, role switch, shop navigation, scroll, resume, landscape, font scale; screenshot review and physical-device fps remain separate.")
if __name__=="__main__":
    try:
        main()
    finally:
        shell("settings","put","system","font_scale","1.0")
        shell("settings","put","system","user_rotation","0")
