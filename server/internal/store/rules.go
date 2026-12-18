package store

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"maps"
	"slices"
)

const (
	ModeAllowed = "allowed"
	ModeFollow  = "follow"
	ModeBlocked = "blocked"
)

// DefaultRoles are the jobs on a child device for which a parent can choose the
// app.
var DefaultRoles = []string{"phone", "messages", "camera", "clock", "contacts"}

// Window is a time during which a device is locked. From and To are local times
// such as "21:00". Weekdays are ISO numbers and name the day the window starts.
type Window struct {
	Weekdays []int  `json:"weekdays"`
	From     string `json:"from"`
	To       string `json:"to"`
}

type Override struct {
	Mode  string `json:"mode"`
	Until int64  `json:"until"`
}

// Rules are the rules of one child device. An app missing from AppModes has the
// mode "follow". DefaultApps maps a job from DefaultRoles to the app a parent
// chose for it; a missing job keeps the phone's own default.
type Rules struct {
	DeviceID    string            `json:"device_id"`
	Version     int64             `json:"rules_version"`
	Schedule    []Window          `json:"schedule"`
	AppModes    map[string]string `json:"app_modes"`
	DefaultApps map[string]string `json:"default_apps"`
	Override    *Override         `json:"override"`
	// Developer lets the child turn on Android's developer options and USB
	// debugging.
	Developer bool `json:"developer"`
}

// CopyTarget is a device to copy rules to, with the version the change is based
// on.
type CopyTarget struct {
	DeviceID string `json:"device_id"`
	Version  int64  `json:"rules_version"`
}

type querier interface {
	QueryRowContext(ctx context.Context, query string, args ...any) *sql.Row
}

func loadRules(ctx context.Context, q querier, family, device string) (Rules, error) {
	r := Rules{DeviceID: device}
	var schedule, modes, defaults string
	var mode sql.NullString
	var until sql.NullInt64
	err := q.QueryRowContext(ctx, `
		SELECT d.rules_version, d.schedule, d.app_modes, d.override_mode, d.override_until, d.developer, d.default_apps
		FROM devices d JOIN members m ON m.id = d.member_id
		WHERE d.id = ? AND d.family_id = ? AND d.revoked_at IS NULL AND m.role = 'child'`,
		device, family).Scan(&r.Version, &schedule, &modes, &mode, &until, &r.Developer, &defaults)
	if errors.Is(err, sql.ErrNoRows) {
		return r, ErrNotFound
	}
	if err != nil {
		return r, err
	}
	if mode.Valid {
		r.Override = &Override{Mode: mode.String, Until: until.Int64}
	}
	if err := json.Unmarshal([]byte(schedule), &r.Schedule); err != nil {
		return r, err
	}
	if err := json.Unmarshal([]byte(modes), &r.AppModes); err != nil {
		return r, err
	}
	return r, json.Unmarshal([]byte(defaults), &r.DefaultApps)
}

// saveRules stores r and increases its version.
func saveRules(ctx context.Context, tx *sql.Tx, r *Rules) error {
	schedule, err := json.Marshal(r.Schedule)
	if err != nil {
		return err
	}
	modes, err := json.Marshal(r.AppModes)
	if err != nil {
		return err
	}
	defaults, err := json.Marshal(r.DefaultApps)
	if err != nil {
		return err
	}
	var mode, until any
	if r.Override != nil {
		mode, until = r.Override.Mode, r.Override.Until
	}
	r.Version++
	_, err = tx.ExecContext(ctx, `
		UPDATE devices SET schedule = ?, app_modes = ?, override_mode = ?, override_until = ?, developer = ?, default_apps = ?,
		rules_version = ? WHERE id = ?`,
		string(schedule), string(modes), mode, until, r.Developer, string(defaults), r.Version, r.DeviceID)
	return err
}

// Rules returns the rules of a child device.
func (s *Store) Rules(ctx context.Context, family, device string) (Rules, error) {
	return loadRules(ctx, s.db, family, device)
}

// ChangeRules applies change if version is still the current one. Otherwise it
// returns a *ConflictError.
func (s *Store) ChangeRules(ctx context.Context, family, device string, version int64, change func(*Rules)) (int64, error) {
	var r Rules
	err := s.tx(ctx, func(tx *sql.Tx) error {
		var err error
		if r, err = loadRules(ctx, tx, family, device); err != nil {
			return err
		}
		if r.Version != version {
			return &ConflictError{Rules: []Rules{r}}
		}
		change(&r)
		return saveRules(ctx, tx, &r)
	})
	return r.Version, err
}

// CopyRules replaces the schedule, the app modes or both on every target, or
// changes nothing if any target is missing or out of date.
func (s *Store) CopyRules(ctx context.Context, family, from string, schedule, appModes bool, targets []CopyTarget) ([]CopyTarget, error) {
	done := make([]CopyTarget, 0, len(targets))
	err := s.tx(ctx, func(tx *sql.Tx) error {
		source, err := loadRules(ctx, tx, family, from)
		if err != nil {
			return err
		}
		var conflict ConflictError
		for _, t := range targets {
			r, err := loadRules(ctx, tx, family, t.DeviceID)
			if err != nil {
				return err
			}
			if r.Version != t.Version {
				conflict.Rules = append(conflict.Rules, r)
				continue
			}
			if schedule {
				r.Schedule = slices.Clone(source.Schedule)
			}
			if appModes {
				r.AppModes = maps.Clone(source.AppModes)
			}
			if err := saveRules(ctx, tx, &r); err != nil {
				return err
			}
			done = append(done, CopyTarget{DeviceID: r.DeviceID, Version: r.Version})
		}
		if conflict.Rules != nil {
			return &conflict
		}
		return nil
	})
	return done, err
}
