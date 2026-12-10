package api

import (
	"context"
	"encoding/json"
	"net/http"
	"slices"
	"sync"
	"time"

	"gzook/server/internal/relay"
	"gzook/server/internal/store"
)

const (
	// listenGrace is how long one side may be disconnected before listening ends.
	listenGrace = 30 * time.Second
	sweepEvery  = 5 * time.Second

	maxSignal = 64 << 10
)

// Reasons that only the server gives for the end of listening.
const (
	reasonLost     = "connection_lost"
	reasonReplaced = "replaced"
	reasonRemoved  = "device_removed"
	reasonStopping = "server_stopping"
)

// listening is one parent device that listens to one child device.
type listening struct {
	id, family            string
	parent, member, child string
	// lost is when a side was first seen disconnected, or zero.
	lost time.Time
}

// listens holds the current sessions. They are never stored.
type listens struct {
	mu   sync.Mutex
	byID map[string]*listening
}

func newListens() *listens { return &listens{byID: map[string]*listening{}} }

// add starts a session and returns the one it replaces: a parent device listens
// to one child device at a time. It reports false if the ID is taken.
func (l *listens) add(n *listening) (replaced *listening, fresh, ok bool) {
	l.mu.Lock()
	defer l.mu.Unlock()
	if old := l.byID[n.id]; old != nil {
		return nil, false, old.parent == n.parent && old.child == n.child
	}
	for id, old := range l.byID {
		if old.parent == n.parent {
			replaced = old
			delete(l.byID, id)
		}
	}
	l.byID[n.id] = n
	return replaced, true, true
}

// find returns a session that the device takes part in.
func (l *listens) find(id, device string) *listening {
	l.mu.Lock()
	defer l.mu.Unlock()
	if s := l.byID[id]; s != nil && (s.parent == device || s.child == device) {
		return s
	}
	return nil
}

// removeIf removes and returns the sessions that match.
func (l *listens) removeIf(match func(*listening) bool) []*listening {
	l.mu.Lock()
	defer l.mu.Unlock()
	var removed []*listening
	for id, s := range l.byID {
		if match(s) {
			removed = append(removed, s)
			delete(l.byID, id)
		}
	}
	return removed
}

type listenEvent struct {
	Event      string            `json:"event"`
	ListenID   string            `json:"listen_id,omitempty"`
	DeviceID   string            `json:"device_id,omitempty"`
	ByMemberID string            `json:"by_member_id,omitempty"`
	ByName     string            `json:"by_name,omitempty"`
	ICEServers []relay.ICEServer `json:"ice_servers,omitzero"`
	Data       json.RawMessage   `json:"data,omitempty"`
	Reason     string            `json:"reason,omitempty"`
}

func (s *Server) sendTo(family, device string, event any) {
	s.hub.send(family, event, func(to *store.Caller) bool { return to.DeviceID == device })
}

// endListening tells both sides and the other parents that sessions are over.
func (s *Server) endListening(reason string, sessions ...*listening) {
	for _, l := range sessions {
		s.hub.send(l.family, listenEvent{Event: "listen.ended", ListenID: l.id, DeviceID: l.child, Reason: reason},
			func(to *store.Caller) bool { return isParent(to) || to.DeviceID == l.child })
	}
}

// disconnect ends everything that devices without access still have open.
func (s *Server) disconnect(family string, devices ...string) {
	s.endListening(reasonRemoved, s.listens.removeIf(func(l *listening) bool {
		return slices.Contains(devices, l.parent) || slices.Contains(devices, l.child)
	})...)
	s.hub.kick(family, devices...)
}

// sweepListens ends sessions with a side that has been disconnected for too
// long.
func (s *Server) sweepListens(now time.Time) {
	s.endListening(reasonLost, s.listens.removeIf(func(l *listening) bool {
		if s.hub.connected(l.family, l.parent) && s.hub.connected(l.family, l.child) {
			l.lost = time.Time{}
			return false
		}
		if l.lost.IsZero() {
			l.lost = now
		}
		return now.Sub(l.lost) >= listenGrace
	})...)
}

func (s *Server) sweepLoop() {
	ticker := time.NewTicker(sweepEvery)
	defer ticker.Stop()
	for {
		select {
		case <-s.stopped:
			return
		case now := <-ticker.C:
			s.sweepListens(now)
		}
	}
}

func (s *Server) iceServers(family string) []relay.ICEServer {
	if s.cfg.Relay == nil {
		return []relay.ICEServer{}
	}
	return s.cfg.Relay.Servers(family)
}

func (s *Server) listenStart(ctx context.Context, c *store.Caller, p struct {
	ListenID string `json:"listen_id"`
	DeviceID string `json:"device_id"`
}) (any, error) {
	if !clientID.MatchString(p.ListenID) {
		return nil, invalid("listen_id must have 16 to 64 letters, digits, dashes or underscores")
	}
	if err := s.store.CheckChild(ctx, c.FamilyID, p.DeviceID); err != nil {
		return nil, err
	}
	if !s.hub.connected(c.FamilyID, c.DeviceID) {
		return nil, invalid("Open the WebSocket before listening")
	}
	if !s.hub.connected(c.FamilyID, p.DeviceID) {
		return nil, &apiError{status: http.StatusConflict, Code: "device_offline", Message: "The device isn't connected"}
	}
	replaced, fresh, ok := s.listens.add(&listening{id: p.ListenID, family: c.FamilyID,
		parent: c.DeviceID, member: c.MemberID, child: p.DeviceID})
	if !ok {
		return nil, invalid("listen_id is already used")
	}
	if replaced != nil {
		s.endListening(reasonReplaced, replaced)
	}
	servers := s.iceServers(c.FamilyID)
	if fresh {
		by, device := s.names(ctx, c.FamilyID, c.MemberID, p.DeviceID)
		s.sendTo(c.FamilyID, p.DeviceID, listenEvent{Event: "listen.requested", ListenID: p.ListenID,
			ByMemberID: c.MemberID, ByName: by, ICEServers: servers})
		s.hub.send(c.FamilyID, listenEvent{Event: "listen.started", DeviceID: p.DeviceID, ByMemberID: c.MemberID},
			func(to *store.Caller) bool { return isParent(to) && to.MemberID != c.MemberID })
		s.push(ctx, c.FamilyID, pushMessage{Event: "listen.started", ByName: by, DeviceName: device, DeviceID: p.DeviceID},
			func(sub store.Subscription) bool { return sub.MemberID != c.MemberID })
	}
	return map[string]any{"ice_servers": servers}, nil
}

func (s *Server) listenSignal(ctx context.Context, c *store.Caller, p struct {
	ListenID string          `json:"listen_id"`
	Data     json.RawMessage `json:"data"`
}) (any, error) {
	if len(p.Data) == 0 || len(p.Data) > maxSignal {
		return nil, invalid("data must have 1 byte to 64 KB")
	}
	l := s.listens.find(p.ListenID, c.DeviceID)
	if l == nil {
		return nil, store.ErrNotFound
	}
	other := l.parent
	if c.DeviceID == l.parent {
		other = l.child
	}
	s.sendTo(c.FamilyID, other, listenEvent{Event: "listen.signal", ListenID: l.id, Data: p.Data})
	return empty{}, nil
}

func (s *Server) listenCheck(ctx context.Context, c *store.Caller, p struct {
	ListenID string `json:"listen_id"`
}) (any, error) {
	if s.listens.find(p.ListenID, c.DeviceID) == nil {
		return nil, store.ErrNotFound
	}
	return empty{}, nil
}

// listenStop also succeeds if the session is already over.
func (s *Server) listenStop(ctx context.Context, c *store.Caller, p struct {
	ListenID string `json:"listen_id"`
	Reason   string `json:"reason"`
}) (any, error) {
	if !slices.Contains([]string{"stopped", "mic_unavailable", reasonLost}, p.Reason) {
		return nil, invalid("reason must be stopped, mic_unavailable or connection_lost")
	}
	s.endListening(p.Reason, s.listens.removeIf(func(l *listening) bool {
		return l.id == p.ListenID && (l.parent == c.DeviceID || l.child == c.DeviceID)
	})...)
	return empty{}, nil
}
