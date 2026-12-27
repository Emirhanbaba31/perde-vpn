package device

import (
	"encoding/hex"
	"net"
	"net/netip"
	"sync"
	"testing"
	"time"

	"github.com/amnezia-vpn/amneziawg-go/conn"
	"github.com/amnezia-vpn/amneziawg-go/tun/tuntest"
)

// takilanBind, gönderimi soket kapanana kadar bekletir: dolu gönderim tamponunun yaptığı budur.
type takilanBind struct {
	conn.Bind
	mu         sync.Mutex
	kapan      chan struct{}
	gonderiyor chan struct{}
	bir        sync.Once
}

func (b *takilanBind) Open(port uint16) ([]conn.ReceiveFunc, uint16, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	k := make(chan struct{})
	b.kapan = k
	return []conn.ReceiveFunc{func([][]byte, []int, []conn.Endpoint) (int, error) {
		<-k
		return 0, net.ErrClosed
	}}, port, nil
}

func (b *takilanBind) Close() error {
	b.mu.Lock()
	defer b.mu.Unlock()
	if b.kapan != nil {
		close(b.kapan)
		b.kapan = nil
	}
	return nil
}

func (b *takilanBind) SetMark(uint32) error { return nil }
func (b *takilanBind) BatchSize() int       { return 1 }

func (b *takilanBind) Send([][]byte, conn.Endpoint) error {
	b.mu.Lock()
	k := b.kapan
	b.mu.Unlock()
	b.bir.Do(func() { close(b.gonderiyor) })
	if k != nil {
		<-k
	}
	return net.ErrClosed
}

// Gönderim takılıyken cihaz yine de kapanmalı; yoksa "Bağlantıyı kes" sonsuza dek bekler.
func TestGonderimTakiliykenKapanir(t *testing.T) {
	bind := &takilanBind{Bind: conn.NewStdNetBind(), gonderiyor: make(chan struct{})}
	tunel := tuntest.NewChannelTUN()
	d := NewDevice(tunel.TUN(), bind, NewLogger(LogLevelSilent, ""), false, func(StatusCode) {})
	var ozel, karsi NoisePrivateKey
	ozel[0], ozel[31], karsi[0], karsi[31] = 8, 64, 16, 64
	acik := karsi.publicKey()
	if err := d.IpcSet("private_key=" + hex.EncodeToString(ozel[:]) + "\npublic_key=" + hex.EncodeToString(acik[:]) +
		"\nendpoint=127.0.0.1:9\nallowed_ip=0.0.0.0/0\n"); err != nil {
		t.Fatal(err)
	}
	if err := d.Up(); err != nil {
		t.Fatal(err)
	}
	go func() {
		tunel.Outbound <- tuntest.Ping(netip.MustParseAddr("1.1.1.1"), netip.MustParseAddr("172.16.0.2"))
	}()
	select {
	case <-bind.gonderiyor:
	case <-time.After(5 * time.Second):
		t.Fatal("gönderim başlamadı")
	}
	bitti := make(chan struct{})
	go func() { d.Close(); close(bitti) }()
	select {
	case <-bitti:
	case <-time.After(5 * time.Second):
		t.Fatal("KAPANIS TAKILDI")
	}
}
