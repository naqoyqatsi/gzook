// Package api serves the RPC methods and the WebSocket described in
// plan/api.md.
package api

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"strings"
	"time"

	"gzook/server/internal/store"
)

const maxBody = 1 << 20

type Config struct {
	// PublicURL is the address devices use, without a trailing slash. It is
	// part of the text a device signs to log in.
	PublicURL string
	// TrustProxy takes the client's address from X-Forwarded-For.
	TrustProxy bool
	// PingInterval is the time between WebSocket pings.
	PingInterval time.Duration
}

type Server struct {
	cfg        Config
	store      *store.Store
	hub        *hub
	challenges *challenges
	limiter    *limiter
	methods    map[string]method
}

func New(cfg Config, st *store.Store) *Server {
	s := &Server{cfg: cfg, store: st, hub: newHub(), challenges: newChallenges(st), limiter: newLimiter()}
	s.methods = map[string]method{
		"auth.challenge": rpc(public, s.authChallenge),
		"auth.login":     rpc(public, s.authLogin),
		"auth.logout":    rpc(anyDevice, s.authLogout),

		"family.create":     rpc(public, s.familyCreate),
		"enrollment.create": rpc(admin, s.enrollmentCreate),
		"enrollment.use":    rpc(public, s.enrollmentUse),
		"recovery.use":      rpc(public, s.recoveryUse),
		"recovery.renew":    rpc(admin, s.recoveryRenew),

		"family.get":    rpc(parent, s.familyGet),
		"family.rename": rpc(admin, s.familyRename),
		"family.delete": rpc(admin, s.familyDelete),
		"member.add":    rpc(admin, s.memberAdd),
		"member.update": rpc(admin, s.memberUpdate),
		"member.remove": rpc(admin, s.memberRemove),
		"device.rename": rpc(admin, s.deviceRename),
		"device.remove": rpc(admin, s.deviceRemove),

		"rules.get":           rpc(anyDevice, s.rulesGet),
		"rules.setSchedule":   rpc(parent, s.rulesSetSchedule),
		"rules.setAppMode":    rpc(parent, s.rulesSetAppMode),
		"rules.setOverride":   rpc(parent, s.rulesSetOverride),
		"rules.clearOverride": rpc(parent, s.rulesClearOverride),
		"rules.copy":          rpc(parent, s.rulesCopy),
	}
	return s
}

func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("POST /rpc/{method}", s.serveRPC)
	mux.HandleFunc("GET /ws", s.serveWS)
	return mux
}

// Close disconnects all WebSockets.
func (s *Server) Close() { s.hub.closeAll() }

type access int

const (
	public access = iota
	anyDevice
	parent
	admin
)

func (a access) allows(role string) bool {
	switch a {
	case anyDevice:
		return true
	case parent:
		return role == store.RoleParent || role == store.RoleAdmin
	case admin:
		return role == store.RoleAdmin
	}
	return false
}

// method is one RPC. The caller is nil for public methods.
type method struct {
	access access
	call   func(ctx context.Context, c *store.Caller, body []byte) (any, error)
}

type empty struct{}

// rpc decodes the body into P before calling fn.
func rpc[P any](a access, fn func(context.Context, *store.Caller, P) (any, error)) method {
	return method{a, func(ctx context.Context, c *store.Caller, body []byte) (any, error) {
		var p *P
		if err := json.Unmarshal(body, &p); err != nil || p == nil {
			return nil, invalid("The body isn't valid JSON for this method")
		}
		return fn(ctx, c, *p)
	}}
}

// apiError is an error whose text is safe to send to the client.
type apiError struct {
	status  int
	Code    string        `json:"code"`
	Message string        `json:"message"`
	Rules   []store.Rules `json:"rules,omitempty"`
}

func (e *apiError) Error() string { return e.Code + ": " + e.Message }

func invalid(message string) error {
	return &apiError{status: http.StatusBadRequest, Code: "invalid_params", Message: message}
}

var (
	errUnauthenticated = &apiError{status: http.StatusUnauthorized, Code: "unauthenticated", Message: "Log in first"}
	errRateLimited     = &apiError{status: http.StatusTooManyRequests, Code: "rate_limited", Message: "Too many requests; try again later"}
	errInternal        = &apiError{status: http.StatusInternalServerError, Code: "internal", Message: "Something went wrong on the server"}
)

func toAPIError(err error) *apiError {
	var api *apiError
	var conflict *store.ConflictError
	switch {
	case errors.As(err, &api):
		return api
	case errors.As(err, &conflict):
		return &apiError{http.StatusConflict, "version_conflict", "The rules have changed", conflict.Rules}
	case errors.Is(err, store.ErrNotFound):
		return &apiError{status: http.StatusNotFound, Code: "not_found", Message: "Not found"}
	case errors.Is(err, store.ErrInvalidToken):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_token", Message: "The code is wrong, already used or expired"}
	case errors.Is(err, store.ErrKeyInUse):
		return &apiError{status: http.StatusBadRequest, Code: "key_in_use", Message: "This key is already registered"}
	case errors.Is(err, store.ErrLastAdmin):
		return &apiError{status: http.StatusBadRequest, Code: "last_admin", Message: "The family needs at least one admin"}
	case errors.Is(err, store.ErrRoleChange):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_params", Message: "A child can't become a parent, or the reverse"}
	}
	return errInternal
}

func (s *Server) serveRPC(w http.ResponseWriter, r *http.Request) {
	start := time.Now()
	name := r.PathValue("method")
	result, err := s.call(w, r, name)
	status := http.StatusOK
	if err != nil {
		e := toAPIError(err)
		if e == errInternal {
			slog.Error("rpc failed", "method", name, "error", err)
		}
		status, result = e.status, map[string]any{"error": e}
	}
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	json.NewEncoder(w).Encode(result)
	if _, known := s.methods[name]; known {
		slog.Info("rpc", "method", name, "status", status, "ms", time.Since(start).Milliseconds())
	}
}

func (s *Server) call(w http.ResponseWriter, r *http.Request, name string) (any, error) {
	m, ok := s.methods[name]
	if !ok {
		return nil, &apiError{status: http.StatusNotFound, Code: "unknown_method", Message: "Unknown method"}
	}
	var caller *store.Caller
	if m.access == public {
		if !s.limiter.allow(clientAddr(r, s.cfg.TrustProxy)) {
			return nil, errRateLimited
		}
	} else {
		token, ok := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
		if !ok {
			return nil, errUnauthenticated
		}
		var err error
		if caller, err = s.session(r.Context(), token); err != nil {
			return nil, err
		}
		if !m.access.allows(caller.Role) {
			return nil, &apiError{status: http.StatusForbidden, Code: "forbidden", Message: "You aren't allowed to do this"}
		}
	}
	body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxBody))
	if err != nil {
		return nil, invalid("The body is too large or incomplete")
	}
	return m.call(r.Context(), caller, body)
}

func (s *Server) session(ctx context.Context, token string) (*store.Caller, error) {
	c, err := s.store.Session(ctx, token)
	if errors.Is(err, store.ErrNotFound) {
		return nil, errUnauthenticated
	}
	return c, err
}
