package api

import (
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/coder/websocket"
	"github.com/coder/websocket/wsjson"
	"golang.org/x/time/rate"

	"gzook/server/internal/store"
)

type obj = map[string]any

const testURL = "https://gzook.test"

type fixture struct {
	*testing.T
	store  *store.Store
	server *Server
	url    string
	mu     sync.Mutex
	offset time.Duration
	pushes *pushService
}

func newFixture(t *testing.T) *fixture {
	t.Helper()
	st, err := store.Open(filepath.Join(t.TempDir(), "gzook.db"))
	if err != nil {
		t.Fatal(err)
	}
	return newFixtureWith(t, st)
}

func newFixtureWith(t *testing.T, st *store.Store) *fixture {
	f := &fixture{T: t, store: st}
	st.Now = func() time.Time {
		f.mu.Lock()
		defer f.mu.Unlock()
		return time.Now().Add(f.offset)
	}
	f.pushes = newPushService(t)
	server, err := New(Config{PublicURL: testURL, PingInterval: time.Minute, PushClient: f.pushes.web.Client()}, st)
	if err != nil {
		t.Fatal(err)
	}
	f.server = server
	// Every test client has the same address, so its allowance is raised.
	f.server.limiter.clients["127.0.0.1"] = &client{Limiter: rate.NewLimiter(rate.Inf, 1)}
	web := httptest.NewServer(f.server.Handler())
	f.url = web.URL
	t.Cleanup(func() {
		f.server.Close()
		web.Close()
		st.Close()
	})
	return f
}

func (f *fixture) advance(d time.Duration) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.offset += d
}

// device is a test client with its own key.
type device struct {
	f                        *fixture
	key                      *ecdsa.PrivateKey
	id, member, token, recov string
}

func (f *fixture) newDevice() *device {
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		f.Fatal(err)
	}
	return &device{f: f, key: key}
}

func (d *device) publicKey() string {
	der, err := x509.MarshalPKIXPublicKey(&d.key.PublicKey)
	if err != nil {
		d.f.Fatal(err)
	}
	return base64.StdEncoding.EncodeToString(der)
}

func (d *device) sign(text string) string {
	hash := sha256.Sum256([]byte(text))
	r, s, err := ecdsa.Sign(rand.Reader, d.key, hash[:])
	if err != nil {
		d.f.Fatal(err)
	}
	sig := make([]byte, 64)
	r.FillBytes(sig[:32])
	s.FillBytes(sig[32:])
	return base64.StdEncoding.EncodeToString(sig)
}

func (d *device) call(method string, params obj) (int, obj) {
	d.f.Helper()
	body, _ := json.Marshal(params)
	req, _ := http.NewRequest("POST", d.f.url+"/rpc/"+method, bytes.NewReader(body))
	if d.token != "" {
		req.Header.Set("Authorization", "Bearer "+d.token)
	}
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		d.f.Fatal(err)
	}
	defer res.Body.Close()
	var out obj
	if err := json.NewDecoder(res.Body).Decode(&out); err != nil {
		d.f.Fatalf("%s: %v", method, err)
	}
	if res.StatusCode == 200 {
		loadContract().check(d.f.T, "/methods/"+method+"/params", params)
		loadContract().check(d.f.T, "/methods/"+method+"/result", out)
	} else {
		loadContract().check(d.f.T, "/$defs/error", out)
	}
	return res.StatusCode, out
}

func (d *device) ok(method string, params obj) obj {
	d.f.Helper()
	status, out := d.call(method, params)
	if status != 200 {
		d.f.Fatalf("%s: got %d %v", method, status, out)
	}
	return out
}

func (d *device) fails(method string, params obj, status int, code string) obj {
	d.f.Helper()
	got, out := d.call(method, params)
	e, _ := out["error"].(obj)
	if got != status || e["code"] != code {
		d.f.Fatalf("%s: got %d %v, want %d %s", method, got, out, status, code)
	}
	return e
}

func (d *device) joined(out obj) *device {
	d.id, d.member = out["device_id"].(string), out["member_id"].(string)
	d.recov, _ = out["recovery_code"].(string)
	return d
}

func (d *device) login() *device {
	d.f.Helper()
	d.token = ""
	ch := d.ok("auth.challenge", obj{"device_id": d.id})["challenge"].(string)
	sig := d.sign(string(loginText(testURL, d.id, ch)))
	d.token = d.ok("auth.login", obj{"device_id": d.id, "challenge": ch, "signature": sig})["token"].(string)
	return d
}

// newFamily returns the logged-in device of a new family's admin.
func (f *fixture) newFamily() *device {
	f.Helper()
	code, err := f.store.CreateInvite(context.Background())
	if err != nil {
		f.Fatal(err)
	}
	d := f.newDevice()
	return d.joined(d.ok("family.create", obj{"invite_code": code, "family_name": "Smith",
		"member_name": "Alex", "device_name": "Alex's phone", "public_key": d.publicKey()})).login()
}

func (d *device) addMember(name, role string) string {
	d.f.Helper()
	return d.ok("member.add", obj{"name": name, "role": role})["member_id"].(string)
}

// enroll adds a logged-in device to a member.
func (d *device) enroll(member string) *device {
	d.f.Helper()
	token := d.ok("enrollment.create", obj{"member_id": member})["token"]
	n := d.f.newDevice()
	return n.joined(n.ok("enrollment.use", obj{"token": token, "device_name": "New device", "public_key": n.publicKey()})).login()
}

func (d *device) rules(id string) obj {
	d.f.Helper()
	return d.ok("rules.get", obj{"device_id": id})
}

func (f *fixture) equal(got, want any) {
	f.Helper()
	// Both sides go through JSON so that numbers have the same type.
	var g, w any
	a, _ := json.Marshal(got)
	b, _ := json.Marshal(want)
	json.Unmarshal(a, &g)
	json.Unmarshal(b, &w)
	if !reflect.DeepEqual(g, w) {
		f.Fatalf("got  %s\nwant %s", a, b)
	}
}

type socket struct {
	f  *fixture
	ws *websocket.Conn
}

func (d *device) connect() *socket {
	d.f.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	ws, _, err := websocket.Dial(ctx, d.f.url+"/ws", nil)
	if err != nil {
		d.f.Fatal(err)
	}
	d.f.Cleanup(func() { ws.CloseNow() })
	if err := wsjson.Write(ctx, ws, obj{"token": d.token}); err != nil {
		d.f.Fatal(err)
	}
	return &socket{d.f, ws}
}

func (s *socket) next() obj {
	s.f.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	var e obj
	if err := wsjson.Read(ctx, s.ws, &e); err != nil {
		s.f.Fatal(err)
	}
	loadContract().check(s.f.T, "/events/"+e["event"].(string)+"/schema", e)
	return e
}

func (s *socket) ready() *socket {
	s.f.Helper()
	s.f.equal(s.next(), obj{"event": "ready"})
	return s
}

func (s *socket) closed(want websocket.StatusCode) {
	s.f.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	if _, message, err := s.ws.Read(ctx); websocket.CloseStatus(err) != want {
		s.f.Fatalf("got message %q, error %v, want close code %d", message, err, want)
	}
}

func TestInviteWorksOnce(t *testing.T) {
	f := newFixture(t)
	code, _ := f.store.CreateInvite(context.Background())
	params := func(d *device) obj {
		return obj{"invite_code": code, "family_name": "F", "member_name": "M", "device_name": "D", "public_key": d.publicKey()}
	}
	a, b := f.newDevice(), f.newDevice()
	a.ok("family.create", params(a))
	b.fails("family.create", params(b), 400, "invalid_token")

	code, _ = f.store.CreateInvite(context.Background())
	a.fails("family.create", params(a), 400, "key_in_use")
	// The failed call didn't use up the invite.
	b.ok("family.create", params(b))

	code, _ = f.store.CreateInvite(context.Background())
	f.advance(store.InviteTTL + time.Second)
	c := f.newDevice()
	c.fails("family.create", params(c), 400, "invalid_token")
}

func TestLogin(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	challenge := func() string { return a.ok("auth.challenge", obj{"device_id": a.id})["challenge"].(string) }
	login := func(ch, sig string) obj { return obj{"device_id": a.id, "challenge": ch, "signature": sig} }

	ch := challenge()
	good := login(ch, a.sign(string(loginText(testURL, a.id, ch))))
	a.ok("auth.login", good)
	a.fails("auth.login", good, 401, "unauthenticated")

	ch = challenge()
	a.fails("auth.login", login(ch, a.sign(string(loginText("https://evil.test", a.id, ch)))), 401, "unauthenticated")
	ch = challenge()
	a.fails("auth.login", login(ch, f.newDevice().sign(string(loginText(testURL, a.id, ch)))), 401, "unauthenticated")
	ch = challenge()
	f.advance(61 * time.Second)
	a.fails("auth.login", login(ch, a.sign(string(loginText(testURL, a.id, ch)))), 401, "unauthenticated")

	a.ok("family.get", obj{})
	f.advance(store.SessionTTL)
	a.fails("family.get", obj{}, 401, "unauthenticated")
	a.login().ok("auth.logout", obj{})
	a.fails("family.get", obj{}, 401, "unauthenticated")
}

func TestRoles(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	p := a.enroll(a.addMember("Kim", "parent"))
	c := a.enroll(a.addMember("Sam", "child"))

	none := f.newDevice()
	for name, m := range f.server.methods {
		if m.access != public {
			none.fails(name, obj{}, 401, "unauthenticated")
		}
		if m.access == admin {
			p.fails(name, obj{}, 403, "forbidden")
		}
		if m.access == child {
			p.fails(name, obj{}, 403, "forbidden")
		}
		if m.access == admin || m.access == parent {
			c.fails(name, obj{}, 403, "forbidden")
		}
	}
	p.ok("rules.setAppMode", obj{"device_id": c.id, "rules_version": 1, "package": "com.a", "mode": "blocked"})

	// A child sees who is in the family and their devices, but not their status.
	c.ok("report.status", obj{"status": obj{"battery": 50, "charging": nil, "network": nil, "app_version": nil, "time_zone": nil}})
	family := c.ok("family.get", obj{})
	f.equal(len(family["members"].([]any)), 3)
	f.equal(len(family["devices"].([]any)), 3)
	for _, d := range family["devices"].([]any) {
		f.equal([]any{d.(obj)["last_seen_at"], d.(obj)["last_status"]}, []any{nil, nil})
	}
	s := c.connect().ready()
	a.ok("member.add", obj{"name": "Max", "role": "child"})
	f.equal(s.next()["change"], "member_added")

	c.ok("rules.get", obj{"device_id": c.id})
	other := a.enroll(c.member)
	c.fails("rules.get", obj{"device_id": other.id}, 404, "not_found")
	a.fails("rules.get", obj{"device_id": p.id}, 404, "not_found")
	a.fails("no.such", obj{}, 404, "unknown_method")
}

func TestFamiliesAreSeparate(t *testing.T) {
	f := newFixture(t)
	a, b := f.newFamily(), f.newFamily()
	c := a.enroll(a.addMember("Sam", "child"))
	own := b.enroll(b.addMember("Max", "child"))

	b.fails("enrollment.create", obj{"member_id": c.member}, 404, "not_found")
	b.fails("member.update", obj{"member_id": c.member, "name": "X", "role": "child"}, 404, "not_found")
	b.fails("member.remove", obj{"member_id": c.member}, 404, "not_found")
	b.fails("device.rename", obj{"device_id": c.id, "name": "X"}, 404, "not_found")
	b.fails("device.remove", obj{"device_id": c.id}, 404, "not_found")
	b.fails("rules.get", obj{"device_id": c.id}, 404, "not_found")
	b.fails("rules.setSchedule", obj{"device_id": c.id, "rules_version": 1, "schedule": []obj{}}, 404, "not_found")
	b.fails("rules.setOverride", obj{"device_id": c.id, "rules_version": 1, "mode": "locked",
		"until": time.Now().Unix() + 60}, 404, "not_found")
	b.fails("rules.clearOverride", obj{"device_id": c.id, "rules_version": 1}, 404, "not_found")
	copyRules := func(from, to string) obj {
		return obj{"from_device_id": from, "parts": []string{"schedule"}, "targets": []obj{{"device_id": to, "rules_version": 1}}}
	}
	b.fails("rules.copy", copyRules(own.id, c.id), 404, "not_found")
	b.fails("rules.copy", copyRules(c.id, own.id), 404, "not_found")
	if n := len(b.ok("family.get", obj{})["devices"].([]any)); n != 2 {
		t.Fatalf("family b sees %d devices, want 2", n)
	}
	f.equal(a.rules(c.id)["rules_version"], 1)
}

func TestRules(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	sam := a.addMember("Sam", "child")
	c := a.enroll(sam)
	until := time.Now().Unix() + 1800
	window := obj{"weekdays": []int{1, 2, 7}, "from": "21:00", "to": "07:00"}

	f.equal(a.rules(c.id), obj{"device_id": c.id, "rules_version": 1, "schedule": []any{}, "app_modes": obj{}, "default_apps": obj{}, "override": nil, "developer": false})
	f.equal(a.ok("rules.setSchedule", obj{"device_id": c.id, "rules_version": 1, "schedule": []obj{window}}), obj{"rules_version": 2})
	a.ok("rules.setAppMode", obj{"device_id": c.id, "rules_version": 2, "package": "com.a.b", "mode": "blocked"})
	a.ok("rules.setAppMode", obj{"device_id": c.id, "rules_version": 3, "package": "com.c", "mode": "allowed"})
	a.ok("rules.setAppMode", obj{"device_id": c.id, "rules_version": 4, "package": "com.c", "mode": "follow"})
	a.ok("rules.setOverride", obj{"device_id": c.id, "rules_version": 5, "mode": "unlocked", "until": until})
	a.ok("rules.setDeveloper", obj{"device_id": c.id, "rules_version": 6, "allowed": true})
	a.ok("rules.setDefaultApp", obj{"device_id": c.id, "rules_version": 7, "role": "messages", "package": "com.sms"})
	a.ok("rules.setDefaultApp", obj{"device_id": c.id, "rules_version": 8, "role": "camera", "package": "com.cam"})
	a.ok("rules.setDefaultApp", obj{"device_id": c.id, "rules_version": 9, "role": "camera", "package": nil})
	want := obj{"device_id": c.id, "rules_version": 10, "schedule": []obj{window}, "app_modes": obj{"com.a.b": "blocked"},
		"default_apps": obj{"messages": "com.sms"}, "override": obj{"mode": "unlocked", "until": until}, "developer": true}
	f.equal(c.rules(c.id), want)

	e := a.fails("rules.clearOverride", obj{"device_id": c.id, "rules_version": 5}, 409, "version_conflict")
	f.equal(e["rules"], []obj{want})
	a.ok("rules.clearOverride", obj{"device_id": c.id, "rules_version": 10})
	c.fails("rules.setDeveloper", obj{"device_id": c.id, "rules_version": 11, "allowed": false}, 403, "forbidden")
	c.fails("rules.setDefaultApp", obj{"device_id": c.id, "rules_version": 11, "role": "phone", "package": "com.x"}, 403, "forbidden")

	// A stale target stops the whole copy.
	x, y := a.enroll(sam), a.enroll(a.addMember("Max", "child"))
	targets := func(version int) obj {
		return obj{"from_device_id": c.id, "parts": []string{"schedule", "app_modes"},
			"targets": []obj{{"device_id": x.id, "rules_version": 1}, {"device_id": y.id, "rules_version": version}}}
	}
	e = a.fails("rules.copy", targets(12), 409, "version_conflict")
	f.equal(e["rules"].([]any)[0].(obj)["device_id"], y.id)
	f.equal(a.rules(x.id)["rules_version"], 1)
	a.ok("rules.copy", targets(1))
	for _, d := range []*device{x, y} {
		f.equal(a.rules(d.id), obj{"device_id": d.id, "rules_version": 2, "schedule": []obj{window},
			"app_modes": obj{"com.a.b": "blocked"}, "default_apps": obj{}, "override": nil, "developer": false})
	}
}

func TestInvalidRules(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	c := a.enroll(a.addMember("Sam", "child"))
	bad := func(method string, extra obj) {
		t.Helper()
		p := obj{"device_id": c.id, "rules_version": 1}
		for k, v := range extra {
			p[k] = v
		}
		a.fails(method, p, 400, "invalid_params")
	}
	bad("rules.setSchedule", obj{})
	for _, w := range []obj{
		{"weekdays": []int{}, "from": "21:00", "to": "07:00"},
		{"weekdays": []int{0}, "from": "21:00", "to": "07:00"},
		{"weekdays": []int{1}, "from": "21:00", "to": "24:00"},
		{"weekdays": []int{1, 1}, "from": "21:00", "to": "07:00"},
		{"weekdays": []int{1}, "from": "24:00", "to": "07:00"},
		{"weekdays": []int{1}, "from": "7:00", "to": "08:00"},
	} {
		bad("rules.setSchedule", obj{"schedule": []obj{w}})
	}
	bad("rules.setAppMode", obj{"package": "com.a", "mode": "limited"})
	bad("rules.setAppMode", obj{"package": "com..a", "mode": "blocked"})
	bad("rules.setDefaultApp", obj{"role": "browser", "package": "com.a"})
	bad("rules.setDefaultApp", obj{"role": "camera", "package": "com..a"})
	now := time.Now()
	bad("rules.setOverride", obj{"mode": "unlocked", "until": now.Unix() - 1})
	bad("rules.setOverride", obj{"mode": "unlocked", "until": now.UnixMilli()})
	bad("rules.setOverride", obj{"mode": "open", "until": now.Unix() + 60})
	f.equal(a.rules(c.id)["rules_version"], 1)
	// Equal times mean 24 hours.
	a.ok("rules.setSchedule", obj{"device_id": c.id, "rules_version": 1, "schedule": []obj{{"weekdays": []int{1}, "from": "07:00", "to": "07:00"}}})
}

func TestConcurrentChangesDontOverwrite(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	c := a.enroll(a.addMember("Sam", "child"))
	var wg sync.WaitGroup
	var mu sync.Mutex
	statuses := map[int]int{}
	for i := range 10 {
		wg.Go(func() {
			status, _ := a.call("rules.setAppMode", obj{"device_id": c.id, "rules_version": 1,
				"package": fmt.Sprintf("com.app%d", i), "mode": "blocked"})
			mu.Lock()
			statuses[status]++
			mu.Unlock()
		})
	}
	wg.Wait()
	if statuses[200] != 1 || statuses[409] != 9 {
		t.Fatalf("got %v, want one 200 and nine 409", statuses)
	}
}

func TestMembers(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	kim := a.addMember("Kim", "parent")
	p := a.enroll(kim)
	update := func(id, role string) obj { return obj{"member_id": id, "name": "N", "role": role} }

	a.fails("member.update", update(a.member, "parent"), 400, "last_admin")
	a.fails("member.remove", obj{"member_id": a.member}, 400, "last_admin")
	a.fails("member.update", update(kim, "child"), 400, "invalid_params")

	a.ok("member.update", update(kim, "admin"))
	code := p.ok("recovery.renew", obj{})["recovery_code"]
	token := p.ok("enrollment.create", obj{"member_id": kim})["token"]
	a.ok("member.update", update(kim, "parent"))
	n := f.newDevice()
	n.fails("recovery.use", obj{"recovery_code": code, "device_name": "D", "public_key": n.publicKey()}, 400, "invalid_token")
	n.fails("enrollment.use", obj{"token": token, "device_name": "D", "public_key": n.publicKey()}, 400, "invalid_token")

	a.ok("member.remove", obj{"member_id": kim})
	p.fails("family.get", obj{}, 401, "unauthenticated")
}

func TestRemovedDevicesAreTold(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	sam := a.addMember("Sam", "child")
	login := func(d, signer *device, code string) {
		t.Helper()
		ch := d.ok("auth.challenge", obj{"device_id": d.id})["challenge"].(string)
		d.fails("auth.login", obj{"device_id": d.id, "challenge": ch,
			"signature": signer.sign(string(loginText(testURL, d.id, ch)))}, 401, code)
	}
	withMember, withFamily := a.enroll(sam), a.enroll(a.addMember("Mia", "child"))
	a.ok("member.remove", obj{"member_id": sam})
	login(withMember, withMember, "device_removed")
	a.ok("family.delete", obj{"family_name": "Smith"})
	login(withFamily, withFamily, "device_removed")

	// Only the device itself is told.
	login(withFamily, withMember, "unauthenticated")
	unknown := f.newDevice()
	unknown.id = strings.Repeat("0", 32)
	login(unknown, unknown, "unauthenticated")

	f.advance(2 * 365 * 24 * time.Hour)
	if err := f.store.DeleteOld(context.Background()); err != nil {
		t.Fatal(err)
	}
	login(withMember, withMember, "unauthenticated")
}

func TestReleases(t *testing.T) {
	f := newFixture(t)
	f.server.cfg.DataDir = t.TempDir()
	d := f.newDevice()
	latest := obj{"app": "child", "channel": "stable"}
	d.fails("release.latest", latest, 404, "not_found")
	f.equal(len(d.ok("release.list", obj{"channel": "stable"})["apps"].([]any)), 0)
	// The Android apps wait for a release, the web apps don't.
	f.equal(len(d.ok("app.list", obj{"channel": "stable"})["apps"].([]any)), 3)

	apk := []byte("an APK")
	if err := os.WriteFile(filepath.Join(f.server.cfg.DataDir, "a.apk"), apk, 0o600); err != nil {
		t.Fatal(err)
	}
	hash := sha256.Sum256(apk)
	addApp := func(app string, version int64) error {
		return f.store.AddRelease(context.Background(), store.Release{App: app, VersionCode: version, VersionName: "1.0",
			Path: "a.apk", SHA256: hash[:], Size: int64(len(apk))})
	}
	add := func(version int64) error { return addApp("child", version) }
	for _, version := range []int64{1, 2} {
		if err := add(version); err != nil {
			t.Fatal(err)
		}
	}
	if err := addApp("launcher", 5); err != nil {
		t.Fatal(err)
	}
	if err := add(2); !errors.Is(err, store.ErrOldRelease) {
		t.Fatalf("the same version again: %v", err)
	}
	out := d.ok("release.latest", latest)
	f.equal(out["url"], testURL+"/releases/child/2.apk")
	f.equal(out["sha256"], fmt.Sprintf("%x", hash))
	apps := d.ok("release.list", obj{"channel": "stable"})["apps"].([]any)
	f.equal(len(apps), 2)
	f.equal(apps[0].(map[string]any)["app"], "child")
	f.equal(apps[0].(map[string]any)["url"], testURL+"/releases/child/2.apk")
	f.equal(apps[1].(map[string]any)["url"], testURL+"/releases/launcher/5.apk")

	catalog := d.ok("app.list", obj{"channel": "stable"})["apps"].([]any)
	byID := map[string]map[string]any{}
	for _, a := range catalog {
		byID[a.(map[string]any)["app"].(string)] = a.(map[string]any)
	}
	// The launcher has releases, but it is part of the child app, so the catalog doesn't offer it.
	// The student's Ohanyan app has none yet.
	f.equal(len(byID), 4)
	if _, ok := byID["launcher"]; ok {
		t.Error("the catalog offers the old launcher")
	}
	f.equal(byID["child"]["install"], "mandatory")
	f.equal(byID["child"]["version_code"], float64(2))
	f.equal(byID["ohanyan-student"]["url"], "https://ohanyan-student.gzook.test/")
	f.equal(byID["ohanyan-student"]["for"], "child")
	f.equal(byID["ohanyan-student"]["install"], "optional")
	f.equal(byID["ohanyan-parent"]["url"], "https://ohanyan-parent.gzook.test/")
	if err := addApp("ohanyan", 1); err != nil {
		t.Fatal(err)
	}
	offered := false
	for _, a := range d.ok("app.list", obj{"channel": "stable"})["apps"].([]any) {
		if a := a.(map[string]any); a["app"] == "ohanyan" {
			offered = true
			f.equal(a["install"], "optional")
			f.equal(a["kind"], "android")
		}
	}
	if !offered {
		t.Error("the catalog doesn't offer the student's Ohanyan app after its release")
	}
	if err := addApp("ohanyanparent", 1); err != nil {
		t.Fatal(err)
	}
	offered = false
	for _, a := range d.ok("app.list", obj{"channel": "stable"})["apps"].([]any) {
		if a := a.(map[string]any); a["app"] == "ohanyanparent" {
			offered = true
			f.equal(a["for"], "parent")
			f.equal(a["url"], testURL+"/releases/ohanyanparent/1.apk")
			if _, ok := a["install"]; ok {
				t.Error("a parent's Android app has an install flag")
			}
		}
	}
	if !offered {
		t.Error("the catalog doesn't offer the parent's Ohanyan app after its release")
	}
	f.equal(byID["parent"]["url"], testURL+"/")
	if _, ok := byID["parent"]["install"]; ok {
		t.Error("a parent's app has an install flag")
	}

	get := func(path string) (int, string) {
		res, err := http.Get(f.url + path)
		if err != nil {
			t.Fatal(err)
		}
		defer res.Body.Close()
		body, _ := io.ReadAll(res.Body)
		return res.StatusCode, string(body)
	}
	status, body := get("/releases/child/2.apk")
	f.equal(status, 200)
	f.equal(body, string(apk))
	for _, path := range []string{"/releases/child/3.apk", "/releases/launcher/2.apk", "/releases/launcher/6.apk", "/releases/child/2", "/releases/child/..%2fgzook.db"} {
		if status, _ := get(path); status != 404 {
			t.Errorf("%s: got %d, want 404", path, status)
		}
	}
}

func TestRecovery(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	n := f.newDevice()
	use := func(code string) obj {
		return obj{"recovery_code": code, "device_name": "New phone", "public_key": n.publicKey()}
	}
	n.joined(n.ok("recovery.use", use(" "+string(bytes.ToLower([]byte(a.recov)))))).login()
	f.equal(n.member, a.member)
	if n.recov == "" || n.recov == a.recov {
		t.Fatal("the recovery code wasn't replaced")
	}
	n.ok("device.remove", obj{"device_id": a.id})
	a.fails("family.get", obj{}, 401, "unauthenticated")
	f.newDevice().fails("recovery.use", use(a.recov), 400, "invalid_token")
}

func TestRemovedDeviceIsLockedOut(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	lost := a.enroll(a.member)
	token := lost.ok("enrollment.create", obj{"member_id": a.member})["token"]
	s := lost.connect().ready()
	a.ok("device.remove", obj{"device_id": lost.id})
	f.equal(s.next()["change"], "device_removed")
	s.closed(closeLoggedOut)

	lost.fails("family.get", obj{}, 401, "unauthenticated")
	lost.connect().closed(closeLoggedOut)
	ch := lost.ok("auth.challenge", obj{"device_id": lost.id})["challenge"].(string)
	lost.fails("auth.login", obj{"device_id": lost.id, "challenge": ch,
		"signature": lost.sign(string(loginText(testURL, lost.id, ch)))}, 401, "device_removed")
	n := f.newDevice()
	n.fails("enrollment.use", obj{"token": token, "device_name": "D", "public_key": n.publicKey()}, 400, "invalid_token")
}

func TestEvents(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	sam := a.addMember("Sam", "child")
	c, sibling := a.enroll(sam), a.enroll(sam)
	parents, child, other, stranger := a.connect().ready(), c.connect().ready(), sibling.connect().ready(), f.newFamily().connect().ready()

	change := func(d *device) obj {
		a.ok("rules.setSchedule", obj{"device_id": d.id, "rules_version": 1, "schedule": []obj{}})
		return obj{"event": "rules.changed", "device_id": d.id, "rules_version": 2, "parts": []string{"schedule"}, "by_member_id": a.member}
	}
	first := change(c)
	f.equal(parents.next(), first)
	f.equal(child.next(), first)
	// The sibling's first event is its own, so it didn't get the other one.
	second := change(sibling)
	f.equal(other.next(), second)
	f.equal(parents.next(), second)

	a.fails("family.delete", obj{"family_name": "Wrong"}, 400, "invalid_params")
	a.ok("family.delete", obj{"family_name": "Smith"})
	f.equal(parents.next()["change"], "family_deleted")
	f.equal(child.next()["change"], "family_deleted")
	parents.closed(closeLoggedOut)
	child.closed(closeLoggedOut)
	a.fails("family.get", obj{}, 401, "unauthenticated")

	go f.server.Close()
	stranger.closed(websocket.StatusGoingAway)
}

func TestRateLimit(t *testing.T) {
	f := newFixture(t)
	delete(f.server.limiter.clients, "127.0.0.1")
	d := f.newDevice()
	for range publicBurst {
		d.ok("auth.challenge", obj{"device_id": strings.Repeat("0", 32)})
	}
	d.fails("auth.challenge", obj{"device_id": strings.Repeat("0", 32)}, 429, "rate_limited")
}

func TestClientAddr(t *testing.T) {
	for _, c := range []struct {
		remote, forwarded string
		trust             bool
		want              string
	}{
		{"1.2.3.4:5", "9.9.9.9", false, "1.2.3.4"},
		{"127.0.0.1:5", "6.6.6.6, 9.9.9.9", true, "9.9.9.9"},
		{"[2001:db8:1:2:3::4]:5", "", false, "2001:db8:1:2::/64"},
		{"[::ffff:1.2.3.4]:5", "", false, "1.2.3.4"},
	} {
		r := httptest.NewRequest("GET", "/", nil)
		r.RemoteAddr = c.remote
		if c.forwarded != "" {
			r.Header.Set("X-Forwarded-For", c.forwarded)
		}
		if got := clientAddr(r, c.trust); got != c.want {
			t.Errorf("%s: got %s, want %s", c.remote, got, c.want)
		}
	}
}

func TestBadBodies(t *testing.T) {
	f := newFixture(t)
	for _, body := range []string{"", "null", "[]", "{", `{"device_id":5}`, `"` + string(bytes.Repeat([]byte("a"), maxBody)) + `"`} {
		res, err := http.Post(f.url+"/rpc/auth.challenge", "application/json", bytes.NewBufferString(body))
		if err != nil {
			t.Fatal(err)
		}
		res.Body.Close()
		if res.StatusCode != 400 {
			t.Errorf("body %.20q: got %d, want 400", body, res.StatusCode)
		}
	}
}

func TestWebSocketOrigin(t *testing.T) {
	f := newFixture(t)
	for origin, status := range map[string]int{testURL: 101, "https://other.example": 403} {
		r := httptest.NewRequest("GET", "http://127.0.0.1:8090/ws", nil)
		r.Header = http.Header{"Origin": {origin}, "Connection": {"Upgrade"}, "Upgrade": {"websocket"},
			"Sec-Websocket-Version": {"13"}, "Sec-Websocket-Key": {"dGhlIHNhbXBsZSBub25jZQ=="}}
		w := httptest.NewRecorder()
		f.server.Handler().ServeHTTP(w, r)
		// The recorder can't switch protocols, which the server only tries after it
		// accepted the origin.
		if accepted := w.Code != http.StatusForbidden; accepted != (status == 101) {
			t.Errorf("origin %s: got %d", origin, w.Code)
		}
	}
}
