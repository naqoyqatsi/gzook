package store

import (
	"context"
	"database/sql"
	"errors"
)

type Subscription struct {
	DeviceID, MemberID   string
	Endpoint             string
	P256dh, Auth         []byte
	RelayedNotifications bool
}

// ServerKey returns a stored key. The first time, it stores the one that create
// makes.
func (s *Store) ServerKey(ctx context.Context, name string, create func() ([]byte, error)) ([]byte, error) {
	var key []byte
	err := s.tx(ctx, func(tx *sql.Tx) error {
		err := tx.QueryRowContext(ctx, "SELECT value FROM server_keys WHERE name = ?", name).Scan(&key)
		if !errors.Is(err, sql.ErrNoRows) {
			return err
		}
		if key, err = create(); err != nil {
			return err
		}
		_, err = tx.ExecContext(ctx, "INSERT INTO server_keys (name, value) VALUES (?, ?)", name, key)
		return err
	})
	return key, err
}

// Subscribe replaces the device's push subscription.
func (s *Store) Subscribe(ctx context.Context, sub Subscription) error {
	_, err := s.db.ExecContext(ctx, `
		INSERT OR REPLACE INTO push_subscriptions
			(device_id, endpoint, p256dh, auth, relayed_notifications, created_at)
		VALUES (?, ?, ?, ?, ?, ?)`,
		sub.DeviceID, sub.Endpoint, sub.P256dh, sub.Auth, sub.RelayedNotifications, s.now())
	return err
}

// Unsubscribe removes the device's subscription. If endpoint isn't empty, it
// must match, so a newer subscription stays.
func (s *Store) Unsubscribe(ctx context.Context, device, endpoint string) error {
	_, err := s.db.ExecContext(ctx,
		"DELETE FROM push_subscriptions WHERE device_id = ?1 AND (?2 = '' OR endpoint = ?2)", device, endpoint)
	return err
}

// Subscriptions returns those of all parents in the family.
func (s *Store) Subscriptions(ctx context.Context, family string) ([]Subscription, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT p.device_id, d.member_id, p.endpoint, p.p256dh, p.auth, p.relayed_notifications
		FROM push_subscriptions p
		JOIN devices d ON d.id = p.device_id
		JOIN members m ON m.id = d.member_id
		WHERE d.family_id = ? AND d.revoked_at IS NULL AND m.role <> 'child'`, family)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var list []Subscription
	for rows.Next() {
		var p Subscription
		if err := rows.Scan(&p.DeviceID, &p.MemberID, &p.Endpoint, &p.P256dh, &p.Auth, &p.RelayedNotifications); err != nil {
			return nil, err
		}
		list = append(list, p)
	}
	return list, rows.Err()
}

// Names returns the names of a member and a device, or "" for those that don't
// exist in the family.
func (s *Store) Names(ctx context.Context, family, member, device string) (memberName, deviceName string, err error) {
	err = s.db.QueryRowContext(ctx, `
		SELECT coalesce((SELECT name FROM members WHERE family_id = ?1 AND id = ?2), ''),
		       coalesce((SELECT name FROM devices WHERE family_id = ?1 AND id = ?3), '')`,
		family, member, device).Scan(&memberName, &deviceName)
	return memberName, deviceName, err
}

// CheckChild fails with ErrNotFound unless device is a child device of the
// family.
func (s *Store) CheckChild(ctx context.Context, family, device string) error {
	return checkChild(ctx, s.db, family, device)
}
