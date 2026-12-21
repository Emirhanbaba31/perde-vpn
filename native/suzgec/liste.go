// Package suzgec, tünelden geçen DNS trafiğini cihaz üzerinde süzer.
package suzgec

import (
	"bufio"
	"io"
	"slices"
	"strings"
)

// Tür, bir alan adının hangi listeden geldiğini söyler.
type Tur = uint8

const (
	TurYok      Tur = 0
	TurReklam   Tur = 1 // reklam ve izleyici
	TurZararli  Tur = 2
	TurTelemetri Tur = 3 // üretici telemetrisi
	TurAtlatma  Tur = 4 // şifreli DNS sunucuları
	TurElle     Tur = 5 // kullanıcının engellediği
)

// Liste, alan adlarını 64 bitlik özet olarak sıralı tutar: ad başına 8 bayt,
// GC'nin tarayacağı işaretçi yok.
type Liste struct {
	Tur    Tur
	ozet   []uint64
}

func ozetle(s string) uint64 {
	h := uint64(14695981039346656037)
	for i := 0; i < len(s); i++ {
		h ^= uint64(s[i])
		h *= 1099511628211
	}
	// FNV'nin zayıf üst bitlerini karıştır.
	h ^= h >> 32
	h *= 0xd6e8feb86659fd93
	h ^= h >> 32
	return h
}

// adOku; "alan.com", "*.alan.com", "0.0.0.0 alan.com" ve "||alan.com^" satırlarını tanır.
func adOku(satir string) string {
	if i := strings.IndexByte(satir, '#'); i >= 0 {
		satir = satir[:i]
	}
	satir = strings.TrimSpace(satir)
	if satir == "" || satir[0] == '!' || satir[0] == '[' || satir[0] == '@' {
		return ""
	}
	if f := strings.Fields(satir); len(f) > 1 {
		if f[0] != "0.0.0.0" && f[0] != "127.0.0.1" {
			return ""
		}
		satir = f[1]
	}
	satir = strings.TrimSuffix(strings.TrimPrefix(satir, "||"), "^")
	return Duzelt(satir)
}

// Duzelt, adı küçük harfe çevirir ve geçersizse boş döner.
func Duzelt(ad string) string {
	ad = strings.ToLower(strings.Trim(strings.TrimPrefix(strings.TrimSpace(ad), "*."), "."))
	if len(ad) > 253 || !strings.Contains(ad, ".") {
		return ""
	}
	harf := false
	for i := 0; i < len(ad); i++ {
		c := ad[i]
		switch {
		case c >= 'a' && c <= 'z':
			harf = true
		case c >= '0' && c <= '9', c == '-', c == '.', c == '_':
		default:
			return ""
		}
	}
	if !harf { // IP adresi
		return ""
	}
	return ad
}

// ListeOku satır satır okur; bozuk satırları atlar.
func ListeOku(r io.Reader, tur Tur) (*Liste, error) {
	l := &Liste{Tur: tur}
	sc := bufio.NewScanner(r)
	sc.Buffer(make([]byte, 64*1024), 1024*1024)
	for sc.Scan() {
		if ad := adOku(sc.Text()); ad != "" {
			l.ozet = append(l.ozet, ozetle(ad))
		}
	}
	if err := sc.Err(); err != nil {
		return nil, err
	}
	slices.Sort(l.ozet)
	l.ozet = slices.Clip(slices.Compact(l.ozet))
	return l, nil
}

func (l *Liste) Adet() int { return len(l.ozet) }

// ustler, adın kendisini ve üst alanlarını (en az iki parçalı) özetleyip gezer.
func ustler(ad string, f func(ust string) bool) {
	for {
		i := strings.IndexByte(ad, '.')
		if i < 0 {
			return
		}
		if f(ad) {
			return
		}
		ad = ad[i+1:]
	}
}

// Icerir, ad ya da üst alanlarından biri listede mi diye bakar.
func (l *Liste) Icerir(ad string) bool {
	bulundu := false
	ustler(ad, func(u string) bool {
		_, bulundu = slices.BinarySearch(l.ozet, ozetle(u))
		return bulundu
	})
	return bulundu
}
