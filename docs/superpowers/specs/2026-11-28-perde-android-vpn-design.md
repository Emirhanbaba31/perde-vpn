# Perde — Sunucusuz, Hızlı ve Gizlilik Odaklı Android VPN Uygulaması Tasarım Dokümanı

**Tarih:** 2026-11-28  
**Durum:** Builder incelemesi tamamlandı — kullanıcı onayı bekleniyor  
**Ortak Tasarım:** Antigravity + Claude (`claude-opus-5-5`)

---

## 1. Amaç ve "Neden"

Kullanıcı, **kendi sunucusunu kurmadan, hesap açmadan ve ücret ödemeden** tüm Android internet trafiğini ve IP adresini gizleyebileceği, engelli sitelere hız kaybı yaşamadan erişebileceği, modern ve hoş tasarımlı bir Android uygulaması istiyor.

- **Birincil öncelik:** Cihaz trafiğinin tamamının şifrelenmesi ve kullanıcının IP adresinin hem operatörden/Wi-Fi ağından hem de ziyaret edilen sitelerden gizlenmesi.
- **Sert kısıt:** Kullanıcı kendi VPS/sunucusunu kiralamak veya yönetmek **istemiyor**.
- **Performans hedefi:** Günlük kullanımda hissedilir hız düşüşü olmaması (video, tarayıcı, mesajlaşma akıcı kalmalı).
- **Kullanıcı deneyimi:** Tek dokunuşla açılıp kapanabilen, günlük hayatta banka/oyun yüzünden sürekli kapatıp açma zahmeti çıkarmayan, sade ve rafine bir arayüz.

---

## 2. Hedefler, Hedef Dışılar ve Anti-Hedefler

### Hedefler (v1)
- İlk açılışta sıfır kurulumla arka planda anonim **Cloudflare WARP** kaydı oluşturup tek dokunuşla tüm cihaz trafiğini şifreli tünelden geçirme.
- Türkiye'deki ISP/mobil operatör DPI ve WireGuard kısıtlamalarına karşı **AmneziaWG** junk-packet gizleme katmanı + otomatik endpoint/preset kurtarma mekanizması.
- **Ağ Hafızası:** Çalışan endpoint + DPI ayarını ağ türüne/operatör koduna göre (konum izni istemeden) hatırlayarak sonraki bağlantıları anında kurma.
- **Canlı Gizlilik Doğrulaması:** Tünel içinden gerçek maskelenmiş IP, `WARP=on/plus` onayı, Cloudflare PoP noktası ve anlık indirme/yükleme trafiğini gösterme.
- **Uygulama Bazlı Hariç Tutma (Split Tunneling):** Banka, e-Devlet, düşük ping isteyen oyunlar için tek dokunuşla hariç tutma.
- **DNS Seçimi:** Cloudflare 1.1.1.1, Cloudflare Güvenlik, AdGuard Reklam Engelleyici veya özel DNS.
- **Yerel Ağ (LAN + Multicast) İstisnası:** Modem, yazıcı ve Chromecast cihazlarına erişimin bozulmaması.
- **Bildirim Paneli Hızlı Kutucuğu (Quick Settings Tile)** ile uygulamayı açmadan kontrol.
- **Profil İçe/Dışa Aktarma:** `.conf` dosyası, metin yapıştırma ve QR kod ile özel WireGuard/AmneziaWG profillerini içe aktarma; çalışan profili `.conf` veya QR olarak dışa aktarma (+ isteğe bağlı WARP+ lisans anahtarı alanı).
- **Gerçek Sistem Kill Switch Rehberi:** Android'in yerleşik *"Her zaman açık VPN + VPN olmadan bağlantıları engelle"* ayarına canlı durum okumasıyla tek dokunuşla yönlendirme.

### Hedef Dışılar (v1 Kapsamı Dışında)
- Ülke/şehir seçici (Cloudflare WARP Anycast ağı en yakın hızlı düğümü seçer; sahte ülke seçici eklenmeyecek).
- VLESS / Reality / sing-box / Shadowsocks protokolleri (ayrı native çekirdek gerektirir, v2'de değerlendirilebilir).
- Cihaz içi sunucusuz DPI-only (ByeDPI) modu (IP gizlemediği için birincil öncelikle çelişiyor).
- Bulut senkronizasyonu, kullanıcı hesabı, abonelik veya reklam.

### Anti-Hedefler (Asla Yapılmayacaklar)
- Uygulama içinde sahte "Kill Switch" anahtarı koyup kullanıcıya sahte güvenlik hissi vermek.
- Sürekli dönen/parlayan pil düşmanı arka plan animasyonları.
- Herhangi bir analitik, crash telemetry veya üçüncü taraf izleyici SDK'sı eklemek.
- Konum izni (`ACCESS_FINE_LOCATION`) veya gereksiz kamera izni istemek.
- Log dosyalarına veya tanı ekranına özel anahtar (`PrivateKey`) veya WARP token yazmak.

---

## 3. Teknik Kısıtlar ve Derleme Ortamı

Yerel geliştirme makinesinde doğrulanan araçlar:
- **JDK:** OpenJDK 21 (`21.0.13.1`)
- **Android SDK:** `platforms/android-36`, `build-tools/35.0.0` ve `36.0.0`, `platform-tools`
- **Gradle:** `gradle-8.14.3-all` önbellekte hazır
- **NDK:** Kurulu değil → Native C/Go derlemesi gerektirmeyen, **Maven Central'dan hazır `.aar` olarak gelen** çekirdek kullanılacak.

**SDK ve Teknoloji Kararları *(Tasarımcı kararı)*:**
- **Dil & UI:** Kotlin + Jetpack Compose + Material 3
- **SDK:** `compileSdk = 36`, `targetSdk = 35`, `minSdk = 26` (Android 8.0+)
- **Tünel Çekirdeği:** `com.zaneschepke:amneziawg-android:2.3.7` (Maven Central'da doğrulandı; hazır `libwg-go.so` JNI kütüphanesi içerir, NDK gerekmez, hem standart WireGuard hem AmneziaWG destekler). Core library desugaring (`desugar_jdk_libs`) etkinleştirilecek.
- **Ağ İstemcisi:** `OkHttp` (WARP kaydı ve `/cdn-cgi/trace` doğrulaması için hafif, ekstra çerçeve yok).
- **Depolama:** Jetpack DataStore (Preferences + JSON serileştirme ile `kotlinx.serialization`) + özel anahtar/token alanları için **Android Keystore (AES-256-GCM)** şifreleme katmanı.
- **QR Okuma / Üretme:** Okuma için Google Play Services Code Scanner (`play-services-code-scanner` — kamera izni istemez, GMS olmayan cihazlarda dosya/metin içe aktarmaya düşer); üretme için yalnızca `com.google.zxing:core` (hafif, izin gerektirmez).

---

## 4. Değerlendirilen Yaklaşımlar

| Yaklaşım | Artıları | Eksileri / Riskleri | Karar |
|---|---|---|---|
| **1. Minimal Tek Dokunuş (Sadece Otomatik WARP + AmneziaWG)** | Çok az ekran, hızlı kurulum, sunucusuz tam şifreleme | Banka/oyun uygulamaları için sürekli kapat-aç gerekir; profil yedekleme yok | Elendi |
| **2. Günlük Kullanım Tam Paket (Otomatik WARP + AmneziaWG + Split Tunneling + Ağ Hafızası + DNS + LAN Bypass + İçe/Dışa Aktarma + OS Kill Switch Rehberi)** | Gerçek hayatta açıp unutulabilir; Türkiye DPI kısıtlarına dayanıklı; yüksek hız + gerçek şifreleme; sunucusuz | Birkaç ek ayar ekranı gerektirir | **Seçildi (Kullanıcı onayı + Antigravity & Claude ortak kararı)** |
| **Tor / Orbot veya Ücretsiz Açık VPN Listeleri** | Sunucusuz | Tor çok yavaş (hız hedefini bozar); açık VPN listeleri güvenilmez ve log riskli | Elendi |

**Dürüst Güvenlik Notu (Kullanıcıyla Paylaşıldı):**
Cloudflare WARP, trafiği operatörden, ortak Wi-Fi'dan ve ziyaret edilen sitelerden tamamen gizler ve şifreler; ancak çıkış noktası Cloudflare olduğu için trafik çıkışta Cloudflare altyapısından geçer. Sunucu kiralamadan elde edilebilecek en hızlı ve en güvenilir şifreli tünel çözümüdür.

---

## 5. Mimari ve Bileşen Tasarımı

### 5.1 Uygulama Kimliği ve Modül Yapısı
- **Uygulama Adı:** Perde
- **Application ID:** `app.perde.vpn`
- **Dil:** Varsayılan Türkçe (`values/strings.xml`), İngilizce yedek (`values-en/strings.xml`).
- **Katmanlar (tek `:app` modülü, temiz paket ayrımı):**
  - `core/crypto` — Android Keystore AES-GCM şifreleme yardımcısı
  - `core/data` — DataStore depoları (WARP kimliği, profiller, ayarlar, ağ hafızası, tanı logları)
  - `core/warp` — Cloudflare WARP kayıt istemcisi, lisans güncelleme, `/cdn-cgi/trace` doğrulayıcı
  - `core/tunnel` — `TunnelManager`, `PerdeVpnService` / `GoBackend` sarmalayıcısı, DPI preset & endpoint kurtarma motoru, LAN `AllowedIPs` hesaplayıcı, `.conf` ayrıştırıcı/üretici
  - `core/network` — Gizlilik dostu ağ parmak izi (`NetworkFingerprintProvider` — konum izinsiz)
  - `service` — `PerdeTileService` (Quick Settings) ve bildirim kanalı yöneticisi
  - `ui` — Theme (Obsidyen & Zümrüt), Navigation, ekranlar ve ViewModel'lar

### 5.2 Otomatik Cloudflare WARP Kaydı ve Kimlik Yönetimi
1. İlk bağlanışta kayıtlı WARP kimliği yoksa:
   - `org.amnezia.awg.crypto.KeyPair()` ile cihazda Curve25519 anahtar çifti üretilir.
   - `POST https://api.cloudflareclient.com/v0a2158/reg` isteği gönderilir (`key`, rastgele 22 karakterlik `install_id`, `fcm_token: ""`, ISO-8601 `tos`, `model: "Android"`, `locale: "tr_TR"`).
   - Yanıttan `id`, `token`, `account.license`, `config.peers[0].public_key`, `config.interface.addresses.{v4, v6}` ve `client_id` alınır.
   - **`client_id` Kararı *(Tasarımcı kararı)*:** `client_id` yalnızca tanı/bilgi amaçlı metadata olarak saklanır; WireGuard başlıklarına yazılmaz. Tüketici Cloudflare WARP/WARP+ standart sıfır ayrılmış baytlarla (`H1..H4 = 1..4`) çalışır ve WARP+ kotası sunucu tarafında kayıtlı hesap/public key üzerinden eşleştirilir.
   - `PrivateKey` ve `token`, Android Keystore AES-GCM ile şifrelenerek saklanır; bir kez kayıt olduktan sonra kullanıcı sıfırlamadıkça tekrar `/reg` çağrılmaz (rate-limit koruması).
2. **Hata, Lockdown ve Yedekleme *(Tasarımcı kararı)*:**
   - **Kimlik Yenileme:** Kullanıcı bağlıyken *"WARP Kimliğini Yenile"* derse yeni `/reg` isteği **mevcut aktif tünel içinden** yapılır; yeni kimlik başarıyla alınmadan eski kimlik silinmez (Android Kilitli Mod açıkken kullanıcının dışarıda kalması önlenir).
   - **İlk Kayıt Hatası:** Bağlı değilken operatör `api.cloudflareclient.com` erişimini kısıtlarsa veya Android Kilitli Mod trafiği engelliyorsa net Türkçe açıklama + "Tekrar Dene" + "Mevcut `.conf` Profilini İçe Aktar" aksiyonları sunulur.
3. **WARP+ Lisans Anahtarı:** Kullanıcı Ayarlar'dan isteğe bağlı WARP+ anahtarı girerse `PUT https://api.cloudflareclient.com/v0a2158/reg/{id}/account` ile mevcut kimliğe bağlanır.

### 5.3 AmneziaWG DPI Gizleme, Akıllı Kurtarma ve Ağ Geçişi Motoru
- **Kritik Cloudflare Uyumluluk Kuralı:** Otomatik WARP profilinde `S1 = 0`, `S2 = 0`, `H1 = 1`, `H2 = 2`, `H3 = 3`, `H4 = 4` değerleri **her zaman kilitli** tutulur (Cloudflare standart WireGuard beklediği için bunların değişmesi handshake'i kırar). Ayrıca `MTU = 1280` uygulanır.
- **WARP DPI Presetleri:**
  - `OFF` (Standart WG): `Jc = 0`
  - `LIGHT` (Hafif): `Jc = 4, Jmin = 40, Jmax = 70`
  - `BALANCED` (Dengeli — Varsayılan): `Jc = 40, Jmin = 25, Jmax = 450`
  - `AGGRESSIVE` (Agresif): `Jc = 120, Jmin = 23, Jmax = 911`
- **Küratörlü Cloudflare WARP Endpoint Havuzu (IP-Literal Öncelikli *(Tasarımcı kararı)*):**
  - Android Kilitli Mod (Lockdown) açıkken tünel dışı DNS çözümlemesi yapılamayacağı için havuzun başında **doğrudan IPv4:Port** adresleri yer alır; alan adı yalnızca en sonda yedek olarak bulunur:
  - `162.159.192.1:2408`, `162.159.192.1:500`, `162.159.192.1:1701`, `162.159.192.1:4500`
  - `162.159.193.1:2408`, `162.159.193.1:500`
  - `162.159.195.1:2408`
  - `188.114.96.1:2408`, `188.114.97.1:2408`, `188.114.98.1:2408`, `188.114.99.1:2408`
  - `engage.cloudflareclient.com:2408` (son yedek)
- **Otomatik Kurtarma (Fallback) Akışı:**
  1. Önce mevcut ağ için **Ağ Hafızası**'nda kayıtlı `(endpoint, dpiPreset)` denenir.
  2. Kayıt yoksa kullanıcının seçtiği preset + birincil IPv4 endpoint ile başlanır.
  3. Tünel açıldıktan sonra en fazla **4.5 saniye** boyunca `GoBackend.getStatistics(tunnel)` üzerinden RX bayt artışı / başarılı handshake beklenir.
  4. Handshake gerçekleşmezse otomatik olarak sıradaki adaylara geçilir (maksimum **6 deneme**: önce aynı presetle farklı port/IP, sonra bir üst DPI preset'i). Arayüzde canlı ilerleme gösterilir (*"En hızlı yol aranıyor (2/6)..."*) ve kullanıcı istediği an iptal edebilir.
  5. Başarılı olan `(endpoint, dpiPreset)` ikilisi hemen Ağ Hafızası'na kaydedilir.
- **Bağlıyken Ağ Değişikliği (Wi-Fi ↔ Mobil Veri) Tepkisi *(Tasarımcı kararı)*:**
  - Yalnızca tünel açıkken (`UP`) `ConnectivityManager.NetworkCallback` ile alt ağ (`NET_CAPABILITY_INTERNET` + `NET_CAPABILITY_NOT_VPN`) dinlenir; tünel kapanınca abonelik kaldırılır (boşta sıfır pil tüketimi).
  - Alt ağ değiştiğinde (1.5 sn debounce) yalnızca yerleşik WARP profilinde yeni `NetworkKey` hesaplanır:
    - Yeni ağ için Ağ Hafızası'nda **farklı** bir `(endpoint, preset)` kayıtlıysa tünel doğrudan o ayarlarla yenilenir.
    - Kayıt yoksa 3.5 sn RX/handshake ilerlemesi kontrol edilir; takılma tespit edilirse başsız (headless) kurtarma döngüsü çalışır ve ön plan bildirimi güncellenir.
  - Özel `.conf` profillerinde standart WireGuard dolaşımı (roaming) kullanılır; tünel otomatik sökülmez.
- **Özel İçe Aktarılmış Profiller ve Global Ayar Etkileşimi *(Tasarımcı kararı)*:**
  - **Uygulama Hariç Tutma (Split Tunneling):** Hem WARP hem özel `.conf` profillerinde global olarak uygulanır.
  - **AmneziaWG Parametreleri (`Jc..I5`), `DNS` ve `AllowedIPs`:** Özel `.conf` dosyalarındaki değerler bozulmadan korunur (ör. kurumsal/özel `10.8.0.0/24` split-route tünelleri kırılmaz). Yalnızca özel `.conf` içinde `DNS` yoksa global DNS yedek olarak uygulanır; LAN İstisnası ise yalnızca `AllowedIPs` tam tünel (`0.0.0.0/0` veya `::/0`) içeriyorsa uygulanır.
  - Özel profil aktifken ana ekrandaki DPI ve DNS hızlı çipleri "Özel Profil" bilgilendirme durumunda gösterilir (sessizce etkisiz kontrol bırakılmaz).
  - **Doğrulama Kartı (`/cdn-cgi/trace`):** Yalnızca yerleşik WARP profilinde otomatik çalışır. Özel profillerde Cloudflare'a izinsiz ping atılmaz; kartta *"Özel Tünel Aktif"* + RX/TX istatistikleri ve isteğe bağlı manuel *"IP'yi Kontrol Et"* butonu yer alır.
  - **İçe/Dışa Aktarma Formatı (`.conf` ve QR):** v1'de yalnızca düz metin WireGuard/AmneziaWG INI `.conf` formatı desteklenir. Kullanıcı `vpn://...` (AmneziaVPN paketli URI) yapıştırır veya okutursa net Türkçe rehber mesaj gösterilir. Dışa aktarma (`.conf` ve QR) her zaman temiz kanonik konfigürasyonu (`0.0.0.0/0, ::/0` veya özel profilin orijinal `AllowedIPs`'i) üretir; ~40 satırlık LAN-çıkarılmış CIDR listesi QR/dosya dışa aktarımına asla basılmaz (QR kodları her zaman kompakt ve taranabilir kalır).

### 5.4 Ağ Hafızası (Konum İzinsiz)
- `ConnectivityManager` + `TelephonyManager.networkOperator` kullanılarak gizlilik dostu ağ anahtarı üretilir:
  - Mobil veri: `cell:<mccMnc>` (ör. `cell:28601`, `cell:28602`, `cell:28603` — hiçbir çalışma zamanı izni gerektirmez).
  - Wi-Fi: `wifi:<gatewaySubnetHash>` (LinkProperties'deki varsayılan ağ geçidi + DNS hash'i; SSID veya konum izni gerektirmez).
  - Diğer: `other`
- DataStore'da `Map<NetworkKey, WorkingEndpointRecord(endpoint, preset, lastSuccessEpochMs)>` olarak saklanır. Ayarlar'dan tek dokunuşla sıfırlanabilir.

### 5.5 Canlı Gizlilik Doğrulama ve Trafik İstatistikleri
- Tünel başarılı şekilde kalktığında uygulama kendi içinden `GET https://1.1.1.1/cdn-cgi/trace` isteği yapar (5 sn timeout).
- **Kritik kural:** Perde'nin kendi paket adı (`app.perde.vpn`) **asla** Split Tunneling hariç tutma listesine eklenmez; böylece trace isteği gerçekten tünel içinden geçer.
- `ip`, `warp` (`on`/`plus`/`off`), `colo` (ör. `IST`, `SOF`, `FRA`) ve `loc` alanları ayrıştırılarak ana ekrandaki Doğrulama Kartı'nda gösterilir. IP varsayılan olarak kısmen gizli (`104.28.•••.•••`) görünür, dokununca tam IP açılır/kopyalanır.
- İndirme/yükleme (RX/TX) toplamları ve anlık hız, yalnızca ana ekran ön plandayken (`Lifecycle.State.STARTED`) 1 saniyede bir `GoBackend.getStatistics(tunnel)` üzerinden okunur. Arka planda sıfır yoklama yapılır.

### 5.6 DNS, Split Tunneling ve LAN İstisnası
- **DNS Seçenekleri:**
  - Cloudflare Hızlı (`1.1.1.1`, `1.0.0.1`) — varsayılan
  - Cloudflare Güvenlik (`1.1.1.2`, `1.0.0.2`)
  - AdGuard Reklam Engelleyici (`94.140.14.14`, `94.140.15.15`)
  - Özel DNS (kullanıcı girişi, IPv4/IPv6 doğrulamalı)
- **Split Tunneling:** Tek ve net mod — **"Hariç Tutulan Uygulamalar"**. Kullanıcı uygulamaları varsayılan listelenir, arama çubuğu ve "Sistem uygulamalarını göster" filtresi bulunur. Seçilen paket adları `Interface.Builder.excludeApplication(...)` ile uygulanır. (`QUERY_ALL_PACKAGES` izni manifest'te tanımlanır; kişisel/sideload APK olarak sorunsuz çalışır.)
- **LAN & Multicast İstisnası (Varsayılan Açık):** API 26–36 arası tutarlı çalışması için `0.0.0.0/0` ve `::/0` ağlarından özel aralıklar (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `169.254.0.0/16`, `224.0.0.0/4`, `fe80::/10`, `fc00::/7`, `ff00::/8`) matematiksel CIDR çıkarma algoritmasıyla çıkarılıp `AllowedIPs` listesi üretilir. Bu saf Kotlin yardımcı fonksiyonu birim testleriyle %100 doğrulanır.

### 5.7 Hızlı Ayarlar Kutucuğu, Bildirim ve Sistem Kill Switch
- **Quick Settings Tile (`PerdeTileService`):**
  - Aktifse dokununca tüneli kapatır.
  - Kapalıysa önce `VpnService.prepare(context)` kontrolü yapar:
    - `null` ise (izin daha önce verilmiş) doğrudan arka plan servisi üzerinden tüneli başlatır.
    - `Intent` dönerse (izin yok) API 34+'ta `startActivityAndCollapse(PendingIntent)`, API 26–33'te `startActivityAndCollapse(Intent)` ile `MainActivity`'yi açıp izin diyaloğunu tetikler.
- **Ön Plan Bildirimi:** Android 13+ için `POST_NOTIFICATIONS` izni ilk bağlantıda nazikçe istenir. Bağlantı bildirimi tek satırda durum + profil adı + "Bağlantıyı Kes" aksiyonu sunar.
- **Soğuk Başlangıçlı Sistem Always-On VPN *(Tasarımcı kararı — v1 dahil)*:**
  - Android telefon yeniden başladığında veya kullanıcı Sistem VPN Ayarları'ndan Perde'yi uygulama kapalıyken başlattığında, `PerdeApplication` içinde kayıtlı `GoBackend.setAlwaysOnCallback` (UI olmadan) tetiklenir; DataStore + Android Keystore'dan son aktif profil okunur ve IP-literal endpoint önceliğiyle tünel + gerekirse kurtarma döngüsü başsız şekilde başlatılır.
- **Gerçek Kill Switch Rehberi:** Ayarlar'da **"Sızıntı Koruması (Android Sistem)"** kartı bulunur. Android `VpnService.isAlwaysOn()` ve `isLockdownEnabled()` (API 29+) değerlerini yalnızca aktif çalışan `VpnService` üzerinden okutabildiği için:
  - Tünel bağlıyken canlı *"Her Zaman Açık"* ve *"Kilitli Mod"* rozetleri gösterilir.
  - Tünel kapalıyken *"Canlı durumu görmek için bağlanın veya sistem ayarlarını açın"* bilgisi + tek dokunuşla `Settings.ACTION_VPN_SETTINGS` açma düğmesi sunulur.

---

## 6. Görsel Tasarım Sistemi ("Perde")

- **Tema:** OLED dostu **Obsidyen Koyu & Zümrüt Kalkan** (varsayılan koyu tema).
  - Arka Plan (Canvas): `#090C10`
  - Yüzey / Kartlar: `#11161D` (1dp `#1E2733` ince kenarlık)
  - Yükseltilmiş Yüzey: `#171E28`
  - Ana Vurgu (Korunuyor): `#10B981` (Zümrüt) + yumuşak `#064E3B` ışıma
  - Bağlanıyor / Optimize Ediliyor: `#F59E0B` (Kehribar)
  - Hata / Bağlı Değil Vurgu: `#EF4444` (Kızıl) / `#64748B` (Arduvaz)
  - Metin: `#F1F5F9` (birincil), `#94A3B8` (ikincil)
- **Hareket Dili:** Yalnızca durum değişimlerinde (Kapalı → Bağlanıyor → Bağlı → Kapalı) akıcı yay (spring) geçişi ve tek seferlik halka darbesi; sabit bağlı durumda sürekli dönen animasyon yok (sıfır gereksiz GPU/pil tüketimi).
- **Ekran Yapısı (3 Sekmeli Alt Gezinme Çubuğu):**
  1. **Kalkan (Ana Ekran):** Üstte aktif profil adı + hızlı durum rozeti, merkezde büyük dokunsal Kalkan/Güç halkası, altında Canlı Gizlilik Doğrulama Kartı (IP, WARP onayı, PoP, RX/TX), en altta hızlı ayar çipleri (`DPI Modu`, `DNS`, `Hariç Tutulanlar`).
  2. **Profiller:** Sabit "Otomatik WARP" kartı + içe aktarılan özel WireGuard/AmneziaWG profilleri. Her kartta seçme, dışa aktarma (`.conf` / QR) ve özel profillerde silme aksiyonları. Altta "Profil Ekle" aksiyonları (`.conf` Dosyası, QR Tara, Metin Yapıştır).
  3. **Ayarlar:** Uygulama Hariç Tutma, DNS Seçimi, DPI Gizleme Seviyesi & Ağ Hafızası, Yerel Ağ (LAN) İstisnası, Android Sızıntı Koruması (Always-on / Lockdown) Rehberi, WARP+ Lisans Anahtarı, WARP Kimliğini Yenile, Bağlantı Günlüğü (anahtarsız/temiz).

---

## 7. Doğrulama ve Test Stratejisi

- **Birim Testleri (JUnit + Coroutines Test):**
  - CIDR `AllowedIPs` çıkarma algoritması (LAN + Multicast hariç tutulduğunda tüm public IP'lerin kapsandığını ve hiçbir private/multicast aralığın sızmadığını doğrulama).
  - WARP `/reg` ve `/cdn-cgi/trace` yanıt ayrıştırıcı testleri.
  - AmneziaWG `.conf` oluşturma ve içe aktarma testleri (WARP için `S1/S2=0`, `H1-H4=1..4` zorunluluğunun korunması; özel profil parametrelerinin bozulmaması).
  - DPI/Endpoint otomatik kurtarma durum makinesi ve Ağ Hafızası önceliklendirme testleri.
- **Derleme Doğrulaması:** `./gradlew testDebugUnitTest assembleDebug` komutunun sıfır hata ile geçip kurulabilir `app-debug.apk` üretmesi.
- **Çift Model Kod İncelemesi:** Kritik VPN servis, şifreleme ve DPI kurtarma kodları Claude (`claude-opus-5-5`) ile çapraz incelemeden geçirilecek.

---

## 8. Geliştiriciye (Builder) Bırakılan Kararlar

- Bağımlılık enjeksiyonu yöntemi (hafif manuel `AppContainer` veya Hilt — derleme hızı ve basitlik için manuel `AppContainer` tercih edilebilir).
- Özel vektör uygulama ikonu ve Kalkan SVG çiziminin ince detayları.
- Compose animasyon yay katsayıları ve mikro boşluk (padding) incelikleri.
- Bağlantı günlüğü halka tampon boyutu (ör. son 200 satır, yalnızca bellek içi).
