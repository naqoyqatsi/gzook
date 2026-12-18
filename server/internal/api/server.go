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
	"sync"
	"time"

	"gzook/server/internal/relay"
	"gzook/server/internal/store"
)

const maxBody = 1 << 20

type Config struct {
	// PublicURL is the address devices use, without a trailing slash. It is
	// part of the text a device signs to log in.
	PublicURL string
	// TrustProxy takes the client's address from X-Forwarded-For.
	TrustProxy bool
	// DataDir holds the APKs of releases.
	DataDir string
	// PingInterval is the time between WebSocket pings.
	PingInterval time.Duration
	// Meter counts data volumes. The relay shares it.
	Meter *Meter
	// Relay is nil if devices can only connect directly.
	Relay *relay.Relay
	// PushClient replaces the client that sends pushes. Tests use it.
	PushClient *http.Client
}

type Server struct {
	cfg        Config
	store      *store.Store
	hub        *hub
	challenges *challenges
	limiter    *limiter
	meter      *Meter
	listens    *listens
	pusher     *pusher
	stopped    chan struct{}
	stop       sync.Once
	methods    map[string]method
}

// New returns a server that runs background work until Close.
func New(cfg Config, st *store.Store) (*Server, error) {
	if cfg.Meter == nil {
		cfg.Meter = NewMeter()
	}
	client := cfg.PushClient
	if client == nil {
		client = newPushClient()
	}
	pusher, err := newPusher(st, cfg.PublicURL, client)
	if err != nil {
		return nil, err
	}
	s := &Server{cfg: cfg, store: st, hub: newHub(), challenges: newChallenges(st), limiter: newLimiter(),
		meter: cfg.Meter, listens: newListens(), pusher: pusher, stopped: make(chan struct{})}
	s.methods = map[string]method{
		"auth.challenge": rpc(public, s.authChallenge),
		"auth.login":     rpc(public, s.authLogin),
		"auth.logout":    rpc(anyDevice, s.authLogout),

		"family.create":     rpc(public, s.familyCreate),
		"enrollment.create": rpc(admin, s.enrollmentCreate),
		"enrollment.use":    rpc(public, s.enrollmentUse),
		"recovery.use":      rpc(public, s.recoveryUse),
		"recovery.renew":    rpc(admin, s.recoveryRenew),

		"family.get":    rpc(anyDevice, s.familyGet),
		"family.rename": rpc(admin, s.familyRename),
		"family.delete": rpc(admin, s.familyDelete),
		"family.export": rpc(admin, s.familyExport),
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
		"rules.setDeveloper":  rpc(parent, s.rulesSetDeveloper),
		"rules.setDefaultApp": rpc(parent, s.rulesSetDefaultApp),
		"rules.copy":          rpc(parent, s.rulesCopy),

		"report.status":        rpc(child, s.reportStatus),
		"report.apps":          rpc(child, s.reportApps),
		"report.usage":         rpc(child, s.reportUsage),
		"report.notifications": rpc(child, s.reportNotifications),
		"apps.get":             rpc(parent, s.appsGet),
		"usage.get":            rpc(parent, s.usageGet),
		"notifications.list":   rpc(parent, s.notificationsList),

		"command.send":    rpc(parent, s.commandSend),
		"command.list":    rpc(parent, s.commandList),
		"command.pending": rpc(child, s.commandPending),
		"command.finish":  rpc(child, s.commandFinish),

		"request.create": rpc(child, s.requestCreate),
		"request.cancel": rpc(child, s.requestCancel),
		"request.list":   rpc(anyDevice, s.requestList),
		"request.answer": rpc(parent, s.requestAnswer),

		"task.list":   rpc(anyDevice, s.taskList),
		"task.save":   rpc(parent, s.taskSave),
		"task.delete": rpc(parent, s.taskDelete),
		"task.done":   rpc(child, s.taskDone),

		"listen.start":  rpc(parent, s.listenStart),
		"listen.signal": rpc(anyDevice, s.listenSignal),
		"listen.check":  rpc(anyDevice, s.listenCheck),
		"listen.stop":   rpc(anyDevice, s.listenStop),

		"release.latest": rpc(public, s.releaseLatest),
		"release.list":   rpc(public, s.releaseList),
		"app.list":       rpc(public, s.appList),

		"push.getKey":      rpc(parent, s.pushGetKey),
		"push.subscribe":   rpc(parent, s.pushSubscribe),
		"push.unsubscribe": rpc(parent, s.pushUnsubscribe),
	}
	go s.sweepLoop()
	return s, nil
}

func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("POST /rpc/{method}", s.serveRPC)
	mux.HandleFunc("GET /ws", s.serveWS)
	mux.HandleFunc("GET /releases/{app}/{file}", s.serveRelease)
	return mux
}

// Close ends listening, disconnects all WebSockets and waits until they have
// ended.
func (s *Server) Close() {
	s.stop.Do(func() { close(s.stopped) })
	s.endListening(reasonStopping, s.listens.removeIf(func(*listening) bool { return true })...)
	s.hub.closeAll()
	s.pusher.close()
}

type access int

const (
	public access = iota
	anyDevice
	child
	parent
	admin
)

func (a access) allows(role string) bool {
	switch a {
	case anyDevice:
		return true
	case child:
		return role == store.RoleChild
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
	Code    string         `json:"code"`
	Message string         `json:"message"`
	Rules   []store.Rules  `json:"rules,omitempty"`
	Request *store.Request `json:"request,omitempty"`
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
	var answered *store.AnsweredError
	switch {
	case errors.As(err, &api):
		return api
	case errors.As(err, &conflict):
		return &apiError{status: http.StatusConflict, Code: "version_conflict", Message: "The rules have changed", Rules: conflict.Rules}
	case errors.As(err, &answered):
		return alreadyAnswered(answered.Request)
	case errors.Is(err, store.ErrNotFound):
		return &apiError{status: http.StatusNotFound, Code: "not_found", Message: "Not found"}
	case errors.Is(err, store.ErrInvalidToken):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_token", Message: "The code is wrong, already used or expired"}
	case errors.Is(err, store.ErrKeyInUse):
		return &apiError{status: http.StatusBadRequest, Code: "key_in_use", Message: "This key is already registered"}
	case errors.Is(err, store.ErrLastAdmin):
		return &apiError{status: http.StatusBadRequest, Code: "last_admin", Message: "The family needs at least one admin"}
	case errors.Is(err, store.ErrCommandIDInUse):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_params", Message: "command_id is already used for another command"}
	case errors.Is(err, store.ErrRequestIDInUse):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_params", Message: "request_id is already used for another request"}
	case errors.Is(err, store.ErrTooManyRequests):
		return &apiError{status: http.StatusTooManyRequests, Code: "rate_limited", Message: "Wait for an answer to the open requests first"}
	case errors.Is(err, store.ErrAskedTooSoon):
		return &apiError{status: http.StatusTooManyRequests, Code: "rate_limited", Message: "This was just declined. Try again in 15 minutes"}
	case errors.Is(err, store.ErrTaskIDInUse):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_params", Message: "task_id is already used for another child's task"}
	case errors.Is(err, store.ErrTooManyTasks):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_params", Message: "A child can have at most 100 tasks"}
	case errors.Is(err, store.ErrNotATaskDay):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_params", Message: "The task isn't on that day"}
	case errors.Is(err, store.ErrNotChild):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_params", Message: "Tasks are for children"}
	case errors.Is(err, store.ErrRoleChange):
		return &apiError{status: http.StatusBadRequest, Code: "invalid_params", Message: "A child can't become a parent, or the reverse"}
	}
	return errInternal
}

func (s *Server) serveRPC(w http.ResponseWriter, r *http.Request) {
	start := time.Now()
	name := r.PathValue("method")
	m, known := s.methods[name]
	if !known {
		writeJSON(w, http.StatusNotFound, errorBody{&apiError{Code: "unknown_method", Message: "Unknown method"}})
		return
	}
	caller, err := s.authorize(r, m.access)
	var result any
	var received int
	if err == nil {
		var body []byte
		if body, err = io.ReadAll(http.MaxBytesReader(w, r.Body, maxBody)); err != nil {
			err = invalid("The body is too large or incomplete")
		} else {
			received = len(body)
			result, err = m.call(r.Context(), caller, body)
		}
	}
	status := http.StatusOK
	if err != nil {
		e := toAPIError(err)
		if e == errInternal {
			slog.Error("rpc failed", "method", name, "error", err)
		}
		status, result = e.status, errorBody{e}
	}
	sent := writeJSON(w, status, result)
	if caller != nil {
		s.meter.add(caller.FamilyID, store.Traffic{In: int64(received), Out: int64(sent)})
	}
	slog.Info("rpc", "method", name, "status", status, "ms", time.Since(start).Milliseconds())
}

type errorBody struct {
	Error *apiError `json:"error"`
}

// writeJSON returns the size of the body.
func writeJSON(w http.ResponseWriter, status int, v any) int {
	body, err := json.Marshal(v)
	if err != nil {
		slog.Error("encode result", "error", err)
		status, body = http.StatusInternalServerError, []byte(`{"error":{"code":"internal","message":"Something went wrong on the server"}}`)
	}
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	w.Write(body)
	return len(body)
}

// authorize returns the calling device, or nil for public methods.
func (s *Server) authorize(r *http.Request, a access) (*store.Caller, error) {
	if a == public {
		if !s.limiter.allow(clientAddr(r, s.cfg.TrustProxy)) {
			return nil, errRateLimited
		}
		return nil, nil
	}
	token, ok := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
	if !ok {
		return nil, errUnauthenticated
	}
	caller, err := s.session(r.Context(), token)
	if err != nil {
		return nil, err
	}
	if !a.allows(caller.Role) {
		return nil, &apiError{status: http.StatusForbidden, Code: "forbidden", Message: "You aren't allowed to do this"}
	}
	return caller, nil
}

func (s *Server) session(ctx context.Context, token string) (*store.Caller, error) {
	c, err := s.store.Session(ctx, token)
	if errors.Is(err, store.ErrNotFound) {
		return nil, errUnauthenticated
	}
	return c, err
}
