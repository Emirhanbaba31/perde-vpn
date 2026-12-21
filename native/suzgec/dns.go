package suzgec

import "encoding/binary"

const (
	tipA     = 1
	tipCNAME = 5
	tipAAAA  = 28
	tipSVCB  = 64
	tipHTTPS = 65
	engelTTL = 10 // kısa: izin verince uygulama hemen yeniden sorsun
)

type soru struct {
	ad  string
	tip uint16
	son int // soru bölümünün bittiği yer
}

// adCoz, sıkıştırılmış olabilen DNS adını okur; sonraki konumu döner.
func adCoz(m []byte, i int) (string, int, bool) {
	var ad [254]byte
	adN, son, atlama := 0, -1, 0
	for {
		if i >= len(m) {
			return "", 0, false
		}
		n := int(m[i])
		switch {
		case n == 0:
			if son < 0 {
				son = i + 1
			}
			return string(ad[:adN]), son, true
		case n&0xc0 == 0xc0:
			if i+1 >= len(m) || atlama > 16 {
				return "", 0, false
			}
			if son < 0 {
				son = i + 2
			}
			i = (n&0x3f)<<8 | int(m[i+1])
			atlama++
		case n&0xc0 != 0:
			return "", 0, false
		default:
			if i+1+n > len(m) || adN+n+1 > len(ad) {
				return "", 0, false
			}
			if adN > 0 {
				ad[adN] = '.'
				adN++
			}
			for _, c := range m[i+1 : i+1+n] {
				if c == 0 || c == '.' {
					return "", 0, false
				}
				if c >= 'A' && c <= 'Z' {
					c += 'a' - 'A'
				} else if c < 0x20 || c >= 0x7f {
					c = '?'
				}
				ad[adN] = c
				adN++
			}
			i += 1 + n
		}
	}
}

// svcbHedef, RFC 9460 SVCB/HTTPS kaydının sıkıştırılmamış TargetName alanını çözer.
func svcbHedef(r []byte) (string, bool) {
	if len(r) < 3 {
		return "", false
	}
	var ad [254]byte
	adN, i := 0, 2 // SvcPriority atlanır
	for {
		if i >= len(r) {
			return "", false
		}
		n := int(r[i])
		if n == 0 {
			return string(ad[:adN]), adN > 0
		}
		if n&0xc0 != 0 || i+1+n > len(r) || adN+n+1 > len(ad) {
			return "", false
		}
		if adN > 0 {
			ad[adN] = '.'
			adN++
		}
		for _, c := range r[i+1 : i+1+n] {
			if c == 0 || c == '.' {
				return "", false
			}
			if c >= 'A' && c <= 'Z' {
				c += 'a' - 'A'
			} else if c < 0x20 || c >= 0x7f {
				c = '?'
			}
			ad[adN] = c
			adN++
		}
		i += 1 + n
	}
}

func soruOku(m []byte, cevap bool) (soru, bool) {
	if len(m) < 17 || (m[2]&0x80 != 0) != cevap || m[2]&0x78 != 0 || binary.BigEndian.Uint16(m[4:]) != 1 {
		return soru{}, false
	}
	ad, i, ok := adCoz(m, 12)
	if !ok || i+4 > len(m) || ad == "" {
		return soru{}, false
	}
	return soru{ad, binary.BigEndian.Uint16(m[i:]), i + 4}, true
}

// engelCevabi: A ve AAAA için boş adres (0.0.0.0, ::), diğer tipler için boş cevap.
func engelCevabi(m []byte, s soru) []byte {
	c := make([]byte, s.son, s.son+28)
	copy(c, m[:s.son])
	c[2] = 0x80 | m[2]&1
	c[3] = 0x80
	clear(c[6:12])
	boy := 0
	if s.tip == tipA {
		boy = 4
	} else if s.tip == tipAAAA {
		boy = 16
	}
	if boy > 0 {
		c[7] = 1
		c = append(c, 0xc0, 12, byte(s.tip>>8), byte(s.tip), 0, 1, 0, 0, 0, engelTTL, 0, byte(boy))
		c = append(c, make([]byte, boy)...)
	}
	return c
}

// cnameler, cevaptaki CNAME ve SVCB/HTTPS hedeflerini sırayla verir (gizlenmiş izleyiciler için).
func cnameler(m []byte, i int, f func(ad string) bool) {
	for n := binary.BigEndian.Uint16(m[6:]); n > 0; n-- {
		_, j, ok := adCoz(m, i)
		if !ok || j+10 > len(m) {
			return
		}
		boy := int(binary.BigEndian.Uint16(m[j+8:]))
		if j+10+boy > len(m) {
			return
		}
		tip := binary.BigEndian.Uint16(m[j:])
		if tip == tipCNAME {
			if ad, _, ok := adCoz(m, j+10); ok && f(ad) {
				return
			}
		} else if tip == tipSVCB || tip == tipHTTPS {
			if ad, ok := svcbHedef(m[j+10 : j+10+boy]); ok && f(ad) {
				return
			}
		}
		i = j + 10 + boy
	}
}
