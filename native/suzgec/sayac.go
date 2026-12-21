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
	s.gun = gunluk{Gun: g, Adlar: map[string]int{}, Onceki: s.gun.Onceki}
}

// yaz, bir sorguyu kaydeder. Aynı adın A/AAAA/HTTPS sorguları tek istek sayılır.
func (s *Suzgec) yaz(ad string, tur Tur, uid int32, _ uint16) {
	s.mu.Lock()
	defer s.mu.Unlock()
	t := s.Simdi()
	s.gunuCevir(t)
	ms := t.UnixMilli()
	for i := len(s.olay) - 1; i >= 0 && i >= len(s.olay)-12; i-- {
		o := &s.olay[i]
		if o.Ad == ad && ms-o.Zaman < 2000 {
			if o.Uid < 0 {
				o.Uid = uid
			}
			return
		}
	}
	s.gun.Toplam++
	s.ekle(ad, tur, uid, ms)
	s.belkiKaydet(t)
}

// yazCevap, izinli yazılmış bir isteği CNAME yüzünden engelliye çevirir.
func (s *Suzgec) yazCevap(ad string, tur Tur, _ uint16) {
	s.mu.Lock()
	defer s.mu.Unlock()
	t := s.Simdi()
	s.gunuCevir(t)
	for i := len(s.olay) - 1; i >= 0 && i >= len(s.olay)-60; i-- {
		if s.olay[i].Ad == ad {
			if s.olay[i].Tur != TurYok {
				return
			}
			s.olay = slices.Delete(s.olay, i, i+1)
			break
		}
	}
	s.ekle(ad, tur, -1, t.UnixMilli())
	s.belkiKaydet(t)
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
		"onceki": append([]int{}, s.gun.Onceki...), "enCok": enCok[:min(len(enCok), 5)], "olay": append([]Olay{}, s.olay[i:]...),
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
		s.gun = g
	}
}

func (s *Suzgec) belkiKaydet(t time.Time) {
	if t.Sub(s.kayit) >= kayitArasi {
		s.kaydet(t)
	}
}

func (s *Suzgec) kaydet(t time.Time) {
	s.kayit = t
	if s.yol == "" {
		return
	}
	if b, err := json.Marshal(s.gun); err == nil && os.WriteFile(s.yol+".yeni", b, 0o600) == nil {
		os.Rename(s.yol+".yeni", s.yol)
	}
}

func (s *Suzgec) Kaydet() {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.kaydet(s.Simdi())
}

// Temizle, bugünün kaydını ve olay listesini siler.
func (s *Suzgec) Temizle() {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.olay = nil
	s.gun = gunluk{Gun: s.gunNo(s.Simdi()), Adlar: map[string]int{}}
	s.kaydet(s.Simdi())
}
