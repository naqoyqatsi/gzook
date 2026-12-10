// Package web serves the parent app. `npm run build` in the web directory puts
// its files in dist.
package web

import (
	"embed"
	"io/fs"
	"net/http"
	"os"
	"strings"
)

//go:embed all:dist
var embedded embed.FS

const policy = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; font-src 'self'; " +
	"connect-src 'self'; manifest-src 'self'; media-src 'self' blob: mediastream:; worker-src 'self'; " +
	"base-uri 'none'; form-action 'none'; frame-ancestors 'none'"

// Handler serves the app's files from dir, or the ones in the binary if dir is
// empty. It notices at once when the files in dir change.
func Handler(dir string) http.Handler {
	if dir != "" {
		return handler(os.DirFS(dir))
	}
	files, err := fs.Sub(embedded, "dist")
	if err != nil {
		panic(err)
	}
	return handler(files)
}

func handler(files fs.FS) http.Handler {
	server := http.FileServerFS(files)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h := w.Header()
		h.Set("Content-Security-Policy", policy)
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Referrer-Policy", "no-referrer")
		name := strings.TrimPrefix(r.URL.Path, "/")
		if name == "" {
			name = "index.html"
		}
		info, err := fs.Stat(files, name)
		switch {
		case err != nil && name == "index.html":
			http.Error(w, "This server was built without the parent app.", http.StatusNotFound)
			return
		case err != nil || info.IsDir() || strings.HasPrefix(name, "."):
			http.NotFound(w, r)
			return
		}
		// Names in assets contain a hash of the content.
		if strings.HasPrefix(name, "assets/") {
			h.Set("Cache-Control", "public, max-age=31536000, immutable")
		} else {
			h.Set("Cache-Control", "no-cache")
		}
		if strings.HasSuffix(name, ".webmanifest") {
			h.Set("Content-Type", "application/manifest+json")
		}
		server.ServeHTTP(w, r)
	})
}
