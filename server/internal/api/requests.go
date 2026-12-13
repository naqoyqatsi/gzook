package api

import (
	"context"
	"net/http"
	"strings"
	"unicode/utf8"

	"gzook/server/internal/store"
)

const maxRequestText = 200

type requestEvent struct {
	Event     string `json:"event"`
	RequestID string `json:"request_id"`
	DeviceID  string `json:"device_id"`
}

type requestChangedEvent struct {
	Event      string `json:"event"`
	RequestID  string `json:"request_id"`
	DeviceID   string `json:"device_id"`
	Status     string `json:"status"`
	ByMemberID string `json:"by_member_id"`
}

// requestChanged tells the parents and the device that asked.
func (s *Server) requestChanged(c *store.Caller, r store.Request) {
	s.hub.send(c.FamilyID, requestChangedEvent{"request.changed", r.ID, r.DeviceID, r.Status, c.MemberID},
		func(to *store.Caller) bool { return isParent(to) || to.DeviceID == r.DeviceID })
}

// checkText trims an optional text and fails if it is empty or too long.
func checkText(text *string, name string) (*string, error) {
	if text == nil {
		return nil, nil
	}
	t := strings.TrimSpace(*text)
	if t == "" || utf8.RuneCountInString(t) > maxRequestText {
		return nil, invalid(name + " must have 1 to 200 characters")
	}
	return &t, nil
}

func (s *Server) requestCreate(ctx context.Context, c *store.Caller, p struct {
	RequestID string  `json:"request_id"`
	Kind      string  `json:"kind"`
	Minutes   *int64  `json:"minutes"`
	Package   *string `json:"package"`
	Text      *string `json:"text"`
	Note      *string `json:"note"`
}) (any, error) {
	if !clientID.MatchString(p.RequestID) {
		return nil, invalid("request_id must have 16 to 64 letters, digits, dashes or underscores")
	}
	n := store.NewRequest{ID: p.RequestID, Kind: p.Kind}
	var err error
	if n.Note, err = checkText(p.Note, "note"); err != nil {
		return nil, err
	}
	switch p.Kind {
	case store.KindTime:
		if p.Minutes == nil || (*p.Minutes != 15 && *p.Minutes != 30 && *p.Minutes != 60) || p.Package != nil || p.Text != nil {
			return nil, invalid("a request for time needs minutes: 15, 30 or 60")
		}
		n.Minutes = p.Minutes
	case store.KindApp:
		if p.Package == nil || p.Minutes != nil || p.Text != nil {
			return nil, invalid("a request for an app needs package")
		}
		if err := checkPackage(*p.Package); err != nil {
			return nil, err
		}
		n.Package = p.Package
	case store.KindOther:
		if p.Text == nil || p.Minutes != nil || p.Package != nil {
			return nil, invalid("a request of kind other needs text")
		}
		if n.Text, err = checkText(p.Text, "text"); err != nil {
			return nil, err
		}
	default:
		return nil, invalid("kind must be time, app or other")
	}
	r, added, err := s.store.AddRequest(ctx, c, n)
	if err != nil {
		return nil, err
	}
	if added {
		s.hub.send(c.FamilyID, requestEvent{"request.added", r.ID, r.DeviceID}, isParent)
		member, device := s.names(ctx, c.FamilyID, c.MemberID, c.DeviceID)
		m := pushMessage{Event: "request.added", RequestID: r.ID, MemberName: member, DeviceName: device, DeviceID: r.DeviceID,
			Kind: r.Kind, Minutes: deref(r.Minutes), Title: deref(r.Label), Text: deref(r.Text), Note: deref(r.Note)}
		if r.Kind == store.KindApp && m.Title == "" {
			m.Title = *r.Package
		}
		s.push(ctx, c.FamilyID, m, anyParent)
	}
	return r, nil
}

func deref[T any](p *T) T {
	var zero T
	if p == nil {
		return zero
	}
	return *p
}

func (s *Server) requestCancel(ctx context.Context, c *store.Caller, p struct {
	RequestID string `json:"request_id"`
}) (any, error) {
	changed, err := s.store.CancelRequest(ctx, c, p.RequestID)
	if err != nil {
		return nil, err
	}
	if changed {
		s.requestChanged(c, store.Request{ID: p.RequestID, DeviceID: c.DeviceID, Status: "cancelled"})
	}
	return empty{}, nil
}

// requestList gives a parent the family's requests and a child device those of
// its member.
func (s *Server) requestList(ctx context.Context, c *store.Caller, _ empty) (any, error) {
	member := ""
	if c.Role == store.RoleChild {
		member = c.MemberID
	}
	list, err := s.store.Requests(ctx, c.FamilyID, member)
	if err != nil {
		return nil, err
	}
	return map[string]any{"requests": list}, nil
}

func (s *Server) requestAnswer(ctx context.Context, c *store.Caller, p struct {
	RequestID string  `json:"request_id"`
	Answer    string  `json:"answer"`
	Reply     *string `json:"reply"`
	Version   *int64  `json:"rules_version"`
	Until     *int64  `json:"until"`
	AppMode   *string `json:"app_mode"`
}) (any, error) {
	a := store.Answer{ID: p.RequestID, Approved: p.Answer == "approved", Until: p.Until, AppMode: p.AppMode}
	if p.Answer != "approved" && p.Answer != "declined" {
		return nil, invalid("answer must be approved or declined")
	}
	var err error
	if a.Reply, err = checkText(p.Reply, "reply"); err != nil {
		return nil, err
	}
	// The kind never changes, so it can be checked before the answer is saved.
	r, err := s.store.Request(ctx, c.FamilyID, p.RequestID)
	if err != nil {
		return nil, err
	}
	changesRules := p.Until != nil || p.AppMode != nil
	switch {
	case !a.Approved && changesRules:
		return nil, invalid("a declined request takes no until or app_mode")
	case p.Until != nil && r.Kind != store.KindTime:
		return nil, invalid("until is only for a request for time")
	case p.AppMode != nil && r.Kind != store.KindApp:
		return nil, invalid("app_mode is only for a request for an app")
	case a.Approved && r.Kind == store.KindApp && p.AppMode == nil:
		return nil, invalid("approving a request for an app needs app_mode")
	case p.AppMode != nil && *p.AppMode != store.ModeAllowed && *p.AppMode != store.ModeFollow:
		return nil, invalid("app_mode must be allowed or follow")
	case changesRules && p.Version == nil:
		return nil, invalid("rules_version is missing")
	}
	if p.Until != nil {
		if err := checkUntil(s.store.Now(), *p.Until); err != nil {
			return nil, err
		}
	}
	if p.Version != nil {
		a.Version = *p.Version
	}
	r, version, err := s.store.AnswerRequest(ctx, c, a)
	if err != nil {
		return nil, err
	}
	s.requestChanged(c, r)
	result := map[string]any{"request": r}
	if version != 0 {
		part := partOverride
		if r.Kind == store.KindApp {
			part = partAppModes
		}
		s.rulesChanged(ctx, c, r.DeviceID, version, part)
		result["rules_version"] = version
	}
	return result, nil
}

func alreadyAnswered(r store.Request) *apiError {
	return &apiError{status: http.StatusConflict, Code: "already_answered", Message: "The request was already answered, withdrawn or expired", Request: &r}
}
