"""Emülatörde uçtan uca deneme: kur, bağlan, reklam adreslerini sor, ekranları gez."""
import gzip, re, subprocess, sys, time, xml.etree.ElementTree as ET
from pathlib import Path

PKT = "app.perde.vpn"
# "ekran" ve "islem" ayrı emülatörlerde aynı anda koşar; verilmezse hepsi sırayla.
BOLUM = sys.argv[2] if len(sys.argv) > 2 else "hepsi"
EKRAN, ISLEM = BOLUM in ("ekran", "hepsi"), BOLUM in ("islem", "hepsi")
DONGU, YUK, WIDGET = BOLUM == "dongu", BOLUM == "yuk", BOLUM == "widget"
CIKTI = Path("goruntuler"); CIKTI.mkdir(exist_ok=True)
hatalar = []


def adb(*a, zaman=60):
    try:
        r = subprocess.run(["adb", *a], capture_output=True, timeout=zaman)
    except subprocess.TimeoutExpired:
        print("ZAMAN AŞIMI", *a[:3], flush=True)
        return ""
    return (r.stdout + r.stderr).decode("utf-8", "replace")


def ham(*a, zaman=90):
    """exec-out çıktısı; yavaş emülatörde bir kez yeniden dener."""
    for _ in range(2):
        try:
            return subprocess.run(["adb", "exec-out", *a], capture_output=True, timeout=zaman).stdout
        except subprocess.TimeoutExpired:
            print("ZAMAN AŞIMI", *a, flush=True)
    return b""


def sh(k, zaman=60):
    return adb("shell", k, zaman=zaman)


def cek(ad):
    b = ham("screencap", "-p")
    if b:
        (CIKTI / f"{ad}.png").write_bytes(b)
    else:
        print("KARE ALINAMADI", ad, flush=True)


def kareler():
    m = re.search(r"Total frames rendered: (\d+)", sh(f"dumpsys gfxinfo {PKT}"))
    return int(m.group(1)) if m else -1


def dinlen(en_cok=60):
    """Kumaş ve kurdele durana kadar bekler; emülatör çizerken ekran ağacı okunamıyor."""
    son = time.time() + en_cok
    while time.time() < son:
        k = kareler()
        time.sleep(2)
        if 0 <= kareler() - k <= 3:
            return True
    return False


def agac():
    """Uygulamanın ekran ağacı; okunamazsa None (eksik yazıdan ayrı bir hatadır)."""
    for deneme in range(5):
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml", 90)
        try:
            a = ET.fromstring(ham("cat", "/sdcard/u.xml", zaman=30))
            # Emülatörün kendi uygulaması donunca uyarısı ekranı kapatır; "Wait" ile geçilir.
            uyari = next((n for n in a.iter("node") if n.get("resource-id") == "android:id/aerr_wait"), None)
            if uyari is not None:
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", uyari.get("bounds")))
                print("EMÜLATÖR UYARISI kapatıldı", flush=True)
                sh(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
                time.sleep(2)
                continue
            if any(n.get("package") == PKT and (n.get("text") or n.get("content-desc")) for n in a.iter("node")):
                return a
        except ET.ParseError:
            pass
        dinlen(20)
    return None


def bul(yazi, a=None):
    a = agac() if a is None else a
    if a is None:
        return None
    # Önce tam eşleşme: "Bağlan" ararken "Bağlantı" bulunmasın.
    dugumler = [(n, (n.get("text", ""), n.get("content-desc", ""))) for n in a.iter("node")]
    sirali = [n for n, y in dugumler if yazi in y] + [n for n, y in dugumler if any(yazi in t for t in y)]
    for n in sirali:
        if n.get("bounds"):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            return (x1 + x2) // 2, (y1 + y2) // 2
    return None


# nc, girdi bitince yanıtı beklemeden kapanıyor; girdi bir saniye açık tutulur.
IZ = r"(printf 'GET /cdn-cgi/trace HTTP/1.1\r\nHost: cp.cloudflare.com\r\nConnection: close\r\n\r\n'; sleep 1) | toybox nc -w 3 1.1.1.1 80 2>/dev/null | grep -a ^warp="


def iz():
    """Tek bağlantının WARP durumu; yavaş emülatörde birkaç kez dener."""
    for _ in range(5):
        c = sh(IZ).strip()
        if "warp=" in c:
            return c
    return ""


def yol_izle():
    """Rota değişirken art arda gerçek bağlantı açar; Cloudflare her birinin WARP'tan gelip gelmediğini söyler."""
    sh("rm -f /data/local/tmp/dur")
    dongu = f"while [ ! -f /data/local/tmp/dur ]; do {IZ}; sleep 0.05; done"
    return [subprocess.Popen(["adb", "shell", dongu], stdout=subprocess.PIPE, stderr=subprocess.STDOUT) for _ in range(8)]


def yol_denetle(isler):
    sh("touch /data/local/tmp/dur")
    metin = ""
    for p in isler:
        try:
            metin += p.communicate(timeout=20)[0].decode("utf-8", "replace")
        except subprocess.TimeoutExpired:
            p.kill()
            metin += p.communicate()[0].decode("utf-8", "replace")
    acik, kapali = len(re.findall(r"warp=(?:on|plus)", metin)), metin.count("warp=off")
    denetle("rota değişirken sızıntı yok", acik >= 20 and kapali == 0, f"{acik} bağlantı WARP'tan, {kapali} dışarıdan")


def yazi_var(ad, yazi):
    a = agac()
    if a is None:
        denetle(ad, False, "EKRAN OKUNAMADI (yazı eksik demek değildir, kareye bak)")
    else:
        denetle(ad, bul(yazi, a) is not None, f"aranan: {yazi}")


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
if EKRAN:
    # 2.1'in yazdığı biçimde (uygulama sayaçsız) dolu bir hafta: hem geçiş hem görünüm sınanır.
    gun = int(sh("date +%s").strip()) // 86400
    kayit = f'{{"gun":{gun},"engel":120,"toplam":300,"adlar":{{"ornek-reklam.com":80,"ornek-izleyici.net":40}},"onceki":[412,365,501,0,388]}}'
    subprocess.run(["adb", "shell", "run-as", PKT, "sh", "-c", "'mkdir -p files && cat > files/suzgec-sayac.json'"], input=kayit.encode(), timeout=30)
adb("logcat", "-c")
sh(f"am start -W -n {PKT}/.MainActivity")
time.sleep(5)
cek("1-kapali")
denetle("kumaş dinlendi", dinlen())
# Tek bir dış uyanma (algılayıcı, sistem penceresi) hata değildir; sürekli çizim ikinci ölçümde de görünür.
for _ in range(2):
    k0 = kareler()
    time.sleep(10)
    bos = kareler() - k0
    if 0 <= bos <= 5:
        break
    print("kumaş uyandı:", bos, "kare", flush=True)
    dinlen()
denetle("boşta 10 sn'de en çok 5 kare", 0 <= bos <= 5, f"{bos} kare")
yazi_var("açılış", "veya aşağı çek")

if WIDGET:
    def ekran():
        """Ana ekran dahil o an görünen her şey."""
        for _ in range(4):
            sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml", 90)
            try:
                return ET.fromstring(ham("cat", "/sdcard/u.xml", zaman=30))
            except ET.ParseError:
                time.sleep(2)
        return ET.fromstring("<x/>")

    def bas(yazi, bekle_sn=2):
        k = bul(yazi, ekran())
        if k:
            sh(f"input tap {k[0]} {k[1]}")
            time.sleep(bekle_sn)
        return k is not None

    def tunel(acik, sn=45):
        son = time.time() + sn
        while time.time() < son:
            if ("tun0" in sh("ip addr show tun0") and "does not exist" not in sh("ip addr show tun0")) == acik:
                return True
            time.sleep(1)
        return False

    def widget_yazisi(desen, sn=40):
        """Ana ekrandaki widget'ın ekran okuyucu metni."""
        son, g = time.time() + sn, ""
        while time.time() < son:
            g = next((n.get("content-desc") for n in ekran().iter("node") if (n.get("content-desc") or "").startswith("Kadife, ")), "")
            if re.search(desen, g):
                break
            time.sleep(1.5)
        return g

    denetle("kısayol kayıtlı", "id=baglan" in sh(f"dumpsys shortcut {PKT}") or "baglan" in sh("dumpsys shortcut | grep -i baglan"))
    dokun("Ayarlar", 2.5)
    boy = int(re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1][1])
    for _ in range(8):
        k = bul("Kadife widget'ı")
        if k and boy * .3 < k[1] < boy * .8:  # gezinme çubuğunun altında kalan satır da ağaçta görünür
            break
        sh("input swipe 500 1500 500 700 300")
        time.sleep(1.2)
    cek("w0-ayarlar")
    dokun("Kadife widget'ı", 4)
    cek("w1-ekle")
    denetle("widget ekleme penceresi", bas("Add automatically") or bas("Add to home screen") or bas("Add to Home screen") or bas("ADD AUTOMATICALLY"))
    sh("input keyevent HOME")
    time.sleep(4)
    g = widget_yazisi("Kapalı")
    denetle("widget ana ekranda", "Kapalı" in g, g)
    cek("w2-kapali")

    denetle("widget'tan bağlanma", bas("Bağlan", 1) and tunel(True))
    cek("w3-baglaniyor")
    g = widget_yazisi(r"durduruldu|trafik şifreli", 60)
    denetle("widget bağlı durumu gösteriyor", re.search(r"durduruldu|trafik şifreli", g) is not None, g)
    for _ in range(50):
        dosyalar = sh(f"run-as {PKT} ls files/listeler")
        if all(f"{x}.txt" in dosyalar for x in ("pro", "turk-adlist", "tif.mini", "doh")):
            break
        time.sleep(3)
    time.sleep(8)
    for i in range(7):
        sh(f"ping -c1 -W1 w{i}.doubleclick.net")
    # Ekranı kapatıp açmak sayıyı hemen yeniler.
    sh("input keyevent SLEEP"); time.sleep(3); sh("input keyevent WAKEUP"); time.sleep(1); sh("wm dismiss-keyguard"); time.sleep(3)
    g = widget_yazisi(r"Kadife, [1-9]", 75)
    denetle("widget engelleme sayısını gösteriyor", re.search(r"Kadife, [1-9][\d.]*, bugün durduruldu", g) is not None, g)
    cek("w4-sayi")
    b = sh("dumpsys notification --noredact | grep -a 'android.title'")
    denetle("bildirim engelleme sayısını gösteriyor", "reklam ve izleyici durduruldu" in b, b.strip()[:120])
    sh("cmd statusbar expand-notifications"); time.sleep(3)
    cek("w5-bildirim")
    sh("cmd statusbar collapse"); time.sleep(2)

    once = adb("logcat", "-d", "-s", "AmneziaWG/AbstractBackend:I").count("perde0 UP")
    sh(f"am start -W -a android.intent.action.VIEW -n {PKT}/.MainActivity --ez app.perde.vpn.EXTRA_REQUEST_CONNECT true"); time.sleep(6)
    sonra = adb("logcat", "-d", "-s", "AmneziaWG/AbstractBackend:I").count("perde0 UP")
    denetle("bağlıyken kısayol bağlantıyı bozmuyor", once == sonra and tunel(True, 3), f"{once} -> {sonra}")
    sh("input keyevent HOME"); time.sleep(3)
    denetle("widget'tan kesme", bas("Kes", 1) and tunel(False))
    g = widget_yazisi("Kapalı")
    denetle("widget kapandığını gösteriyor", "Kapalı" in g, g)
    cek("w6-kesildi")
    b = sh("dumpsys notification --noredact | grep -a 'android.title' | grep -a -i 'kadife\\|durduruldu'")
    denetle("bildirim kalktı", "durduruldu" not in b and "Kadife bağlı" not in b, b.strip()[:120])

    sh(f"am start -W -a android.intent.action.VIEW -n {PKT}/.MainActivity --ez app.perde.vpn.EXTRA_REQUEST_CONNECT true")
    denetle("kısayol bağlıyor", tunel(True))
    time.sleep(4)
    cek("w7-kisayol")
    gunluk = adb("logcat", "-d", "-v", "time", zaman=60)
    with gzip.open(CIKTI / "logcat.txt.gz", "wt", encoding="utf-8") as f:
        f.write(gunluk)
    denetle("çökme yok", PKT not in re.findall(r"FATAL EXCEPTION.*\n.*Process: (\S+?),", gunluk) and f"ANR in {PKT}" not in gunluk)
    print("\nSONUÇ:", "hepsi geçti" if not hatalar else hatalar)
    sys.exit(1 if hatalar else 0)

if ISLEM:
    c = iz()
    denetle("sızıntı ölçeri açık trafiği yakalıyor", "warp=off" in c, c)
if DONGU:
    # Art arda bağlan ve kes: kapanışın hiç takılmadığı sayılır.
    w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
    kurdele = f"input tap {w // 2} {int(h * .915)}"

    def say(desen):
        return len(re.findall(desen, adb("logcat", "-d", "-s", "Tun/perde0:D", "Kadife:E", "AwgVPN:D")))

    def bekle(desen, once, sn):
        son = time.time() + sn
        while time.time() < son:
            if say(desen) > once:
                return True
            time.sleep(0.7)
        return False

    tur = kapanan = 0
    bas = time.time()
    while tur < 25 and time.time() - bas < 240:
        el, kap = say("Received handshake response"), say("Device closed")
        sh(kurdele)
        if not bekle("Received handshake response", el, 25):
            print("tur", tur, "bağlanamadı", flush=True)
            cek("9-baglanamadi")
            son = [x for x in adb("logcat", "-d", "-v", "time").splitlines()
                   if re.search(r"Tun/perde0|AbstractBackend|No new touched window|ANR in|EVENT_NETWORK_INFO", x) and "UAPI" not in x and "worker" not in x]
            for satir in [x for x in son if "NETWORK_INFO" in x][-8:] + son[-12:]:
                print("TUNEL", satir[6:170])
            print("TUNEL ağ:", sh("dumpsys connectivity | grep -a -E 'Active default|VALIDATED' | head -n 4")[:500].replace("\n", " | "))
            for hedef in ("162.159.192.1", "1.1.1.1"):
                print("TUNEL yol:", sh(f"ip route get {hedef} mark 0x20000").strip()[:120], "| ping:", sh(f"ping -c1 -W2 -I wlan0 {hedef} | tail -n 2").strip()[:120].replace("\n", " "))
            break
        tur += 1
        adb("shell", "for i in 1 2 3 4 5 6; do ping -c1 -W1 d$i.doubleclick.net & ping -c1 -W1 w$i.wikipedia.org & done >/dev/null 2>&1; sleep 0.4")
        sh(kurdele)
        if not bekle("Device closed", kap, 12):
            time.sleep(6)
            cek("9-takildi")
            break
        kapanan += 1
        time.sleep(1.2)
    denetle("art arda bağlan ve kes takılmadı", tur >= 8 and kapanan == tur, f"{tur} bağlantı, {kapanan} kapanış, {time.time() - bas:.0f} sn")
    yigin = adb("logcat", "-d", "-s", "SuzgecYigin:E", "Kadife:E")
    (CIKTI / "yigin.txt").write_text(yigin, encoding="utf-8")
    for satir in yigin.splitlines()[:400]:
        print("YIGIN", satir[33:200])
    sys.exit(1 if hatalar else 0)

dokun("veya aşağı çek", 0.5)
cek("2-baglaniyor")
bagli = False
for _ in range(12):
    time.sleep(3)
    if "tun0" in sh("ip addr show tun0") and re.search(r"Received handshake|receiving keepalive", adb("logcat", "-d", "-s", "Tun/perde0"), re.I):
        bagli = True
        break
denetle("WARP bağlantısı", bagli)
if not bagli:
    cek("3-baglanamadi")
    print("DNS:", ip("example.com"), "| yol:", sh("ip route get 162.159.192.1").strip()[:120], flush=True)
if bagli and ISLEM:
    for _ in range(6):  # el sıkışma, Android trafiği VPN'e çevirmeden birkaç saniye önce bitebilir
        c = iz()
        if re.search(r"warp=(on|plus)", c):
            break
        time.sleep(2)
    denetle("sızıntı ölçeri VPN'i görüyor", re.search(r"warp=(on|plus)", c) is not None, c)
if bagli:
    # Listeler tünelden iner. Hepsi inince DNS AdGuard'dan Cloudflare'e döner ve arayüz bir kez yenilenir;
    # rota değişimi ölçümü buna karışmasın diye dördü de beklenir.
    for _ in range(50):
        dosyalar = sh(f"run-as {PKT} ls files/listeler")
        if all(f"{x}.txt" in dosyalar for x in ("pro", "turk-adlist", "tif.mini", "doh")):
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
    if EKRAN:
        for i in range(4):
            sh(f"run-as {PKT} ping -c1 -W1 k{i}.doubleclick.net")

EKRANLAR = (("Reklamlar", "Süzme gücü"), ("Bağlantı", "iyileştir"), ("Ayarlar", "Güncelleme"))
for i, (ekran, metin) in enumerate(EKRANLAR if EKRAN else ()):
    if dokun(ekran, 2.5):
        dinlen()
        yazi_var(f"{ekran} ekranı", metin)
        cek(f"5-{i}-{ekran}")
        if ekran == "Reklamlar":
            yazi_var("son 7 gün", "Son 7 gün")
            denetle("eski gün seçildi", dokun(", 501 durduruldu", 2) and bul("501 ") is not None and bul("günü durduruldu") is not None)
            cek("5-0-Reklamlar-gun")
        sh("input swipe 500 1500 500 500 300")
        time.sleep(1.5)
        cek(f"5-{i}-{ekran}-b")
        if ekran == "Reklamlar" and bagli:
            for _ in range(3):
                a = agac()
                if a is not None and bul("Son istekler", a):
                    break
                sh("input swipe 500 1400 500 900 400")
                time.sleep(1)
            for yazi in ("En çok deneyen uygulamalar", "Kadife", "Sistem"):
                yazi_var(f"uygulama listesi: {yazi}", yazi)
            cek("5-0-Reklamlar-uygulamalar")
        sh("input swipe 500 1500 500 500 300")
        time.sleep(1.5)
        cek(f"5-{i}-{ekran}-c")
        sh("input keyevent BACK")
        time.sleep(1.5)

SONUCLAR = ("Daha iyi", "Zaten en iyi yolda", "Ölçüldü")


def iyilestir(etiket):
    dinlen()
    dugme = next((x for x in ("Wi-Fi'yi iyileştir", "Bağlantıyı iyileştir") if bul(x)), "Wi-Fi'yi iyileştir")
    if not dokun(dugme, 1.5):
        return False
    yol = yol_izle() if bagli else None
    cek(f"5-3-iyilestirme-suruyor{etiket}")
    # Önceki turun sonucu ekranda kalmış olabilir; önce işin başladığı görülür.
    bas, sonuc = time.time(), None
    while time.time() - bas < 110 and not sonuc:
        a = agac()
        if a is None or bul("Durdur", a):
            continue
        sonuc = next((x for x in SONUCLAR + ("Durduruldu", "Ölçülemedi") if bul(x, a)), None)
    denetle(f"iyileştirme sonuç verdi{etiket}", sonuc in SONUCLAR, f"{sonuc}, {time.time() - bas:.0f} sn")
    cek(f"5-3-iyilestirme-sonuc{etiket}")
    if bagli:
        yol_denetle(yol)
        denetle("iyileştirme tüneli düşürmedi", "tun0" in sh("ip addr show tun0"))
        a = ip("googleads.g.doubleclick.net")
        denetle("iyileştirmeden sonra süzgeç çalışıyor", a in ("0.0.0.0", "127.0.0.1", "::"), a)
    return sonuc in SONUCLAR


if (ISLEM or YUK) and dokun("Bağlantı", 2.5):
    for t in range(4 if YUK else 1):
        if not iyilestir(f"-{t + 1}" if YUK else ""):
            break
    sh("input keyevent BACK")
    time.sleep(1.5)

if ISLEM and dokun("Ayarlar", 2) and dokun("Her şeyi güncelle", 6):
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
    # Donan sistem arayüzü dokunuşu yutabilir; kapatma isteği hiç başlamadıysa bir kez daha dokunulur.
    # İstek başlayıp bitmediyse bu gerçek bir takılmadır ve aşağıda yakalanır.
    for deneme in range(3):
        dokun("Bağlantıyı kes", 5)
        if "Bringing tunnel perde0 DOWN" in adb("logcat", "-d", "-s", "AmneziaWG/AbstractBackend:I"):
            break
        print("EMÜLATÖR dokunuşu uygulamaya ulaştırmadı", flush=True)
    dinlen()
    yazi_var("bağlantı kesildi", "veya aşağı çek")
    cek("8-kesildi")

gunluk = adb("logcat", "-d", "-v", "time", zaman=60)
denetle("çekirdek takılmadı", " is stuck" not in gunluk)
for satir in [x for x in gunluk.splitlines() if "SuzgecYigin" in x or "i/o timeout" in x][:400]:
    print("YIGIN", satir[:200])
with gzip.open(CIKTI / "logcat.txt.gz", "wt", encoding="utf-8") as f:
    f.write(gunluk)
for satir in gunluk.splitlines():
    if re.search(r"FATAL EXCEPTION|ANR in app\.perde|Fatal signal|RuntimeShader|SkSL", satir):
        print(satir)
denetle("gölgelendirici hatasız", not re.search(r"RuntimeShader.*(rror|xception)|SkSL.*rror", gunluk))
cokmeler = [m for m in re.findall(r"FATAL EXCEPTION.*\n.*Process: (\S+?),", gunluk)]
if cokmeler:
    print("çöken uygulamalar:", cokmeler, flush=True)
yerel = re.search(r"Fatal signal[^\n]*(?:perde|\(e\.perde)", gunluk)
denetle("çökme yok", PKT not in cokmeler and not yerel and f"ANR in {PKT}" not in gunluk)
print("\nSONUÇ:", "hepsi geçti" if not hatalar else hatalar)
sys.exit(1 if hatalar else 0)
