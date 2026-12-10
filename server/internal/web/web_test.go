package web

import (
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"testing/fstest"
)

func TestHandler(t *testing.T) {
	built := handler(fstest.MapFS{
		"index.html": {Data: []byte("app")}, "assets/x-123.js": {Data: []byte("js")}, ".gitkeep": {},
	})
	for _, c := range []struct {
		path   string
		status int
		cache  string
	}{
		{"/", 200, "no-cache"},
		{"/assets/x-123.js", 200, "public, max-age=31536000, immutable"},
		{"/assets/", 404, ""},
		{"/.gitkeep", 404, ""},
		{"/missing", 404, ""},
	} {
		w := httptest.NewRecorder()
		built.ServeHTTP(w, httptest.NewRequest("GET", c.path, nil))
		if w.Code != c.status || w.Header().Get("Cache-Control") != c.cache {
			t.Errorf("%s: got %d, cache %q", c.path, w.Code, w.Header().Get("Cache-Control"))
		}
		if w.Header().Get("Content-Security-Policy") == "" {
			t.Errorf("%s: no security policy", c.path)
		}
	}
	w := httptest.NewRecorder()
	handler(fstest.MapFS{}).ServeHTTP(w, httptest.NewRequest("GET", "/", nil))
	if w.Code != 404 {
		t.Errorf("without the app: got %d", w.Code)
	}
}

func TestAppDir(t *testing.T) {
	root := t.TempDir()
	link := filepath.Join(root, "app")
	served := Handler(link)
	for _, version := range []string{"one", "two"} {
		dir := filepath.Join(root, version)
		if err := os.Mkdir(dir, 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(filepath.Join(dir, "index.html"), []byte(version), 0o644); err != nil {
			t.Fatal(err)
		}
		os.Remove(link)
		if err := os.Symlink(dir, link); err != nil {
			t.Fatal(err)
		}
		w := httptest.NewRecorder()
		served.ServeHTTP(w, httptest.NewRequest("GET", "/", nil))
		if w.Code != 200 || w.Body.String() != version {
			t.Errorf("got %d %q, want %q", w.Code, w.Body, version)
		}
	}
}
