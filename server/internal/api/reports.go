package api

import (
	"context"
	"regexp"
	"slices"
	"time"
	"unicode/utf8"

	"gzook/server/internal/store"
)

const (
	maxApps          = 3000
	maxNotifications = 100
	maxPage          = 500
	maxTitle         = 500
	maxText          = 5000
	maxLabel         = 200

	// A day can have 25 hours when the clocks change.
	maxDaySeconds = 25 * 60 * 60
)

var (
	clientID = regexp.MustCompile(`^[A-Za-z0-9_-]{16,64}$`)
	timeZone = regexp.MustCompile(`^[A-Za-z0-9_+/-]{1,64}$`)
)

type deviceEvent struct {
	Event    string `json:"event"`
	DeviceID string `json:"device_id"`
}

func (s *Server) tellParents(c *store.Caller, event string) {
	s.hub.send(c.FamilyID, deviceEvent{event, c.DeviceID}, isParent)
}

// truncate shortens text to at most n characters and replaces invalid UTF-8.
func truncate(text string, n int) string {
	runes := []rune(text)
	if len(runes) > n {
		runes = runes[:n]
	}
	return string(runes)
}

// knownRoles reports whether roles are different jobs from store.DefaultRoles.
func knownRoles(roles []string) bool {
	seen := map[string]bool{}
	for _, r := range roles {
		if seen[r] || !slices.Contains(store.DefaultRoles, r) {
			return false
		}
		seen[r] = true
	}
	return true
}

func checkPackage(name string) error {
	if len(name) > 255 || !packageName.MatchString(name) {
		return invalid("package isn't a valid package name")
	}
	return nil
}

func (s *Server) reportStatus(ctx context.Context, c *store.Caller, p struct {
	Status *store.Status `json:"status"`
}) (any, error) {
	st := p.Status
	switch {
	case st == nil:
		return nil, invalid("status is missing")
	case st.Battery != nil && (*st.Battery < 0 || *st.Battery > 100):
		return nil, invalid("battery must be from 0 to 100")
	case st.Network != nil && !slices.Contains([]string{"wifi", "cellular", "none"}, *st.Network):
		return nil, invalid("network must be wifi, cellular or none")
	case st.AppVersion != nil && utf8.RuneCountInString(*st.AppVersion) > 100:
		return nil, invalid("app_version is too long")
	case st.TimeZone != nil && !timeZone.MatchString(*st.TimeZone):
		return nil, invalid("time_zone must be a name such as Asia/Yerevan")
	}
	if err := s.store.SaveStatus(ctx, c.DeviceID, *st); err != nil {
		return nil, err
	}
	s.tellParents(c, "status.changed")
	return empty{}, nil
}

func (s *Server) reportApps(ctx context.Context, c *store.Caller, p struct {
	Apps []store.App `json:"apps"`
}) (any, error) {
	if p.Apps == nil || len(p.Apps) > maxApps {
		return nil, invalid("apps must be a list of at most 3000 apps")
	}
	for i := range p.Apps {
		a := &p.Apps[i]
		if err := checkPackage(a.Package); err != nil {
			return nil, err
		}
		if !knownRoles(a.Roles) || !knownRoles(a.DefaultFor) {
			return nil, invalid("roles and default_for may contain phone, messages, camera, clock and contacts, once each")
		}
		a.Label, a.Version = truncate(a.Label, maxLabel), truncate(a.Version, maxLabel)
	}
	if err := s.store.SaveApps(ctx, c.DeviceID, p.Apps); err != nil {
		return nil, err
	}
	s.tellParents(c, "apps.changed")
	return empty{}, nil
}

func parseDay(day string) (time.Time, error) {
	t, err := time.Parse("2006-01-02", day)
	if err != nil {
		return t, invalid("a day must look like 2026-12-10")
	}
	return t, nil
}

func (s *Server) reportUsage(ctx context.Context, c *store.Caller, p store.UsageDay) (any, error) {
	day, err := parseDay(p.Day)
	if err != nil {
		return nil, err
	}
	// The device's local date can be a day ahead of the server's.
	now := s.store.Now()
	if day.After(now.Add(24*time.Hour)) || day.Before(now.Add(-store.UsageTTL)) {
		return nil, invalid("day is in the future or more than 90 days ago")
	}
	if p.Seconds == nil || len(p.Seconds) > maxApps {
		return nil, invalid("seconds must have at most 3000 apps")
	}
	for pkg, seconds := range p.Seconds {
		if err := checkPackage(pkg); err != nil {
			return nil, err
		}
		if seconds < 0 || seconds > maxDaySeconds {
			return nil, invalid("seconds must fit in one day")
		}
	}
	if err := s.store.SaveUsage(ctx, c.DeviceID, p); err != nil {
		return nil, err
	}
	return empty{}, nil
}

func (s *Server) reportNotifications(ctx context.Context, c *store.Caller, p struct {
	Notifications []store.NewNotification `json:"notifications"`
}) (any, error) {
	if len(p.Notifications) == 0 || len(p.Notifications) > maxNotifications {
		return nil, invalid("notifications must have 1 to 100 entries")
	}
	for i := range p.Notifications {
		n := &p.Notifications[i]
		if !clientID.MatchString(n.ClientID) {
			return nil, invalid("client_id must have 16 to 64 letters, digits, dashes or underscores")
		}
		if err := checkPackage(n.Package); err != nil {
			return nil, err
		}
		n.Title, n.Text = truncate(n.Title, maxTitle), truncate(n.Text, maxText)
	}
	added, err := s.store.AddNotifications(ctx, c.DeviceID, p.Notifications)
	if err != nil {
		return nil, err
	}
	if added > 0 {
		s.tellParents(c, "notifications.added")
		_, device := s.names(ctx, c.FamilyID, "", c.DeviceID)
		last := p.Notifications[len(p.Notifications)-1]
		s.push(ctx, c.FamilyID, pushMessage{Event: "notifications.added", DeviceName: device, DeviceID: c.DeviceID,
			Package: last.Package, Title: truncate(last.Title, pushTitle), Text: truncate(last.Text, pushText), Count: added},
			func(sub store.Subscription) bool { return sub.RelayedNotifications })
	}
	return empty{}, nil
}

func (s *Server) appsGet(ctx context.Context, c *store.Caller, p struct {
	DeviceID string `json:"device_id"`
}) (any, error) {
	return result(s.store.Apps(ctx, c.FamilyID, p.DeviceID))
}

func (s *Server) usageGet(ctx context.Context, c *store.Caller, p struct {
	DeviceID string `json:"device_id"`
	From     string `json:"from_day"`
	To       string `json:"to_day"`
}) (any, error) {
	for _, day := range []string{p.From, p.To} {
		if _, err := parseDay(day); err != nil {
			return nil, err
		}
	}
	days, err := s.store.Usage(ctx, c.FamilyID, p.DeviceID, p.From, p.To)
	if err != nil {
		return nil, err
	}
	return map[string]any{"days": days}, nil
}

func (s *Server) notificationsList(ctx context.Context, c *store.Caller, p struct {
	AfterID int64 `json:"after_id"`
	Limit   int   `json:"limit"`
}) (any, error) {
	if p.Limit < 1 || p.Limit > maxPage {
		return nil, invalid("limit must be from 1 to 500")
	}
	list, err := s.store.Notifications(ctx, c.FamilyID, p.AfterID, p.Limit)
	if err != nil {
		return nil, err
	}
	return map[string]any{"notifications": list}, nil
}

func (s *Server) commandSend(ctx context.Context, c *store.Caller, p struct {
	CommandID string `json:"command_id"`
	DeviceID  string `json:"device_id"`
	Type      string `json:"type"`
	Package   string `json:"package"`
}) (any, error) {
	if !clientID.MatchString(p.CommandID) {
		return nil, invalid("command_id must have 16 to 64 letters, digits, dashes or underscores")
	}
	if p.Type != "uninstall_app" {
		return nil, invalid("type must be uninstall_app")
	}
	if err := checkPackage(p.Package); err != nil {
		return nil, err
	}
	added, err := s.store.AddCommand(ctx, c, store.Command{
		ID: p.CommandID, DeviceID: p.DeviceID, Type: p.Type, Package: p.Package})
	if err != nil {
		return nil, err
	}
	if added {
		s.hub.send(c.FamilyID, map[string]string{"event": "command.added"},
			func(to *store.Caller) bool { return to.DeviceID == p.DeviceID })
	}
	return empty{}, nil
}

func (s *Server) commandList(ctx context.Context, c *store.Caller, p struct {
	DeviceID string `json:"device_id"`
}) (any, error) {
	return s.commands(ctx, c, p.DeviceID, false)
}

func (s *Server) commandPending(ctx context.Context, c *store.Caller, _ empty) (any, error) {
	return s.commands(ctx, c, c.DeviceID, true)
}

func (s *Server) commands(ctx context.Context, c *store.Caller, device string, onlyPending bool) (any, error) {
	list, err := s.store.Commands(ctx, c.FamilyID, device, onlyPending)
	if err != nil {
		return nil, err
	}
	return map[string]any{"commands": list}, nil
}

type commandEvent struct {
	Event     string `json:"event"`
	CommandID string `json:"command_id"`
	DeviceID  string `json:"device_id"`
	Status    string `json:"status"`
}

func (s *Server) commandFinish(ctx context.Context, c *store.Caller, p struct {
	CommandID string  `json:"command_id"`
	Status    string  `json:"status"`
	Error     *string `json:"error"`
}) (any, error) {
	if p.Status != "done" && p.Status != "failed" {
		return nil, invalid("status must be done or failed")
	}
	if p.Error != nil {
		short := truncate(*p.Error, maxTitle)
		p.Error = &short
	}
	changed, err := s.store.FinishCommand(ctx, c.DeviceID, p.CommandID, p.Status, p.Error)
	if err != nil {
		return nil, err
	}
	if changed {
		s.hub.send(c.FamilyID, commandEvent{"command.finished", p.CommandID, c.DeviceID, p.Status}, isParent)
		if p.Status == "failed" {
			_, device := s.names(ctx, c.FamilyID, "", c.DeviceID)
			s.push(ctx, c.FamilyID, pushMessage{Event: "command.finished", DeviceName: device, DeviceID: c.DeviceID}, anyParent)
		}
	}
	return empty{}, nil
}

func (s *Server) familyExport(ctx context.Context, c *store.Caller, _ empty) (any, error) {
	export, err := s.store.Export(ctx, c.FamilyID)
	if err != nil {
		return nil, err
	}
	s.familyChanged(ctx, c, familyEvent{Change: "family_exported"})
	return export, nil
}
