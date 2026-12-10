package relay

import (
	"net"
	"net/netip"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/pion/turn/v5"
)

func start(t *testing.T) (*Relay, *atomic.Int64) {
	t.Helper()
	var total atomic.Int64
	r, err := Start(Config{Listen: "127.0.0.1:0", Host: "127.0.0.1", IP: netip.MustParseAddr("127.0.0.1"),
		MinPort: 42000, MaxPort: 42999}, func(family string, n int) {
		if family != "fam" {
			t.Errorf("counted for family %q", family)
		}
		total.Add(int64(n))
	})
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { r.Close() })
	return r, &total
}

// allocate returns a relayed socket, or an error if the relay refuses.
func allocate(t *testing.T, r *Relay, network, user, password string) (net.PacketConn, *turn.Client, error) {
	t.Helper()
	var conn net.PacketConn
	var err error
	if network == "tcp" {
		c, e := net.Dial("tcp4", r.host)
		if e != nil {
			t.Fatal(e)
		}
		conn = turn.NewSTUNConn(c)
	} else if conn, err = net.ListenPacket("udp4", "127.0.0.1:0"); err != nil {
		t.Fatal(err)
	}
	client, err := turn.NewClient(&turn.ClientConfig{STUNServerAddr: r.host, TURNServerAddr: r.host,
		Conn: conn, Username: user, Password: password, Realm: realm})
	if err != nil {
		t.Fatal(err)
	}
	if err := client.Listen(); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { client.Close(); conn.Close() })
	relayed, err := client.Allocate()
	return relayed, client, err
}

func TestRelay(t *testing.T) {
	r, total := start(t)
	login := r.Servers("fam")[1]
	a, _, err := allocate(t, r, "udp", login.Username, login.Credential)
	if err != nil {
		t.Fatal(err)
	}
	b, _, err := allocate(t, r, "tcp", login.Username, login.Credential)
	if err != nil {
		t.Fatal(err)
	}
	// The first packet each way opens the permission for the other side.
	if _, err := b.WriteTo([]byte("open"), a.LocalAddr()); err != nil {
		t.Fatal(err)
	}
	buf := make([]byte, 100)
	a.SetReadDeadline(time.Now().Add(5 * time.Second))
	b.SetReadDeadline(time.Now().Add(5 * time.Second))
	if _, err := a.WriteTo([]byte("sound"), b.LocalAddr()); err != nil {
		t.Fatal(err)
	}
	n, _, err := b.ReadFrom(buf)
	if err != nil || string(buf[:n]) != "sound" {
		t.Fatalf("got %q, %v", buf[:n], err)
	}
	if total.Load() < 2*int64(len("sound")) {
		t.Fatalf("counted %d bytes", total.Load())
	}

	// Addresses in the operator's network are refused.
	private := &net.UDPAddr{IP: net.IPv4(192, 168, 1, 1), Port: 53}
	if _, err := a.WriteTo([]byte("x"), private); err == nil {
		t.Fatal("the relay allowed a private address")
	}
}

func TestCredentials(t *testing.T) {
	r, _ := start(t)
	login := r.Servers("fam")[1]
	_, family, _ := strings.Cut(login.Username, ":")
	expired := "1000:" + family
	for _, c := range [][2]string{
		{login.Username, "wrong"},
		{login.Username + "x", login.Credential},
		{expired, r.password(expired)},
	} {
		if _, _, err := allocate(t, r, "udp", c[0], c[1]); err == nil {
			t.Errorf("user %q was accepted", c[0])
		}
	}
}
