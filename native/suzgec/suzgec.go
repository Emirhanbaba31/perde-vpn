package suzgec

import (
	"net/netip"
	"os"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

const (
	olayBoyu  = 300
	enCokBoyu = 3000
	uygBoyu   = 500
	sistemUid = 1000
	ilkUygUid = 10000 // Android'de uygulama uid'leri buradan başlar
	kayitArasi = 2 * time.Minute
)

// Olay, ekranda gösterilen tek bir DNS isteği.
type Olay struct {
	Sira  uint64 `json:"s"`
	Zaman int64  `json:"t"` // ms
	Ad    string `json:"d"`
	Tur   Tur    `json:"k"` // 0 = izin verildi
	Uid   int32  `json:"u"`
}

type gunluk struct {
	Gun     int64          `json:"gun"`
	Engel   int            `json:"engel"`
	Toplam  int            `json:"toplam"`
	Adlar   map[string]int `json:"adlar"`
	Onceki  []int          `json:"onceki"` // son 7 gün, yeniden eskiye
	Uyg     map[int32]int  `json:"uyg"`    // uid -> bugünkü engelleme; 2.1 ve öncesinin dosyasında yok
}

type kural struct {
	izin  bool
	bitis int64 // unix sn; 0 = süresiz
}

type kurallar struct {
	ad   map[string]kural
	uid  map[int32]bool
}

type Suzgec struct {
	Acik      atomic.Bool
	DotEngel  atomic.Bool // 853 ve bilinen DoH adresleri
	KendiUid  atomic.Int32
	DilimSn   atomic.Int64
	UidBul    func(proto uint8, kay, hed netip.AddrPort) int32
	Simdi     func() time.Time

	listeler atomic.Pointer[[]*Liste]
	kural    atomic.Pointer[kurallar]

	mu          sync.Mutex
	kayitMu     sync.Mutex
	kayitSira   uint64
	yazilanSira uint64
	sira        uint64
	olay    []Olay
	gun     gunluk
	yol     string
	kayit   time.Time
	muaf    map[muafAnahtar]int64
}

type muafAnahtar struct {
	port, id uint16
}

func Yeni() *Suzgec {
	s := &Suzgec{Simdi: time.Now, muaf: map[muafAnahtar]int64{}}
	s.KendiUid.Store(-1)
	s.gun.Adlar, s.gun.Uyg = map[string]int{}, map[int32]int{}
	s.listeler.Store(&[]*Liste{})
	s.kural.Store(&kurallar{ad: map[string]kural{}, uid: map[int32]bool{}})
	return s
}

// ListeleriYukle; "tür:yol" satırlarını okur, hepsi başarılıysa yenisiyle değiştirir.
// Dönen değer benzersiz olmayan toplam ad sayısıdır; hata olursa eskiler kalır.
func (s *Suzgec) ListeleriYukle(tanim string) (int, error) {
	yeni, adet := []*Liste{}, 0
	for _, satir := range strings.Split(tanim, "\n") {
		t, yol, ok := strings.Cut(satir, ":")
		if !ok {
			continue
		}
		tur, err := strconv.Atoi(t)
		if err != nil {
			return 0, err
		}
		f, err := os.Open(yol)
		if err != nil {
			return 0, err
		}
		l, err := ListeOku(f, Tur(tur))
		f.Close()
		if err != nil {
			return 0, err
		}
		adet += l.Adet()
		yeni = append(yeni, l)
	}
	s.listeler.Store(&yeni)
	return adet, nil
}

// KuralYaz; satırlar: "a ad bitis" (izin), "d ad 0" (engelle), "u uid" (süzme kapalı).
func (s *Suzgec) KuralYaz(metin string) {
	k := &kurallar{ad: map[string]kural{}, uid: map[int32]bool{}}
	for _, satir := range strings.Split(metin, "\n") {
		f := strings.Fields(satir)
		if len(f) == 2 && f[0] == "u" {
			if u, err := strconv.ParseInt(f[1], 10, 32); err == nil {
				k.uid[int32(u)] = true
			}
		} else if len(f) == 3 && (f[0] == "a" || f[0] == "d") {
			b, err := strconv.ParseInt(f[2], 10, 64)
			if err != nil || b < 0 {
				continue
			}
			if ad := Duzelt(f[1]); ad != "" {
				k.ad[ad] = kural{f[0] == "a", b}
			}
		}
	}
	s.kural.Store(k)
}

// Bak, adın türünü döner. En dar kullanıcı kuralı her listeden üstündür.
func (s *Suzgec) Bak(ad string) (tur Tur, izinli bool) {
	k, simdi := s.kural.Load(), s.Simdi().Unix()
	if len(k.ad) > 0 {
		ustler(ad, func(u string) bool {
			r, ok := k.ad[u]
			if !ok || (r.bitis != 0 && r.bitis <= simdi) {
				return false
			}
			if izinli = r.izin; !izinli {
				tur = TurElle
			}
			return true
		})
		if izinli || tur != TurYok {
			return
		}
	}
	for _, l := range *s.listeler.Load() {
		if l.Tur == TurAtlatma && !s.DotEngel.Load() {
			continue
		}
		if l.Icerir(ad) {
			return l.Tur, false
		}
	}
	return
}

// Bilinen şifreli DNS adresleri: tarayıcılar bunlara ad sormadan bağlanabiliyor.
var dohAdres = func() map[netip.Addr]bool {
	m := map[netip.Addr]bool{}
	for _, a := range strings.Fields(`1.1.1.1 1.0.0.1 1.1.1.2 1.0.0.2 1.1.1.3 1.0.0.3 8.8.8.8 8.8.4.4 9.9.9.9 149.112.112.112
 94.140.14.14 94.140.15.15 94.140.14.140 208.67.222.222 208.67.220.220 162.159.61.3 162.159.61.4 172.64.41.3 172.64.41.4 76.76.2.0 76.76.10.0
 2606:4700:4700::1111 2606:4700:4700::1001 2606:4700:4700::1112 2606:4700:4700::1002 2606:4700:4700::1113 2606:4700:4700::1003
 2001:4860:4860::8888 2001:4860:4860::8844 2620:fe::fe 2620:fe::9 2620:119:35::35 2620:119:53::53
 2803:f800:53::3 2803:f800:53::4 2a06:98c1:52::3 2a06:98c1:52::4 2a10:50c0::ad1:ff 2a10:50c0::ad2:ff 2a10:50c0::bad1:ff 2a10:50c0::bad2:ff`) {
		m[netip.MustParseAddr(a)] = true
	}
	return m
}()

// Giden, telefondan çıkan paketi inceler. dusur=true ise paket tünele girmez;
// cevap doluysa ([bas:] paketi) telefona geri yazılır.
func (s *Suzgec) Giden(b []byte, bas int) (cevap []byte, dusur bool) {
	if !s.Acik.Load() {
		return nil, false
	}
	p, ok := paketOku(b)
	if !ok {
		return nil, false
	}
	if p.hedP == 53 {
		if p.proto == protoUDP {
			if p.frag {
				if muaflar := s.kural.Load().uid; len(muaflar) > 0 && muaflar[s.uid(p)] {
					return nil, false
				}
				return nil, true
			}
			return s.dnsGiden(p, bas)
		}
		if p.proto == protoTCP {
			if muaflar := s.kural.Load().uid; len(muaflar) > 0 && muaflar[s.uid(p)] {
				return nil, false
			}
			if p.frag {
				return nil, true
			}
			return rstKur(bas, p), true
		}
	}
	if !s.DotEngel.Load() || (p.hedP != 853 && (p.hedP != 443 || !dohAdres[p.hed.Unmap()])) {
		return nil, false
	}
	u := s.uid(p)
	if (u >= 0 && (u == s.KendiUid.Load() || s.kural.Load().uid[u])) || (u < 0 && p.hedP == 443 && p.proto == protoTCP) {
		return nil, false
	}
	if p.proto == protoTCP && !p.frag {
		return rstKur(bas, p), true
	}
	return nil, true
}

func (s *Suzgec) uid(p paket) int32 {
	if s.UidBul == nil {
		return -1
	}
	return s.UidBul(p.proto, netip.AddrPortFrom(p.kay, p.kayP), netip.AddrPortFrom(p.hed, p.hedP))
}

func (s *Suzgec) dnsGiden(p paket, bas int) ([]byte, bool) {
	q, ok := soruOku(p.yuk, false)
	if !ok {
		return nil, false
	}
	tur, izinli := s.Bak(q.ad)
	id := uint16(p.yuk[0])<<8 | uint16(p.yuk[1])
	// Uygulaması muaf olan sorgu, cevabındaki CNAME yüzünden de engellenmesin.
	u := int32(-1)
	if muaflar := s.kural.Load().uid; tur != TurYok || len(muaflar) > 0 {
		u = s.uid(p)
		if muaflar[u] {
			s.muafEkle(p.kayP, id)
			return nil, false
		}
		if tur != TurYok {
			s.yaz(q.ad, tur, u, q.tip)
			return udpKur(bas, p.hed, p.kay, p.hedP, p.kayP, engelCevabi(p.yuk, q)), true
		}
	}
	if izinli {
		s.muafEkle(p.kayP, id)
	}
	s.yaz(q.ad, TurYok, u, q.tip)
	return nil, false
}

// Gelen, tünelden dönen DNS cevabında gizlenmiş (CNAME/SVCB/HTTPS) izleyici arar.
// Boş olmayan dönüş, asıl paketin yerine yazılacak pakettir.
func (s *Suzgec) Gelen(b []byte, bas int) []byte {
	if !s.Acik.Load() || len(b) < 28 {
		return nil
	}
	p, ok := paketOku(b)
	if !ok || p.frag || p.proto != protoUDP || p.kayP != 53 {
		return nil
	}
	q, ok := soruOku(p.yuk, true)
	if !ok || s.muafMi(p.hedP, uint16(p.yuk[0])<<8|uint16(p.yuk[1])) {
		return nil
	}
	tur := TurYok
	cnameler(p.yuk, q.son, func(ad string) bool {
		var izinli bool
		tur, izinli = s.Bak(ad)
		return tur != TurYok || izinli
	})
	if tur == TurYok {
		return nil
	}
	// Gelen pakette yönler ters: soruyu soran soket hedef taraftadır.
	u := int32(-1)
	if s.UidBul != nil {
		u = s.UidBul(p.proto, netip.AddrPortFrom(p.hed, p.hedP), netip.AddrPortFrom(p.kay, p.kayP))
	}
	s.yazCevap(q.ad, tur, u)
	return udpKur(bas, p.kay, p.hed, p.kayP, p.hedP, engelCevabi(p.yuk, q))
}

func (s *Suzgec) muafEkle(port, id uint16) {
	s.mu.Lock()
	defer s.mu.Unlock()
	simdi := s.Simdi().Unix()
	if len(s.muaf) > 500 {
		for k, t := range s.muaf {
			if t < simdi {
				delete(s.muaf, k)
			}
		}
	}
	if len(s.muaf) >= 4096 {
		return
	}
	s.muaf[muafAnahtar{port, id}] = simdi + 15
}

func (s *Suzgec) muafMi(port, id uint16) bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	k := muafAnahtar{port, id}
	t, ok := s.muaf[k]
	delete(s.muaf, k)
	return ok && t >= s.Simdi().Unix()
}
