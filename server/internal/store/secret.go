package store

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/base32"
	"encoding/base64"
	"encoding/hex"
	"strings"
)

var codeEncoding = base32.StdEncoding.WithPadding(base32.NoPadding)

func randomBytes(n int) []byte {
	b := make([]byte, n)
	rand.Read(b)
	return b
}

func newID() string { return hex.EncodeToString(randomBytes(16)) }

// NewToken returns a random value that only machines handle.
func NewToken() string { return base64.RawURLEncoding.EncodeToString(randomBytes(32)) }

func hashToken(token string) []byte {
	h := sha256.Sum256([]byte(token))
	return h[:]
}

const (
	// An invite has 60 random bits. That is enough for a code that expires after
	// a few days, because the server limits how often a client can guess.
	inviteLength = 12
	// A recovery code never expires, so it has 130 random bits.
	recoveryLength = 26
)

// newCode returns a random code that a person can type, in groups of four
// characters. Each character has 5 random bits.
func newCode(length int) string {
	raw := codeEncoding.EncodeToString(randomBytes(length*5/8 + 1))[:length]
	var groups []string
	for len(raw) > 4 {
		groups = append(groups, raw[:4])
		raw = raw[4:]
	}
	return strings.Join(append(groups, raw), "-")
}

var codeCleaner = strings.NewReplacer("-", "", " ", "", "0", "O", "1", "I", "8", "B")

// hashCode ignores case, spaces and dashes, and accepts digits that look like
// the letters used in codes.
func hashCode(code string) []byte {
	return hashToken(codeCleaner.Replace(strings.ToUpper(code)))
}
