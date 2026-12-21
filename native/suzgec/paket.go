package suzgec

import (
	"encoding/binary"
	"net/netip"
)

const (
	protoTCP = 6
	protoUDP = 17
)

type paket struct {
	ham        []byte
	v6         bool
	proto      uint8
	ipBoy      int // IP başlığının boyu
	kay, hed   netip.Addr
	kayP, hedP uint16
	yuk        []byte // UDP yükü ya da TCP başlığından sonrası
}

// paketOku yalnız parçalanmamış TCP/UDP paketlerini tanır; gerisi ok=false.
func paketOku(b []byte) (p paket, ok bool) {
	if len(b) < 20 {
		return
	}
	p.ham = b
	switch b[0] >> 4 {
	case 4:
		p.ipBoy = int(b[0]&15) * 4
		if p.ipBoy < 20 || binary.BigEndian.Uint16(b[6:])&0x3fff != 0 {
			return
		}
		top := int(binary.BigEndian.Uint16(b[2:]))
		if top > len(b) || top < p.ipBoy {
			return
		}
		b = b[:top]
		p.proto = b[9]
		p.kay = netip.AddrFrom4([4]byte(b[12:16]))
		p.hed = netip.AddrFrom4([4]byte(b[16:20]))
	case 6:
		if len(b) < 40 {
			return
		}
		p.v6, p.ipBoy = true, 40
		top := 40 + int(binary.BigEndian.Uint16(b[4:]))
		if top > len(b) {
			return
		}
		b = b[:top]
		p.proto = b[6] // uzantı başlıklı paketler süzülmez
		p.kay = netip.AddrFrom16([16]byte(b[8:24]))
		p.hed = netip.AddrFrom16([16]byte(b[24:40]))
	default:
		return
	}
	p.ham = b
	t := b[p.ipBoy:]
	enAz := 8
	if p.proto == protoTCP {
		enAz = 20
	} else if p.proto != protoUDP {
		return
	}
	if len(t) < enAz {
		return
	}
	p.kayP = binary.BigEndian.Uint16(t)
	p.hedP = binary.BigEndian.Uint16(t[2:])
	if p.proto == protoUDP {
		n := int(binary.BigEndian.Uint16(t[4:]))
		if n < 8 || n > len(t) {
			return
		}
		p.yuk = t[8:n]
	} else {
		n := int(t[12]>>4) * 4
		if n < 20 || n > len(t) {
			return
		}
		p.yuk = t[n:]
	}
	return p, true
}

func topla(s uint32, b []byte) uint32 {
	for ; len(b) >= 2; b = b[2:] {
		s += uint32(b[0])<<8 | uint32(b[1])
	}
	if len(b) == 1 {
		s += uint32(b[0]) << 8
	}
	return s
}

func katla(s uint32) uint16 {
	for s > 0xffff {
		s = s>>16 + s&0xffff
	}
	return ^uint16(s)
}

// ipKur; kay→hed yönünde, taşıma bölümü t olan paketi out[bas:] içine yazar.
// t'nin sağlama alanı sıfır gelmeli; saglamaYeri t içindeki konumudur.
func ipKur(bas int, kay, hed netip.Addr, proto uint8, t []byte, saglamaYeri int) []byte {
	ip := 20
	if kay.Is6() {
		ip = 40
	}
	out := make([]byte, bas+ip+len(t))
	b := out[bas:]
	k, h := kay.AsSlice(), hed.AsSlice()
	if ip == 20 {
		b[0], b[8], b[9] = 0x45, 64, proto
		binary.BigEndian.PutUint16(b[2:], uint16(len(b)))
		copy(b[12:], k)
		copy(b[16:], h)
		binary.BigEndian.PutUint16(b[10:], katla(topla(0, b[:20])))
	} else {
		b[0], b[6], b[7] = 0x60, proto, 64
		binary.BigEndian.PutUint16(b[4:], uint16(len(t)))
		copy(b[8:], k)
		copy(b[24:], h)
	}
	copy(b[ip:], t)
	s := topla(topla(uint32(proto)+uint32(len(t)), k), h)
	c := katla(topla(s, t))
	if c == 0 && proto == protoUDP {
		c = 0xffff
	}
	binary.BigEndian.PutUint16(b[ip+saglamaYeri:], c)
	return out
}

func udpKur(bas int, kay, hed netip.Addr, kayP, hedP uint16, yuk []byte) []byte {
	t := make([]byte, 8+len(yuk))
	binary.BigEndian.PutUint16(t, kayP)
	binary.BigEndian.PutUint16(t[2:], hedP)
	binary.BigEndian.PutUint16(t[4:], uint16(len(t)))
	copy(t[8:], yuk)
	return ipKur(bas, kay, hed, protoUDP, t, 6)
}

// rstKur, p'ye bağlantı reddi (RST) cevabı üretir; uygulama beklemeden vazgeçer.
func rstKur(bas int, p paket) []byte {
	g := p.ham[p.ipBoy:]
	if g[13]&4 != 0 { // RST'ye RST dönülmez
		return nil
	}
	t := make([]byte, 20)
	binary.BigEndian.PutUint16(t, p.hedP)
	binary.BigEndian.PutUint16(t[2:], p.kayP)
	t[12] = 5 << 4
	if g[13]&16 != 0 {
		copy(t[4:8], g[8:12])
		t[13] = 4
	} else {
		n := uint32(len(p.yuk)) + uint32(g[13]&1) + uint32(g[13]>>1&1)
		binary.BigEndian.PutUint32(t[8:], binary.BigEndian.Uint32(g[4:])+n)
		t[13] = 4 | 16
	}
	return ipKur(bas, p.hed, p.kay, protoTCP, t, 16)
}
