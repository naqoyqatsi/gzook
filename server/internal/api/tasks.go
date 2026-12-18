package api

import (
	"context"
	"slices"
	"strings"
	"time"
	"unicode/utf8"

	"gzook/server/internal/store"
)

const (
	maxTaskTitle = 100
	// maxTaskRange is the most days one task.list returns.
	maxTaskRange = 62
	// taskDaySlack is how far from the server's date a child device may mark a
	// day, because the device's date depends on its time zone.
	taskDaySlack = 2
)

type tasksEvent struct {
	Event      string `json:"event"`
	MemberID   string `json:"member_id"`
	ByMemberID string `json:"by_member_id"`
}

// tasksChanged tells the parents and the child's devices.
func (s *Server) tasksChanged(c *store.Caller, member string) {
	s.hub.send(c.FamilyID, tasksEvent{"tasks.changed", member, c.MemberID},
		func(to *store.Caller) bool { return isParent(to) || to.MemberID == member })
}

// taskList gives a child device its member's tasks, and a parent those of the
// child named by member_id.
func (s *Server) taskList(ctx context.Context, c *store.Caller, p struct {
	MemberID string `json:"member_id"`
	FromDay  string `json:"from_day"`
	ToDay    string `json:"to_day"`
}) (any, error) {
	from, err := parseDay(p.FromDay)
	if err != nil {
		return nil, err
	}
	to, err := parseDay(p.ToDay)
	if err != nil {
		return nil, err
	}
	if to.Before(from) || to.Sub(from) >= maxTaskRange*24*time.Hour {
		return nil, invalid("to_day must be from_day or later, and at most 62 days in all")
	}
	member := p.MemberID
	if c.Role == store.RoleChild {
		member = c.MemberID
	} else if member == "" {
		return nil, invalid("member_id is missing")
	}
	tasks, days, err := s.store.Tasks(ctx, c.FamilyID, member, p.FromDay, p.ToDay)
	if err != nil {
		return nil, err
	}
	return map[string]any{"tasks": tasks, "days": days}, nil
}

func (s *Server) taskSave(ctx context.Context, c *store.Caller, p store.Task) (any, error) {
	if !clientID.MatchString(p.ID) {
		return nil, invalid("task_id must have 16 to 64 letters, digits, dashes or underscores")
	}
	p.Title = strings.TrimSpace(p.Title)
	if p.Title == "" || utf8.RuneCountInString(p.Title) > maxTaskTitle {
		return nil, invalid("title must have 1 to 100 characters")
	}
	if (p.Weekdays == nil) == (p.Day == nil) {
		return nil, invalid("a task needs either weekdays or day")
	}
	if p.Weekdays != nil {
		days := slices.Clone(p.Weekdays)
		slices.Sort(days)
		if len(days) == 0 || days[0] < 1 || days[len(days)-1] > 7 || len(slices.Compact(days)) != len(p.Weekdays) {
			return nil, invalid("weekdays must be different numbers from 1 to 7")
		}
	}
	if p.Day != nil {
		if _, err := parseDay(*p.Day); err != nil {
			return nil, err
		}
	}
	if p.Start != nil && !clockTime.MatchString(*p.Start) {
		return nil, invalid("start must be a time such as 16:00")
	}
	if p.Minutes != nil && (p.Start == nil || *p.Minutes < 5 || *p.Minutes > 240) {
		return nil, invalid("minutes must be from 5 to 240, and needs start")
	}
	t, err := s.store.SaveTask(ctx, c, p)
	if err != nil {
		return nil, err
	}
	s.tasksChanged(c, t.MemberID)
	return t, nil
}

func (s *Server) taskDelete(ctx context.Context, c *store.Caller, p struct {
	TaskID string `json:"task_id"`
}) (any, error) {
	member, err := s.store.DeleteTask(ctx, c.FamilyID, p.TaskID)
	if err != nil {
		return nil, err
	}
	s.tasksChanged(c, member)
	return empty{}, nil
}

func (s *Server) taskDone(ctx context.Context, c *store.Caller, p struct {
	TaskID string `json:"task_id"`
	Day    string `json:"day"`
	Done   bool   `json:"done"`
}) (any, error) {
	day, err := parseDay(p.Day)
	if err != nil {
		return nil, err
	}
	today := s.store.Now().UTC().Truncate(24 * time.Hour)
	if day.Sub(today).Abs() > taskDaySlack*24*time.Hour {
		return nil, invalid("day must be today on the phone")
	}
	changed, err := s.store.SetTaskDone(ctx, c, p.TaskID, p.Day, p.Done)
	if err != nil {
		return nil, err
	}
	if changed {
		s.tasksChanged(c, c.MemberID)
	}
	return empty{}, nil
}
