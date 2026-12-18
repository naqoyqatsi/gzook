package api

import (
	"context"
	"regexp"
	"slices"
	"time"

	"gzook/server/internal/store"
)

const (
	partSchedule  = "schedule"
	partAppModes  = "app_modes"
	partOverride  = "override"
	partDeveloper = "developer"
	partDefaults  = "default_apps"

	maxWindows     = 50
	maxCopyTargets = 50
	maxOverride    = 366 * 24 * time.Hour
)

var (
	clockTime   = regexp.MustCompile(`^([01][0-9]|2[0-3]):[0-5][0-9]$`)
	packageName = regexp.MustCompile(`^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)*$`)
)

type rulesEvent struct {
	Event      string   `json:"event"`
	DeviceID   string   `json:"device_id"`
	Version    int64    `json:"rules_version"`
	Parts      []string `json:"parts"`
	ByMemberID string   `json:"by_member_id"`
}

// rulesChanged tells the child device and all parents about a change.
func (s *Server) rulesChanged(ctx context.Context, c *store.Caller, device string, version int64, parts ...string) {
	s.hub.send(c.FamilyID, rulesEvent{"rules.changed", device, version, parts, c.MemberID},
		func(to *store.Caller) bool { return isParent(to) || to.DeviceID == device })
	by, name := s.names(ctx, c.FamilyID, c.MemberID, device)
	s.push(ctx, c.FamilyID, pushMessage{Event: "rules.changed", ByName: by, DeviceName: name, DeviceID: device, Parts: parts},
		otherThan(c.DeviceID))
}

// rulesTarget is the part that all changes to one device have in common.
type rulesTarget struct {
	DeviceID string `json:"device_id"`
	Version  int64  `json:"rules_version"`
}

func (s *Server) changeRules(ctx context.Context, c *store.Caller, t rulesTarget, part string, change func(*store.Rules)) (any, error) {
	version, err := s.store.ChangeRules(ctx, c.FamilyID, t.DeviceID, t.Version, change)
	if err != nil {
		return nil, err
	}
	s.rulesChanged(ctx, c, t.DeviceID, version, part)
	return map[string]int64{"rules_version": version}, nil
}

// rulesGet lets a child device read only its own rules.
func (s *Server) rulesGet(ctx context.Context, c *store.Caller, p struct {
	DeviceID string `json:"device_id"`
}) (any, error) {
	if c.Role == store.RoleChild && p.DeviceID != c.DeviceID {
		return nil, store.ErrNotFound
	}
	return result(s.store.Rules(ctx, c.FamilyID, p.DeviceID))
}

func checkSchedule(windows []store.Window) error {
	if windows == nil {
		return invalid("schedule is missing")
	}
	if len(windows) > maxWindows {
		return invalid("schedule has too many windows")
	}
	for _, w := range windows {
		days := slices.Clone(w.Weekdays)
		slices.Sort(days)
		if len(days) == 0 || days[0] < 1 || days[len(days)-1] > 7 || len(slices.Compact(days)) != len(w.Weekdays) {
			return invalid("weekdays must be different numbers from 1 to 7")
		}
		if !clockTime.MatchString(w.From) || !clockTime.MatchString(w.To) {
			return invalid("from and to must be times such as 21:00")
		}
	}
	return nil
}

func (s *Server) rulesSetSchedule(ctx context.Context, c *store.Caller, p struct {
	rulesTarget
	Schedule []store.Window `json:"schedule"`
}) (any, error) {
	if err := checkSchedule(p.Schedule); err != nil {
		return nil, err
	}
	return s.changeRules(ctx, c, p.rulesTarget, partSchedule, func(r *store.Rules) { r.Schedule = p.Schedule })
}

func (s *Server) rulesSetAppMode(ctx context.Context, c *store.Caller, p struct {
	rulesTarget
	Package string `json:"package"`
	Mode    string `json:"mode"`
}) (any, error) {
	if err := checkPackage(p.Package); err != nil {
		return nil, err
	}
	if !slices.Contains([]string{store.ModeAllowed, store.ModeFollow, store.ModeBlocked}, p.Mode) {
		return nil, invalid("mode must be allowed, follow or blocked")
	}
	return s.changeRules(ctx, c, p.rulesTarget, partAppModes, func(r *store.Rules) {
		if p.Mode == store.ModeFollow {
			delete(r.AppModes, p.Package)
		} else {
			r.AppModes[p.Package] = p.Mode
		}
	})
}

func (s *Server) rulesSetOverride(ctx context.Context, c *store.Caller, p struct {
	rulesTarget
	store.Override
}) (any, error) {
	if p.Mode != "locked" && p.Mode != "unlocked" {
		return nil, invalid("mode must be locked or unlocked")
	}
	if err := checkUntil(s.store.Now(), p.Until); err != nil {
		return nil, err
	}
	return s.changeRules(ctx, c, p.rulesTarget, partOverride, func(r *store.Rules) { r.Override = &p.Override })
}

// checkUntil checks the end of an override.
func checkUntil(now time.Time, until int64) error {
	if until <= now.Unix() || until > now.Add(maxOverride).Unix() {
		return invalid("until must be a Unix time in seconds, in the future and at most a year away")
	}
	return nil
}

func (s *Server) rulesClearOverride(ctx context.Context, c *store.Caller, p rulesTarget) (any, error) {
	return s.changeRules(ctx, c, p, partOverride, func(r *store.Rules) { r.Override = nil })
}

func (s *Server) rulesSetDeveloper(ctx context.Context, c *store.Caller, p struct {
	rulesTarget
	Allowed bool `json:"allowed"`
}) (any, error) {
	return s.changeRules(ctx, c, p.rulesTarget, partDeveloper, func(r *store.Rules) { r.Developer = p.Allowed })
}

// rulesSetDefaultApp chooses the app for a job, or with a null package gives
// the job back to the phone's own default.
func (s *Server) rulesSetDefaultApp(ctx context.Context, c *store.Caller, p struct {
	rulesTarget
	Role    string  `json:"role"`
	Package *string `json:"package"`
}) (any, error) {
	if !slices.Contains(store.DefaultRoles, p.Role) {
		return nil, invalid("role must be phone, messages, camera, clock or contacts")
	}
	if p.Package != nil {
		if err := checkPackage(*p.Package); err != nil {
			return nil, err
		}
	}
	return s.changeRules(ctx, c, p.rulesTarget, partDefaults, func(r *store.Rules) {
		if p.Package == nil {
			delete(r.DefaultApps, p.Role)
		} else {
			r.DefaultApps[p.Role] = *p.Package
		}
	})
}

func (s *Server) rulesCopy(ctx context.Context, c *store.Caller, p struct {
	From    string             `json:"from_device_id"`
	Parts   []string           `json:"parts"`
	Targets []store.CopyTarget `json:"targets"`
}) (any, error) {
	schedule, appModes := slices.Contains(p.Parts, partSchedule), slices.Contains(p.Parts, partAppModes)
	for _, part := range p.Parts {
		if part != partSchedule && part != partAppModes {
			return nil, invalid("parts may contain schedule and app_modes")
		}
	}
	if !schedule && !appModes {
		return nil, invalid("parts is empty")
	}
	if len(p.Targets) == 0 || len(p.Targets) > maxCopyTargets {
		return nil, invalid("targets must have 1 to 50 devices")
	}
	seen := map[string]bool{p.From: true}
	for _, t := range p.Targets {
		if seen[t.DeviceID] {
			return nil, invalid("targets must be different devices, without the source")
		}
		seen[t.DeviceID] = true
	}
	done, err := s.store.CopyRules(ctx, c.FamilyID, p.From, schedule, appModes, p.Targets)
	if err != nil {
		return nil, err
	}
	for _, t := range done {
		s.rulesChanged(ctx, c, t.DeviceID, t.Version, p.Parts...)
	}
	return map[string]any{"targets": done}, nil
}
