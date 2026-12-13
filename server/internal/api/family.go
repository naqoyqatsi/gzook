package api

import (
	"context"
	"errors"
	"log/slog"
	"strings"
	"unicode"
	"unicode/utf8"

	"gzook/server/internal/store"
)

// cleanName trims a name and checks that it has 1 to 100 printable characters.
func cleanName(field, name string) (string, error) {
	name = strings.TrimSpace(name)
	if n := utf8.RuneCountInString(name); n < 1 || n > 100 || strings.ContainsFunc(name, unicode.IsControl) {
		return "", invalid(field + " must have 1 to 100 characters")
	}
	return name, nil
}

type familyEvent struct {
	Event      string `json:"event"`
	Change     string `json:"change"`
	ByMemberID string `json:"by_member_id"`
	MemberID   string `json:"member_id,omitempty"`
	DeviceID   string `json:"device_id,omitempty"`
}

// familyChanged tells the parents what the caller did.
func (s *Server) familyChanged(ctx context.Context, c *store.Caller, e familyEvent) {
	s.familyNotice(ctx, c, e)()
}

// familyNotice prepares the same message before the change is made, because
// names and subscriptions may be gone afterwards.
func (s *Server) familyNotice(ctx context.Context, c *store.Caller, e familyEvent) (send func()) {
	e.Event, e.ByMemberID = "family.changed", c.MemberID
	by, device := s.names(ctx, c.FamilyID, c.MemberID, e.DeviceID)
	member, _ := s.names(ctx, c.FamilyID, e.MemberID, "")
	subs, err := s.store.Subscriptions(ctx, c.FamilyID)
	if err != nil {
		slog.Error("load push subscriptions", "error", err)
	}
	return func() {
		s.hub.send(c.FamilyID, e, func(*store.Caller) bool { return true })
		s.pushTo(c.FamilyID, subs, pushMessage{Event: e.Event, Change: e.Change, ByName: by,
			MemberName: member, DeviceName: device, DeviceID: e.DeviceID}, func(sub store.Subscription) bool {
			removed := (e.Change == "device_removed" && sub.DeviceID == e.DeviceID) ||
				(e.Change == "member_removed" && sub.MemberID == e.MemberID)
			return sub.DeviceID != c.DeviceID && !removed
		})
	}
}

func (s *Server) familyCreate(ctx context.Context, _ *store.Caller, p struct {
	InviteCode string `json:"invite_code"`
	FamilyName string `json:"family_name"`
	MemberName string `json:"member_name"`
	DeviceName string `json:"device_name"`
	PublicKey  string `json:"public_key"`
}) (any, error) {
	family, err := cleanName("family_name", p.FamilyName)
	if err != nil {
		return nil, err
	}
	member, err := cleanName("member_name", p.MemberName)
	if err != nil {
		return nil, err
	}
	device, err := cleanName("device_name", p.DeviceName)
	if err != nil {
		return nil, err
	}
	key, err := parseKey(p.PublicKey)
	if err != nil {
		return nil, err
	}
	return result(s.store.CreateFamily(ctx, p.InviteCode, family, member, device, key))
}

// result lets a handler return a store call directly.
func result[T any](v T, err error) (any, error) {
	if err != nil {
		return nil, err
	}
	return v, nil
}

func (s *Server) enrollmentCreate(ctx context.Context, c *store.Caller, p struct {
	MemberID string `json:"member_id"`
}) (any, error) {
	token, expires, err := s.store.CreateEnrollment(ctx, c, p.MemberID)
	if err != nil {
		return nil, err
	}
	return map[string]any{"token": token, "expires_at": expires}, nil
}

func (s *Server) enrollmentUse(ctx context.Context, _ *store.Caller, p struct {
	Token      string `json:"token"`
	DeviceName string `json:"device_name"`
	PublicKey  string `json:"public_key"`
}) (any, error) {
	device, err := cleanName("device_name", p.DeviceName)
	if err != nil {
		return nil, err
	}
	key, err := parseKey(p.PublicKey)
	if err != nil {
		return nil, err
	}
	j, err := s.store.UseEnrollment(ctx, p.Token, device, key)
	if err != nil {
		return nil, err
	}
	s.familyChanged(ctx, &store.Caller{FamilyID: j.FamilyID, MemberID: j.MemberID, DeviceID: j.DeviceID}, familyEvent{Change: "device_added", MemberID: j.MemberID, DeviceID: j.DeviceID})
	return j, nil
}

func (s *Server) recoveryUse(ctx context.Context, _ *store.Caller, p struct {
	RecoveryCode string `json:"recovery_code"`
	DeviceName   string `json:"device_name"`
	PublicKey    string `json:"public_key"`
}) (any, error) {
	device, err := cleanName("device_name", p.DeviceName)
	if err != nil {
		return nil, err
	}
	key, err := parseKey(p.PublicKey)
	if err != nil {
		return nil, err
	}
	j, err := s.store.UseRecovery(ctx, p.RecoveryCode, device, key)
	if err != nil {
		return nil, err
	}
	s.familyChanged(ctx, &store.Caller{FamilyID: j.FamilyID, MemberID: j.MemberID, DeviceID: j.DeviceID}, familyEvent{Change: "recovery_used", MemberID: j.MemberID, DeviceID: j.DeviceID})
	return j, nil
}

func (s *Server) recoveryRenew(ctx context.Context, c *store.Caller, _ empty) (any, error) {
	code, err := s.store.RenewRecovery(ctx, c)
	if err != nil {
		return nil, err
	}
	return map[string]string{"recovery_code": code}, nil
}

// familyGet gives a child device the family's names and devices, without when
// the devices were seen or their status.
func (s *Server) familyGet(ctx context.Context, c *store.Caller, _ empty) (any, error) {
	f, err := s.store.Family(ctx, c.FamilyID)
	if err != nil {
		return nil, err
	}
	if c.Role == store.RoleChild {
		for i := range f.Devices {
			f.Devices[i].LastSeenAt, f.Devices[i].LastStatus = nil, nil
		}
	}
	return f, nil
}

func (s *Server) familyRename(ctx context.Context, c *store.Caller, p struct {
	Name string `json:"name"`
}) (any, error) {
	name, err := cleanName("name", p.Name)
	if err != nil {
		return nil, err
	}
	if err := s.store.RenameFamily(ctx, c.FamilyID, name); err != nil {
		return nil, err
	}
	s.familyChanged(ctx, c, familyEvent{Change: "family_renamed"})
	return empty{}, nil
}

func (s *Server) familyDelete(ctx context.Context, c *store.Caller, p struct {
	FamilyName string `json:"family_name"`
}) (any, error) {
	notify := s.familyNotice(ctx, c, familyEvent{Change: "family_deleted"})
	err := s.store.DeleteFamily(ctx, c.FamilyID, p.FamilyName)
	if errors.Is(err, store.ErrNotFound) {
		return nil, invalid("family_name doesn't match the family's name")
	}
	if err != nil {
		return nil, err
	}
	notify()
	s.endListening(reasonRemoved, s.listens.removeIf(func(l *listening) bool { return l.family == c.FamilyID })...)
	s.hub.kickFamily(c.FamilyID)
	return empty{}, nil
}

func checkRole(role string) error {
	switch role {
	case store.RoleAdmin, store.RoleParent, store.RoleChild:
		return nil
	}
	return invalid("role must be admin, parent or child")
}

func (s *Server) memberAdd(ctx context.Context, c *store.Caller, p struct {
	Name string `json:"name"`
	Role string `json:"role"`
}) (any, error) {
	name, err := cleanName("name", p.Name)
	if err != nil {
		return nil, err
	}
	if err := checkRole(p.Role); err != nil {
		return nil, err
	}
	id, err := s.store.AddMember(ctx, c.FamilyID, name, p.Role)
	if err != nil {
		return nil, err
	}
	s.familyChanged(ctx, c, familyEvent{Change: "member_added", MemberID: id})
	return map[string]string{"member_id": id}, nil
}

func (s *Server) memberUpdate(ctx context.Context, c *store.Caller, p struct {
	MemberID string `json:"member_id"`
	Name     string `json:"name"`
	Role     string `json:"role"`
}) (any, error) {
	name, err := cleanName("name", p.Name)
	if err != nil {
		return nil, err
	}
	if err := checkRole(p.Role); err != nil {
		return nil, err
	}
	if err := s.store.UpdateMember(ctx, c.FamilyID, p.MemberID, name, p.Role); err != nil {
		return nil, err
	}
	s.familyChanged(ctx, c, familyEvent{Change: "member_updated", MemberID: p.MemberID})
	return empty{}, nil
}

func (s *Server) memberRemove(ctx context.Context, c *store.Caller, p struct {
	MemberID string `json:"member_id"`
}) (any, error) {
	notify := s.familyNotice(ctx, c, familyEvent{Change: "member_removed", MemberID: p.MemberID})
	devices, err := s.store.RemoveMember(ctx, c.FamilyID, p.MemberID)
	if err != nil {
		return nil, err
	}
	notify()
	s.disconnect(c.FamilyID, devices...)
	return empty{}, nil
}

func (s *Server) deviceRename(ctx context.Context, c *store.Caller, p struct {
	DeviceID string `json:"device_id"`
	Name     string `json:"name"`
}) (any, error) {
	name, err := cleanName("name", p.Name)
	if err != nil {
		return nil, err
	}
	if err := s.store.RenameDevice(ctx, c.FamilyID, p.DeviceID, name); err != nil {
		return nil, err
	}
	s.familyChanged(ctx, c, familyEvent{Change: "device_renamed", DeviceID: p.DeviceID})
	return empty{}, nil
}

func (s *Server) deviceRemove(ctx context.Context, c *store.Caller, p struct {
	DeviceID string `json:"device_id"`
}) (any, error) {
	notify := s.familyNotice(ctx, c, familyEvent{Change: "device_removed", DeviceID: p.DeviceID})
	if err := s.store.RemoveDevice(ctx, c.FamilyID, p.DeviceID); err != nil {
		return nil, err
	}
	notify()
	s.disconnect(c.FamilyID, p.DeviceID)
	return empty{}, nil
}
