package store

import (
	"context"
	"database/sql"
	"errors"
)

var ErrCommandIDInUse = errors.New("command ID is already used for something else")

type Command struct {
	ID         string  `json:"command_id"`
	DeviceID   string  `json:"device_id"`
	Type       string  `json:"type"`
	Package    string  `json:"package"`
	Status     string  `json:"status"`
	Error      *string `json:"error"`
	CreatedAt  int64   `json:"created_at"`
	FinishedAt *int64  `json:"finished_at"`
}

// AddCommand stores a pending command. It reports false if the same device
// already sent this command.
func (s *Store) AddCommand(ctx context.Context, c *Caller, cmd Command) (bool, error) {
	added := false
	err := s.tx(ctx, func(tx *sql.Tx) error {
		if err := checkChild(ctx, tx, c.FamilyID, cmd.DeviceID); err != nil {
			return err
		}
		var target, issuer, kind, pkg string
		err := tx.QueryRowContext(ctx,
			"SELECT target_device_id, issued_by_device_id, type, package FROM commands WHERE id = ?", cmd.ID).
			Scan(&target, &issuer, &kind, &pkg)
		if err == nil {
			if target != cmd.DeviceID || issuer != c.DeviceID || kind != cmd.Type || pkg != cmd.Package {
				return ErrCommandIDInUse
			}
			return nil
		}
		if !errors.Is(err, sql.ErrNoRows) {
			return err
		}
		added = true
		_, err = tx.ExecContext(ctx, `
			INSERT INTO commands (id, family_id, target_device_id, issued_by_device_id, type, package, created_at)
			VALUES (?, ?, ?, ?, ?, ?, ?)`, cmd.ID, c.FamilyID, cmd.DeviceID, c.DeviceID, cmd.Type, cmd.Package, s.now())
		return err
	})
	return added, err
}

// Commands returns the commands of a child device, oldest first.
func (s *Store) Commands(ctx context.Context, family, device string, onlyPending bool) ([]Command, error) {
	list := []Command{}
	if err := checkChild(ctx, s.db, family, device); err != nil {
		return list, err
	}
	rows, err := s.db.QueryContext(ctx, `
		SELECT id, target_device_id, type, package, status, error, created_at, finished_at FROM commands
		WHERE target_device_id = ? AND (status = 'pending' OR NOT ?) ORDER BY created_at, rowid`, device, onlyPending)
	if err != nil {
		return list, err
	}
	defer rows.Close()
	for rows.Next() {
		var c Command
		if err := rows.Scan(&c.ID, &c.DeviceID, &c.Type, &c.Package, &c.Status, &c.Error, &c.CreatedAt, &c.FinishedAt); err != nil {
			return list, err
		}
		list = append(list, c)
	}
	return list, rows.Err()
}

// FinishCommand records the result of a command. It reports false if the result
// was already recorded; the first one stays.
func (s *Store) FinishCommand(ctx context.Context, device, id, status string, message *string) (bool, error) {
	changed := false
	err := s.tx(ctx, func(tx *sql.Tx) error {
		var old string
		err := tx.QueryRowContext(ctx,
			"SELECT status FROM commands WHERE id = ? AND target_device_id = ?", id, device).Scan(&old)
		if errors.Is(err, sql.ErrNoRows) {
			return ErrNotFound
		}
		if err != nil || old != "pending" {
			return err
		}
		changed = true
		_, err = tx.ExecContext(ctx,
			"UPDATE commands SET status = ?, error = ?, finished_at = ? WHERE id = ?", status, message, s.now(), id)
		return err
	})
	return changed, err
}
