package suzgec

import (
	"encoding/binary"
	"encoding/json"
	"fmt"
	"net/netip"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"
)

var (
	tel  = netip.MustParseAddr("172.16.0.2")
	dns4 = netip.MustParseAddr("1.1.1.1")
	tel6 = netip.MustParseAddr("fd00::2")
	dns6 = netip.MustParseAddr("2606:4700:4700::1111")
)

func adYaz(ad string) (b []byte) {
	for _, p := range strings.Split(ad, ".") {
		b = append(append(b, byte(len(p))), p...)
	}
	return append(b, 0)
}

func sorgu(id uint16, ad string, tip uint16) []byte {
	m := []byte{byte(id >> 8), byte(id), 1, 0, 0, 1, 0, 0, 0, 0, 0, 0}
	m = append(m, adYaz(ad)...)
	return append(m, byte(tip>>8), byte(tip), 0, 1)
}

func kur(t *testing.T, listeler map[Tur]string) *Suzgec {
	t.Helper()
	s, d, tanim := Yeni(), t.TempDir(), ""
	for tur, m := range listeler {
		y := filepath.Join(d, fmt.Sprint(tur))
		if err := os.WriteFile(y, []byte(m), 0o600); err != nil {
			t.Fatal(err)
		}
		tanim += fmt.Sprintf("%d:%s\n", tur, y)
	}
	if _, err := s.ListeleriYukle(tanim); err != nil {
		t.Fatal(err)
	}
	s.Acik.Store(true)
	s.DotEngel.Store(true)
	return s
}

func saglam(t *testing.T, b []byte) paket {
	t.Helper()
	p, ok := paketOku(b)
	if !ok {
		t.Fatal("üretilen paket okunamadı")
	}
	if !p.v6 && katla(topla(0, b[:20])) != 0 {
		t.Fatal("IP sağlaması bozuk")
	}
	y := b[p.ipBoy:]
	if katla(topla(topla(topla(uint32(p.proto)+uint32(len(y)), p.kay.AsSlice()), p.hed.AsSlice()), y)) != 0 {
		t.Fatal("taşıma sağlaması bozuk")
	}
	return p
}

func TestListeBicimleri(t *testing.T) {
	l, err := ListeOku(strings.NewReader("# yorum\nReklam.com\n0.0.0.0 izleyici.net # x\n127.0.0.1  localhost\n||zararli.org^\n*.joker.io\n1.2.3.4\nbozuk satir var\n@@||izin.com^\nreklam.com\n"), 1)
	if err != nil || l.Adet() != 4 {
		t.Fatalf("adet=%d err=%v", l.Adet(), err)
	}
	for ad, bek := range map[string]bool{"reklam.com": true, "a.b.reklam.com": true, "xreklam.com": false, "com": false, "izleyici.net": true, "zararli.org": true, "joker.io": true, "izin.com": false} {
		if l.Icerir(ad) != bek {
			t.Errorf("%s: beklenen %v", ad, bek)
		}
	}
}

func TestEngelCevabi(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "reklam.com"})
	for _, d := range []struct {
		k, h netip.Addr
		tip  uint16
		boy  int
	}{{tel, dns4, tipA, 4}, {tel, dns4, tipAAAA, 16}, {tel6, dns6, tipA, 4}, {tel, dns4, 65, 0}} {
		m := sorgu(0xbeef, "Ads.REKLAM.com", d.tip)
		c, dusur := s.Giden(udpKur(0, d.k, d.h, 40000, 53, m), 16)
		if !dusur || c == nil {
			t.Fatal("engellenmedi")
		}
		p := saglam(t, c[16:])
		if p.kay != d.h || p.hed != d.k || p.kayP != 53 || p.hedP != 40000 {
			t.Fatal("yön yanlış")
		}
		q, ok := soruOku(p.yuk, true)
		if !ok || q.tip != d.tip || binary.BigEndian.Uint16(p.yuk) != 0xbeef || p.yuk[3]&15 != 0 {
			t.Fatal("cevap bozuk")
		}
		if n := int(p.yuk[7]); (n == 1) != (d.boy > 0) || (n == 1 && len(p.yuk) != q.son+12+d.boy) {
			t.Fatal("kayıt sayısı/boyu yanlış")
		}
	}
	if c, dusur := s.Giden(udpKur(0, tel, dns4, 1, 53, sorgu(1, "temiz.com", 1)), 0); dusur || c != nil {
		t.Fatal("temiz ad engellendi")
	}
}

func TestEDNSliSorgu(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "reklam.com"})
	m := append(sorgu(1, "reklam.com", 1), 0, 0, 41, 4, 0xd0, 0, 0, 0, 0, 0, 0)
	m[11] = 1
	c, dusur := s.Giden(udpKur(0, tel, dns4, 1, 53, m), 0)
	if !dusur {
		t.Fatal("EDNS'li sorgu kaçtı")
	}
	if p := saglam(t, c); binary.BigEndian.Uint16(p.yuk[10:]) != 0 {
		t.Fatal("ek kayıt sayısı sıfırlanmadı")
	}
}

func cnameliCevap(id uint16, ad, hedef string) []byte {
	m := sorgu(id, ad, 1)
	m[2] |= 0x80
	m[7] = 2
	h := adYaz(hedef)
	m = append(m, 0xc0, 12, 0, 5, 0, 1, 0, 0, 0, 60, 0, byte(len(h)))
	y := len(m)
	m = append(m, h...)
	return append(m, 0xc0|byte(y>>8), byte(y), 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 9, 9, 9, 9)
}

func TestCnameGizleme(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "izleyici.net"})
	s.Giden(udpKur(0, tel, dns4, 5000, 53, sorgu(7, "metrik.magaza.com", 1)), 0)
	yeni := s.Gelen(udpKur(0, dns4, tel, 53, 5000, cnameliCevap(7, "metrik.magaza.com", "x.izleyici.net")), 16)
	if yeni == nil {
		t.Fatal("CNAME yakalanmadı")
	}
	if p := saglam(t, yeni[16:]); p.hedP != 5000 || strings.Contains(string(p.yuk), "\x09\x09\x09\x09") {
		t.Fatal("asıl adres sızdı")
	}
	if s.Gelen(udpKur(0, dns4, tel, 53, 5000, cnameliCevap(8, "a.com", "b.com")), 0) != nil {
		t.Fatal("temiz cevap değişti")
	}
	s.KuralYaz("a metrik.magaza.com 0") // izin verilen adın CNAME'i de geçmeli
	s.Giden(udpKur(0, tel, dns4, 5001, 53, sorgu(9, "metrik.magaza.com", 1)), 0)
	if s.Gelen(udpKur(0, dns4, tel, 53, 5001, cnameliCevap(9, "metrik.magaza.com", "x.izleyici.net")), 0) != nil {
		t.Fatal("izinli ad CNAME yüzünden engellendi")
	}
	var d struct{ Engel, Toplam int }
	json.Unmarshal([]byte(s.Durum(0)), &d)
	if d.Engel != 1 {
		t.Fatalf("engel=%d", d.Engel)
	}
}

func TestKurallar(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "reklam.com\nzararli.org"})
	simdi := time.Unix(1_800_000_000, 0)
	s.Simdi = func() time.Time { return simdi }
	s.KuralYaz(fmt.Sprintf("a iyi.reklam.com 0\na zararli.org %d\nd temiz.com 0\na www.temiz.com 0\nbozuk\nu 10123", simdi.Unix()+900))
	bak := func(ad string, bek Tur) {
		t.Helper()
		if tur, _ := s.Bak(ad); tur != bek {
			t.Errorf("%s: %d, beklenen %d", ad, tur, bek)
		}
	}
	bak("iyi.reklam.com", 0)
	bak("x.iyi.reklam.com", 0)
	bak("reklam.com", TurReklam)
	bak("zararli.org", 0)
	bak("temiz.com", TurElle)
	bak("www.temiz.com", 0)
	simdi = simdi.Add(16 * time.Minute)
	bak("zararli.org", TurReklam)
	s.UidBul = func(uint8, netip.AddrPort, netip.AddrPort) int32 { return 10123 }
	if _, dusur := s.Giden(udpKur(0, tel, dns4, 1, 53, sorgu(1, "reklam.com", 1)), 0); dusur {
		t.Fatal("muaf uygulama engellendi")
	}
	s.UidBul = func(uint8, netip.AddrPort, netip.AddrPort) int32 { return 10124 }
	if _, dusur := s.Giden(udpKur(0, tel, dns4, 1, 53, sorgu(1, "reklam.com", 1)), 0); !dusur {
		t.Fatal("öteki uygulama engellenmedi")
	}
}

func syn(hed netip.Addr, port uint16) []byte {
	g := make([]byte, 20)
	binary.BigEndian.PutUint16(g, 41000)
	binary.BigEndian.PutUint16(g[2:], port)
	binary.BigEndian.PutUint32(g[4:], 1000)
	g[12], g[13] = 5<<4, 2
	return ipKur(0, tel, hed, protoTCP, g, 16)
}

func TestSifreliDnsAtlatma(t *testing.T) {
	s := kur(t, map[Tur]string{TurAtlatma: "dns.google"})
	s.KendiUid.Store(10050)
	uid := int32(10200)
	s.UidBul = func(uint8, netip.AddrPort, netip.AddrPort) int32 { return uid }
	c, dusur := s.Giden(syn(dns4, 853), 0)
	if !dusur || c == nil {
		t.Fatal("DoT geçti")
	}
	p := saglam(t, c)
	if g := p.ham[p.ipBoy:]; g[13] != 4|16 || binary.BigEndian.Uint32(g[8:]) != 1001 || p.hedP != 41000 {
		t.Fatal("RST yanlış")
	}
	if _, d := s.Giden(syn(dns4, 443), 0); !d {
		t.Fatal("DoH geçti")
	}
	if c, d := s.Giden(udpKur(0, tel, dns4, 1, 443, []byte{1}), 0); !d || c != nil {
		t.Fatal("DoH3 geçti")
	}
	if _, d := s.Giden(syn(netip.MustParseAddr("93.184.216.34"), 443), 0); d {
		t.Fatal("sıradan HTTPS kesildi")
	}
	uid = 10050
	if _, d := s.Giden(syn(dns4, 443), 0); d {
		t.Fatal("kendi doğrulama isteğimiz kesildi")
	}
	uid = 10200
	s.DotEngel.Store(false)
	if _, d := s.Giden(syn(dns4, 853), 0); d {
		t.Fatal("kapalıyken DoT kesildi")
	}
	if tur, _ := s.Bak("dns.google"); tur != 0 {
		t.Fatal("kapalıyken DoH adı kesildi")
	}
}

func TestSayacVeGun(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "reklam.com"})
	simdi := time.Date(2026, 12, 21, 20, 0, 0, 0, time.UTC)
	s.Simdi = func() time.Time { return simdi }
	s.DilimSn.Store(3 * 3600)
	y := filepath.Join(t.TempDir(), "sayac")
	s.DosyaAc(y)
	sor := func(ad string, tip uint16) { s.Giden(udpKur(0, tel, dns4, 1, 53, sorgu(1, ad, tip)), 0) }
	sor("reklam.com", 1)
	sor("reklam.com", 28) // aynı istek
	sor("temiz.com", 1)
	type durum struct {
		Sira          uint64
		Engel, Toplam int
		Onceki        []int
		EnCok         []adSayi
		Olay          []Olay
	}
	oku := func(sonra uint64) (d durum) {
		if err := json.Unmarshal([]byte(s.Durum(sonra)), &d); err != nil {
			t.Fatal(err)
		}
		return
	}
	d := oku(0)
	if d.Engel != 1 || d.Toplam != 2 || len(d.Olay) != 2 || d.EnCok[0].Ad != "reklam.com" {
		t.Fatalf("%+v", d)
	}
	if len(oku(d.Sira).Olay) != 0 {
		t.Fatal("eski olaylar yine geldi")
	}
	s.Kaydet()
	eski := s
	s = Yeni()
	s.Simdi = eski.Simdi
	s.DilimSn.Store(3 * 3600)
	s.DosyaAc(y)
	if oku(0).Engel != 1 {
		t.Fatal("sayaç diskten gelmedi")
	}
	simdi = simdi.Add(2 * time.Hour) // İstanbul'da gece yarısı geçti
	if d = oku(0); d.Engel != 0 || len(d.Onceki) != 1 || d.Onceki[0] != 1 {
		t.Fatalf("gün dönmedi: %+v", d)
	}
	for i := range 1000 {
		simdi = simdi.Add(time.Second)
		s.yaz(fmt.Sprintf("a%d.com", i), TurYok, -1, 1)
	}
	if n := len(oku(0).Olay); n != olayBoyu {
		t.Fatal("olay tamponu", n)
	}
}

type uygDurum struct {
	Engel  int
	Onceki []int
	Uyg    []uygSayi
	Olay   []Olay
}

func durumOku(t *testing.T, s *Suzgec) (d uygDurum) {
	t.Helper()
	if err := json.Unmarshal([]byte(s.Durum(0)), &d); err != nil {
		t.Fatal(err)
	}
	return
}

func TestUygulamaSayaci(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "reklam.com\nizleyici.net"})
	uid := int32(10200)
	s.UidBul = func(_ uint8, kay, _ netip.AddrPort) int32 {
		if kay.Addr() != tel {
			t.Errorf("uid yerel uçtan sorulmadı: %v", kay)
		}
		return uid
	}
	sor := func(ad string) { s.Giden(udpKur(0, tel, dns4, 1, 53, sorgu(1, ad, 1)), 0) }
	sor("a.reklam.com")
	sor("b.reklam.com")
	sor("temiz.com") // izinli istek sayılmaz
	uid = 1000
	sor("c.reklam.com")
	uid = 2000
	sor("d.reklam.com") // sistem hizmetleri birleşir
	sor("e.reklam.com")
	uid = -1
	sor("f.reklam.com") // sahibi bilinmeyen istek uygulamalara yazılmaz
	d := durumOku(t, s)
	if want := []uygSayi{{sistemUid, 3}, {10200, 2}}; d.Engel != 6 || !slices.Equal(d.Uyg, want) {
		t.Fatalf("%+v", d)
	}
	// Uid ikinci sorguda (A'dan sonra AAAA) öğrenilirse istek bir kez sayılır.
	uid = 10300
	s.Giden(udpKur(0, tel, dns4, 1, 53, sorgu(1, "f.reklam.com", 28)), 0)
	s.Giden(udpKur(0, tel, dns4, 1, 53, sorgu(1, "f.reklam.com", 65)), 0)
	if d = durumOku(t, s); d.Engel != 6 || len(d.Uyg) != 3 || d.Uyg[2] != (uygSayi{10300, 1}) {
		t.Fatalf("geç uid: %+v", d)
	}
}

func TestCnameUygulamasiniKorur(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "izleyici.net"})
	s.UidBul = func(_ uint8, kay, hed netip.AddrPort) int32 {
		if kay == netip.AddrPortFrom(tel, 4000) && hed == netip.AddrPortFrom(dns4, 53) {
			return 10400
		}
		return -1
	}
	s.Giden(udpKur(0, tel, dns4, 4000, 53, sorgu(7, "a.com", 1)), 0)
	if s.Gelen(udpKur(0, dns4, tel, 53, 4000, cnameliCevap(7, "a.com", "x.izleyici.net")), 0) == nil {
		t.Fatal("CNAME engellenmedi")
	}
	d := durumOku(t, s)
	if len(d.Olay) != 1 || d.Olay[0].Uid != 10400 || len(d.Uyg) != 1 || d.Uyg[0] != (uygSayi{10400, 1}) {
		t.Fatalf("%+v", d)
	}
}

func TestTemizleYalnizBugunuSiler(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "reklam.com"})
	simdi := time.Date(2026, 12, 28, 9, 0, 0, 0, time.UTC)
	s.Simdi = func() time.Time { return simdi }
	s.UidBul = func(uint8, netip.AddrPort, netip.AddrPort) int32 { return 10200 }
	y := filepath.Join(t.TempDir(), "sayac")
	// 2.1'in yazdığı dosya: "uyg" alanı yok.
	os.WriteFile(y, []byte(fmt.Sprintf(`{"gun":%d,"engel":4,"toplam":9,"adlar":{"x.com":4},"onceki":[30,20]}`, simdi.Unix()/86400)), 0o600)
	s.DosyaAc(y)
	s.Giden(udpKur(0, tel, dns4, 1, 53, sorgu(1, "reklam.com", 1)), 0)
	if d := durumOku(t, s); d.Engel != 5 || !slices.Equal(d.Onceki, []int{30, 20}) || len(d.Uyg) != 1 {
		t.Fatalf("eski dosya: %+v", d)
	}
	s.Temizle()
	if d := durumOku(t, s); d.Engel != 0 || len(d.Uyg) != 0 || len(d.Olay) != 0 || !slices.Equal(d.Onceki, []int{30, 20}) {
		t.Fatalf("temizle: %+v", d)
	}
	simdi = simdi.Add(24 * time.Hour)
	if d := durumOku(t, s); !slices.Equal(d.Onceki, []int{0, 30, 20}) {
		t.Fatalf("ertesi gün: %+v", d)
	}
}

func TestUygulamaSayaciSinirli(t *testing.T) {
	s := kur(t, nil)
	for i := range int32(uygBoyu + 50) {
		s.uygSay(ilkUygUid + i)
	}
	s.uygSay(ilkUygUid)
	if len(s.gun.Uyg) != uygBoyu || s.gun.Uyg[ilkUygUid] != 2 {
		t.Fatal(len(s.gun.Uyg), s.gun.Uyg[ilkUygUid])
	}
}

func TestListeHatasiEskisiniKorur(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "reklam.com"})
	if _, err := s.ListeleriYukle("1:/yok/boyle/dosya"); err == nil {
		t.Fatal("hata beklenirdi")
	}
	if tur, _ := s.Bak("reklam.com"); tur != TurReklam {
		t.Fatal("eski liste kayboldu")
	}
}

func TestTcp53VeParcaliPaket(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "reklam.com"})
	s.KuralYaz("u 10555")
	uid := int32(10200)
	s.UidBul = func(uint8, netip.AddrPort, netip.AddrPort) int32 { return uid }

	// TCP 53 engellenir (RST).
	c, dusur := s.Giden(syn(dns4, 53), 0)
	if !dusur || c == nil {
		t.Fatal("TCP 53 geçti")
	}
	p := saglam(t, c)
	if g := p.ham[p.ipBoy:]; g[13] != 4|16 || p.hedP != 41000 {
		t.Fatal("TCP 53 RST yanlış")
	}
	// Muaf uygulama TCP 53 geçebilir.
	uid = 10555
	if _, d := s.Giden(syn(dns4, 53), 0); d {
		t.Fatal("muaf uygulama TCP 53 kesildi")
	}
	uid = 10200

	// IPv4 ilk parçalanmış UDP 53 düşer; sonraki parça (offset>0) dokunulmaz.
	u := udpKur(0, tel, dns4, 42000, 53, sorgu(1, "reklam.com", 1))
	frag0 := append([]byte(nil), u...)
	binary.BigEndian.PutUint16(frag0[6:], 0x2000) // MF=1, offset=0
	if c, d := s.Giden(frag0, 0); !d || c != nil {
		t.Fatal("parçalanmış UDP 53 geçti")
	}
	frag1 := append([]byte(nil), u...)
	binary.BigEndian.PutUint16(frag1[6:], 0x0001) // offset=8
	if _, d := s.Giden(frag1, 0); d {
		t.Fatal("offset>0 parçaya dokunuldu")
	}

	// IPv6 Destination Options uzantı başlığı arkasındaki DNS sorgusu yakalanır.
	q := sorgu(2, "reklam.com", 1)
	udp := make([]byte, 8+len(q))
	binary.BigEndian.PutUint16(udp, 43000)
	binary.BigEndian.PutUint16(udp[2:], 53)
	binary.BigEndian.PutUint16(udp[4:], uint16(len(udp)))
	copy(udp[8:], q)
	ext := []byte{protoUDP, 0, 1, 4, 0, 0, 0, 0} // 8 bayt Destination Options
	ip6 := make([]byte, 40+len(ext)+len(udp))
	ip6[0], ip6[6], ip6[7] = 0x60, 60, 64
	binary.BigEndian.PutUint16(ip6[4:], uint16(len(ext)+len(udp)))
	copy(ip6[8:], tel6.AsSlice())
	copy(ip6[24:], dns6.AsSlice())
	copy(ip6[40:], ext)
	copy(ip6[40+len(ext):], udp)
	if c, d := s.Giden(ip6, 0); !d || c == nil {
		t.Fatal("IPv6 uzantı başlıklı DNS kaçtı")
	} else {
		saglam(t, c)
	}

	// IPv4-mapped IPv6 DoH adresi yakalanır.
	mapped := netip.MustParseAddr("::ffff:1.1.1.1")
	if _, d := s.Giden(udpKur(0, tel6, mapped, 44000, 443, []byte{1}), 0); !d {
		t.Fatal("IPv4-mapped IPv6 DoH3 geçti")
	}
}

func svcbCevap(id uint16, ad string, tip, prio uint16, hedef string) []byte {
	m := sorgu(id, ad, tip)
	m[2] |= 0x80
	m[7] = 1
	r := []byte{byte(prio >> 8), byte(prio)}
	r = append(r, adYaz(hedef)...)
	m = append(m, 0xc0, 12, byte(tip>>8), byte(tip), 0, 1, 0, 0, 0, 60, byte(len(r)>>8), byte(len(r)))
	return append(m, r...)
}

func TestHttpsSvcbGizleme(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "izleyici.net"})
	for _, d := range []struct {
		tip, prio uint16
	}{{tipHTTPS, 0}, {tipHTTPS, 1}, {tipSVCB, 0}} {
		m := svcbCevap(11, "site.com", d.tip, d.prio, "cdn.izleyici.net")
		yeni := s.Gelen(udpKur(0, dns4, tel, 53, 5010, m), 8)
		if yeni == nil {
			t.Fatalf("tip=%d prio=%d yakalanmadı", d.tip, d.prio)
		}
		p := saglam(t, yeni[8:])
		if p.yuk[7] != 0 {
			t.Fatalf("tip=%d boş cevap beklenirdi", d.tip)
		}
	}
	// Kök hedef (.) dokunulmaz.
	m := sorgu(12, "site.com", tipHTTPS)
	m[2] |= 0x80
	m[7] = 1
	m = append(m, 0xc0, 12, 0, tipHTTPS, 0, 1, 0, 0, 0, 60, 0, 3, 0, 1, 0)
	if s.Gelen(udpKur(0, dns4, tel, 53, 5011, m), 0) != nil {
		t.Fatal("kök SVCB/HTTPS engellendi")
	}
}

func TestBozukKuralVeAdTemizleme(t *testing.T) {
	s := kur(t, map[Tur]string{TurReklam: "reklam.com"})
	// Bozuk bitiş zamanı süresiz izne dönüşmemeli.
	s.KuralYaz("a reklam.com bozuk\na reklam.com -5")
	if tur, izinli := s.Bak("reklam.com"); tur != TurReklam || izinli {
		t.Fatalf("bozuk kural izne dönüştü: tur=%d izinli=%v", tur, izinli)
	}
	// 4 baytlık ham UTF-8 ASCII '?' olarak temizlenir; etiket içi '.' ve NUL reddedilir.
	q := []byte{0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 4, 0xf0, 0x9f, 0x94, 0xa5, 3, 'c', 'o', 'm', 0, 0, 1, 0, 1}
	sq, ok := soruOku(q, false)
	if !ok || sq.ad != "????.com" {
		t.Fatalf("ok=%v ad=%q", ok, sq.ad)
	}
	dotLabel := []byte{0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 3, 'a', '.', 'b', 3, 'c', 'o', 'm', 0, 0, 1, 0, 1}
	if _, ok := soruOku(dotLabel, false); ok {
		t.Fatal("etiket içi '.' kabul edildi")
	}
	nulLabel := []byte{0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 3, 'a', 0, 'b', 3, 'c', 'o', 'm', 0, 0, 1, 0, 1}
	if _, ok := soruOku(nulLabel, false); ok {
		t.Fatal("etiket içi NUL kabul edildi")
	}
	// Tür değişimi ve saat geri gitmesi aynı isteği yutmamalı.
	simdi := time.Unix(1_800_000_000, 0)
	s.Simdi = func() time.Time { return simdi }
	s.yaz("ayni.com", TurYok, -1, tipA)
	s.yaz("ayni.com", TurReklam, -1, tipA)
	simdi = simdi.Add(-5 * time.Second)
	s.yaz("ayni.com", TurReklam, -1, tipA)
	var d struct{ Toplam, Engel int }
	json.Unmarshal([]byte(s.Durum(0)), &d)
	if d.Toplam != 3 || d.Engel != 2 {
		t.Fatalf("sayac=%+v", d)
	}
}

func FuzzPaket(f *testing.F) {
	f.Add(udpKur(0, tel, dns4, 1, 53, sorgu(1, "reklam.com", 1)))
	f.Add(udpKur(0, dns4, tel, 53, 1, cnameliCevap(7, "a.com", "x.izleyici.net")))
	f.Add(udpKur(0, tel6, dns6, 1, 53, sorgu(1, "a.reklam.com", 28)))
	f.Add(syn(dns4, 853))
	s := Yeni()
	l, _ := ListeOku(strings.NewReader("reklam.com\nizleyici.net"), 1)
	s.listeler.Store(&[]*Liste{l})
	s.Acik.Store(true)
	s.DotEngel.Store(true)
	f.Fuzz(func(t *testing.T, b []byte) {
		s.Giden(b, 16)
		s.Gelen(b, 16)
	})
}

func BenchmarkBak(b *testing.B) {
	var m strings.Builder
	for i := range 400_000 {
		fmt.Fprintf(&m, "alan%d.example%d.com\n", i, i%977)
	}
	l, _ := ListeOku(strings.NewReader(m.String()), 1)
	s := Yeni()
	s.listeler.Store(&[]*Liste{l})
	for b.Loop() {
		s.Bak("a.b.temiz-bir-alan.com.tr")
	}
}

func BenchmarkSiradanPaket(b *testing.B) {
	s := Yeni()
	s.Acik.Store(true)
	s.DotEngel.Store(true)
	p := udpKur(0, tel, netip.MustParseAddr("93.184.216.34"), 1, 443, make([]byte, 1200))
	for b.Loop() {
		s.Giden(p, 0)
	}
}
