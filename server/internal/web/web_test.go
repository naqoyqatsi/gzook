package web

import (
	"net/http/httptest"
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
