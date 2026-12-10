// Package webpush encrypts and sends Web Push messages (RFC 8030, RFC 8291 and
// RFC 8292).
package webpush

import (
	"bytes"
	"context"
	"crypto/aes"
	"crypto/cipher"
	"crypto/ecdh"
	"crypto/ecdsa"
	"crypto/hkdf"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"time"
)

const (
	recordSize = 4096
	// MaxMessage is the longest message that fits in one record.
	MaxMessage = recordSize - 16 - 1 - 86

	tokenTTL = 12 * time.Hour
)

// ErrGone means that the subscription no longer exists.
var ErrGone = errors.New("push subscription is gone")

// Subscription is where a browser receives messages.
type Subscription struct {
	Endpoint string
	P256dh   []byte // the browser's public key, 65 bytes
	Auth     []byte // 16 bytes
}

// Check reports whether the keys have the right form.
func (s Subscription) Check() error {
	if len(s.Auth) != 16 {
		return errors.New("auth must have 16 bytes")
	}
	_, err := ecdh.P256().NewPublicKey(s.P256dh)
	return err
}

type Sender struct {
	Key *ecdsa.PrivateKey
	// Contact is an https or mailto URL that the push service can use to reach
	// the operator.
	Contact string
	Client  *http.Client
}

// PublicKey is the applicationServerKey that browsers need to subscribe.
func (s *Sender) PublicKey() (string, error) {
	key, err := s.Key.PublicKey.ECDH()
	if err != nil {
		return "", err
	}
	return base64.RawURLEncoding.EncodeToString(key.Bytes()), nil
}

// Send delivers a message to the push service, which keeps it for ttl if the
// browser isn't reachable.
func (s *Sender) Send(ctx context.Context, sub Subscription, message []byte, ttl time.Duration) error {
	local, err := ecdh.P256().GenerateKey(rand.Reader)
	if err != nil {
		return err
	}
	salt := make([]byte, 16)
	rand.Read(salt)
	body, err := encrypt(sub, message, local, salt)
	if err != nil {
		return err
	}
	authorization, err := s.authorization(sub.Endpoint)
	if err != nil {
		return err
	}
	req, err := http.NewRequestWithContext(ctx, "POST", sub.Endpoint, bytes.NewReader(body))
	if err != nil {
		return err
	}
	req.Header.Set("Content-Encoding", "aes128gcm")
	req.Header.Set("Content-Type", "application/octet-stream")
	req.Header.Set("TTL", strconv.Itoa(int(ttl.Seconds())))
	req.Header.Set("Urgency", "high")
	req.Header.Set("Authorization", authorization)
	res, err := s.Client.Do(req)
	if err != nil {
		return err
	}
	defer res.Body.Close()
	io.Copy(io.Discard, io.LimitReader(res.Body, 4096))
	switch {
	case res.StatusCode == http.StatusNotFound || res.StatusCode == http.StatusGone:
		return ErrGone
	case res.StatusCode < 200 || res.StatusCode > 299:
		return fmt.Errorf("push service answered %s", res.Status)
	}
	return nil
}

// authorization identifies this server to the push service (RFC 8292).
func (s *Sender) authorization(endpoint string) (string, error) {
	u, err := url.Parse(endpoint)
	if err != nil {
		return "", err
	}
	claims, err := json.Marshal(map[string]any{
		"aud": u.Scheme + "://" + u.Host,
		"exp": time.Now().Add(tokenTTL).Unix(),
		"sub": s.Contact,
	})
	if err != nil {
		return "", err
	}
	b64 := base64.RawURLEncoding
	text := b64.EncodeToString([]byte(`{"typ":"JWT","alg":"ES256"}`)) + "." + b64.EncodeToString(claims)
	hash := sha256.Sum256([]byte(text))
	r, v, err := ecdsa.Sign(rand.Reader, s.Key, hash[:])
	if err != nil {
		return "", err
	}
	signature := make([]byte, 64)
	r.FillBytes(signature[:32])
	v.FillBytes(signature[32:])
	key, err := s.PublicKey()
	if err != nil {
		return "", err
	}
	return "vapid t=" + text + "." + b64.EncodeToString(signature) + ", k=" + key, nil
}

// encrypt returns the message as a single aes128gcm record (RFC 8291).
func encrypt(sub Subscription, message []byte, local *ecdh.PrivateKey, salt []byte) ([]byte, error) {
	if len(message) > MaxMessage {
		return nil, errors.New("push message is too long")
	}
	remote, err := ecdh.P256().NewPublicKey(sub.P256dh)
	if err != nil {
		return nil, err
	}
	shared, err := local.ECDH(remote)
	if err != nil {
		return nil, err
	}
	localPublic := local.PublicKey().Bytes()
	info := "WebPush: info\x00" + string(sub.P256dh) + string(localPublic)
	ikm, err := hkdf.Key(sha256.New, shared, sub.Auth, info, 32)
	if err != nil {
		return nil, err
	}
	key, err := hkdf.Key(sha256.New, ikm, salt, "Content-Encoding: aes128gcm\x00", 16)
	if err != nil {
		return nil, err
	}
	nonce, err := hkdf.Key(sha256.New, ikm, salt, "Content-Encoding: nonce\x00", 12)
	if err != nil {
		return nil, err
	}
	block, err := aes.NewCipher(key)
	if err != nil {
		return nil, err
	}
	gcm, err := cipher.NewGCM(block)
	if err != nil {
		return nil, err
	}
	out := bytes.Clone(salt)
	out = binary.BigEndian.AppendUint32(out, recordSize)
	out = append(out, byte(len(localPublic)))
	out = append(out, localPublic...)
	// The byte 2 marks the end of the last record.
	return gcm.Seal(out, nonce, append(bytes.Clone(message), 2), nil), nil
}
