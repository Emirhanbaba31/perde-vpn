"""Emülatörde uçtan uca deneme: kur, bağlan, reklam adreslerini sor, ekranları gez."""
import re, subprocess, sys, time, xml.etree.ElementTree as ET
from pathlib import Path

PKT = "app.perde.vpn"
CIKTI = Path("goruntuler"); CIKTI.mkdir(exist_ok=True)
hatalar = []


def adb(*a, zaman=60):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=zaman)
    return (r.stdout + r.stderr).decode("utf-8", "replace")


def sh(k, zaman=60):
    return adb("shell", k, zaman=zaman)


def cek(ad):
    r = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=30)
    (CIKTI / f"{ad}.png").write_bytes(r.stdout)


def agac():
    for _ in range(4):
        sh("uiautomator dump /sdcard/u.xml")
        try:
            return ET.fromstring(subprocess.run(["adb", "exec-out", "cat", "/sdcard/u.xml"], capture_output=True, timeout=30).stdout)
        except ET.ParseError:
            time.sleep(1)
    return ET.fromstring("<x/>")


def bul(yazi):
    # Önce tam eşleşme: "Bağlan" ararken "Bağlantı" bulunmasın.
    dugumler = [(n, (n.get("text", ""), n.get("content-desc", ""))) for n in agac().iter("node")]
    sirali = [n for n, y in dugumler if yazi in y] + [n for n, y in dugumler if any(yazi in t for t in y)]
    for n in sirali:
        if n.get("bounds"):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            return (x1 + x2) // 2, (y1 + y2) // 2
    return None


# Yavaş emülatörde uiautomator ağacı alınamayabilir; ana ekranın sabit yerleri (genişlik, yükseklik oranı).
YEDEK = {"veya aşağı çek": (.5, .915), "Bağlantıyı kes": (.3, .915), "Reklamlar": (.13, .815), "Bağlantı": (.47, .815), "Ayarlar": (.84, .815)}


def dokun(yazi, bekle=1.8, sart=True):
    k = bul(yazi)
    if not k and yazi in YEDEK:
        w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
        k = int(w * YEDEK[yazi][0]), int(h * YEDEK[yazi][1])
    if not k:
        if sart:
            hatalar.append(f"'{yazi}' ekranda yok")
        return False
    sh(f"input tap {k[0]} {k[1]}")
    time.sleep(bekle)
    return True


def denetle(ad, tamam, bilgi=""):
    print(("GECTI " if tamam else "KALDI ") + ad, bilgi, flush=True)
    if not tamam:
        hatalar.append(ad)


def ip(ad):
    c = sh(f"ping -c1 -W2 {ad}", 20)
    m = re.search(r"PING \S+ \(([^)]+)\)", c)
    return m.group(1) if m else c.strip()[:80]


print(adb("install", "-r", "-g", sys.argv[1], zaman=180))
sh(f"appops set {PKT} ACTIVATE_VPN allow")
sh("settings put global heads_up_notifications_enabled 0")
sh("settings put global hide_error_dialogs 1")  # emülatörün kendi uygulamaları donunca uyarısı ekranı kapatmasın
adb("logcat", "-c")
sh(f"am start -W -n {PKT}/.MainActivity")
time.sleep(5)
cek("1-kapali")
denetle("açılış", bul("veya aşağı çek") is not None)

dokun("veya aşağı çek", 0.5)
cek("2-baglaniyor")
bagli = False
for _ in range(12):
    time.sleep(3)
    if "tun0" in sh("ip addr show tun0") and re.search(r"Received handshake|receiving keepalive", adb("logcat", "-d", "-s", "Tun/perde0"), re.I):
        bagli = True
        break
denetle("WARP bağlantısı", bagli)
if bagli:
    # Listeler tünelden iner.
    for _ in range(12):
        if "adres yüklendi" in sh(f"run-as {PKT} ls files/listeler") or "doh.txt" in sh(f"run-as {PKT} ls files/listeler"):
            break
        time.sleep(3)
    time.sleep(6)
    print(sh(f"run-as {PKT} ls -la files/listeler"))
    for ad in ("googleads.g.doubleclick.net", "app-measurement.com", "unityads.unity3d.com"):
        a = ip(ad)
        denetle(f"engellendi: {ad}", a in ("0.0.0.0", "127.0.0.1", "::"), a)
    for ad in ("example.com", "wikipedia.org"):
        a = ip(ad)
        denetle(f"açık: {ad}", re.match(r"[1-9]", a) is not None and a != "0.0.0.0", a)
    c = sh("toybox nc -w 4 1.1.1.1 853 </dev/null; echo kod=$?", 20)
    denetle("DoT kapalı", "kod=0" not in c, c.strip()[-60:])
    time.sleep(1)
    cek("3-bagli")
    for i in range(3):
        sh(f"ping -c1 -W1 ad{i}.doubleclick.net")
        time.sleep(0.4)
    cek("4-carpma")

for i, (ekran, metin) in enumerate((("Reklamlar", "Süzme gücü"), ("Bağlantı", "Gecikme"), ("Ayarlar", "Güncelleme"))):
    if dokun(ekran, 2.5):
        if len(list(agac().iter("node"))):
            denetle(f"{ekran} ekranı", bul(metin) is not None)
        else:
            print("ATLANDI", ekran, "(ekran ağacı okunamadı, görüntüye bak)")
        cek(f"5-{i}-{ekran}")
        sh("input swipe 500 1500 500 500 300")
        time.sleep(1.5)
        cek(f"5-{i}-{ekran}-b")
        sh("input swipe 500 1500 500 500 300")
        time.sleep(1.5)
        cek(f"5-{i}-{ekran}-c")
        sh("input keyevent BACK")
        time.sleep(1.5)

if dokun("Ayarlar", 2) and dokun("Her şeyi güncelle", 6):
    tamam = False
    for _ in range(12):
        if any(bul(x) for x in ("Her şey güncel", "indiriliyor", "onayını")):
            tamam = True
            break
        time.sleep(4)
    cek("6-guncelle")
    denetle("güncelleme sonuç verdi", tamam)
sh("input keyevent BACK")
time.sleep(1.5)
sh("cmd statusbar expand-notifications")
time.sleep(2)
cek("7-bildirim")
sh("cmd statusbar collapse")
time.sleep(1)
if bagli:
    dokun("Bağlantıyı kes", 3)
    denetle("bağlantı kesildi", bul("veya aşağı çek") is not None or bul("Kapalı") is not None)
    cek("8-kesildi")

gunluk = adb("logcat", "-d", "-v", "time", zaman=60)
(CIKTI / "logcat.txt").write_text(gunluk, encoding="utf-8")
for satir in gunluk.splitlines():
    if re.search(r"FATAL EXCEPTION|ANR in app\.perde|Fatal signal|RuntimeShader|SkSL", satir):
        print(satir)
denetle("çökme yok", not re.search(r"FATAL EXCEPTION|ANR in app\.perde|Fatal signal", gunluk))
print("\nSONUÇ:", "hepsi geçti" if not hatalar else hatalar)
sys.exit(1 if hatalar else 0)
