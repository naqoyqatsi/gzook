package api

import (
	"net/netip"
	"strings"
	"testing"
	"time"

	"gzook/server/internal/relay"
)

const listenID = "listen-1234567890"

func TestListening(t *testing.T) {
	f := newFixture(t)
	r, err := relay.Start(relay.Config{Listen: "127.0.0.1:0", Host: "gzook.test", IP: netip.MustParseAddr("127.0.0.1"),
		MinPort: 43000, MaxPort: 43999}, f.server.meter.CountRelay)
	if err != nil {
		t.Fatal(err)
	}
	defer r.Close()
	f.server.cfg.Relay = r

	a := f.newFamily()
	kim := a.enroll(a.addMember("Kim", "parent"))
	c := a.enroll(a.addMember("Sam", "child"))
	start := obj{"listen_id": listenID, "device_id": c.id}
	a.fails("listen.start", start, 400, "invalid_params")
	parent := a.connect().ready()
	a.fails("listen.start", start, 409, "device_offline")
	child, other := c.connect().ready(), kim.connect().ready()

	servers := a.ok("listen.start", start)["ice_servers"].([]any)
	if url := servers[1].(obj)["urls"].([]any)[0].(string); !strings.HasPrefix(url, "turn:gzook.test:") {
		t.Fatalf("got %s", url)
	}
	requested := child.next()
	f.equal([]any{requested["event"], requested["by_name"], requested["ice_servers"]}, []any{"listen.requested", "Alex", servers})
	f.equal(other.next(), obj{"event": "listen.started", "device_id": c.id, "by_member_id": a.member})

	c.ok("listen.signal", obj{"listen_id": listenID, "data": obj{"sdp": "offer <&>"}})
	f.equal(parent.next(), obj{"event": "listen.signal", "listen_id": listenID, "data": obj{"sdp": "offer <&>"}})
	a.ok("listen.signal", obj{"listen_id": listenID, "data": "answer"})
	f.equal(child.next()["data"], "answer")
	// Another parent of the family can't take part.
	kim.fails("listen.signal", obj{"listen_id": listenID, "data": 1}, 404, "not_found")
	kim.fails("listen.start", start, 400, "invalid_params")
	kim.ok("listen.stop", obj{"listen_id": listenID, "reason": "stopped"})
	c.ok("listen.check", obj{"listen_id": listenID})
	a.fails("listen.signal", obj{"listen_id": listenID, "data": strings.Repeat("x", maxSignal)}, 400, "invalid_params")

	c.ok("listen.stop", obj{"listen_id": listenID, "reason": "mic_unavailable"})
	ended := func(reason string) {
		t.Helper()
		want := obj{"event": "listen.ended", "listen_id": listenID, "device_id": c.id, "reason": reason}
		f.equal(parent.next(), want)
		f.equal(child.next(), want)
		f.equal(other.next(), want)
	}
	ended("mic_unavailable")
	a.fails("listen.check", obj{"listen_id": listenID}, 404, "not_found")
	a.ok("listen.stop", obj{"listen_id": listenID, "reason": "stopped"})

	// A second session of the same parent device replaces the first.
	a.ok("listen.start", start)
	child.next()
	other.next()
	a.ok("listen.start", obj{"listen_id": "another-1234567890", "device_id": c.id})
	ended("replaced")
}

func TestListeningEndsWithoutConnection(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	c := a.enroll(a.addMember("Sam", "child"))
	parent, child := a.connect().ready(), c.connect().ready()
	f.equal(a.ok("listen.start", obj{"listen_id": listenID, "device_id": c.id}), obj{"ice_servers": []any{}})
	child.next()
	family := familyOf(f, a)
	now := time.Now()

	// A short break doesn't end the session.
	parent.ws.CloseNow()
	waitFor(f, func() bool { return !f.server.hub.connected(family, a.id) })
	f.server.sweepListens(now)
	f.server.sweepListens(now.Add(29 * time.Second))
	parent = a.connect().ready()
	f.server.sweepListens(now.Add(40 * time.Second))
	a.ok("listen.check", obj{"listen_id": listenID})

	parent.ws.CloseNow()
	waitFor(f, func() bool { return !f.server.hub.connected(family, a.id) })
	f.server.sweepListens(now.Add(50 * time.Second))
	f.server.sweepListens(now.Add(80 * time.Second))
	f.equal(child.next()["reason"], "connection_lost")
}

func TestRemovedParentStopsListening(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	kim := a.enroll(a.addMember("Kim", "parent"))
	c := a.enroll(a.addMember("Sam", "child"))
	kim.connect().ready()
	child := c.connect().ready()
	kim.ok("listen.start", obj{"listen_id": listenID, "device_id": c.id})
	child.next()
	a.ok("member.remove", obj{"member_id": kim.member})
	events := map[string]any{}
	for range 2 {
		e := child.next()
		events[e["event"].(string)] = e
	}
	f.equal(events["listen.ended"].(obj)["reason"], "device_removed")
	f.equal(events["family.changed"].(obj)["change"], "member_removed")

	a.connect().ready()
	a.ok("listen.start", obj{"listen_id": listenID, "device_id": c.id})
	child.next()
	go f.server.Close()
	f.equal(child.next()["reason"], "server_stopping")
}
