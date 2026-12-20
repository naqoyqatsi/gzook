package store

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"time"
)

const (
	NotificationTTL = 7 * 24 * time.Hour
	CommandTTL      = 7 * 24 * time.Hour
	UsageTTL        = 90 * 24 * time.Hour
	countersTTL     = 365 * 24 * time.Hour
	// A phone that was off this long is told that it was removed.
	removedTTL = 365 * 24 * time.Hour

	dayFormat = "2006-01-02"
)

// Status is the latest state of a child device. Fields the device doesn't know
// are null.
type Status struct {
	Battery    *int    `json:"battery"`
	Charging   *bool   `json:"charging"`
	Network    *string `json:"network"`
	AppVersion *string `json:"app_version"`
	// TimeZone is an IANA name. Parents need it to show the schedule, which is in
	// the device's local time.
	TimeZone   *string `json:"time_zone"`
	ReportedAt int64   `json:"reported_at"`
}

// App is an app on a child device. Roles are the jobs from DefaultRoles it can
// do, and DefaultFor those it is the phone's default for.
type App struct {
	Package    string   `json:"package"`
	Label      string   `json:"label"`
	Version    string   `json:"version"`
	System     bool     `json:"system"`
	Roles      []string `json:"roles,omitempty"`
	DefaultFor []string `json:"default_for,omitempty"`
}

type AppList struct {
	Apps       []App  `json:"apps"`
	ReportedAt *int64 `json:"reported_at"`
}

// UsageDay holds the seconds each app was in the foreground on one day.
type UsageDay struct {
	Day     string           `json:"day"`
	Seconds map[string]int64 `json:"seconds"`
}

type Notification struct {
	ID       int64  `json:"id"`
	DeviceID string `json:"device_id"`
	Package  string `json:"package"`
	Title    string `json:"title"`
	Text     string `json:"text"`
	PostedAt int64  `json:"posted_at"`
}

// NewNotification is a notification as a child device reports it.
type NewNotification struct {
	ClientID string `json:"client_id"`
	Package  string `json:"package"`
	Title    string `json:"title"`
	Text     string `json:"text"`
	PostedAt int64  `json:"posted_at"`
}

func (s *Store) SaveStatus(ctx context.Context, device string, st Status) error {
	st.ReportedAt = s.now()
	text, err := json.Marshal(st)
	if err != nil {
		return err
	}
	_, err = s.db.ExecContext(ctx, "UPDATE devices SET last_status = ?, last_seen_at = ? WHERE id = ?",
		string(text), s.now(), device)
	return err
}

func (s *Store) SaveApps(ctx context.Context, device string, apps []App) error {
	text, err := json.Marshal(apps)
	if err != nil {
		return err
	}
	_, err = s.db.ExecContext(ctx, `
		INSERT INTO installed_apps (device_id, apps, reported_at) VALUES (?, ?, ?)
		ON CONFLICT (device_id) DO UPDATE SET apps = excluded.apps, reported_at = excluded.reported_at`,
		device, string(text), s.now())
	return err
}

// checkChild fails with ErrNotFound unless device is a child device of the
// family.
func checkChild(ctx context.Context, q querier, family, device string) error {
	var one int
	err := q.QueryRowContext(ctx, `
		SELECT 1 FROM devices d JOIN members m ON m.id = d.member_id
		WHERE d.id = ? AND d.family_id = ? AND d.revoked_at IS NULL AND m.role = 'child'`, device, family).Scan(&one)
	if errors.Is(err, sql.ErrNoRows) {
		return ErrNotFound
	}
	return err
}

// Apps returns an empty list without a time if the device hasn't reported yet.
func (s *Store) Apps(ctx context.Context, family, device string) (AppList, error) {
	list := AppList{Apps: []App{}}
	if err := checkChild(ctx, s.db, family, device); err != nil {
		return list, err
	}
	var text string
	err := s.db.QueryRowContext(ctx,
		"SELECT apps, reported_at FROM installed_apps WHERE device_id = ?", device).Scan(&text, &list.ReportedAt)
	if errors.Is(err, sql.ErrNoRows) {
		return list, nil
	}
	if err != nil {
		return list, err
	}
	return list, json.Unmarshal([]byte(text), &list.Apps)
}

// SaveUsage replaces the totals of one day.
func (s *Store) SaveUsage(ctx context.Context, device string, u UsageDay) error {
	return s.tx(ctx, func(tx *sql.Tx) error {
		if _, err := tx.ExecContext(ctx,
			"DELETE FROM app_usage WHERE device_id = ? AND day = ?", device, u.Day); err != nil {
			return err
		}
		for pkg, seconds := range u.Seconds {
			if _, err := tx.ExecContext(ctx,
				"INSERT INTO app_usage (device_id, day, package, foreground_seconds) VALUES (?, ?, ?, ?)",
				device, u.Day, pkg, seconds); err != nil {
				return err
			}
		}
		return nil
	})
}

// Usage returns the days that have data, both limits included.
func (s *Store) Usage(ctx context.Context, family, device, from, to string) ([]UsageDay, error) {
	days := []UsageDay{}
	if err := checkChild(ctx, s.db, family, device); err != nil {
		return days, err
	}
	rows, err := s.db.QueryContext(ctx, `
		SELECT day, package, foreground_seconds FROM app_usage
		WHERE device_id = ? AND day BETWEEN ? AND ? ORDER BY day, package`, device, from, to)
	if err != nil {
		return days, err
	}
	defer rows.Close()
	for rows.Next() {
		var day, pkg string
		var seconds int64
		if err := rows.Scan(&day, &pkg, &seconds); err != nil {
			return days, err
		}
		if len(days) == 0 || days[len(days)-1].Day != day {
			days = append(days, UsageDay{Day: day, Seconds: map[string]int64{}})
		}
		days[len(days)-1].Seconds[pkg] = seconds
	}
	return days, rows.Err()
}

// AddNotifications stores notifications that aren't stored yet and returns how
// many were new. It skips those that are already past their retention time.
func (s *Store) AddNotifications(ctx context.Context, device string, list []NewNotification) (int64, error) {
	var added int64
	err := s.tx(ctx, func(tx *sql.Tx) error {
		oldest := s.Now().Add(-NotificationTTL).Unix()
		for _, n := range list {
			if n.PostedAt < oldest {
				continue
			}
			// A device clock that is ahead must not extend the retention.
			res, err := tx.ExecContext(ctx, `
				INSERT INTO notifications (device_id, client_id, package, title, text, posted_at)
				VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (device_id, client_id) DO NOTHING`,
				device, n.ClientID, n.Package, n.Title, n.Text, min(n.PostedAt, s.now()))
			if err != nil {
				return err
			}
			count, err := res.RowsAffected()
			if err != nil {
				return err
			}
			added += count
		}
		return nil
	})
	return added, err
}

// Notifications returns the family's notifications with an ID above after,
// oldest first.
func (s *Store) Notifications(ctx context.Context, family string, after int64, limit int) ([]Notification, error) {
	list := []Notification{}
	rows, err := s.db.QueryContext(ctx, `
		SELECT n.id, n.device_id, n.package, coalesce(n.title, ''), coalesce(n.text, ''), n.posted_at
		FROM notifications n JOIN devices d ON d.id = n.device_id
		WHERE d.family_id = ? AND n.id > ? ORDER BY n.id LIMIT ?`, family, after, limit)
	if err != nil {
		return list, err
	}
	defer rows.Close()
	for rows.Next() {
		var n Notification
		if err := rows.Scan(&n.ID, &n.DeviceID, &n.Package, &n.Title, &n.Text, &n.PostedAt); err != nil {
			return list, err
		}
		list = append(list, n)
	}
	return list, rows.Err()
}

// DeleteOld removes family data that is past its retention time.
func (s *Store) DeleteOld(ctx context.Context) error {
	now := s.Now()
	return s.tx(ctx, func(tx *sql.Tx) error {
		for _, d := range []struct {
			query string
			limit any
		}{
			{"DELETE FROM notifications WHERE posted_at < ?", now.Add(-NotificationTTL).Unix()},
			{"DELETE FROM commands WHERE finished_at < ?", now.Add(-CommandTTL).Unix()},
			{"DELETE FROM requests WHERE created_at < ?", now.Add(-RequestTTL).Unix()},
			{"DELETE FROM app_usage WHERE day < ?", now.Add(-UsageTTL).UTC().Format(dayFormat)},
			{"DELETE FROM usage_counters WHERE day < ?", now.Add(-countersTTL).UTC().Format(dayFormat)},
			{"DELETE FROM removed_devices WHERE removed_at < ?", now.Add(-removedTTL).Unix()},
			{"DELETE FROM task_days WHERE day < ?", now.Add(-TaskDayTTL).UTC().Format(dayFormat)},
			{"DELETE FROM tasks WHERE day < ?", now.Add(-TaskDayTTL).UTC().Format(dayFormat)},
			{"DELETE FROM tasks WHERE deleted_at < ? AND NOT EXISTS (SELECT 1 FROM task_days d WHERE d.task_id = tasks.id)", now.Unix()},
		} {
			if _, err := tx.ExecContext(ctx, d.query, d.limit); err != nil {
				return err
			}
		}
		return nil
	})
}
