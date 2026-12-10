package api

import (
	"context"
	"errors"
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

func (s *Server) familyChanged(family string, e familyEvent) {
	e.Event = "family.changed"
	s.hub.send(family, e, isParent)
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
	s.familyChanged(j.FamilyID, familyEvent{Change: "device_added", ByMemberID: j.MemberID, MemberID: j.MemberID, DeviceID: j.DeviceID})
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
	s.familyChanged(j.FamilyID, familyEvent{Change: "recovery_used", ByMemberID: j.MemberID, MemberID: j.MemberID, DeviceID: j.DeviceID})
	return j, nil
}

func (s *Server) recoveryRenew(ctx context.Context, c *store.Caller, _ empty) (any, error) {
	code, err := s.store.RenewRecovery(ctx, c)
	if err != nil {
		return nil, err
	}
	return map[string]string{"recovery_code": code}, nil
}

func (s *Server) familyGet(ctx context.Context, c *store.Caller, _ empty) (any, error) {
	return result(s.store.Family(ctx, c.FamilyID))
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
	s.familyChanged(c.FamilyID, familyEvent{Change: "family_renamed", ByMemberID: c.MemberID})
	return empty{}, nil
}

func (s *Server) familyDelete(ctx context.Context, c *store.Caller, p struct {
	FamilyName string `json:"family_name"`
}) (any, error) {
	err := s.store.DeleteFamily(ctx, c.FamilyID, p.FamilyName)
	if errors.Is(err, store.ErrNotFound) {
		return nil, invalid("family_name doesn't match the family's name")
	}
	if err != nil {
		return nil, err
	}
	s.familyChanged(c.FamilyID, familyEvent{Change: "family_deleted", ByMemberID: c.MemberID})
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
	s.familyChanged(c.FamilyID, familyEvent{Change: "member_added", ByMemberID: c.MemberID, MemberID: id})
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
	s.familyChanged(c.FamilyID, familyEvent{Change: "member_updated", ByMemberID: c.MemberID, MemberID: p.MemberID})
	return empty{}, nil
}

func (s *Server) memberRemove(ctx context.Context, c *store.Caller, p struct {
	MemberID string `json:"member_id"`
}) (any, error) {
	devices, err := s.store.RemoveMember(ctx, c.FamilyID, p.MemberID)
	if err != nil {
		return nil, err
	}
	s.familyChanged(c.FamilyID, familyEvent{Change: "member_removed", ByMemberID: c.MemberID, MemberID: p.MemberID})
	s.hub.kick(c.FamilyID, devices...)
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
	s.familyChanged(c.FamilyID, familyEvent{Change: "device_renamed", ByMemberID: c.MemberID, DeviceID: p.DeviceID})
	return empty{}, nil
}

func (s *Server) deviceRemove(ctx context.Context, c *store.Caller, p struct {
	DeviceID string `json:"device_id"`
}) (any, error) {
	if err := s.store.RemoveDevice(ctx, c.FamilyID, p.DeviceID); err != nil {
		return nil, err
	}
	s.familyChanged(c.FamilyID, familyEvent{Change: "device_removed", ByMemberID: c.MemberID, DeviceID: p.DeviceID})
	s.hub.kick(c.FamilyID, p.DeviceID)
	return empty{}, nil
}
