package conn

import (
	"os"
	"testing"
	"time"
)

// Paketleri tutan bir ağ kartında (KADIFE_TIKALI_UC, derle.sh kurar) gönderim tamponu dolar.
// Gönderim yine de dönmeli; yoksa rota değişimi ve kapanış göndericiyi sonsuza dek bekler.
func TestTikaliAgdaGonderimDoner(t *testing.T) {
	uc := os.Getenv("KADIFE_TIKALI_UC")
	if uc == "" {
		t.Skip("tıkalı ağ kartı yok")
	}
	b := NewStdNetBind()
	if _, _, err := b.Open(0); err != nil {
		t.Fatal(err)
	}
	ep, err := b.ParseEndpoint(uc)
	if err != nil {
		t.Fatal(err)
	}
	paket, sonuc := make([]byte, 1200), make(chan error)
	go func() {
		for {
			sonuc <- b.Send([][]byte{paket}, ep)
		}
	}()
	zamanAsimi := 0
	for i := 0; i < 200000 && zamanAsimi < 3; i++ {
		select {
		case err := <-sonuc:
			if err != nil {
				if !os.IsTimeout(err) {
					t.Fatalf("beklenmeyen hata: %v", err)
				}
				zamanAsimi++
			}
		case <-time.After(6 * time.Second):
			t.Fatalf("GONDERIM TAKILDI (%d paketten sonra)", i)
		}
	}
	if zamanAsimi < 3 {
		t.Fatal("tampon hiç dolmadı, deneme geçersiz")
	}
	b.Close()
}
