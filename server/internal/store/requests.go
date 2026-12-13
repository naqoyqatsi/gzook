package store

import (
	"context"
	"database/sql"
	"errors"
	"time"
)

const (
	RequestTTL = 7 * 24 * time.Hour
	// MaxOpenRequests is how many open requests one device may have.
	MaxOpenRequests = 3
	// DeclineWait is how long a declined request can't be sent again.
	DeclineWait = 15 * time.Minute
	// A request for time is about now, so it expires sooner than the others.
	timeRequestLife  = time.Hour
	otherRequestLife = 24 * time.Hour
)

const (
	KindTime  = "time"
	KindApp   = "app"
	KindOther = "other"
)

var (
	ErrRequestIDInUse  = errors.New("request ID is already used for another request")
	ErrTooManyRequests = errors.New("the device has too many open requests")
	ErrAskedTooSoon    = errors.New("the same request was just declined")
)

// AnsweredError reports an answer to a request that is no longer open. It holds
// the request as it is now.
type AnsweredError struct{ Request Request }

func (e *AnsweredError) Error() string { return "the request is no longer open" }

// Request is something a child asked for from a device. Label is the app's name
// as the device reported it.
type Request struct {
	ID         string  `json:"request_id"`
	MemberID   string  `json:"member_id"`
	DeviceID   string  `json:"device_id"`
	Kind       string  `json:"kind"`
	Minutes    *int64  `json:"minutes"`
	Package    *string `json:"package"`
	Label      *string `json:"label"`
	Text       *string `json:"text"`
	Note       *string `json:"note"`
	Status     string  `json:"status"`
	Reply      *string `json:"reply"`
	AppMode    *string `json:"app_mode"`
	Until      *int64  `json:"until"`
	AnsweredBy *string `json:"answered_by"`
	// AnsweredByName is for the child's device, which can't read the family.
	AnsweredByName *string `json:"answered_by_name"`
	CreatedAt      int64   `json:"created_at"`
	ExpiresAt      int64   `json:"expires_at"`
	AnsweredAt     *int64  `json:"answered_at"`
}

// NewRequest is a request as a child device sends it.
type NewRequest struct {
	ID      string
	Kind    string
	Minutes *int64
	Package *string
	Text    *string
	Note    *string
}

// Answer is a parent's answer. Version is the rules version that Until or
// AppMode is based on.
type Answer struct {
	ID       string
	Approved bool
	Reply    *string
	Version  int64
	Until    *int64
	AppMode  *string
}

// selectRequest reads requests with their current status: an open request past
// its expiry time has the status "expired". ?1 is the current time.
const selectRequest = `
	SELECT r.id, r.member_id, r.device_id, r.kind, r.minutes, r.package,
		(SELECT json_extract(a.value, '$.label') FROM installed_apps i, json_each(i.apps) a
		 WHERE i.device_id = r.device_id AND json_extract(a.value, '$.package') = r.package LIMIT 1),
		r.text, r.note,
		CASE WHEN r.status = 'open' AND r.expires_at <= ?1 THEN 'expired' ELSE r.status END,
		r.reply, r.app_mode, r.until, r.answered_by,
		(SELECT name FROM members m WHERE m.family_id = r.family_id AND m.id = r.answered_by),
		r.created_at, r.expires_at, r.answered_at
	FROM requests r`

type scanner interface{ Scan(dest ...any) error }

func scanRequest(row scanner) (Request, error) {
	var r Request
	err := row.Scan(&r.ID, &r.MemberID, &r.DeviceID, &r.Kind, &r.Minutes, &r.Package, &r.Label, &r.Text, &r.Note,
		&r.Status, &r.Reply, &r.AppMode, &r.Until, &r.AnsweredBy, &r.AnsweredByName, &r.CreatedAt, &r.ExpiresAt, &r.AnsweredAt)
	return r, err
}

func (s *Store) loadRequest(ctx context.Context, q querier, family, id string) (Request, error) {
	r, err := scanRequest(q.QueryRowContext(ctx, selectRequest+" WHERE r.id = ?2 AND r.family_id = ?3", s.now(), id, family))
	if errors.Is(err, sql.ErrNoRows) {
		return r, ErrNotFound
	}
	return r, err
}

// Request returns one request of the family.
func (s *Store) Request(ctx context.Context, family, id string) (Request, error) {
	return s.loadRequest(ctx, s.db, family, id)
}

// AddRequest stores a request from the calling child device. It reports false if
// the device already sent this request; the stored one is returned.
func (s *Store) AddRequest(ctx context.Context, c *Caller, n NewRequest) (Request, bool, error) {
	var r Request
	added := false
	err := s.tx(ctx, func(tx *sql.Tx) error {
		var err error
		r, err = s.loadRequest(ctx, tx, c.FamilyID, n.ID)
		if err == nil {
			if r.DeviceID != c.DeviceID || r.Kind != n.Kind || !same(r.Minutes, n.Minutes) || !same(r.Package, n.Package) ||
				!same(r.Text, n.Text) || !same(r.Note, n.Note) {
				return ErrRequestIDInUse
			}
			return nil
		}
		if !errors.Is(err, ErrNotFound) {
			return err
		}
		// An ID of another family isn't visible, but it is still taken.
		var taken bool
		if err := tx.QueryRowContext(ctx, "SELECT EXISTS (SELECT 1 FROM requests WHERE id = ?)", n.ID).Scan(&taken); err != nil {
			return err
		}
		if taken {
			return ErrRequestIDInUse
		}
		now := s.Now()
		var open int
		if err := tx.QueryRowContext(ctx,
			"SELECT count(*) FROM requests WHERE device_id = ? AND status = 'open' AND expires_at > ?",
			c.DeviceID, now.Unix()).Scan(&open); err != nil {
			return err
		}
		if open >= MaxOpenRequests {
			return ErrTooManyRequests
		}
		var declined bool
		if err := tx.QueryRowContext(ctx, `
			SELECT EXISTS (SELECT 1 FROM requests WHERE device_id = ? AND kind = ? AND package IS ?
				AND status = 'declined' AND answered_at > ?)`,
			c.DeviceID, n.Kind, n.Package, now.Add(-DeclineWait).Unix()).Scan(&declined); err != nil {
			return err
		}
		if declined {
			return ErrAskedTooSoon
		}
		life := otherRequestLife
		if n.Kind == KindTime {
			life = timeRequestLife
		}
		if _, err := tx.ExecContext(ctx, `
			INSERT INTO requests (id, family_id, member_id, device_id, kind, minutes, package, text, note, created_at, expires_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
			n.ID, c.FamilyID, c.MemberID, c.DeviceID, n.Kind, n.Minutes, n.Package, n.Text, n.Note,
			now.Unix(), now.Add(life).Unix()); err != nil {
			return err
		}
		added = true
		r, err = s.loadRequest(ctx, tx, c.FamilyID, n.ID)
		return err
	})
	return r, added, err
}

func same[T comparable](a, b *T) bool {
	return a == nil && b == nil || a != nil && b != nil && *a == *b
}

// CancelRequest withdraws an open request of the calling device. It reports
// false if the request is no longer open.
func (s *Store) CancelRequest(ctx context.Context, c *Caller, id string) (bool, error) {
	changed := false
	err := s.tx(ctx, func(tx *sql.Tx) error {
		r, err := s.loadRequest(ctx, tx, c.FamilyID, id)
		if err != nil {
			return err
		}
		if r.DeviceID != c.DeviceID {
			return ErrNotFound
		}
		if r.Status != "open" {
			return nil
		}
		changed = true
		_, err = tx.ExecContext(ctx, "UPDATE requests SET status = 'cancelled', answered_at = ? WHERE id = ?", s.now(), id)
		return err
	})
	return changed, err
}

// Requests returns the requests of the last 7 days, oldest first: all of the
// family's, or only those of one member.
func (s *Store) Requests(ctx context.Context, family, member string) ([]Request, error) {
	list := []Request{}
	rows, err := s.db.QueryContext(ctx, selectRequest+`
		WHERE r.family_id = ?2 AND (?3 = '' OR r.member_id = ?3) AND r.created_at >= ?4
		ORDER BY r.created_at, r.rowid`, s.now(), family, member, s.Now().Add(-RequestTTL).Unix())
	if err != nil {
		return list, err
	}
	defer rows.Close()
	for rows.Next() {
		r, err := scanRequest(rows)
		if err != nil {
			return list, err
		}
		list = append(list, r)
	}
	return list, rows.Err()
}

// AnswerRequest saves a parent's answer. An approval of time or an app also
// changes the rules of the device that asked, in the same transaction; then the
// new rules version is returned, otherwise 0. A request that is no longer open
// gives an *AnsweredError, and outdated rules a *ConflictError.
func (s *Store) AnswerRequest(ctx context.Context, c *Caller, a Answer) (Request, int64, error) {
	var r Request
	var version int64
	err := s.tx(ctx, func(tx *sql.Tx) error {
		var err error
		if r, err = s.loadRequest(ctx, tx, c.FamilyID, a.ID); err != nil {
			return err
		}
		if r.Status != "open" {
			return &AnsweredError{Request: r}
		}
		status := "declined"
		var until *int64
		var mode *string
		if a.Approved {
			status = "approved"
			if a.Until != nil || a.AppMode != nil {
				rules, err := loadRules(ctx, tx, c.FamilyID, r.DeviceID)
				if err != nil {
					return err
				}
				if rules.Version != a.Version {
					return &ConflictError{Rules: []Rules{rules}}
				}
				if a.Until != nil {
					rules.Override = &Override{Mode: "unlocked", Until: *a.Until}
					until = a.Until
				}
				if a.AppMode != nil && r.Package != nil {
					if *a.AppMode == ModeFollow {
						delete(rules.AppModes, *r.Package)
					} else {
						rules.AppModes[*r.Package] = *a.AppMode
					}
					mode = a.AppMode
				}
				if err := saveRules(ctx, tx, &rules); err != nil {
					return err
				}
				version = rules.Version
			}
		}
		if _, err := tx.ExecContext(ctx, `
			UPDATE requests SET status = ?, reply = ?, app_mode = ?, until = ?, answered_by = ?, answered_at = ?
			WHERE id = ?`, status, a.Reply, mode, until, c.MemberID, s.now(), a.ID); err != nil {
			return err
		}
		r, err = s.loadRequest(ctx, tx, c.FamilyID, a.ID)
		return err
	})
	return r, version, err
}
