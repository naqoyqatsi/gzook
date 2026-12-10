package api

import (
	"net"
	"net/http"
	"net/netip"
	"strings"
	"sync"
	"time"

	"golang.org/x/time/rate"
)

// Each address may make 30 public calls at once and one more every 2 seconds.
const (
	publicRate  = rate.Limit(0.5)
	publicBurst = 30
)

// limiter limits public calls per client address.
type limiter struct {
	mu      sync.Mutex
	clients map[string]*client
	swept   time.Time
}

type client struct {
	*rate.Limiter
	seen time.Time
}

func newLimiter() *limiter { return &limiter{clients: map[string]*client{}, swept: time.Now()} }

func (l *limiter) allow(addr string) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	now := time.Now()
	// After 5 minutes without calls a client's allowance is full again, so it
	// can be forgotten.
	if now.Sub(l.swept) > time.Minute {
		for a, c := range l.clients {
			if now.Sub(c.seen) > 5*time.Minute {
				delete(l.clients, a)
			}
		}
		l.swept = now
	}
	c := l.clients[addr]
	if c == nil {
		c = &client{Limiter: rate.NewLimiter(publicRate, publicBurst)}
		l.clients[addr] = c
	}
	c.seen = now
	return c.Allow()
}

// clientAddr returns the client's IPv4 address or IPv6 /64 network. Behind a
// trusted proxy it uses the last X-Forwarded-For entry, which the proxy adds.
func clientAddr(r *http.Request, trustProxy bool) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	if values := r.Header.Values("X-Forwarded-For"); trustProxy && len(values) > 0 {
		parts := strings.Split(values[len(values)-1], ",")
		host = strings.TrimSpace(parts[len(parts)-1])
	}
	ip, err := netip.ParseAddr(host)
	if err != nil {
		return host
	}
	ip = ip.Unmap().WithZone("")
	if ip.Is6() {
		network, _ := ip.Prefix(64)
		return network.String()
	}
	return ip.String()
}
