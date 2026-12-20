package api

import (
	"context"
	"fmt"
	"strings"
	"testing"
	"time"
)

func TestTasks(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	sam := a.addMember("Sam", "child")
	c := a.enroll(sam)
	tablet := a.enroll(sam)
	kim := a.enroll(a.addMember("Kim", "parent"))
	max := a.enroll(a.addMember("Max", "child"))
	parent := a.connect().ready()
	child := tablet.connect().ready()
	other := max.connect().ready()

	now := time.Now().UTC()
	today := now.Format("2006-01-02")
	weekday := int(now.Weekday())
	if weekday == 0 {
		weekday = 7
	}
	tomorrow := weekday%7 + 1
	homework := obj{"task_id": "homework00000001", "member_id": sam, "title": "  Homework ", "weekdays": []int{weekday, tomorrow},
		"day": nil, "due": "17:00"}
	saved := a.ok("task.save", homework)
	f.equal(saved["title"], "Homework")
	f.equal(saved["created_by"], a.member)
	changed := obj{"event": "tasks.changed", "member_id": sam, "by_member_id": a.member}
	f.equal(parent.next(), changed)
	f.equal(child.next(), changed)
	room := obj{"task_id": "room000000000001", "member_id": sam, "title": "Tidy your room", "weekdays": nil, "day": today,
		"due": nil}
	kim.ok("task.save", room)
	parent.next()
	child.next()

	// A child device sees its member's tasks, with those that have a deadline first.
	week := obj{"from_day": today, "to_day": today}
	list := c.ok("task.list", week)
	f.equal(len(list["tasks"].([]any)), 2)
	f.equal(list["tasks"].([]any)[0].(obj)["task_id"], "homework00000001")
	f.equal(list["days"], []any{})
	f.equal(max.ok("task.list", obj{"member_id": sam, "from_day": today, "to_day": today})["tasks"], []any{})
	f.equal(a.ok("task.list", obj{"member_id": sam, "from_day": today, "to_day": today}), list)

	// Marking as done, twice, then not done.
	c.ok("task.done", obj{"task_id": "room000000000001", "day": today, "done": true})
	done := obj{"event": "tasks.changed", "member_id": sam, "by_member_id": sam}
	f.equal(parent.next(), done)
	f.equal(child.next(), done)
	tablet.ok("task.done", obj{"task_id": "room000000000001", "day": today, "done": true})
	days := a.ok("task.list", obj{"member_id": sam, "from_day": today, "to_day": today})["days"].([]any)
	f.equal(len(days), 1)
	f.equal(days[0].(obj)["day"], today)
	c.ok("task.done", obj{"task_id": "room000000000001", "day": today, "done": false})
	parent.next()
	f.equal(c.ok("task.list", week)["days"], []any{})

	// A task can only be done on its days, near today, by its child.
	yesterday := now.Add(-24 * time.Hour).Format("2006-01-02")
	c.fails("task.done", obj{"task_id": "room000000000001", "day": yesterday, "done": true}, 400, "invalid_params")
	c.fails("task.done", obj{"task_id": "homework00000001", "day": "2020-01-06", "done": true}, 400, "invalid_params")
	max.fails("task.done", obj{"task_id": "homework00000001", "day": today, "done": true}, 404, "not_found")
	a.fails("task.done", obj{"task_id": "homework00000001", "day": today, "done": true}, 403, "forbidden")

	// Only parents change tasks, and a changed task keeps who made it.
	c.fails("task.save", room, 403, "forbidden")
	c.fails("task.delete", obj{"task_id": "room000000000001"}, 403, "forbidden")
	homework["title"] = "Homework and reading"
	f.equal(kim.ok("task.save", homework)["created_by"], a.member)
	parent.next()
	homework["member_id"] = max.member
	a.fails("task.save", homework, 400, "invalid_params")
	a.ok("task.delete", obj{"task_id": "room000000000001"})
	parent.next()
	f.equal(len(c.ok("task.list", week)["tasks"].([]any)), 1)
	a.fails("task.delete", obj{"task_id": "room000000000001"}, 404, "not_found")

	export := a.ok("family.export", obj{})
	f.equal(len(export["tasks"].([]any)), 1)
	// Max's phone heard of none of Sam's changes: after the export, its next event is about Max.
	f.equal(other.next()["change"], "family_exported")
	a.ok("task.save", obj{"task_id": "maxtask000000001", "member_id": max.member, "title": "Walk the dog", "weekdays": nil, "day": today, "due": nil})
	f.equal(other.next(), obj{"event": "tasks.changed", "member_id": max.member, "by_member_id": a.member})

	// Another family can't see or change them.
	b := f.newFamily()
	f.equal(b.ok("task.list", obj{"member_id": sam, "from_day": today, "to_day": today}), obj{"tasks": []any{}, "days": []any{}})
	b.fails("task.delete", obj{"task_id": "homework00000001"}, 404, "not_found")
	homework["member_id"] = sam
	b.fails("task.save", homework, 404, "not_found")

	// Done days are deleted after 90 days, deleted tasks once they have none.
	f.equal(f.server.store.DeleteOld(context.Background()), nil)
}

func TestPastTasks(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	sam := a.addMember("Sam", "child")
	today := time.Now().UTC().Format("2006-01-02")
	task := func(i int) obj {
		return obj{"task_id": fmt.Sprintf("task%012d", i), "member_id": sam, "title": "Read", "weekdays": nil, "day": today, "due": nil}
	}
	for i := range 100 {
		a.ok("task.save", task(i))
	}
	a.fails("task.save", task(100), 400, "invalid_params")
	// Changing a task is allowed at the limit.
	a.ok("task.save", task(0))

	// Once their day is over everywhere, one-day tasks don't count.
	f.advance(3 * 24 * time.Hour)
	weekly := task(100)
	weekly["day"], weekly["weekdays"] = nil, []int{1, 2, 3, 4, 5, 6, 7}
	a.login().ok("task.save", weekly)

	// They are deleted 90 days after their day. Tasks on weekdays stay.
	f.advance(88 * 24 * time.Hour)
	f.equal(f.server.store.DeleteOld(context.Background()), nil)
	list := a.login().ok("task.list", obj{"member_id": sam, "from_day": today, "to_day": today})
	f.equal(len(list["tasks"].([]any)), 1)
}

func TestInvalidTasks(t *testing.T) {
	f := newFixture(t)
	a := f.newFamily()
	sam := a.addMember("Sam", "child")
	bad := func(extra obj) {
		t.Helper()
		p := obj{"task_id": "task000000000001", "member_id": sam, "title": "Read", "weekdays": []int{1}, "day": nil, "due": nil}
		for k, v := range extra {
			p[k] = v
		}
		a.fails("task.save", p, 400, "invalid_params")
	}
	bad(obj{"task_id": "short"})
	bad(obj{"title": "   "})
	bad(obj{"title": strings.Repeat("ä", 101)})
	bad(obj{"weekdays": nil})
	bad(obj{"day": "2026-12-14"})
	bad(obj{"weekdays": []int{}})
	bad(obj{"weekdays": []int{1, 1}})
	bad(obj{"weekdays": []int{8}})
	bad(obj{"weekdays": nil, "day": "2026-02-30"})
	bad(obj{"due": "7:00"})
	bad(obj{"due": "24:00"})
	bad(obj{"member_id": a.member})
	a.fails("task.list", obj{"from_day": "2026-12-14", "to_day": "2026-12-14"}, 400, "invalid_params")
	a.fails("task.list", obj{"member_id": sam, "from_day": "2026-12-14", "to_day": "2026-12-13"}, 400, "invalid_params")
	a.fails("task.list", obj{"member_id": sam, "from_day": "2026-01-01", "to_day": "2026-12-31"}, 400, "invalid_params")
}
