package store

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"time"
)

const (
	RoleAdmin  = "admin"
	RoleParent = "parent"
	RoleChild  = "child"
)

const (
	SessionTTL    = 24 * time.Hour
	EnrollmentTTL = time.Hour
	InviteTTL     = 7 * 24 * time.Hour
)

// Caller is the device that makes a call, with the member it belongs to.
type Caller struct {
	FamilyID, MemberID, DeviceID, Role string
}

type Family struct {
	ID      string   `json:"family_id"`
	Name    string   `json:"name"`
	Members []Member `json:"members"`
	Devices []Device `json:"devices"`
}

type Member struct {
	ID   string `json:"member_id"`
	Name string `json:"name"`
	Role string `json:"role"`
}

type Device struct {
	ID         string          `json:"device_id"`
	MemberID   string          `json:"member_id"`
	Name       string          `json:"name"`
	LastSeenAt *int64          `json:"last_seen_at"`
	LastStatus json.RawMessage `json:"last_status"`
}

// Joined identifies a device that was just added. RecoveryCode is set only when
// a new code was made.
type Joined struct {
	FamilyID     string `json:"family_id"`
	MemberID     string `json:"member_id"`
	DeviceID     string `json:"device_id"`
	RecoveryCode string `json:"recovery_code,omitempty"`
}

// CreateInvite returns a code that allows one new family.
func (s *Store) CreateInvite(ctx context.Context) (string, error) {
	code := newCode(inviteLength)
	_, err := s.db.ExecContext(ctx,
		"INSERT INTO invites (code_hash, created_at, expires_at) VALUES (?, ?, ?)",
		hashCode(code), s.now(), s.Now().Add(InviteTTL).Unix())
	return code, err
}

// CreateFamily uses up an invite and creates a family with its first admin.
func (s *Store) CreateFamily(ctx context.Context, invite, family, member, device string, key []byte) (Joined, error) {
	j := Joined{FamilyID: newID(), MemberID: newID(), RecoveryCode: newCode(recoveryLength)}
	err := s.tx(ctx, func(tx *sql.Tx) error {
		err := mustAffect(tx.ExecContext(ctx,
			"UPDATE invites SET used_at = ?1 WHERE code_hash = ?2 AND used_at IS NULL AND expires_at > ?1",
			s.now(), hashCode(invite)))
		if errors.Is(err, ErrNotFound) {
			return ErrInvalidToken
		}
		if err != nil {
			return err
		}
		if _, err := tx.ExecContext(ctx,
			"INSERT INTO families (id, name, created_at) VALUES (?, ?, ?)",
			j.FamilyID, family, s.now()); err != nil {
			return err
		}
		if _, err := tx.ExecContext(ctx,
			"INSERT INTO members (id, family_id, name, role, recovery_code_hash, created_at) VALUES (?, ?, ?, ?, ?, ?)",
			j.MemberID, j.FamilyID, member, RoleAdmin, hashCode(j.RecoveryCode), s.now()); err != nil {
			return err
		}
		j.DeviceID, err = s.addDevice(ctx, tx, j.FamilyID, j.MemberID, device, key)
		return err
	})
	return j, err
}

func (s *Store) addDevice(ctx context.Context, tx *sql.Tx, family, member, name string, key []byte) (string, error) {
	var used bool
	if err := tx.QueryRowContext(ctx,
		"SELECT EXISTS (SELECT 1 FROM devices WHERE public_key = ?)", key).Scan(&used); err != nil {
		return "", err
	}
	if used {
		return "", ErrKeyInUse
	}
	id := newID()
	_, err := tx.ExecContext(ctx,
		"INSERT INTO devices (id, family_id, member_id, name, public_key, created_at) VALUES (?, ?, ?, ?, ?, ?)",
		id, family, member, name, key, s.now())
	return id, err
}

// CreateEnrollment returns a token that adds one device to the given member.
func (s *Store) CreateEnrollment(ctx context.Context, c *Caller, member string) (string, int64, error) {
	token, expires := NewToken(), s.Now().Add(EnrollmentTTL).Unix()
	err := mustAffect(s.db.ExecContext(ctx, `
		INSERT INTO enrollment_tokens (token_hash, family_id, member_id, created_by_device_id, expires_at)
		SELECT ?, family_id, id, ?, ? FROM members WHERE id = ? AND family_id = ?`,
		hashToken(token), c.DeviceID, expires, member, c.FamilyID))
	return token, expires, err
}

// UseEnrollment uses up a token and adds the device.
func (s *Store) UseEnrollment(ctx context.Context, token, device string, key []byte) (Joined, error) {
	var j Joined
	err := s.tx(ctx, func(tx *sql.Tx) error {
		err := tx.QueryRowContext(ctx, `
			UPDATE enrollment_tokens SET used_at = ?1
			WHERE token_hash = ?2 AND used_at IS NULL AND expires_at > ?1
			RETURNING family_id, member_id`,
			s.now(), hashToken(token)).Scan(&j.FamilyID, &j.MemberID)
		if errors.Is(err, sql.ErrNoRows) {
			return ErrInvalidToken
		}
		if err != nil {
			return err
		}
		j.DeviceID, err = s.addDevice(ctx, tx, j.FamilyID, j.MemberID, device, key)
		return err
	})
	return j, err
}

// UseRecovery adds a device to the admin who owns the code and replaces the
// code with a new one.
func (s *Store) UseRecovery(ctx context.Context, code, device string, key []byte) (Joined, error) {
	j := Joined{RecoveryCode: newCode(recoveryLength)}
	err := s.tx(ctx, func(tx *sql.Tx) error {
		err := tx.QueryRowContext(ctx,
			"UPDATE members SET recovery_code_hash = ? WHERE recovery_code_hash = ? AND role = ? RETURNING family_id, id",
			hashCode(j.RecoveryCode), hashCode(code), RoleAdmin).Scan(&j.FamilyID, &j.MemberID)
		if errors.Is(err, sql.ErrNoRows) {
			return ErrInvalidToken
		}
		if err != nil {
			return err
		}
		j.DeviceID, err = s.addDevice(ctx, tx, j.FamilyID, j.MemberID, device, key)
		return err
	})
	return j, err
}

// RenewRecovery replaces the caller's recovery code.
func (s *Store) RenewRecovery(ctx context.Context, c *Caller) (string, error) {
	code := newCode(recoveryLength)
	return code, mustAffect(s.db.ExecContext(ctx,
		"UPDATE members SET recovery_code_hash = ? WHERE id = ? AND role = ?", hashCode(code), c.MemberID, RoleAdmin))
}

// DeviceKey returns the key of a device that may log in.
func (s *Store) DeviceKey(ctx context.Context, device string) ([]byte, error) {
	var key []byte
	err := s.db.QueryRowContext(ctx, `
		SELECT d.public_key FROM devices d JOIN families f ON f.id = d.family_id
		WHERE d.id = ? AND d.revoked_at IS NULL AND f.status = 'active'`, device).Scan(&key)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrNotFound
	}
	return key, err
}

// RemovedKey returns the key that a removed device had.
func (s *Store) RemovedKey(ctx context.Context, device string) ([]byte, error) {
	var key []byte
	err := s.db.QueryRowContext(ctx, `
		SELECT public_key FROM devices WHERE id = ?1 AND revoked_at IS NOT NULL
		UNION ALL SELECT public_key FROM removed_devices WHERE device_id = ?1`, device).Scan(&key)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrNotFound
	}
	return key, err
}

// CreateSession logs a device in.
func (s *Store) CreateSession(ctx context.Context, device string) (string, int64, error) {
	token, expires := NewToken(), s.Now().Add(SessionTTL).Unix()
	err := s.tx(ctx, func(tx *sql.Tx) error {
		if err := mustAffect(tx.ExecContext(ctx,
			"UPDATE devices SET last_seen_at = ? WHERE id = ? AND revoked_at IS NULL", s.now(), device)); err != nil {
			return err
		}
		_, err := tx.ExecContext(ctx,
			"INSERT INTO sessions (token_hash, device_id, expires_at) VALUES (?, ?, ?)",
			hashToken(token), device, expires)
		return err
	})
	return token, expires, err
}

// Session returns the device that owns a session token.
func (s *Store) Session(ctx context.Context, token string) (*Caller, error) {
	var c Caller
	err := s.db.QueryRowContext(ctx, `
		SELECT d.family_id, d.member_id, d.id, m.role
		FROM sessions s
		JOIN devices d ON d.id = s.device_id
		JOIN members m ON m.id = d.member_id
		JOIN families f ON f.id = d.family_id
		WHERE s.token_hash = ? AND s.expires_at > ? AND d.revoked_at IS NULL AND f.status = 'active'`,
		hashToken(token), s.now()).Scan(&c.FamilyID, &c.MemberID, &c.DeviceID, &c.Role)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrNotFound
	}
	return &c, err
}

// DeleteSessions logs a device out everywhere.
func (s *Store) DeleteSessions(ctx context.Context, device string) error {
	_, err := s.db.ExecContext(ctx, "DELETE FROM sessions WHERE device_id = ?", device)
	return err
}

// Seen records that a device is connected.
func (s *Store) Seen(ctx context.Context, device string) error {
	_, err := s.db.ExecContext(ctx, "UPDATE devices SET last_seen_at = ? WHERE id = ?", s.now(), device)
	return err
}

func (s *Store) Family(ctx context.Context, id string) (Family, error) {
	f := Family{ID: id, Members: []Member{}, Devices: []Device{}}
	err := s.tx(ctx, func(tx *sql.Tx) error {
		if err := tx.QueryRowContext(ctx, "SELECT name FROM families WHERE id = ?", id).Scan(&f.Name); err != nil {
			return err
		}
		rows, err := tx.QueryContext(ctx,
			"SELECT id, name, role FROM members WHERE family_id = ? ORDER BY created_at, id", id)
		if err != nil {
			return err
		}
		defer rows.Close()
		for rows.Next() {
			var m Member
			if err := rows.Scan(&m.ID, &m.Name, &m.Role); err != nil {
				return err
			}
			f.Members = append(f.Members, m)
		}
		if err := rows.Err(); err != nil {
			return err
		}
		rows, err = tx.QueryContext(ctx, `
			SELECT id, member_id, name, last_seen_at, last_status FROM devices
			WHERE family_id = ? AND revoked_at IS NULL ORDER BY created_at, id`, id)
		if err != nil {
			return err
		}
		defer rows.Close()
		for rows.Next() {
			var d Device
			var status sql.NullString
			if err := rows.Scan(&d.ID, &d.MemberID, &d.Name, &d.LastSeenAt, &status); err != nil {
				return err
			}
			if status.Valid {
				d.LastStatus = json.RawMessage(status.String)
			}
			f.Devices = append(f.Devices, d)
		}
		return rows.Err()
	})
	if errors.Is(err, sql.ErrNoRows) {
		err = ErrNotFound
	}
	return f, err
}

func (s *Store) RenameFamily(ctx context.Context, id, name string) error {
	return mustAffect(s.db.ExecContext(ctx, "UPDATE families SET name = ? WHERE id = ?", name, id))
}

// DeleteFamily deletes everything the family owns if name matches its name.
func (s *Store) DeleteFamily(ctx context.Context, id, name string) error {
	return mustAffect(s.db.ExecContext(ctx, "DELETE FROM families WHERE id = ? AND name = ?", id, name))
}

func (s *Store) AddMember(ctx context.Context, family, name, role string) (string, error) {
	id := newID()
	_, err := s.db.ExecContext(ctx,
		"INSERT INTO members (id, family_id, name, role, created_at) VALUES (?, ?, ?, ?, ?)",
		id, family, name, role, s.now())
	return id, err
}

// memberRole also fails with ErrLastAdmin if the member is the only admin and
// wouldn't be one any more.
func memberRole(ctx context.Context, tx *sql.Tx, family, member, newRole string) (string, error) {
	var role string
	var admins int
	err := tx.QueryRowContext(ctx, `
		SELECT role, (SELECT count(*) FROM members WHERE family_id = ?1 AND role = 'admin')
		FROM members WHERE family_id = ?1 AND id = ?2`, family, member).Scan(&role, &admins)
	if errors.Is(err, sql.ErrNoRows) {
		return "", ErrNotFound
	}
	if err == nil && role == RoleAdmin && newRole != RoleAdmin && admins == 1 {
		err = ErrLastAdmin
	}
	return role, err
}

// UpdateMember changes a name and role. A member who stops being an admin loses
// their recovery code and the enrollment tokens they created.
func (s *Store) UpdateMember(ctx context.Context, family, member, name, role string) error {
	return s.tx(ctx, func(tx *sql.Tx) error {
		old, err := memberRole(ctx, tx, family, member, role)
		if err != nil {
			return err
		}
		if (old == RoleChild) != (role == RoleChild) {
			return ErrRoleChange
		}
		if _, err := tx.ExecContext(ctx,
			"UPDATE members SET name = ?, role = ? WHERE id = ?", name, role, member); err != nil {
			return err
		}
		if role == RoleAdmin {
			return nil
		}
		if _, err := tx.ExecContext(ctx,
			"UPDATE members SET recovery_code_hash = NULL WHERE id = ?", member); err != nil {
			return err
		}
		_, err = tx.ExecContext(ctx, `
			DELETE FROM enrollment_tokens
			WHERE created_by_device_id IN (SELECT id FROM devices WHERE member_id = ?)`, member)
		return err
	})
}

// RemoveMember deletes a member with their devices and returns the device IDs.
func (s *Store) RemoveMember(ctx context.Context, family, member string) ([]string, error) {
	var devices []string
	err := s.tx(ctx, func(tx *sql.Tx) error {
		if _, err := memberRole(ctx, tx, family, member, ""); err != nil {
			return err
		}
		rows, err := tx.QueryContext(ctx, "SELECT id FROM devices WHERE member_id = ?", member)
		if err != nil {
			return err
		}
		defer rows.Close()
		for rows.Next() {
			var id string
			if err := rows.Scan(&id); err != nil {
				return err
			}
			devices = append(devices, id)
		}
		if err := rows.Err(); err != nil {
			return err
		}
		_, err = tx.ExecContext(ctx, "DELETE FROM members WHERE id = ?", member)
		return err
	})
	return devices, err
}

func (s *Store) RenameDevice(ctx context.Context, family, device, name string) error {
	return mustAffect(s.db.ExecContext(ctx,
		"UPDATE devices SET name = ? WHERE id = ? AND family_id = ? AND revoked_at IS NULL", name, device, family))
}

// RemoveDevice rejects the device's key from now on and deletes everything else
// that belongs to the device, including the enrollment tokens it created.
func (s *Store) RemoveDevice(ctx context.Context, family, device string) error {
	return s.tx(ctx, func(tx *sql.Tx) error {
		if err := mustAffect(tx.ExecContext(ctx, `
			UPDATE devices SET revoked_at = ?, last_status = NULL, schedule = '[]', app_modes = '{}',
				override_mode = NULL, override_until = NULL
			WHERE id = ? AND family_id = ? AND revoked_at IS NULL`, s.now(), device, family)); err != nil {
			return err
		}
		for _, q := range []string{
			"DELETE FROM sessions WHERE device_id = ?",
			"DELETE FROM enrollment_tokens WHERE created_by_device_id = ?",
			"DELETE FROM push_subscriptions WHERE device_id = ?",
			"DELETE FROM installed_apps WHERE device_id = ?",
			"DELETE FROM app_usage WHERE device_id = ?",
			"DELETE FROM notifications WHERE device_id = ?",
			"DELETE FROM commands WHERE target_device_id = ?",
			"DELETE FROM requests WHERE device_id = ?",
		} {
			if _, err := tx.ExecContext(ctx, q, device); err != nil {
				return err
			}
		}
		return nil
	})
}
