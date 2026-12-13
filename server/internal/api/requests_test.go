package api

import (
	"context"
	"testing"
	"time"
)

func ask(id string, fields obj) obj {
	fields["request_id"] = id
	return fields
}

func TestRequests(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	sam := a.addMember("Sam", "child")
	c := a.enroll(sam)
	tablet := a.enroll(sam)
	kim := a.enroll(a.addMember("Kim", "parent"))
	max := a.enroll(a.addMember("Max", "child"))
	parent := a.connect().ready()
	child := c.connect().ready()
	kim.subscribe("kim", false, false)

	time30 := ask("time000000000001", obj{"kind": "time", "minutes": 30, "note": "  I'm finishing a level "})
	r := c.ok("request.create", time30)
	f.equal(r["status"], "open")
	f.equal(r["note"], "I'm finishing a level")
	f.equal(r["expires_at"].(float64)-r["created_at"].(float64), 3600)
	f.equal(parent.next(), obj{"event": "request.added", "request_id": "time000000000001", "device_id": c.id})
	f.equal(f.pushes.next(), obj{"to": "kim", "message": obj{"event": "request.added", "request_id": "time000000000001",
		"member_name": "Sam", "device_name": "New device", "device_id": c.id, "kind": "time", "minutes": 30, "note": "I'm finishing a level"}})

	// Sending it again changes nothing.
	f.equal(c.ok("request.create", time30), r)
	f.pushes.none()
	c.fails("request.create", ask("time000000000001", obj{"kind": "time", "minutes": 60}), 400, "invalid_params")
	tablet.fails("request.create", time30, 400, "invalid_params")

	// The app's name comes from the reported apps.
	c.ok("report.apps", obj{"apps": []obj{{"package": "com.game", "label": "Game", "version": "1", "system": false}}})
	f.equal(parent.next()["event"], "apps.changed")
	game := c.ok("request.create", ask("app0000000000001", obj{"kind": "app", "package": "com.game"}))
	f.equal(game["label"], "Game")
	parent.next()
	c.ok("request.create", ask("other00000000001", obj{"kind": "other", "text": "Stay up until 22:00 on Friday?"}))
	parent.next()
	c.fails("request.create", ask("other00000000002", obj{"kind": "other", "text": "One more"}), 429, "rate_limited")
	tablet.ok("request.create", ask("other00000000003", obj{"kind": "other", "text": "From the tablet"}))
	parent.next()

	// Parents see the family's requests; a child device those of its member.
	f.equal(len(a.ok("request.list", obj{})["requests"].([]any)), 4)
	f.equal(len(c.ok("request.list", obj{})["requests"].([]any)), 4)
	f.equal(max.ok("request.list", obj{})["requests"], []any{})

	// Withdrawing.
	tablet.ok("request.cancel", obj{"request_id": "other00000000003"})
	f.equal(parent.next(), obj{"event": "request.changed", "request_id": "other00000000003", "device_id": tablet.id,
		"status": "cancelled", "by_member_id": sam})
	tablet.ok("request.cancel", obj{"request_id": "other00000000003"})
	c.fails("request.cancel", obj{"request_id": "other00000000003"}, 404, "not_found")
	a.fails("request.answer", obj{"request_id": "other00000000003", "answer": "approved"}, 409, "already_answered")

	// Approving time gives bonus time in the same step.
	c.fails("request.answer", obj{"request_id": "time000000000001", "answer": "approved"}, 403, "forbidden")
	until := time.Now().Add(time.Hour).Unix()
	approve := obj{"request_id": "time000000000001", "answer": "approved", "reply": "Have fun!", "rules_version": 1, "until": until}
	out := a.ok("request.answer", approve)
	f.equal(out["rules_version"], 2)
	f.equal(out["request"].(obj)["status"], "approved")
	f.equal(out["request"].(obj)["answered_by"], a.member)
	f.equal(out["request"].(obj)["answered_by_name"], "Alex")
	f.equal(c.rules(c.id)["override"], obj{"mode": "unlocked", "until": until})
	changed := obj{"event": "request.changed", "request_id": "time000000000001", "device_id": c.id, "status": "approved", "by_member_id": a.member}
	f.equal(child.next(), changed)
	f.equal(child.next()["event"], "rules.changed")
	f.equal(parent.next(), changed)
	f.equal(parent.next()["parts"], []any{"override"})
	e := kim.fails("request.answer", obj{"request_id": "time000000000001", "answer": "declined"}, 409, "already_answered")
	f.equal(e["request"].(obj)["reply"], "Have fun!")

	// Answers are checked against the request.
	a.fails("request.answer", obj{"request_id": "app0000000000001", "answer": "approved", "rules_version": 2}, 400, "invalid_params")
	a.fails("request.answer", obj{"request_id": "app0000000000001", "answer": "approved", "rules_version": 2, "app_mode": "blocked"}, 400, "invalid_params")
	a.fails("request.answer", obj{"request_id": "app0000000000001", "answer": "approved", "rules_version": 2, "until": until}, 400, "invalid_params")
	a.fails("request.answer", obj{"request_id": "app0000000000001", "answer": "declined", "app_mode": "follow"}, 400, "invalid_params")
	a.fails("request.answer", obj{"request_id": "app0000000000001", "answer": "approved", "app_mode": "follow"}, 400, "invalid_params")
	f.newFamily().fails("request.answer", obj{"request_id": "app0000000000001", "answer": "declined"}, 404, "not_found")

	// An outdated rules version changes nothing.
	e = a.fails("request.answer", obj{"request_id": "app0000000000001", "answer": "approved", "rules_version": 1, "app_mode": "allowed"}, 409, "version_conflict")
	f.equal(e["rules"].([]any)[0].(obj)["rules_version"], 2)
	out = a.ok("request.answer", obj{"request_id": "app0000000000001", "answer": "approved", "rules_version": 2, "app_mode": "allowed"})
	f.equal(out["request"].(obj)["app_mode"], "allowed")
	f.equal(c.rules(c.id)["app_modes"], obj{"com.game": "allowed"})

	// Declining, and asking again too soon.
	out = kim.ok("request.answer", obj{"request_id": "other00000000001", "answer": "declined", "reply": "Not this week"})
	f.equal(out, obj{"request": out["request"]})
	f.equal(out["request"].(obj)["status"], "declined")
	c.fails("request.create", ask("other00000000004", obj{"kind": "other", "text": "Please?"}), 429, "rate_limited")
	c.ok("request.create", ask("time000000000002", obj{"kind": "time", "minutes": 15}))
	f.advance(16 * time.Minute)
	c.ok("request.create", ask("other00000000004", obj{"kind": "other", "text": "Please?"}))

	// A request for time expires after an hour, the others after a day.
	f.advance(time.Hour)
	status := map[string]any{}
	for _, r := range c.ok("request.list", obj{})["requests"].([]any) {
		status[r.(obj)["request_id"].(string)] = r.(obj)["status"]
	}
	f.equal(status["time000000000002"], "expired")
	f.equal(status["other00000000004"], "open")
	a.fails("request.answer", obj{"request_id": "time000000000002", "answer": "approved"}, 409, "already_answered")

	// They are gone after 7 days, and with the device.
	f.advance(7 * 24 * time.Hour)
	if err := f.store.DeleteOld(context.Background()); err != nil {
		t.Fatal(err)
	}
	a.login()
	c.login()
	f.equal(a.ok("request.list", obj{})["requests"], []any{})
	c.ok("request.create", ask("time000000000003", obj{"kind": "time", "minutes": 60}))
	a.ok("device.remove", obj{"device_id": c.id})
	f.equal(a.ok("request.list", obj{})["requests"], []any{})
}

func TestInvalidRequests(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	c := a.enroll(a.addMember("Sam", "child"))
	for _, p := range []obj{
		ask("short", obj{"kind": "time", "minutes": 30}),
		ask("bad0000000000001", obj{"kind": "time", "minutes": 45}),
		ask("bad0000000000001", obj{"kind": "time"}),
		ask("bad0000000000001", obj{"kind": "time", "minutes": 30, "package": "com.game"}),
		ask("bad0000000000001", obj{"kind": "app"}),
		ask("bad0000000000001", obj{"kind": "app", "package": "not a package"}),
		ask("bad0000000000001", obj{"kind": "other", "text": "   "}),
		ask("bad0000000000001", obj{"kind": "other", "text": string(make([]byte, 201))}),
		ask("bad0000000000001", obj{"kind": "reward"}),
	} {
		c.fails("request.create", p, 400, "invalid_params")
	}
	a.fails("request.create", ask("bad0000000000001", obj{"kind": "time", "minutes": 30}), 403, "forbidden")
}
