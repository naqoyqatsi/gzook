package store

import (
	"context"
	"database/sql"
	"time"
)

// Traffic is a data volume in bytes. Relay counts audio sent through TURN.
type Traffic struct{ In, Out, Relay int64 }

// FamilyTraffic is the volume of one family, with the size of the family.
type FamilyTraffic struct {
	FamilyID string
	Devices  int
	Traffic
}

// AddTraffic adds to today's counters. Families that no longer exist are
// skipped.
func (s *Store) AddTraffic(ctx context.Context, volumes map[string]Traffic) error {
	day := s.Now().UTC().Format(dayFormat)
	return s.tx(ctx, func(tx *sql.Tx) error {
		for family, t := range volumes {
			if _, err := tx.ExecContext(ctx, `
				INSERT INTO usage_counters (family_id, day, bytes_in, bytes_out, relay_bytes)
				SELECT id, ?, ?, ?, ? FROM families WHERE id = ?
				ON CONFLICT (family_id, day) DO UPDATE SET
					bytes_in = bytes_in + excluded.bytes_in,
					bytes_out = bytes_out + excluded.bytes_out,
					relay_bytes = relay_bytes + excluded.relay_bytes`,
				day, t.In, t.Out, t.Relay, family); err != nil {
				return err
			}
		}
		return nil
	})
}

// TrafficSince returns the volume of every family, the largest first.
func (s *Store) TrafficSince(ctx context.Context, since time.Time) ([]FamilyTraffic, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT f.id,
			(SELECT count(*) FROM devices d WHERE d.family_id = f.id AND d.revoked_at IS NULL),
			coalesce(sum(u.bytes_in), 0), coalesce(sum(u.bytes_out), 0), coalesce(sum(u.relay_bytes), 0)
		FROM families f LEFT JOIN usage_counters u ON u.family_id = f.id AND u.day >= ?
		GROUP BY f.id ORDER BY coalesce(sum(u.bytes_in + u.bytes_out + u.relay_bytes), 0) DESC, f.id`, since.UTC().Format(dayFormat))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var list []FamilyTraffic
	for rows.Next() {
		var t FamilyTraffic
		if err := rows.Scan(&t.FamilyID, &t.Devices, &t.In, &t.Out, &t.Relay); err != nil {
			return nil, err
		}
		list = append(list, t)
	}
	return list, rows.Err()
}
