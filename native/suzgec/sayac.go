package suzgec

import (
	"cmp"
	"encoding/json"
	"os"
	"slices"
	"time"
)

func (s *Suzgec) gunNo(t time.Time) int64 { return (t.Unix() + s.DilimSn.Load()) / 86400 }

// gunuCevir, gün değiştiyse sayacı sıfırlar. mu tutulurken çağrılır.
func (s *Suzgec) gunuCevir(t time.Time) {
	g := s.gunNo(t)
	if g == s.gun.Gun {
		return
	}
	if s.gun.Gun > 0 && g > s.gun.Gun {
		o := append([]int{s.gun.Engel}, s.gun.Onceki...)
		if bos := min(int(g-s.gun.Gun)-1, 7); bos > 0 {
			o = append(make([]int, bos), o...)
		}
		s.gun.Onceki = o[:min(len(o), 7)]
	}
	s.gun = gunluk{Gun: g, Adlar: map[string]int{}, Uyg: map[int32]int{}, Onceki: s.gun.Onceki}
}

// yaz, bir sorguyu kaydeder. Aynı adın A/AAAA/HTTPS sorguları tek istek sayılır.
func (s *Suzgec) yaz(ad string, tur Tur, uid int32, _ uint16) {
	t := s.Simdi()
	ms := t.UnixMilli()
	s.mu.Lock()
	s.gunuCevir(t)
	for i := len(s.olay) - 1; i >= 0 && i >= len(s.olay)-12; i-- {
		o := &s.olay[i]
		if o.Ad == ad && o.Tur == tur && ms >= o.Zaman && ms-o.Zaman < 2000 {
			if o.Uid < 0 && uid >= 0 {
				o.Uid = uid
				if tur != TurYok {
					s.uygSay(uid)
				}
			}
			s.mu.Unlock()
			return
		}
	}
	s.gun.Toplam++
	s.ekle(ad, tur, uid, ms)
	yol, veri, ks := s.kayitHazirla(t)
	s.mu.Unlock()
	s.dosyayaYaz(yol, veri, ks)
}

// yazCevap, izinli yazılmış bir isteği CNAME yüzünden engelliye çevirir.
func (s *Suzgec) yazCevap(ad string, tur Tur, uid int32) {
	t := s.Simdi()
	s.mu.Lock()
	s.gunuCevir(t)
	for i := len(s.olay) - 1; i >= 0 && i >= len(s.olay)-60; i-- {
		if s.olay[i].Ad == ad {
			if s.olay[i].Tur != TurYok {
				s.mu.Unlock()
				return
			}
			if s.olay[i].Uid >= 0 {
				uid = s.olay[i].Uid
			}
			s.olay = slices.Delete(s.olay, i, i+1)
			break
		}
	}
	s.ekle(ad, tur, uid, t.UnixMilli())
	if s.gun.Engel > s.gun.Toplam {
		s.gun.Toplam = s.gun.Engel
	}
	yol, veri, ks := s.kayitHazirla(t)
	s.mu.Unlock()
	s.dosyayaYaz(yol, veri, ks)
}

func (s *Suzgec) ekle(ad string, tur Tur, uid int32, ms int64) {
	s.sira++
	if len(s.olay) >= olayBoyu {
		s.olay = append(s.olay[:0], s.olay[1:]...)
	}
	s.olay = append(s.olay, Olay{s.sira, ms, ad, tur, uid})
	if tur == TurYok {
		return
	}
	s.gun.Engel++
	if _, var_ := s.gun.Adlar[ad]; var_ || len(s.gun.Adlar) < enCokBoyu {
		s.gun.Adlar[ad]++
	}
	s.uygSay(uid)
}

// uygSay, engellenen isteği uygulamasına yazar; sistem hizmetleri tek satırda toplanır. mu tutulurken çağrılır.
func (s *Suzgec) uygSay(uid int32) {
	if uid < 0 {
		return
	}
	if uid < ilkUygUid {
		uid = sistemUid
	}
	if _, var_ := s.gun.Uyg[uid]; var_ || len(s.gun.Uyg) < uygBoyu {
		s.gun.Uyg[uid]++
	}
}

type uygSayi struct {
	Uid  int32 `json:"u"`
	Sayi int   `json:"n"`
}

type adSayi struct {
	Ad   string `json:"d"`
	Sayi int    `json:"n"`
}

// Durum, ekran için anlık özet: sıra numarası sonra'dan büyük olaylar dahil.
func (s *Suzgec) Durum(sonra uint64) string {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.gunuCevir(s.Simdi())
	enCok := make([]adSayi, 0, len(s.gun.Adlar))
	for a, n := range s.gun.Adlar {
		enCok = append(enCok, adSayi{a, n})
	}
	slices.SortFunc(enCok, func(a, b adSayi) int { return cmp.Or(b.Sayi-a.Sayi, cmp.Compare(a.Ad, b.Ad)) })
	uyg := make([]uygSayi, 0, len(s.gun.Uyg))
	for u, n := range s.gun.Uyg {
		uyg = append(uyg, uygSayi{u, n})
	}
	slices.SortFunc(uyg, func(a, b uygSayi) int { return cmp.Or(b.Sayi-a.Sayi, cmp.Compare(a.Uid, b.Uid)) })
	i := len(s.olay)
	for i > 0 && s.olay[i-1].Sira > sonra {
		i--
	}
	adet := 0
	for _, l := range *s.listeler.Load() {
		adet += l.Adet()
	}
	b, _ := json.Marshal(map[string]any{
		"sira": s.sira, "engel": s.gun.Engel, "toplam": s.gun.Toplam, "adet": adet,
		"onceki": append([]int{}, s.gun.Onceki...), "enCok": enCok[:min(len(enCok), 5)],
		"uyg": uyg[:min(len(uyg), 5)], "olay": append([]Olay{}, s.olay[i:]...),
	})
	return string(b)
}

// DosyaAc, günlük sayacı diskten sürdürür. Yalnız sayılar ve engellenen adlar yazılır.
func (s *Suzgec) DosyaAc(yol string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.yol == yol {
		return
	}
	s.yol = yol
	b, err := os.ReadFile(yol)
	if err != nil {
		return
	}
	var g gunluk
	if json.Unmarshal(b, &g) == nil && g.Adlar != nil && s.gun.Toplam == 0 {
		if g.Uyg == nil {
			g.Uyg = map[int32]int{}
		}
		s.gun = g
	}
}

// kayitHazirla, mu tutulurken çağrılır; dosya yazımını kilit dışına alır.
func (s *Suzgec) kayitHazirla(t time.Time) (string, []byte, uint64) {
	if t.Sub(s.kayit) < kayitArasi {
		return "", nil, 0
	}
	return s.kayitAnlik(t)
}

func (s *Suzgec) kayitAnlik(t time.Time) (string, []byte, uint64) {
	s.kayit = t
	if s.yol == "" {
		return "", nil, 0
	}
	b, err := json.Marshal(s.gun)
	if err != nil {
		return "", nil, 0
	}
	s.kayitSira++
	return s.yol, b, s.kayitSira
}

func (s *Suzgec) dosyayaYaz(yol string, b []byte, ks uint64) {
	if yol == "" || b == nil {
		return
	}
	s.kayitMu.Lock()
	defer s.kayitMu.Unlock()
	if ks <= s.yazilanSira {
		return
	}
	if os.WriteFile(yol+".yeni", b, 0o600) == nil && os.Rename(yol+".yeni", yol) == nil {
		s.yazilanSira = ks
	}
}

func (s *Suzgec) Kaydet() {
	s.mu.Lock()
	yol, veri, ks := s.kayitAnlik(s.Simdi())
	s.mu.Unlock()
	s.dosyayaYaz(yol, veri, ks)
}

// Temizle, bugünün kaydını ve olay listesini siler; önceki günlerin sayıları kalır.
func (s *Suzgec) Temizle() {
	s.mu.Lock()
	s.gunuCevir(s.Simdi())
	s.olay = nil
	s.gun = gunluk{Gun: s.gun.Gun, Adlar: map[string]int{}, Uyg: map[int32]int{}, Onceki: s.gun.Onceki}
	yol, veri, ks := s.kayitAnlik(s.Simdi())
	s.mu.Unlock()
	s.dosyayaYaz(yol, veri, ks)
}
