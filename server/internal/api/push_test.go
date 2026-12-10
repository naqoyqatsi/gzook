package api

import (
	"context"
	"crypto/aes"
	"crypto/cipher"
	"crypto/ecdh"
	"crypto/hkdf"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"gzook/server/internal/netcheck"
)

// pushService stands in for the push service of a browser vendor. It decrypts
// what it receives with the browsers' keys.
type pushService struct {
	t    *testing.T
	web  *httptest.Server
	keys map[string]browserKeys
	got  chan obj
}

type browserKeys struct {
	private *ecdh.PrivateKey
	auth    []byte
	gone    bool
}

func newPushService(t *testing.T) *pushService {
	p := &pushService{t: t, keys: map[string]browserKeys{}, got: make(chan obj, 100)}
	p.web = httptest.NewTLSServer(http.HandlerFunc(p.receive))
	t.Cleanup(p.web.Close)
	return p
}

func (p *pushService) receive(w http.ResponseWriter, r *http.Request) {
	to := strings.TrimPrefix(r.URL.Path, "/")
	k := p.keys[to]
	if k.gone {
		p.got <- obj{"to": to, "gone": true}
		w.WriteHeader(http.StatusGone)
		return
	}
	if !strings.HasPrefix(r.Header.Get("Authorization"), "vapid t=") || r.Header.Get("TTL") == "" {
		p.t.Error("headers are missing")
	}
	body, _ := io.ReadAll(r.Body)
	salt, server, sealed := body[:16], body[21:86], body[86:]
	remote, err := ecdh.P256().NewPublicKey(server)
	if err != nil {
		p.t.Error(err)
		return
	}
	shared, _ := k.private.ECDH(remote)
	ikm, _ := hkdf.Key(sha256.New, shared, k.auth, "WebPush: info\x00"+string(k.private.PublicKey().Bytes())+string(server), 32)
	key, _ := hkdf.Key(sha256.New, ikm, salt, "Content-Encoding: aes128gcm\x00", 16)
	nonce, _ := hkdf.Key(sha256.New, ikm, salt, "Content-Encoding: nonce\x00", 12)
	block, _ := aes.NewCipher(key)
	gcm, _ := cipher.NewGCM(block)
	plain, err := gcm.Open(nil, nonce, sealed, nil)
	if err != nil {
		p.t.Error(err)
		return
	}
	var m obj
	if err := json.Unmarshal(plain[:len(plain)-1], &m); err != nil {
		p.t.Error(err)
		return
	}
	loadContract().check(p.t, "/pushes/"+m["event"].(string)+"/schema", m)
	w.WriteHeader(http.StatusCreated)
	p.got <- obj{"to": to, "message": m}
}

func (d *device) subscribe(name string, relayed, gone bool) {
	d.f.Helper()
	k := browserKeys{auth: make([]byte, 16), gone: gone}
	rand.Read(k.auth)
	k.private, _ = ecdh.P256().GenerateKey(rand.Reader)
	d.f.pushes.keys[name] = k
	b := base64.RawURLEncoding
	d.ok("push.subscribe", obj{"endpoint": d.f.pushes.web.URL + "/" + name, "p256dh": b.EncodeToString(k.private.PublicKey().Bytes()),
		"auth": b.EncodeToString(k.auth), "relayed_notifications": relayed})
}

func (p *pushService) next() obj {
	p.t.Helper()
	select {
	case m := <-p.got:
		return m
	case <-time.After(5 * time.Second):
		p.t.Fatal("no push")
		return nil
	}
}

// none checks that no push is on its way.
func (p *pushService) none() {
	p.t.Helper()
	select {
	case m := <-p.got:
		p.t.Fatalf("unexpected push %v", m)
	case <-time.After(200 * time.Millisecond):
	}
}

func TestPush(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	kim := a.enroll(a.addMember("Kim", "parent"))
	c := a.enroll(a.addMember("Sam", "child"))
	a.subscribe("alex", false, false)
	kim.subscribe("kim", true, false)

	a.ok("rules.setSchedule", obj{"device_id": c.id, "rules_version": 1, "schedule": []obj{}})
	f.equal(f.pushes.next(), obj{"to": "kim", "message": obj{"event": "rules.changed", "by_name": "Alex",
		"device_name": "New device", "device_id": c.id, "parts": []string{"schedule"}}})

	posted := time.Now().Unix()
	c.ok("report.notifications", obj{"notifications": []obj{note("aaaaaaaaaaaaaaaa", "one", posted), note("bbbbbbbbbbbbbbbb", strings.Repeat("\U0001F600", 9000), posted)}})
	m := f.pushes.next()
	f.equal(m["to"], "kim")
	f.equal(m["message"].(obj)["count"], 2)

	send := func(id, status string) {
		a.ok("command.send", obj{"command_id": id, "device_id": c.id, "type": "uninstall_app", "package": "com.game"})
		c.ok("command.finish", obj{"command_id": id, "status": status})
	}
	send("1111111111111111", "done")
	c.ok("report.status", obj{"status": obj{"battery": 1, "charging": nil, "network": nil, "app_version": nil, "time_zone": "Asia/Yerevan"}})
	f.pushes.none()
	send("2222222222222222", "failed")
	f.equal(len(f.pushes.next())+len(f.pushes.next()), 4)

	// A connected device gets the event, not a push.
	s := kim.connect().ready()
	a.ok("family.rename", obj{"name": "Jones"})
	f.equal(s.next()["change"], "family_renamed")
	f.pushes.none()
	s.ws.CloseNow()
	waitFor(f, func() bool { return !f.server.hub.connected(familyOf(f, kim), kim.id) })

	// The subscription is deleted when the push service says it is gone.
	kim.subscribe("old", false, true)
	a.ok("family.rename", obj{"name": "Smith"})
	f.equal(f.pushes.next(), obj{"to": "old", "gone": true})
	waitFor(f, func() bool {
		subs, _ := f.store.Subscriptions(context.Background(), familyOf(f, a))
		return len(subs) == 1
	})

	// Others are told about a deleted family, which no longer has subscriptions.
	kim.subscribe("kim", false, false)
	a.ok("family.delete", obj{"family_name": "Smith"})
	f.equal(f.pushes.next(), obj{"to": "kim", "message": obj{"event": "family.changed", "change": "family_deleted", "by_name": "Alex"}})
}

func waitFor(f *fixture, done func() bool) {
	f.Helper()
	for range 500 {
		if done() {
			return
		}
		time.Sleep(10 * time.Millisecond)
	}
	f.Fatal("waited too long")
}

func TestPushSubscribeChecks(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	for _, endpoint := range []string{"http://push.example.com/x", "https://", "ftp://x", "https://u:p@x/"} {
		a.fails("push.subscribe", obj{"endpoint": endpoint, "p256dh": "AA", "auth": "AA", "relayed_notifications": false}, 400, "invalid_params")
	}
	a.fails("push.subscribe", obj{"endpoint": "https://x.example/", "p256dh": "AA", "auth": "AA", "relayed_notifications": false}, 400, "invalid_params")
	key := a.ok("push.getKey", obj{})["public_key"].(string)
	if raw, err := base64.RawURLEncoding.DecodeString(key); err != nil || len(raw) != 65 {
		t.Fatalf("bad key %q", key)
	}
	b, err := New(Config{PublicURL: testURL, PingInterval: time.Minute}, f.store)
	if err != nil {
		t.Fatal(err)
	}
	defer b.Close()
	if again, _ := b.pusher.sender.PublicKey(); again != key {
		t.Fatal("the key changed after a restart")
	}
}

func TestPushClientRefusesInternalAddresses(t *testing.T) {
	web := httptest.NewServer(http.NotFoundHandler())
	defer web.Close()
	if _, err := newPushClient().Get(web.URL); err == nil || !strings.Contains(err.Error(), "not public") {
		t.Fatalf("got %v", err)
	}
	for address, public := range map[string]bool{"8.8.8.8:1": true, "10.0.0.1:1": false, "169.254.169.254:80": false,
		"100.64.0.1:1": false, "[::1]:1": false, "[fd00::1]:1": false, "[::ffff:127.0.0.1]:1": false, "0.0.0.0:1": false} {
		if got := netcheck.DialControl("tcp", address, nil) == nil; got != public {
			t.Errorf("%s: got public=%v", address, got)
		}
	}
}
