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

// newCode returns a random 128-bit code that a person can type, in groups of
// four characters.
func newCode() string {
	raw := codeEncoding.EncodeToString(randomBytes(16))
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
