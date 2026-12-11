package store

import (
	"context"
	"database/sql"
	"errors"
)

// Release is one version of an Android app. Path is relative to the data
// directory.
type Release struct {
	App         string
	VersionCode int64
	VersionName string
	Path        string
	SHA256      []byte
	Size        int64
}

// Channel is the only release channel so far.
const Channel = "stable"

var ErrOldRelease = errors.New("a release with this version code or a higher one exists")

// AddRelease offers a version to all devices. It must be newer than the others.
func (s *Store) AddRelease(ctx context.Context, r Release) error {
	err := mustAffect(s.db.ExecContext(ctx, `
		INSERT INTO releases (app, version_code, version_name, channel, file_path, sha256, size, published_at)
		SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8
		WHERE NOT EXISTS (SELECT 1 FROM releases WHERE app = ?1 AND channel = ?4 AND version_code >= ?2)`,
		r.App, r.VersionCode, r.VersionName, Channel, r.Path, r.SHA256, r.Size, s.now()))
	if errors.Is(err, ErrNotFound) {
		return ErrOldRelease
	}
	return err
}

// LatestRelease returns the newest version of an app that wasn't taken back.
func (s *Store) LatestRelease(ctx context.Context, app, channel string) (Release, error) {
	return s.release(ctx, "app = ? AND channel = ? AND yanked_at IS NULL ORDER BY version_code DESC LIMIT 1", app, channel)
}

// LatestReleases returns the newest version of each app that wasn't taken
// back, ordered by app.
func (s *Store) LatestReleases(ctx context.Context, channel string) ([]Release, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT app, version_code, version_name, file_path, sha256, size FROM releases r
		WHERE channel = ?1 AND yanked_at IS NULL AND version_code = (
			SELECT MAX(version_code) FROM releases WHERE app = r.app AND channel = ?1 AND yanked_at IS NULL)
		ORDER BY app`, channel)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var list []Release
	for rows.Next() {
		var r Release
		if err := rows.Scan(&r.App, &r.VersionCode, &r.VersionName, &r.Path, &r.SHA256, &r.Size); err != nil {
			return nil, err
		}
		list = append(list, r)
	}
	return list, rows.Err()
}

func (s *Store) Release(ctx context.Context, app string, version int64) (Release, error) {
	return s.release(ctx, "app = ? AND channel = ? AND version_code = ? AND yanked_at IS NULL", app, Channel, version)
}

func (s *Store) release(ctx context.Context, where string, args ...any) (Release, error) {
	var r Release
	err := s.db.QueryRowContext(ctx,
		"SELECT app, version_code, version_name, file_path, sha256, size FROM releases WHERE "+where, args...).
		Scan(&r.App, &r.VersionCode, &r.VersionName, &r.Path, &r.SHA256, &r.Size)
	if errors.Is(err, sql.ErrNoRows) {
		return r, ErrNotFound
	}
	return r, err
}
