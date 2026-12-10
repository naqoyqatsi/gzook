package store

import (
	"path/filepath"
	"testing"
)

func TestOpenTwiceAndNewerDatabase(t *testing.T) {
	path := filepath.Join(t.TempDir(), "a b?#", "gzook.db")
	for range 2 {
		s, err := Open(path)
		if err != nil {
			t.Fatal(err)
		}
		s.Close()
	}
	s, err := Open(path)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := s.db.Exec("PRAGMA user_version = 99"); err != nil {
		t.Fatal(err)
	}
	s.Close()
	if _, err := Open(path); err == nil {
		t.Fatal("opened a database from a newer server")
	}
}
