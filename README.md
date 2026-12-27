# Kadife

Cihaz içi DNS reklam engellemeli, sunucusuz ve gizlilik odaklı Android VPN uygulaması (**Otomatik Cloudflare WARP + AmneziaWG**). Önceki adı: **Perde** (v2.0.0 ile Kadife oldu; uygulama kimliği `app.perde.vpn` aynı kaldığı için mevcut sürümlerin üstüne doğrudan kurulur).

## İndirme (Android APK)

En son derlenmiş `.apk` dosyalarını **Releases** sayfasından doğrudan telefonunuza indirebilirsiniz:
- **Modern telefonlar (önerilen):** `Kadife-vX.Y.Z-arm64-v8a.apk`
- **Tüm cihazlar (evrensel):** `Kadife-vX.Y.Z-universal.apk`

## Özellikler

- **Cihaz İçi DNS Reklam & İzleyici Engelleme:** Tünel çekirdeğinin (`libam-go.so`) içine gömülü süzgeçle 3 kademeli koruma (**Temel / Dengeli / Sıkı**). UDP/TCP 53 denetimi, DoT (853) ve bilinen DoH (443) adreslerinin engellenmesi, CNAME/SVCB/HTTPS ile gizlenmiş izleyici yakalama, alan adı bazında geçici/süresiz izin veya engelleme, uygulama başına süzme muafiyeti ve günlük sayaç. Listeler henüz inmemişse veya derlemede süzgeç yoksa geçici olarak AdGuard DNS yedeğine düşer.
- **Kadife Arayüz:** API 33+ cihazlarda AGSL kumaş gölgelendiricisi (API 26–32'de Canvas yedeği), eğimle kayan ışık, engellenen reklamların kumaşa arkadan çarpması ve çekilebilir saten kurdele. Altı saniye dokunulmayınca sahne durur ve pil harcamaz. Sistemde "hareketi azalt" açıksa animasyonlar kısıtlanır.
- **Tek Dokunuşla Sunucusuz Gizlilik:** Hesap veya sunucu kurmadan arka planda otomatik anonim Cloudflare WARP kaydı (Kilitli Mod ve DNS engellerine karşı IP yedekli).
- **AmneziaWG DPI Koruması & Akıllı Kurtarma:** Operatör kısıtlamalarına karşı 6 adımlı otomatik IPv4 + IPv6 endpoint ve DPI preset kurtarma.
- **5 Kademeli Hızlandırma & Oyun Profili:** Normal / Dengeli / Hızlı / Turbo / Oyun profilleri, tünel içi gecikme ve oynama (`ms`) ölçümü, kesintisiz `UP → UP` geçişli **"En düşük pingli rotayı bul"** tarayıcısı.
- **Tek Dokunuşla Wi-Fi İyileştirme:** Sinyali, bandı, modeme gecikmeyi ve tünel gecikmesini ölçer; daha hızlı rotaya geçer, yeniden ölçer, belirgin kazanç yoksa eski hâline döner. Sorunun Wi-Fi'de mi internette mi olduğunu söyler. Android izin vermediği için modem ayarlarını, kanalı ya da bandı değiştirmez; konum izni istemez.
- **Haftalık Özet ve Uygulama Sayıları:** Son yedi günün engellemeleri ve bugün en çok reklam ya da izleyici deneyen uygulamalar.
- **Ana Ekran Widget'ı, Canlı Bildirim ve Kısayol:** Kumaş görünümlü widget'tan durum ve bugünkü sayı görülür, bağlanılır ya da kesilir. Bildirim durdurulan reklam sayısını yazar. Ekran kapalıyken hiçbiri çalışmaz.
- **5 Kademeli Veri Tasarrufu:** Sınırlı ağ (metered) işareti, DPI sınırı ve akıllı keepalive kontrolü.
- **PC için WARP Paketi:** Telefon kimliğinden ayrı izole PC WARP kimliğiyle AmneziaWG for Windows için 3 yedekli `.conf` paketi.
- **Ağ Hafızası:** Konum izni istemeden Wi-Fi ve mobil operatörlere göre çalışan yolu hatırlar.
- **Uygulama Yönlendirme:** Uygulama başına tünelde (süzülen / süzmesiz) veya tünel dışında (Hariç Tut / Yalnızca Seçililer) seçimi.
- **Yerel Ağ (LAN + Multicast) İstisnası:** Modem, yazıcı ve Chromecast erişimini bozmaz.
- **Özel Profil Desteği:** WireGuard / AmneziaWG `.conf` ve QR içe/dışa aktarma, canlı el sıkışma doğrulaması.
- **Tek Dokunuşla Güncelleme:** Engelleme listelerini ve uygulamayı (GitHub Releases SHA-256 özeti doğrulayarak) tek dokunuşla günceller.
- **Maskelenmiş Bağlantı Günlüğü, Hızlı Ayarlar Karesi (QS Tile) ve Always-On / Kilitli Mod** entegrasyonu.
- **Sıfır Analitik:** Anahtarlar Android Keystore AES-256-GCM ile şifrelenir.

## Süzgecin Dürüst Sınırları

- **YouTube / Instagram içi reklamlar engellenmez:** Uygulamanın kendi içeriğiyle aynı alan adından geldiği için DNS düzeyinde ayrılamaz.
- **Özel DNS elle seçiliyse süzgeç atlanır:** Android ayarlarında Özel DNS (Private DNS) açıksa sorgular süzgece uğramadan gider. Kadife bunu algılar, DoT/DoH engelini kapatarak bağlantının kesilmesini önler ve **Reklamlar** ekranında uyarır.

## Kullanılan Listeler ve Lisanslar

Engelleme listeleri uygulamayla **dağıtılmaz**; kullanıcı cihazında doğrudan kaynağından indirilir (yalnız Wi-Fi veya mobil veri tercihiyle, ETag destekli):
- **HaGeZi DNS Blocklists** (`light`, `pro`, `ultimate`, `popupads`, `tif.mini`, `tif.medium`, `native.xiaomi`, `native.samsung`, `native.huawei`, `native.oppo-realme`, `native.vivo`, `native.tiktok`, `doh`) — **GPL-3.0**
- **turk-adlist** (`bkrucarci/turk-adlist`) — **CC BY-SA 3.0**

### Çekirdek ve Yazı Tipleri

- **Tünel çekirdeği:** `com.zaneschepke:amneziawg-android` (`v2.3.7`, `native/derle.sh` ile süzgeç yamasıyla `libam-go.so` olarak derlenir).
- **Yazı tipleri:** **Bodoni Moda** ve **Albert Sans** — **SIL Open Font License (OFL)**.
