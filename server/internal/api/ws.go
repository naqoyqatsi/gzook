package api

import (
	"context"
	"encoding/json"
	"log/slog"
	"net/http"
	"strings"
	"sync"
	"time"

	"github.com/coder/websocket"
	"github.com/coder/websocket/wsjson"

	"gzook/server/internal/store"
)

const (
	// closeLoggedOut tells a device to log in again.
	closeLoggedOut = websocket.StatusCode(4401)

	authTimeout  = 10 * time.Second
	writeTimeout = 10 * time.Second
	queueSize    = 64
)

// hub knows the connected devices of each family.
type hub struct {
	mu       sync.Mutex
	families map[string]map[*conn]struct{}
	closed   bool
	active   sync.WaitGroup
}

// conn is one WebSocket. Closing done ends it with the code in reason.
type conn struct {
	caller *store.Caller
	queue  chan []byte
	done   chan struct{}
	once   sync.Once
	reason websocket.StatusCode
}

func (c *conn) end(reason websocket.StatusCode) {
	c.once.Do(func() {
		c.reason = reason
		close(c.done)
	})
}

func newHub() *hub { return &hub{families: map[string]map[*conn]struct{}{}} }

// add reports false if the server is stopping.
func (h *hub) add(c *conn) bool {
	h.mu.Lock()
	defer h.mu.Unlock()
	if h.closed {
		return false
	}
	h.active.Add(1)
	family := h.families[c.caller.FamilyID]
	if family == nil {
		family = map[*conn]struct{}{}
		h.families[c.caller.FamilyID] = family
	}
	family[c] = struct{}{}
	return true
}

func (h *hub) remove(c *conn) {
	defer h.active.Done()
	h.mu.Lock()
	defer h.mu.Unlock()
	delete(h.families[c.caller.FamilyID], c)
	if len(h.families[c.caller.FamilyID]) == 0 {
		delete(h.families, c.caller.FamilyID)
	}
}

func (h *hub) connected(family, device string) bool {
	h.mu.Lock()
	defer h.mu.Unlock()
	for c := range h.families[family] {
		if c.caller.DeviceID == device {
			return true
		}
	}
	return false
}

func isParent(c *store.Caller) bool { return c.Role != store.RoleChild }

// send queues an event for the family's connections that match to. A connection
// that can't keep up is closed; its device loads the current state when it
// reconnects.
func (h *hub) send(family string, event any, to func(*store.Caller) bool) {
	message, err := json.Marshal(event)
	if err != nil {
		slog.Error("encode event", "error", err)
		return
	}
	h.mu.Lock()
	defer h.mu.Unlock()
	for c := range h.families[family] {
		if !to(c.caller) {
			continue
		}
		select {
		case c.queue <- message:
		default:
			c.end(websocket.StatusTryAgainLater)
		}
	}
}

// kick disconnects devices that are no longer logged in.
func (h *hub) kick(family string, devices ...string) {
	h.mu.Lock()
	defer h.mu.Unlock()
	for c := range h.families[family] {
		for _, d := range devices {
			if c.caller.DeviceID == d {
				c.end(closeLoggedOut)
			}
		}
	}
}

func (h *hub) kickFamily(family string) {
	h.mu.Lock()
	defer h.mu.Unlock()
	for c := range h.families[family] {
		c.end(closeLoggedOut)
	}
}

// closeAll ends all connections and waits for them.
func (h *hub) closeAll() {
	h.mu.Lock()
	h.closed = true
	for _, family := range h.families {
		for c := range family {
			c.end(websocket.StatusGoingAway)
		}
	}
	h.mu.Unlock()
	h.active.Wait()
}

func (s *Server) serveWS(w http.ResponseWriter, r *http.Request) {
	if !s.limiter.allow(clientAddr(r, s.cfg.TrustProxy)) {
		http.Error(w, "too many requests", http.StatusTooManyRequests)
		return
	}
	// Browsers may connect only from the parent app's own address. A reverse proxy
	// may not pass that address on in the Host header.
	_, host, _ := strings.Cut(s.cfg.PublicURL, "://")
	ws, err := websocket.Accept(w, r, &websocket.AcceptOptions{OriginPatterns: []string{host}})
	if err != nil {
		return
	}
	defer ws.CloseNow()

	var hello struct {
		Token string `json:"token"`
	}
	authCtx, cancel := context.WithTimeout(r.Context(), authTimeout)
	err = wsjson.Read(authCtx, ws, &hello)
	cancel()
	if err != nil {
		return
	}
	caller, err := s.session(r.Context(), hello.Token)
	if err != nil {
		ws.Close(closeLoggedOut, "log in first")
		return
	}
	c := &conn{caller: caller, queue: make(chan []byte, queueSize), done: make(chan struct{})}
	if !s.hub.add(c) {
		ws.Close(websocket.StatusGoingAway, "")
		return
	}
	defer s.hub.remove(c)
	// The device may have been removed before it was added to the hub, so its
	// session is checked once more.
	if _, err := s.session(r.Context(), hello.Token); err != nil {
		ws.Close(closeLoggedOut, "log in first")
		return
	}
	s.seen(caller)
	defer s.seen(caller)
	s.writeEvents(ws, c)
}

func (s *Server) seen(c *store.Caller) {
	ctx, cancel := context.WithTimeout(context.Background(), writeTimeout)
	defer cancel()
	if err := s.store.Seen(ctx, c.DeviceID); err != nil {
		slog.Error("record last seen", "error", err)
	}
}

// writeEvents sends queued events and pings until the connection ends. Events
// queued before the end are still sent.
func (s *Server) writeEvents(ws *websocket.Conn, c *conn) {
	// CloseRead answers pings and ends ctx when the device disconnects.
	ctx := ws.CloseRead(context.Background())
	write := func(message []byte) bool {
		ctx, cancel := context.WithTimeout(ctx, writeTimeout)
		defer cancel()
		s.meter.add(c.caller.FamilyID, store.Traffic{Out: int64(len(message))})
		return ws.Write(ctx, websocket.MessageText, message) == nil
	}
	if !write([]byte(`{"event":"ready"}`)) {
		return
	}
	ping := time.NewTicker(s.cfg.PingInterval)
	defer ping.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case message := <-c.queue:
			if !write(message) {
				return
			}
		case <-ping.C:
			pingCtx, cancel := context.WithTimeout(ctx, writeTimeout)
			err := ws.Ping(pingCtx)
			cancel()
			if err != nil {
				return
			}
		case <-c.done:
			for {
				select {
				case message := <-c.queue:
					if !write(message) {
						return
					}
					continue
				default:
				}
				ws.Close(c.reason, "")
				return
			}
		}
	}
}
