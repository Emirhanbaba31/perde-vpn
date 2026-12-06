# Perde

Sunucusuz, hızlı ve gizlilik odaklı Android VPN uygulaması (**Otomatik Cloudflare WARP + AmneziaWG**).

## İndirme (Android APK)

En son derlenmiş `.apk` dosyalarını **Releases** sayfasından doğrudan telefonunuza indirebilirsiniz:
- **Modern telefonlar (önerilen, ~12 MB):** `Perde-vX.Y.Z-arm64-v8a.apk`
- **Tüm cihazlar (evrensel):** `Perde-vX.Y.Z-universal.apk`

## Özellikler

- **Tek Dokunuşla Sunucusuz Gizlilik:** Hesap veya sunucu kurmadan arka planda otomatik anonim Cloudflare WARP kaydı (Kilitli Mod ve DNS engellerine karşı IP yedekli).
- **AmneziaWG DPI Koruması & Akıllı Kurtarma:** Türkiye'deki ISP/operatör kısıtlamalarına karşı 6 adımlı otomatik IPv4 + IPv6 endpoint ve DPI preset kurtarma.
- **4 Kademeli İnternet Hızlandırma:** Kapalı / Dengeli / Hızlı / Turbo profilleriyle daha hızlı el sıkışma zaman aşımı, hızlı ağ geçiş kurtarması, Cloudflare 1.1.1.1 önceliği, hafif DPI başlangıcı ve Turbo'da 15sn sıcak keepalive (gerçek bağlantı süresi ölçümüyle).
- **5 Kademeli Veri Tasarrufu:** AdGuard reklam engelleyici DNS, metered işareti ve akıllı keepalive kontrolü.
- **PC için WARP Paketi:** Telefon kimliğinden ayrı izole PC WARP kimliğiyle resmi imzalı AmneziaWG for Windows için 3 yedekli `.conf` paketi.
- **Ağ Hafızası:** Konum izni istemeden Wi-Fi ve mobil operatörlere göre en hızlı yolu hatırlar.
- **Canlı Gizlilik Doğrulama Kartı:** Maskelenmiş IP, `WARP` onayı, Cloudflare PoP noktası ve canlı RX/TX trafiği.
- **Uygulama Yönlendirme (Hariç Tut / Yalnızca Seçililer):** Banka, e-Devlet ve oyunları tünel dışında bırakma veya yalnızca seçili uygulamaları tünelden geçirme.
- **Yerel Ağ (LAN + Multicast) İstisnası:** Modem, yazıcı ve Chromecast erişimini bozmaz.
- **Özel Profil Desteği:** WireGuard / AmneziaWG `.conf` ve QR içe/dışa aktarma, canlı el sıkışma doğrulaması.
- **Maskelenmiş Bağlantı Günlüğü Paylaşımı, Quick Settings Tile ve Always-On / Kilitli Mod** entegrasyonu.
- **Sıfır Analitik:** Anahtarlar Android Keystore AES-256-GCM ile şifrelenir.
