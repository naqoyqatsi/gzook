// Command gzook-server runs the gzook server and its operator tasks.
package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"log/slog"
	"net/http"
	"net/url"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	"gzook/server/internal/api"
	"gzook/server/internal/store"
)

const usage = `Usage:
  gzook-server serve [flags]          run the server
  gzook-server invite create [flags]  print an invite code for a new family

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

func serve(args []string) error {
	flags := flag.NewFlagSet("serve", flag.ExitOnError)
	data := dataFlag(flags)
	listen := flags.String("listen", "127.0.0.1:8080", "address to listen on")
	publicURL := flags.String("public-url", "http://localhost:8080", "address that devices use")
	trustProxy := flags.Bool("trust-proxy", false, "take client addresses from X-Forwarded-For; only behind a reverse proxy")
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

	server := api.New(api.Config{PublicURL: origin, TrustProxy: *trustProxy, PingInterval: *ping}, st)
	go cleanUp(ctx, server)

	web := &http.Server{
		Addr:              *listen,
		Handler:           server.Handler(),
		ReadHeaderTimeout: 10 * time.Second,
		ReadTimeout:       30 * time.Second,
		WriteTimeout:      60 * time.Second,
		IdleTimeout:       2 * time.Minute,
	}
	failed := make(chan error, 1)
	go func() { failed <- web.ListenAndServe() }()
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
	return web.Shutdown(stopCtx)
}

func cleanUp(ctx context.Context, server *api.Server) {
	ticker := time.NewTicker(time.Minute)
	defer ticker.Stop()
	for {
		if err := server.DeleteExpired(ctx); err != nil && ctx.Err() == nil {
			slog.Error("delete expired data", "error", err)
		}
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
		}
	}
}
