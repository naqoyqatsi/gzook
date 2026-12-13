package api

import (
	"context"
	"encoding/hex"
	"fmt"
	"log/slog"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"gzook/server/internal/store"
)

// A phone with a slow connection needs more time for an APK than for a call.
const downloadTimeout = 30 * time.Minute

func (s *Server) releaseLatest(ctx context.Context, _ *store.Caller, p struct {
	App     string `json:"app"`
	Channel string `json:"channel"`
}) (any, error) {
	r, err := s.store.LatestRelease(ctx, p.App, p.Channel)
	if err != nil {
		return nil, err
	}
	return s.describeRelease(r, false), nil
}

func (s *Server) releaseList(ctx context.Context, _ *store.Caller, p struct {
	Channel string `json:"channel"`
}) (any, error) {
	list, err := s.store.LatestReleases(ctx, p.Channel)
	if err != nil {
		return nil, err
	}
	apps := make([]map[string]any, 0, len(list))
	for _, r := range list {
		apps = append(apps, s.describeRelease(r, true))
	}
	return map[string]any{"apps": apps}, nil
}

// describeRelease is a release as the API returns it, with its app's name if
// withApp is set.
func (s *Server) describeRelease(r store.Release, withApp bool) map[string]any {
	out := map[string]any{
		"version_code": r.VersionCode, "version_name": r.VersionName, "sha256": hex.EncodeToString(r.SHA256), "size": r.Size,
		"url": s.releaseURL(r),
	}
	if withApp {
		out["app"] = r.App
	}
	return out
}

func (s *Server) releaseURL(r store.Release) string {
	return fmt.Sprintf("%s/releases/%s/%d.apk", s.cfg.PublicURL, r.App, r.VersionCode)
}

// serveRelease sends an APK. Its address contains the version, so the content
// never changes.
func (s *Server) serveRelease(w http.ResponseWriter, r *http.Request) {
	number, ok := strings.CutSuffix(r.PathValue("file"), ".apk")
	version, err := strconv.ParseInt(number, 10, 64)
	if !ok || err != nil {
		http.NotFound(w, r)
		return
	}
	release, err := s.store.Release(r.Context(), r.PathValue("app"), version)
	if err != nil {
		http.NotFound(w, r)
		return
	}
	file, err := os.Open(filepath.Join(s.cfg.DataDir, release.Path))
	if err != nil {
		slog.Error("open release", "error", err)
		http.NotFound(w, r)
		return
	}
	defer file.Close()
	if err := http.NewResponseController(w).SetWriteDeadline(time.Now().Add(downloadTimeout)); err != nil {
		slog.Error("extend the time for a download", "error", err)
	}
	w.Header().Set("Content-Type", "application/vnd.android.package-archive")
	w.Header().Set("Cache-Control", "public, max-age=31536000, immutable")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	http.ServeContent(w, r, "", time.Time{}, file)
}
