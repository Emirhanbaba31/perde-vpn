package vpn

/*
#include <stdlib.h>
extern int suzgecUid(int proto, const char *kay, int kayP, const char *hed, int hedP);
*/
import "C"
import (
	"net/netip"
	"runtime"
	"strings"
	"unsafe"

	"github.com/amnezia-vpn/amneziawg-android/shared"
	"github.com/amnezia-vpn/amneziawg-android/suzgec"
	"github.com/amnezia-vpn/amneziawg-go/tun"
)

var suz = func() *suzgec.Suzgec {
	s := suzgec.Yeni()
	s.UidBul = func(proto uint8, kay, hed netip.AddrPort) int32 {
		k, h := C.CString(kay.Addr().String()), C.CString(hed.Addr().String())
		defer C.free(unsafe.Pointer(k))
		defer C.free(unsafe.Pointer(h))
		return int32(C.suzgecUid(C.int(proto), k, C.int(kay.Port()), h, C.int(hed.Port())))
	}
	return s
}()

// suzCihaz, tünel cihazını sarar: giden DNS'i okurken, dönen DNS'i yazarken inceler.
type suzCihaz struct {
	tun.Device
}

const suzBas = 32 // çekirdeğin paket önünde istediği boşluk için pay

func (c suzCihaz) Read(bufs [][]byte, sizes []int, offset int) (int, error) {
	for {
		n, err := c.Device.Read(bufs, sizes, offset)
		if err != nil || !suz.Acik.Load() {
			return n, err
		}
		kalan := 0
		for i := 0; i < n; i++ {
			if sizes[i] <= 0 || offset < 0 || offset+sizes[i] > len(bufs[i]) {
				continue
			}
			cevap, dusur := suz.Giden(bufs[i][offset:offset+sizes[i]], suzBas)
			if cevap != nil {
				c.Device.Write([][]byte{cevap}, suzBas)
			}
			if dusur {
				sizes[i] = 0 // çekirdek boş paketi atlar
			} else {
				kalan++
			}
		}
		if kalan > 0 {
			return n, nil
		}
	}
}

func (c suzCihaz) Write(bufs [][]byte, offset int) (int, error) {
	var degisen [][]byte
	if suz.Acik.Load() && offset >= 0 {
		for i, b := range bufs {
			if len(b) <= offset {
				continue
			}
			if yeni := suz.Gelen(b[offset:], offset); yeni != nil {
				if degisen == nil {
					degisen = make([][]byte, len(bufs))
					copy(degisen, bufs)
				}
				degisen[i] = yeni
			}
		}
	}
	if degisen != nil {
		return c.Device.Write(degisen, offset)
	}
	return c.Device.Write(bufs, offset)
}

// C'den gelen metin çağrı bitince geçersizdir; saklanacaksa kopyalanır.

//export suzgecAyar
func suzgecAyar(acik, dotEngel, kendiUid int32, dilimSn int64) {
	suz.DotEngel.Store(dotEngel != 0)
	suz.KendiUid.Store(kendiUid)
	suz.DilimSn.Store(dilimSn)
	suz.Acik.Store(acik != 0)
}

//export suzgecListe
func suzgecListe(tanim string) int32 {
	n, err := suz.ListeleriYukle(strings.Clone(tanim))
	if err != nil {
		shared.LogError("Suzgec", "Liste yuklenemedi: %v", err)
		return -1
	}
	return int32(n)
}

//export suzgecKural
func suzgecKural(metin string) { suz.KuralYaz(strings.Clone(metin)) }

//export suzgecDosya
func suzgecDosya(yol string) { suz.DosyaAc(strings.Clone(yol)) }

//export suzgecDurum
func suzgecDurum(sonra int64) *C.char {
	if sonra < 0 {
		sonra = 0
	}
	return C.CString(suz.Durum(uint64(sonra)))
}

//export suzgecKaydet
func suzgecKaydet(temizle int32) {
	if temizle != 0 {
		suz.Temizle()
	} else {
		suz.Kaydet()
	}
}

// suzgecYol, UAPI isteğini çalışan tünele uygular: sunucu ve gizleme, arayüz kapanmadan değişir.
//
//export suzgecYol
func suzgecYol(istek string) int32 {
	metin, uygulandi := strings.Clone(istek), int32(-1)
	for _, t := range tunnelHandles {
		if err := t.device.IpcSet(metin); err != nil {
			shared.LogError("Suzgec", "Yol degismedi: %v", err)
			return -1
		}
		t.device.DisableSomeRoamingForBrokenMobileSemantics()
		uygulandi = 0
	}
	return uygulandi
}

// suzgecSoket, çalışan tünelin UDP soketini verir (surum 4 ya da 6); VpnService.protect() için. Yoksa -1.
//
//export suzgecSoket
func suzgecSoket(surum int32) int32 {
	for h := range tunnelHandles {
		if surum == 6 {
			return awgGetSocketV6(h)
		}
		return awgGetSocketV4(h)
	}
	return -1
}

// suzgecYigin, bütün işlerin o an nerede beklediğini sistem kaydına yazar (takılan kapanış teşhisi).
//
//export suzgecYigin
func suzgecYigin() {
	b := make([]byte, 1<<20)
	for _, satir := range strings.Split(string(b[:runtime.Stack(b, true)]), "\n") {
		if satir != "" {
			shared.LogError("SuzgecYigin", "%s", satir)
		}
	}
}

//export suzgecDene
func suzgecDene(ad string) int32 {
	tur, izinli := suz.Bak(suzgec.Duzelt(ad))
	if izinli {
		return -1
	}
	return int32(tur)
}
