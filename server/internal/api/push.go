package api

import (
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"errors"
	"log/slog"
	"net"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"

	"gzook/server/internal/netcheck"
	"gzook/server/internal/store"
	"gzook/server/internal/webpush"
)

const (
	pushTTL     = 24 * time.Hour
	pushTimeout = 15 * time.Second
	pushWorkers = 8
	pushQueue   = 1000

	// Longest title and text in a push. The whole push must fit in 4 KB.
	pushTitle = 100
	pushText  = 300
)

// pushMessage is an event with the names that a parent device needs to show it
// without asking the server.
type pushMessage struct {
	Event      string   `json:"event"`
	ByName     string   `json:"by_name,omitempty"`
	MemberName string   `json:"member_name,omitempty"`
	DeviceName string   `json:"device_name,omitempty"`
	DeviceID   string   `json:"device_id,omitempty"`
	Change     string   `json:"change,omitempty"`
	Parts      []string `json:"parts,omitempty"`
	Package    string   `json:"package,omitempty"`
	Title      string   `json:"title,omitempty"`
	Text       string   `json:"text,omitempty"`
	Count      int64    `json:"count,omitempty"`
	RequestID  string   `json:"request_id,omitempty"`
	Kind       string   `json:"kind,omitempty"`
	Minutes    int64    `json:"minutes,omitempty"`
	Note       string   `json:"note,omitempty"`
}

type pushJob struct {
	to      store.Subscription
	message []byte
}

// pusher sends pushes in the background.
type pusher struct {
	store  *store.Store
	sender webpush.Sender
	jobs   chan pushJob
	done   chan struct{}
	stop   sync.Once
	wg     sync.WaitGroup
}

// newPushClient refuses internal addresses, because parents choose the address
// that pushes are sent to.
func newPushClient() *http.Client {
	dialer := &net.Dialer{Timeout: 10 * time.Second, Control: netcheck.DialControl}
	return &http.Client{
		Transport: &http.Transport{DialContext: dialer.DialContext, ForceAttemptHTTP2: true, IdleConnTimeout: time.Minute},
		CheckRedirect: func(*http.Request, []*http.Request) error {
			return http.ErrUseLastResponse
		},
	}
}

func newPusher(st *store.Store, contact string, client *http.Client) (*pusher, error) {
	der, err := st.ServerKey(context.Background(), "web_push", func() ([]byte, error) {
		key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
		if err != nil {
			return nil, err
		}
		return x509.MarshalPKCS8PrivateKey(key)
	})
	if err != nil {
		return nil, err
	}
	parsed, err := x509.ParsePKCS8PrivateKey(der)
	if err != nil {
		return nil, err
	}
	key, ok := parsed.(*ecdsa.PrivateKey)
	if !ok {
		return nil, errors.New("the stored Web Push key has the wrong type")
	}
	p := &pusher{store: st, sender: webpush.Sender{Key: key, Contact: contact, Client: client},
		jobs: make(chan pushJob, pushQueue), done: make(chan struct{})}
	for range pushWorkers {
		p.wg.Go(p.work)
	}
	return p, nil
}

func (p *pusher) work() {
	for {
		select {
		case <-p.done:
			return
		case job := <-p.jobs:
			p.deliver(job)
		}
	}
}

func (p *pusher) deliver(job pushJob) {
	ctx, cancel := context.WithTimeout(context.Background(), pushTimeout)
	defer cancel()
	err := p.sender.Send(ctx, webpush.Subscription{Endpoint: job.to.Endpoint, P256dh: job.to.P256dh, Auth: job.to.Auth}, job.message, pushTTL)
	if errors.Is(err, webpush.ErrGone) {
		err = p.store.Unsubscribe(ctx, job.to.DeviceID, job.to.Endpoint)
	}
	if err != nil {
		// The address identifies a device, so only the reason is logged.
		var wrapped *url.Error
		if errors.As(err, &wrapped) {
			err = wrapped.Err
		}
		slog.Warn("push failed", "error", err)
	}
}

// close drops the pushes that are still waiting.
func (p *pusher) close() {
	p.stop.Do(func() { close(p.done) })
	p.wg.Wait()
}

// push sends a message to the parent devices that match and have no open
// WebSocket. Errors are only logged: a push never makes a call fail.
func (s *Server) push(ctx context.Context, family string, m pushMessage, match func(store.Subscription) bool) {
	subs, err := s.store.Subscriptions(ctx, family)
	if err != nil {
		slog.Error("load push subscriptions", "error", err)
		return
	}
	s.pushTo(family, subs, m, match)
}

func (s *Server) pushTo(family string, subs []store.Subscription, m pushMessage, match func(store.Subscription) bool) {
	message, err := json.Marshal(m)
	if err != nil {
		slog.Error("encode push", "error", err)
		return
	}
	for _, sub := range subs {
		if !match(sub) || s.hub.connected(family, sub.DeviceID) {
			continue
		}
		select {
		case s.pusher.jobs <- pushJob{sub, message}:
		default:
			slog.Warn("push queue is full")
			return
		}
	}
}

func anyParent(store.Subscription) bool { return true }

// otherThan matches every device but one.
func otherThan(device string) func(store.Subscription) bool {
	return func(sub store.Subscription) bool { return sub.DeviceID != device }
}

// names looks up what a push shows. Unknown IDs give empty names.
func (s *Server) names(ctx context.Context, family, member, device string) (string, string) {
	m, d, err := s.store.Names(ctx, family, member, device)
	if err != nil {
		slog.Error("load names", "error", err)
	}
	return m, d
}

func (s *Server) pushGetKey(ctx context.Context, _ *store.Caller, _ empty) (any, error) {
	key, err := s.pusher.sender.PublicKey()
	if err != nil {
		return nil, err
	}
	return map[string]string{"public_key": key}, nil
}

func (s *Server) pushSubscribe(ctx context.Context, c *store.Caller, p struct {
	Endpoint             string `json:"endpoint"`
	P256dh               string `json:"p256dh"`
	Auth                 string `json:"auth"`
	RelayedNotifications bool   `json:"relayed_notifications"`
}) (any, error) {
	u, err := url.Parse(p.Endpoint)
	if err != nil || u.Scheme != "https" || u.Host == "" || u.User != nil || len(p.Endpoint) > 2000 {
		return nil, invalid("endpoint must be an https address")
	}
	key, err1 := base64.RawURLEncoding.DecodeString(strings.TrimRight(p.P256dh, "="))
	auth, err2 := base64.RawURLEncoding.DecodeString(strings.TrimRight(p.Auth, "="))
	if err := errors.Join(err1, err2, webpush.Subscription{P256dh: key, Auth: auth}.Check()); err != nil {
		return nil, invalid("p256dh and auth must be the keys of a push subscription")
	}
	if err := s.store.Subscribe(ctx, store.Subscription{DeviceID: c.DeviceID, Endpoint: p.Endpoint,
		P256dh: key, Auth: auth, RelayedNotifications: p.RelayedNotifications}); err != nil {
		return nil, err
	}
	return empty{}, nil
}

func (s *Server) pushUnsubscribe(ctx context.Context, c *store.Caller, _ empty) (any, error) {
	if err := s.store.Unsubscribe(ctx, c.DeviceID, ""); err != nil {
		return nil, err
	}
	return empty{}, nil
}
