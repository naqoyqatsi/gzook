package api

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"gzook/server/internal/store"
)

func note(client, text string, posted int64) obj {
	return obj{"client_id": client, "package": "com.chat", "title": "Max", "text": text, "posted_at": posted}
}

func TestReports(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	c := a.enroll(a.addMember("Sam", "child"))
	s := a.connect().ready()
	now := time.Now().Unix()
	today := time.Now().UTC().Format("2006-01-02")

	c.ok("report.status", obj{"status": obj{"battery": 50, "charging": true, "network": "wifi", "app_version": nil, "time_zone": "Asia/Yerevan"}})
	f.equal(s.next(), obj{"event": "status.changed", "device_id": c.id})
	for _, d := range a.ok("family.get", obj{})["devices"].([]any) {
		if d := d.(obj); d["device_id"] == c.id {
			f.equal(d["last_status"].(obj)["battery"], 50)
		}
	}
	c.fails("report.status", obj{"status": obj{"battery": 101}}, 400, "invalid_params")
	c.fails("report.status", obj{"status": obj{"time_zone": "not a zone"}}, 400, "invalid_params")
	c.fails("report.status", obj{}, 400, "invalid_params")

	f.equal(a.ok("apps.get", obj{"device_id": c.id}), obj{"apps": []any{}, "reported_at": nil})
	app := obj{"package": "com.game", "label": "Game", "version": "1", "system": false}
	sms := obj{"package": "com.sms", "label": "Messages", "version": "2", "system": true, "roles": []string{"messages"}, "default_for": []string{"messages"}}
	c.ok("report.apps", obj{"apps": []obj{app, sms}})
	c.ok("report.apps", obj{"apps": []obj{app, sms}})
	f.equal(s.next()["event"], "apps.changed")
	f.equal(s.next()["event"], "apps.changed")
	f.equal(a.ok("apps.get", obj{"device_id": c.id})["apps"], []obj{app, sms})
	for _, roles := range [][]string{{"browser"}, {"camera", "camera"}} {
		c.fails("report.apps", obj{"apps": []obj{{"package": "com.x", "label": "X", "version": "1", "system": false, "roles": roles}}}, 400, "invalid_params")
	}

	c.ok("report.usage", obj{"day": today, "seconds": obj{"com.game": 10, "com.old": 5}})
	c.ok("report.usage", obj{"day": today, "seconds": obj{"com.game": 20}})
	f.equal(a.ok("usage.get", obj{"device_id": c.id, "from_day": today, "to_day": today}),
		obj{"days": []obj{{"day": today, "seconds": obj{"com.game": 20}}}})
	c.fails("report.usage", obj{"day": "2020-01-01", "seconds": obj{}}, 400, "invalid_params")
	c.fails("report.usage", obj{"day": "2026-02-30", "seconds": obj{}}, 400, "invalid_params")

	list := obj{"notifications": []obj{
		note("aaaaaaaaaaaaaaaa", "one", now), note("bbbbbbbbbbbbbbbb", strings.Repeat("ä", 6000), now+9999),
		note("cccccccccccccccc", "too old", now-8*86400)}}
	c.ok("report.notifications", list)
	f.equal(s.next()["event"], "notifications.added")
	c.ok("report.notifications", list)
	got := a.ok("notifications.list", obj{"after_id": 0, "limit": 100})["notifications"].([]any)
	if len(got) != 2 {
		t.Fatalf("got %d notifications, want 2", len(got))
	}
	second := got[1].(obj)
	if n := len([]rune(second["text"].(string))); n != maxText || second["posted_at"].(float64) > float64(now+60) {
		t.Fatalf("text has %d characters, posted at %v", n, second["posted_at"])
	}
	f.equal(a.ok("notifications.list", obj{"after_id": second["id"], "limit": 1})["notifications"], []any{})

	// Sending the list again caused no event: the next one is from the export.
	export := a.ok("family.export", obj{})
	f.equal(s.next()["change"], "family_exported")
	f.equal(len(export["notifications"].([]any)), 2)
	f.equal(export["child_devices"].([]any)[0].(obj)["usage"].([]any)[0].(obj)["seconds"], obj{"com.game": 20})

	b := f.newFamily()
	for _, method := range []string{"apps.get", "command.list"} {
		b.fails(method, obj{"device_id": c.id}, 404, "not_found")
	}
	b.fails("usage.get", obj{"device_id": c.id, "from_day": today, "to_day": today}, 404, "not_found")
	f.equal(b.ok("notifications.list", obj{"after_id": 0, "limit": 100})["notifications"], []any{})
}

func TestCommands(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	sam := a.addMember("Sam", "child")
	c, sibling := a.enroll(sam), a.enroll(sam)
	parents, child := a.connect().ready(), c.connect().ready()
	send := obj{"command_id": "1234567890abcdef", "device_id": c.id, "type": "uninstall_app", "package": "com.game"}

	a.ok("command.send", send)
	a.ok("command.send", send)
	f.equal(child.next(), obj{"event": "command.added"})
	f.newFamily().fails("command.send", send, 404, "not_found")
	a.fails("command.send", obj{"command_id": "1234567890abcdef", "device_id": c.id, "type": "uninstall_app", "package": "com.other"}, 400, "invalid_params")

	pending := c.ok("command.pending", obj{})["commands"].([]any)
	f.equal(len(pending), 1)
	done := obj{"command_id": "1234567890abcdef", "status": "done"}
	sibling.fails("command.finish", done, 404, "not_found")
	c.ok("command.finish", done)
	c.ok("command.finish", obj{"command_id": "1234567890abcdef", "status": "failed", "error": "late"})
	f.equal(parents.next(), obj{"event": "command.finished", "command_id": "1234567890abcdef", "device_id": c.id, "status": "done"})
	f.equal(c.ok("command.pending", obj{})["commands"], []any{})
	f.equal(a.ok("command.list", obj{"device_id": c.id})["commands"].([]any)[0].(obj)["status"], "done")
}

func TestDeleteOld(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	c := a.enroll(a.addMember("Sam", "child"))
	day := func() string { return f.store.Now().UTC().Format("2006-01-02") }
	family := familyOf(f, a)
	counts := func() [3]int {
		e, err := f.store.Export(context.Background(), family)
		if err != nil {
			t.Fatal(err)
		}
		d := e.ChildDevices[0]
		return [3]int{len(e.Notifications), len(d.Commands), len(d.Usage)}
	}
	for i, id := range []string{"1111111111111111", "2222222222222222"} {
		a.ok("command.send", obj{"command_id": id, "device_id": c.id, "type": "uninstall_app", "package": "com.game"})
		if i == 0 {
			c.ok("command.finish", obj{"command_id": id, "status": "done"})
		}
	}
	c.ok("report.notifications", obj{"notifications": []obj{note("aaaaaaaaaaaaaaaa", "x", f.store.Now().Unix())}})
	c.ok("report.usage", obj{"day": day(), "seconds": obj{"com.game": 1}})

	for _, step := range []struct {
		wait time.Duration
		want [3]int
	}{
		{6 * 24 * time.Hour, [3]int{1, 2, 1}},
		{2 * 24 * time.Hour, [3]int{0, 1, 1}},
		{83 * 24 * time.Hour, [3]int{0, 1, 0}},
	} {
		f.advance(step.wait)
		if err := f.store.DeleteOld(context.Background()); err != nil {
			t.Fatal(err)
		}
		if got := counts(); got != step.want {
			t.Fatalf("notifications, commands, usage: got %v, want %v", got, step.want)
		}
	}
}

func familyOf(f *fixture, d *device) string {
	c, err := f.store.Session(context.Background(), d.token)
	if err != nil {
		f.Fatal(err)
	}
	return c.FamilyID
}

// Deleting a device or family must not leave private text in the database file.
func TestDeletedTextIsGone(t *testing.T) {
	path := filepath.Join(t.TempDir(), "gzook.db")
	st, err := store.Open(path)
	if err != nil {
		t.Fatal(err)
	}
	f := newFixtureWith(t, st)
	a := f.newFamily()
	c := a.enroll(a.addMember("Sam", "child"))
	const secret = "a-very-private-message"
	c.ok("report.notifications", obj{"notifications": []obj{note("aaaaaaaaaaaaaaaa", secret, time.Now().Unix())}})
	a.ok("device.remove", obj{"device_id": c.id})
	f.equal(a.ok("notifications.list", obj{"after_id": 0, "limit": 10})["notifications"], []any{})
	st.Close()
	files, _ := filepath.Glob(path + "*")
	for _, name := range files {
		if data, _ := os.ReadFile(name); strings.Contains(string(data), secret) {
			t.Errorf("%s still has the text", name)
		}
	}
}

func TestTraffic(t *testing.T) {
	f := newFixture(t)
	small, big := f.newFamily(), f.newFamily()
	for range 20 {
		big.ok("family.get", obj{})
	}
	small.ok("family.get", obj{})
	ctx := context.Background()
	for range 2 {
		if err := f.server.SaveTraffic(ctx); err != nil {
			t.Fatal(err)
		}
	}
	list, err := f.store.TrafficSince(ctx, time.Now())
	if err != nil {
		t.Fatal(err)
	}
	if len(list) != 2 || list[0].FamilyID != familyOf(f, big) || list[0].Devices != 1 || list[1].In != 2 || list[0].In != 40 || list[0].Out < 20*list[1].Out {
		t.Fatalf("got %+v", list)
	}
}
