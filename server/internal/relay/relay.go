// Package relay runs the STUN and TURN server that listening uses when two
// devices can't connect directly.
package relay

import (
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha1"
	"encoding/base64"
	"errors"
	"net"
	"net/netip"
	"strconv"
	"strings"
	"time"

	"github.com/pion/logging"
	"github.com/pion/turn/v5"

	"gzook/server/internal/netcheck"
)

// CredentialTTL is how long TURN credentials work.
const CredentialTTL = 24 * time.Hour

const realm = "gzook"

type Config struct {
	// Listen is the address for STUN and TURN, over UDP and TCP.
	Listen string
	// Host is the name or address that devices use to reach the relay.
	Host string
	// IP is the public IPv4 address of this machine.
	IP netip.Addr
	// MinPort and MaxPort limit the UDP ports for relayed audio.
	MinPort, MaxPort uint16
}

// ICEServer has the form that WebRTC expects.
type ICEServer struct {
	URLs       []string `json:"urls"`
	Username   string   `json:"username,omitempty"`
	Credential string   `json:"credential,omitempty"`
}

type Relay struct {
	server *turn.Server
	secret []byte
	host   string
}

// Start runs the relay. It calls count with the size of each relayed packet and
// the family it belongs to.
func Start(cfg Config, count func(family string, bytes int)) (*Relay, error) {
	if !cfg.IP.Is4() {
		return nil, errors.New("the relay needs an IPv4 address")
	}
	if cfg.MinPort == 0 || cfg.MaxPort < cfg.MinPort {
		return nil, errors.New("the relay's port range is invalid")
	}
	udp, err := net.ListenPacket("udp4", cfg.Listen)
	if err != nil {
		return nil, err
	}
	// With port 0, TCP uses the port that UDP got.
	tcp, err := net.Listen("tcp4", udp.LocalAddr().String())
	if err != nil {
		udp.Close()
		return nil, err
	}
	_, port, _ := net.SplitHostPort(udp.LocalAddr().String())

	r := &Relay{secret: make([]byte, 32), host: net.JoinHostPort(cfg.Host, port)}
	rand.Read(r.secret)
	addresses := func() turn.RelayAddressGenerator {
		return &counting{&turn.RelayAddressGeneratorPortRange{
			RelayAddress: cfg.IP.AsSlice(), Address: "0.0.0.0",
			MinPort: cfg.MinPort, MaxPort: cfg.MaxPort, MaxRetries: 100,
		}, count}
	}
	// Only public addresses and the relay itself may be reached, so the relay
	// can't be used to get into the operator's network.
	allowed := func(_ net.Addr, peer net.IP) bool {
		ip, ok := netip.AddrFromSlice(peer)
		return ok && (ip.Unmap() == cfg.IP || netcheck.Public(ip))
	}
	logs := logging.NewDefaultLoggerFactory()
	logs.DefaultLogLevel = logging.LogLevelDisabled
	r.server, err = turn.NewServer(turn.ServerConfig{
		Realm:             realm,
		AuthHandler:       r.authenticate,
		LoggerFactory:     logs,
		PacketConnConfigs: []turn.PacketConnConfig{{PacketConn: udp, RelayAddressGenerator: addresses(), PermissionHandler: allowed}},
		ListenerConfigs:   []turn.ListenerConfig{{Listener: tcp, RelayAddressGenerator: addresses(), PermissionHandler: allowed}},
	})
	if err != nil {
		udp.Close()
		tcp.Close()
		return nil, err
	}
	return r, nil
}

func (r *Relay) Close() error { return r.server.Close() }

// Servers returns the addresses of the relay with credentials for a family.
func (r *Relay) Servers(family string) []ICEServer {
	user := strconv.FormatInt(time.Now().Add(CredentialTTL).Unix(), 10) + ":" + family
	return []ICEServer{
		{URLs: []string{"stun:" + r.host}},
		{URLs: []string{"turn:" + r.host + "?transport=udp", "turn:" + r.host + "?transport=tcp"},
			Username: user, Credential: r.password(user)},
	}
}

// password is derived from the user name, so the relay doesn't have to remember
// the credentials it gave out.
func (r *Relay) password(user string) string {
	mac := hmac.New(sha1.New, r.secret)
	mac.Write([]byte(user))
	return base64.StdEncoding.EncodeToString(mac.Sum(nil))
}

// authenticate returns the family as the user ID. The user name has the form
// "expiry:family".
func (r *Relay) authenticate(a *turn.RequestAttributes) (string, []byte, bool) {
	expiry, family, _ := strings.Cut(a.Username, ":")
	t, err := strconv.ParseInt(expiry, 10, 64)
	if err != nil || t < time.Now().Unix() {
		return "", nil, false
	}
	return family, turn.GenerateAuthKey(a.Username, a.Realm, r.password(a.Username)), true
}

// counting wraps the relay sockets to count what passes through them.
type counting struct {
	turn.RelayAddressGenerator
	count func(family string, bytes int)
}

func (c *counting) AllocatePacketConn(cfg turn.AllocateListenerConfig) (net.PacketConn, net.Addr, error) {
	conn, addr, err := c.RelayAddressGenerator.AllocatePacketConn(cfg)
	if err != nil {
		return nil, nil, err
	}
	return &countedConn{conn, func(n int) { c.count(cfg.UserID, n) }}, addr, nil
}

// AllocateListener refuses TCP relaying, which audio doesn't need.
func (c *counting) AllocateListener(turn.AllocateListenerConfig) (net.Listener, net.Addr, error) {
	return nil, nil, errors.New("TCP relaying is off")
}

func (c *counting) AllocateConn(turn.AllocateConnConfig) (net.Conn, error) {
	return nil, errors.New("TCP relaying is off")
}

type countedConn struct {
	net.PacketConn
	count func(int)
}

func (c *countedConn) ReadFrom(p []byte) (int, net.Addr, error) {
	n, addr, err := c.PacketConn.ReadFrom(p)
	c.count(n)
	return n, addr, err
}

func (c *countedConn) WriteTo(p []byte, addr net.Addr) (int, error) {
	n, err := c.PacketConn.WriteTo(p, addr)
	c.count(n)
	return n, err
}
