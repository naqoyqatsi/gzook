// Package store keeps all server data in one SQLite database.
package store

import (
	"context"
	"database/sql"
	"embed"
	"errors"
	"fmt"
	"io/fs"
	"log/slog"
	"net/url"
	"os"
	"path/filepath"
	"time"

	_ "modernc.org/sqlite"
)

//go:embed migrations/*.sql
var migrations embed.FS

var (
	ErrNotFound     = errors.New("not found")
	ErrInvalidToken = errors.New("token is unknown, used or expired")
	ErrKeyInUse     = errors.New("public key is already registered")
	ErrLastAdmin    = errors.New("the family needs at least one admin")
	ErrRoleChange   = errors.New("a child can't become a parent, or the reverse")
)

// ConflictError reports a change that was based on outdated rules. It holds the
// current rules of every device that was out of date.
type ConflictError struct{ Rules []Rules }

func (e *ConflictError) Error() string { return "the rules have changed" }

type Store struct {
	db *sql.DB
	// Now is the clock. Tests replace it.
	Now func() time.Time
}

// Open opens the database at path, creates it if needed, and applies the
// migrations that haven't run yet.
func Open(path string) (*Store, error) {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return nil, err
	}
	// secure_delete overwrites deleted data, so it doesn't stay in the file.
	// Transactions take the write lock when they begin, so a transaction that
	// reads before it writes always works on current data.
	dsn := "file:" + (&url.URL{Path: path}).EscapedPath() +
		"?_txlock=immediate&_pragma=busy_timeout(5000)&_pragma=foreign_keys(1)&_pragma=secure_delete(1)&_pragma=journal_mode(WAL)"
	db, err := sql.Open("sqlite", dsn)
	if err != nil {
		return nil, err
	}
	s := &Store{db: db, Now: time.Now}
	if err := s.migrate(context.Background()); err != nil {
		db.Close()
		return nil, fmt.Errorf("migrate %s: %w", path, err)
	}
	return s, nil
}

func (s *Store) Close() error { return s.db.Close() }

func (s *Store) now() int64 { return s.Now().Unix() }

// migrate runs the embedded files in name order. PRAGMA user_version holds the
// number of files already applied. It may be higher than the number of files
// after a rollback, so a migration must leave a database that the server before
// it can use.
func (s *Store) migrate(ctx context.Context) error {
	files, err := fs.Glob(migrations, "migrations/*.sql")
	if err != nil {
		return err
	}
	return s.tx(ctx, func(tx *sql.Tx) error {
		var done int
		if err := tx.QueryRowContext(ctx, "PRAGMA user_version").Scan(&done); err != nil {
			return err
		}
		if done > len(files) {
			slog.Warn("the database was used by a newer server", "version", done, "known", len(files))
			return nil
		}
		for _, name := range files[done:] {
			script, err := migrations.ReadFile(name)
			if err != nil {
				return err
			}
			if _, err := tx.ExecContext(ctx, string(script)); err != nil {
				return fmt.Errorf("%s: %w", name, err)
			}
		}
		_, err := tx.ExecContext(ctx, fmt.Sprintf("PRAGMA user_version = %d", len(files)))
		return err
	})
}

func (s *Store) tx(ctx context.Context, fn func(*sql.Tx) error) error {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if err := fn(tx); err != nil {
		return err
	}
	return tx.Commit()
}

// mustAffect turns "no row matched" into ErrNotFound.
func mustAffect(res sql.Result, err error) error {
	if err != nil {
		return err
	}
	n, err := res.RowsAffected()
	if err != nil {
		return err
	}
	if n == 0 {
		return ErrNotFound
	}
	return nil
}

// DeleteExpired removes sessions, enrollment tokens and invites that can no
// longer be used.
func (s *Store) DeleteExpired(ctx context.Context) error {
	return s.tx(ctx, func(tx *sql.Tx) error {
		for _, q := range []string{
			"DELETE FROM sessions WHERE expires_at <= ?",
			"DELETE FROM enrollment_tokens WHERE expires_at <= ?",
			"DELETE FROM invites WHERE expires_at <= ?",
		} {
			if _, err := tx.ExecContext(ctx, q, s.now()); err != nil {
				return err
			}
		}
		return nil
	})
}
