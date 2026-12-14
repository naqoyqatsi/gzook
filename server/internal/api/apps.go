package api

import (
	"context"
	"encoding/hex"
	"fmt"
	"strings"

	"gzook/server/internal/store"
)

// catalogApp is an app that gzook offers. An Android app has releases under
// its id. A web app is online at the address webURL makes of host.
type catalogApp struct {
	id, name, description string
	// audience is child, parent or both.
	audience string
	// install is mandatory or optional for an app that a child uses, and empty
	// for a parent's app.
	install string
	// kind is android or web.
	kind string
	host string
}

var catalog = []catalogApp{
	{id: "child", name: "gzook", audience: "child", install: "mandatory", kind: "android",
		description: "Goes on the child's phone. It is their home screen, follows the family's rules and installs the other apps by itself."},
	{id: "parent", name: "gzook for parents", audience: "parent", kind: "web",
		description: "Plan the child's week, answer their requests and see their phone. It installs from the browser."},
	{id: "ohanyan-student", name: "Ohanyan - Student", audience: "child", install: "optional", kind: "web", host: "ohanyan-student",
		description: "Schedule, homework, marks and absences, for students of the Ohanyan Educational Complex."},
	{id: "ohanyan", name: "Ohanyan - Student", audience: "child", install: "optional", kind: "android",
		description: "Schedule, homework, marks and absences, for students of the Ohanyan Educational Complex."},
	{id: "ohanyan-parent", name: "Ohanyan - Parent", audience: "parent", kind: "web", host: "ohanyan-parent",
		description: "Schedule, homework, marks and absences of every child at the Ohanyan Educational Complex."},
	{id: "ohanyanparent", name: "Ohanyan - Parent", audience: "parent", kind: "android",
		description: "Schedule, homework, marks and absences of every child at the Ohanyan Educational Complex."},
}

// webURL is the address of a web app: the server's own for "", otherwise
// that name under the server's host name, such as ohanyan-parent.gzook.am.
func (s *Server) webURL(sub string) string {
	if sub == "" {
		return s.cfg.PublicURL + "/"
	}
	scheme, host, _ := strings.Cut(s.cfg.PublicURL, "://")
	return fmt.Sprintf("%s://%s.%s/", scheme, sub, host)
}

// appList returns the catalog. An Android app is in it only once it has a
// release.
func (s *Server) appList(ctx context.Context, _ *store.Caller, p struct {
	Channel string `json:"channel"`
}) (any, error) {
	releases, err := s.store.LatestReleases(ctx, p.Channel)
	if err != nil {
		return nil, err
	}
	latest := make(map[string]store.Release, len(releases))
	for _, r := range releases {
		latest[r.App] = r
	}
	apps := make([]map[string]any, 0, len(catalog))
	for _, a := range catalog {
		out := map[string]any{"app": a.id, "name": a.name, "description": a.description, "for": a.audience, "kind": a.kind}
		if a.install != "" {
			out["install"] = a.install
		}
		if a.kind == "web" {
			out["url"] = s.webURL(a.host)
		} else {
			r, ok := latest[a.id]
			if !ok {
				continue
			}
			out["url"] = s.releaseURL(r)
			out["version_code"] = r.VersionCode
			out["version_name"] = r.VersionName
			out["sha256"] = hex.EncodeToString(r.SHA256)
			out["size"] = r.Size
		}
		apps = append(apps, out)
	}
	return map[string]any{"apps": apps}, nil
}
