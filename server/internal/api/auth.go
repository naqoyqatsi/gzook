package api

import (
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"errors"
	"math/big"
	"sync"

	"gzook/server/internal/store"
)

const (
	challengeTTL  = 60 // seconds
	maxChallenges = 100_000
)

// challenges holds the login challenges that are waiting for an answer.
type challenges struct {
	mu      sync.Mutex
	store   *store.Store
	waiting map[string]challenge
}

type challenge struct {
	device  string
	expires int64
}

func newChallenges(st *store.Store) *challenges {
	return &challenges{store: st, waiting: map[string]challenge{}}
}

func (c *challenges) create(device string) (string, bool) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if len(c.waiting) >= maxChallenges {
		return "", false
	}
	value := store.NewToken()
	c.waiting[value] = challenge{device, c.store.Now().Unix() + challengeTTL}
	return value, true
}

// take removes a challenge and reports whether it was valid for device.
func (c *challenges) take(value, device string) bool {
	c.mu.Lock()
	defer c.mu.Unlock()
	ch, ok := c.waiting[value]
	delete(c.waiting, value)
	return ok && ch.device == device && ch.expires > c.store.Now().Unix()
}

func (c *challenges) deleteExpired() {
	c.mu.Lock()
	defer c.mu.Unlock()
	now := c.store.Now().Unix()
	for value, ch := range c.waiting {
		if ch.expires <= now {
			delete(c.waiting, value)
		}
	}
}

// DeleteExpired removes login data that can no longer be used.
func (s *Server) DeleteExpired(ctx context.Context) error {
	s.challenges.deleteExpired()
	return s.store.DeleteExpired(ctx)
}

// parseKey decodes a base64 SubjectPublicKeyInfo with a P-256 key and returns
// its DER form.
func parseKey(encoded string) ([]byte, error) {
	der, err := base64.StdEncoding.DecodeString(encoded)
	if err == nil {
		_, err = p256Key(der)
	}
	if err != nil {
		return nil, invalid("public_key must be a base64 P-256 key in SPKI format")
	}
	return der, nil
}

func p256Key(der []byte) (*ecdsa.PublicKey, error) {
	parsed, err := x509.ParsePKIXPublicKey(der)
	if err != nil {
		return nil, err
	}
	key, ok := parsed.(*ecdsa.PublicKey)
	if !ok || key.Curve != elliptic.P256() {
		return nil, errors.New("not a P-256 key")
	}
	return key, nil
}

// loginText is what a device signs to log in. The server's URL keeps a
// signature made for one server from working on another.
func loginText(publicURL, device, challenge string) []byte {
	return []byte("gzook-login-v1\n" + publicURL + "\n" + device + "\n" + challenge)
}

// validSignature checks a 64-byte r||s signature over SHA-256.
func validSignature(der, text, signature []byte) bool {
	key, err := p256Key(der)
	if err != nil || len(signature) != 64 {
		return false
	}
	hash := sha256.Sum256(text)
	r, s := new(big.Int).SetBytes(signature[:32]), new(big.Int).SetBytes(signature[32:])
	return ecdsa.Verify(key, hash[:], r, s)
}

// authChallenge also answers for unknown devices, so it doesn't reveal which
// devices exist.
func (s *Server) authChallenge(ctx context.Context, _ *store.Caller, p struct {
	DeviceID string `json:"device_id"`
}) (any, error) {
	value, ok := s.challenges.create(p.DeviceID)
	if !ok {
		return nil, errRateLimited
	}
	return map[string]string{"challenge": value}, nil
}

func (s *Server) authLogin(ctx context.Context, _ *store.Caller, p struct {
	DeviceID  string `json:"device_id"`
	Challenge string `json:"challenge"`
	Signature string `json:"signature"`
}) (any, error) {
	failed := &apiError{status: errUnauthenticated.status, Code: errUnauthenticated.Code, Message: "Login failed"}
	if !s.challenges.take(p.Challenge, p.DeviceID) {
		return nil, failed
	}
	key, err := s.store.DeviceKey(ctx, p.DeviceID)
	removed := errors.Is(err, store.ErrNotFound)
	if removed {
		key, err = s.store.RemovedKey(ctx, p.DeviceID)
	}
	if errors.Is(err, store.ErrNotFound) {
		return nil, failed
	}
	if err != nil {
		return nil, err
	}
	signature, err := base64.StdEncoding.DecodeString(p.Signature)
	if err != nil || !validSignature(key, loginText(s.cfg.PublicURL, p.DeviceID, p.Challenge), signature) {
		return nil, failed
	}
	if removed {
		return nil, &apiError{status: errUnauthenticated.status, Code: "device_removed", Message: "This device was removed from the family"}
	}
	token, expires, err := s.store.CreateSession(ctx, p.DeviceID)
	if errors.Is(err, store.ErrNotFound) {
		return nil, failed
	}
	if err != nil {
		return nil, err
	}
	return map[string]any{"token": token, "expires_at": expires}, nil
}

func (s *Server) authLogout(ctx context.Context, c *store.Caller, _ empty) (any, error) {
	if err := s.store.DeleteSessions(ctx, c.DeviceID); err != nil {
		return nil, err
	}
	if err := s.store.Unsubscribe(ctx, c.DeviceID, ""); err != nil {
		return nil, err
	}
	s.disconnect(c.FamilyID, c.DeviceID)
	return empty{}, nil
}
