// Command gzook-server runs the gzook server and its operator tasks.
package main

import (
	"context"
	"crypto/sha256"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"log/slog"
	"net/http"
	"net/netip"
	"net/url"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"text/tabwriter"
	"time"

	"gzook/server/internal/api"
	"gzook/server/internal/relay"
	"gzook/server/internal/store"
	"gzook/server/internal/web"
)

const usage = `Usage:
  gzook-server serve [flags]          run the server
  gzook-server invite create [flags]  print an invite code for a new family
  gzook-server traffic [flags]        show the data volume of each family
  gzook-server release add [flags] <directory>
                                      offer the APK that Gradle wrote to a directory

Run a command with -h to see its flags. Each flag can also be set with an
environment variable, for example GZOOK_PUBLIC_URL for -public-url.
`

func main() {
	args := os.Args[1:]
	var err error
	switch {
	case len(args) >= 1 && args[0] == "serve":
		err = serve(args[1:])
	case len(args) >= 2 && args[0] == "invite" && args[1] == "create":
		err = createInvite(args[2:])
	case len(args) >= 1 && args[0] == "traffic":
		err = showTraffic(args[1:])
	case len(args) >= 2 && args[0] == "release" && args[1] == "add":
		err = addRelease(args[2:])
	default:
		fmt.Fprint(os.Stderr, usage)
		os.Exit(2)
	}
	if err != nil {
		fmt.Fprintln(os.Stderr, "gzook-server:", err)
		os.Exit(1)
	}
}

// parse sets flags from the environment first, then from the command line.
func parse(flags *flag.FlagSet, args []string) error {
	var err error
	flags.VisitAll(func(f *flag.Flag) {
		name := "GZOOK_" + strings.ToUpper(strings.ReplaceAll(f.Name, "-", "_"))
		if value, ok := os.LookupEnv(name); ok {
			if e := f.Value.Set(value); e != nil {
				err = fmt.Errorf("%s: %w", name, e)
			}
		}
	})
	if err != nil {
		return err
	}
	return flags.Parse(args)
}

func dataFlag(flags *flag.FlagSet) *string {
	return flags.String("data", "data", "directory for the database")
}

func openStore(dir string) (*store.Store, error) {
	return store.Open(filepath.Join(dir, "gzook.db"))
}

// checkPublicURL returns the URL without a trailing slash.
func checkPublicURL(raw string) (string, error) {
	u, err := url.Parse(raw)
	if err != nil || (u.Scheme != "http" && u.Scheme != "https") || u.Host == "" || strings.Trim(u.Path, "/") != "" || u.RawQuery != "" {
		return "", fmt.Errorf("-public-url must look like https://gzook.example.com, not %q", raw)
	}
	return u.Scheme + "://" + u.Host, nil
}

func createInvite(args []string) error {
	flags := flag.NewFlagSet("invite create", flag.ExitOnError)
	data := dataFlag(flags)
	if err := parse(flags, args); err != nil {
		return err
	}
	st, err := openStore(*data)
	if err != nil {
		return err
	}
	defer st.Close()
	code, err := st.CreateInvite(context.Background())
	if err != nil {
		return err
	}
	fmt.Println(code)
	fmt.Fprintf(os.Stderr, "Valid once, for %d days.\n", int(store.InviteTTL.Hours()/24))
	return nil
}

// apps are the Android apps by application ID.
var apps = map[string]string{"org.gzook.child": "child", "org.gzook.ohanyan": "ohanyan", "org.gzook.ohanyan.parent": "ohanyanparent"}

// readBuild returns the APK in a directory that Gradle wrote, and what
// output-metadata.json says about it.
func readBuild(dir string) (store.Release, []byte, error) {
	var r store.Release
	text, err := os.ReadFile(filepath.Join(dir, "output-metadata.json"))
	if err != nil {
		return r, nil, err
	}
	var build struct {
		ApplicationID string `json:"applicationId"`
		Elements      []struct {
			VersionCode int64  `json:"versionCode"`
			VersionName string `json:"versionName"`
			OutputFile  string `json:"outputFile"`
		} `json:"elements"`
	}
	if err := json.Unmarshal(text, &build); err != nil {
		return r, nil, fmt.Errorf("output-metadata.json: %w", err)
	}
	app, known := apps[build.ApplicationID]
	if !known || len(build.Elements) != 1 || build.Elements[0].VersionCode <= 0 {
		return r, nil, fmt.Errorf("%s doesn't hold one APK of a gzook app", dir)
	}
	e := build.Elements[0]
	apk, err := os.ReadFile(filepath.Join(dir, filepath.Base(e.OutputFile)))
	if err != nil {
		return r, nil, err
	}
	hash := sha256.Sum256(apk)
	return store.Release{App: app, VersionCode: e.VersionCode, VersionName: e.VersionName, SHA256: hash[:], Size: int64(len(apk)),
		// The hash in the name keeps a rejected file from replacing an offered one.
		Path: filepath.Join("releases", fmt.Sprintf("%s-%d-%x.apk", app, e.VersionCode, hash[:8]))}, apk, nil
}

// addRelease copies an APK to the data directory and offers it to devices.
func addRelease(args []string) error {
	flags := flag.NewFlagSet("release add", flag.ExitOnError)
	data := dataFlag(flags)
	if err := parse(flags, args); err != nil {
		return err
	}
	if flags.NArg() != 1 {
		return errors.New("usage: gzook-server release add [flags] <directory with the APK and output-metadata.json>")
	}
	r, apk, err := readBuild(flags.Arg(0))
	if err != nil {
		return err
	}
	st, err := openStore(*data)
	if err != nil {
		return err
	}
	defer st.Close()
	if err := os.MkdirAll(filepath.Join(*data, "releases"), 0o700); err != nil {
		return err
	}
	if err := os.WriteFile(filepath.Join(*data, r.Path), apk, 0o600); err != nil {
		return err
	}
	if err := st.AddRelease(context.Background(), r); err != nil {
		return err
	}
	fmt.Printf("%s %s (%d) is offered now.\n", r.App, r.VersionName, r.VersionCode)
	return nil
}

func showTraffic(args []string) error {
	flags := flag.NewFlagSet("traffic", flag.ExitOnError)
	data := dataFlag(flags)
	days := flags.Int("days", 30, "number of days to add up, including today")
	if err := parse(flags, args); err != nil {
		return err
	}
	st, err := openStore(*data)
	if err != nil {
		return err
	}
	defer st.Close()
	list, err := st.TrafficSince(context.Background(), time.Now().AddDate(0, 0, 1-*days))
	if err != nil {
		return err
	}
	out := tabwriter.NewWriter(os.Stdout, 0, 0, 2, ' ', tabwriter.AlignRight)
	fmt.Fprintln(out, "FAMILY\tDEVICES\tIN MB\tOUT MB\tAUDIO RELAY MB\t")
	mb := func(n int64) float64 { return float64(n) / 1e6 }
	for _, f := range list {
		fmt.Fprintf(out, "%s\t%d\t%.2f\t%.2f\t%.2f\t\n", f.FamilyID, f.Devices, mb(f.In), mb(f.Out), mb(f.Relay))
	}
	return out.Flush()
}

func relayConfig(listen, ip, ports, origin string) (relay.Config, error) {
	cfg := relay.Config{Listen: listen}
	u, err := url.Parse(origin)
	if err != nil {
		return cfg, err
	}
	cfg.Host = u.Hostname()
	if cfg.IP, err = netip.ParseAddr(ip); err != nil {
		return cfg, fmt.Errorf("-turn-ip: %w", err)
	}
	if _, err := fmt.Sscanf(ports, "%d-%d", &cfg.MinPort, &cfg.MaxPort); err != nil {
		return cfg, fmt.Errorf("-turn-ports must look like 49160-49999, not %q", ports)
	}
	return cfg, nil
}

func serve(args []string) error {
	flags := flag.NewFlagSet("serve", flag.ExitOnError)
	data := dataFlag(flags)
	listen := flags.String("listen", "127.0.0.1:8080", "address to listen on")
	publicURL := flags.String("public-url", "http://localhost:8080", "address that devices use")
	trustProxy := flags.Bool("trust-proxy", false, "take client addresses from X-Forwarded-For; only behind a reverse proxy")
	turnListen := flags.String("turn-listen", ":3478", "address of the audio relay, over UDP and TCP")
	turnIP := flags.String("turn-ip", "", "public IPv4 address of this machine; the audio relay is off without it")
	turnPorts := flags.String("turn-ports", "49160-49999", "UDP ports for relayed audio")
	appDir := flags.String("app-dir", "", "directory with the parent app, instead of the one in this program")
	ping := flags.Duration("ws-ping", 5*time.Minute, "time between WebSocket pings")
	if err := parse(flags, args); err != nil {
		return err
	}
	origin, err := checkPublicURL(*publicURL)
	if err != nil {
		return err
	}
	if *ping <= 0 {
		return errors.New("-ws-ping must be positive")
	}
	st, err := openStore(*data)
	if err != nil {
		return err
	}
	defer st.Close()

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	meter := api.NewMeter()
	var audio *relay.Relay
	if *turnIP == "" {
		slog.Warn("the audio relay is off; listening works only when devices can connect directly. Set -turn-ip to turn it on")
	} else {
		cfg, err := relayConfig(*turnListen, *turnIP, *turnPorts, origin)
		if err != nil {
			return err
		}
		if audio, err = relay.Start(cfg, meter.CountRelay); err != nil {
			return fmt.Errorf("start the audio relay: %w", err)
		}
		defer audio.Close()
	}
	server, err := api.New(api.Config{PublicURL: origin, TrustProxy: *trustProxy, DataDir: *data, PingInterval: *ping,
		Meter: meter, Relay: audio}, st)
	if err != nil {
		return err
	}
	go maintain(ctx, server, st)

	handler := http.NewServeMux()
	handler.Handle("/rpc/", server.Handler())
	handler.Handle("/ws", server.Handler())
	handler.Handle("/releases/", server.Handler())
	handler.Handle("/", web.Handler(*appDir))
	listener := &http.Server{
		Addr:              *listen,
		Handler:           handler,
		ReadHeaderTimeout: 10 * time.Second,
		ReadTimeout:       30 * time.Second,
		WriteTimeout:      60 * time.Second,
		IdleTimeout:       2 * time.Minute,
	}
	failed := make(chan error, 1)
	go func() { failed <- listener.ListenAndServe() }()
	slog.Info("listening", "address", *listen, "public_url", origin)

	select {
	case err := <-failed:
		return err
	case <-ctx.Done():
	}
	slog.Info("stopping")
	server.Close()
	stopCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	return errors.Join(listener.Shutdown(stopCtx), server.SaveTraffic(stopCtx))
}

// maintain saves traffic counters and deletes expired logins every minute, and
// deletes old family data at the start and once a day.
func maintain(ctx context.Context, server *api.Server, st *store.Store) {
	report := func(task string, err error) {
		if err != nil && ctx.Err() == nil {
			slog.Error(task, "error", err)
		}
	}
	ticker := time.NewTicker(time.Minute)
	defer ticker.Stop()
	var cleaned time.Time
	for {
		report("save traffic", server.SaveTraffic(ctx))
		report("delete expired logins", server.DeleteExpired(ctx))
		if time.Since(cleaned) >= 24*time.Hour {
			cleaned = time.Now()
			report("delete old data", st.DeleteOld(ctx))
		}
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
		}
	}
}
