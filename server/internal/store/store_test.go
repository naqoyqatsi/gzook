package store

import (
	"path/filepath"
	"testing"
)

// A database whose version is higher was used by a newer server, before a
// rollback.
func TestOpenTwiceAndNewerDatabase(t *testing.T) {
	path := filepath.Join(t.TempDir(), "a b?#", "gzook.db")
	open := func() *Store {
		st, err := Open(path)
		if err != nil {
			t.Fatal(err)
		}
		return st
	}
	open().Close()
	st := open()
	if _, err := st.db.Exec("PRAGMA user_version = 99"); err != nil {
		t.Fatal(err)
	}
	st.Close()
	st = open()
	defer st.Close()
	var version int
	if err := st.db.QueryRow("PRAGMA user_version").Scan(&version); err != nil || version != 99 {
		t.Fatalf("version %d, error %v: the newer server would migrate again", version, err)
	}
}
