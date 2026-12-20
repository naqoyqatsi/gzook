package store

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"time"
)

const (
	// MaxTasks is how many tasks one child may have. A one-day task stops
	// counting once its day is over in every time zone.
	MaxTasks = 100
	// TaskDayTTL is how long a done day is kept, and a one-day task after its day.
	TaskDayTTL = 90 * 24 * time.Hour
	// pastTaskDays is how many days after the server's date a one-day task's
	// day is over in every time zone.
	pastTaskDays = 2
)

var (
	ErrTaskIDInUse  = errors.New("task ID is already used for another child's task")
	ErrTooManyTasks = errors.New("the child has too many tasks")
	ErrNotATaskDay  = errors.New("the task isn't on that day")
	ErrNotChild     = errors.New("the member isn't a child")
)

// Task is something a child should do, on one Day or on the same Weekdays every
// week. Due is a local time such as "17:00" by which it should be done.
type Task struct {
	ID       string  `json:"task_id"`
	MemberID string  `json:"member_id"`
	Title    string  `json:"title"`
	Weekdays []int   `json:"weekdays"`
	Day      *string `json:"day"`
	Due      *string `json:"due"`
	// Always null. Child app 1.0.17 can read a task only with these fields.
	OldStart   *string `json:"start"`
	OldMinutes *int64  `json:"minutes"`
	CreatedBy  string  `json:"created_by"`
	CreatedAt  int64   `json:"created_at"`
}

// TaskDay is a day on which the child marked a task as done.
type TaskDay struct {
	TaskID string `json:"task_id"`
	Day    string `json:"day"`
	DoneAt int64  `json:"done_at"`
}

const selectTask = `
	SELECT id, member_id, title, weekdays, day, due, created_by, created_at FROM tasks`

func scanTask(row scanner) (Task, error) {
	var t Task
	var weekdays sql.NullString
	err := row.Scan(&t.ID, &t.MemberID, &t.Title, &weekdays, &t.Day, &t.Due, &t.CreatedBy, &t.CreatedAt)
	if err == nil && weekdays.Valid {
		err = json.Unmarshal([]byte(weekdays.String), &t.Weekdays)
	}
	return t, err
}

// SaveTask adds a task for a child of the caller's family, or changes it. A
// changed task keeps its creator and the days it was done.
func (s *Store) SaveTask(ctx context.Context, c *Caller, t Task) (Task, error) {
	err := s.tx(ctx, func(tx *sql.Tx) error {
		var role string
		err := tx.QueryRowContext(ctx, "SELECT role FROM members WHERE family_id = ? AND id = ?", c.FamilyID, t.MemberID).Scan(&role)
		if errors.Is(err, sql.ErrNoRows) {
			return ErrNotFound
		}
		if err != nil {
			return err
		}
		if role != RoleChild {
			return ErrNotChild
		}
		old, err := scanTask(tx.QueryRowContext(ctx, selectTask+" WHERE id = ? AND family_id = ? AND deleted_at IS NULL", t.ID, c.FamilyID))
		switch {
		case errors.Is(err, sql.ErrNoRows):
			var count int
			var used bool
			if err := tx.QueryRowContext(ctx, `
				SELECT (SELECT count(*) FROM tasks WHERE family_id = ?1 AND member_id = ?2 AND deleted_at IS NULL
						AND (day IS NULL OR day >= ?4)),
					EXISTS (SELECT 1 FROM tasks WHERE id = ?3)`,
				c.FamilyID, t.MemberID, t.ID, s.Now().UTC().AddDate(0, 0, -pastTaskDays).Format(dayFormat)).Scan(&count, &used); err != nil {
				return err
			}
			if used {
				return ErrTaskIDInUse
			}
			if count >= MaxTasks {
				return ErrTooManyTasks
			}
			t.CreatedBy, t.CreatedAt = c.MemberID, s.now()
		case err != nil:
			return err
		case old.MemberID != t.MemberID:
			return ErrTaskIDInUse
		default:
			t.CreatedBy, t.CreatedAt = old.CreatedBy, old.CreatedAt
		}
		var weekdays any
		if t.Weekdays != nil {
			text, err := json.Marshal(t.Weekdays)
			if err != nil {
				return err
			}
			weekdays = string(text)
		}
		_, err = tx.ExecContext(ctx, `
			INSERT INTO tasks (id, family_id, member_id, title, weekdays, day, due, created_by, created_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
			ON CONFLICT (id) DO UPDATE SET title = excluded.title, weekdays = excluded.weekdays, day = excluded.day,
				due = excluded.due`,
			t.ID, c.FamilyID, t.MemberID, t.Title, weekdays, t.Day, t.Due, t.CreatedBy, t.CreatedAt)
		return err
	})
	return t, err
}

// DeleteTask removes a task from the child's list and returns its child. Its
// done days stay until they are deleted as old.
func (s *Store) DeleteTask(ctx context.Context, family, id string) (string, error) {
	var member string
	err := s.db.QueryRowContext(ctx, `
		UPDATE tasks SET deleted_at = ? WHERE id = ? AND family_id = ? AND deleted_at IS NULL RETURNING member_id`,
		s.now(), id, family).Scan(&member)
	if errors.Is(err, sql.ErrNoRows) {
		return "", ErrNotFound
	}
	return member, err
}

// Tasks returns a child's tasks, and the days from one day to another on which
// they were done.
func (s *Store) Tasks(ctx context.Context, family, member, from, to string) ([]Task, []TaskDay, error) {
	tasks, days := []Task{}, []TaskDay{}
	rows, err := s.db.QueryContext(ctx, selectTask+`
		WHERE family_id = ? AND member_id = ? AND deleted_at IS NULL ORDER BY coalesce(due, '99:99'), created_at, rowid`,
		family, member)
	if err != nil {
		return tasks, days, err
	}
	defer rows.Close()
	for rows.Next() {
		t, err := scanTask(rows)
		if err != nil {
			return tasks, days, err
		}
		tasks = append(tasks, t)
	}
	if err := rows.Err(); err != nil {
		return tasks, days, err
	}
	rows, err = s.db.QueryContext(ctx, `
		SELECT d.task_id, d.day, d.done_at FROM task_days d JOIN tasks t ON t.id = d.task_id
		WHERE t.family_id = ? AND t.member_id = ? AND t.deleted_at IS NULL AND d.day BETWEEN ? AND ?
		ORDER BY d.day, d.done_at`, family, member, from, to)
	if err != nil {
		return tasks, days, err
	}
	defer rows.Close()
	for rows.Next() {
		var d TaskDay
		if err := rows.Scan(&d.TaskID, &d.Day, &d.DoneAt); err != nil {
			return tasks, days, err
		}
		days = append(days, d)
	}
	return tasks, days, rows.Err()
}

// SetTaskDone marks a task of the calling child as done on a day, or not done.
// It reports whether anything changed.
func (s *Store) SetTaskDone(ctx context.Context, c *Caller, id, day string, done bool) (bool, error) {
	changed := false
	err := s.tx(ctx, func(tx *sql.Tx) error {
		t, err := scanTask(tx.QueryRowContext(ctx, selectTask+" WHERE id = ? AND family_id = ? AND member_id = ? AND deleted_at IS NULL",
			id, c.FamilyID, c.MemberID))
		if errors.Is(err, sql.ErrNoRows) {
			return ErrNotFound
		}
		if err != nil {
			return err
		}
		if !t.On(day) {
			return ErrNotATaskDay
		}
		var res sql.Result
		if done {
			res, err = tx.ExecContext(ctx, "INSERT INTO task_days (task_id, day, done_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING", id, day, s.now())
		} else {
			res, err = tx.ExecContext(ctx, "DELETE FROM task_days WHERE task_id = ? AND day = ?", id, day)
		}
		if err != nil {
			return err
		}
		n, err := res.RowsAffected()
		changed = n > 0
		return err
	})
	return changed, err
}

// On reports whether the task is on a day such as "2026-12-14".
func (t Task) On(day string) bool {
	if t.Day != nil {
		return *t.Day == day
	}
	d, err := time.Parse(dayFormat, day)
	if err != nil {
		return false
	}
	weekday := int(d.Weekday())
	if weekday == 0 {
		weekday = 7
	}
	for _, w := range t.Weekdays {
		if w == weekday {
			return true
		}
	}
	return false
}

// AllTasks returns every task of the family that isn't deleted, and all of their
// done days, for the export.
func (s *Store) AllTasks(ctx context.Context, family string) ([]Task, []TaskDay, error) {
	tasks, days := []Task{}, []TaskDay{}
	f, err := s.Family(ctx, family)
	if err != nil {
		return tasks, days, err
	}
	for _, m := range f.Members {
		if m.Role != RoleChild {
			continue
		}
		t, d, err := s.Tasks(ctx, family, m.ID, "0000-00-00", "9999-99-99")
		if err != nil {
			return tasks, days, err
		}
		tasks, days = append(tasks, t...), append(days, d...)
	}
	return tasks, days, nil
}
