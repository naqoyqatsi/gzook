# gzook server

The design is in `../plan`: `requirements.md`, `api.md`, `db.md` and
`server-steps.md`.

```sh
go test ./...
go run ./cmd/gzook-server serve            # http://localhost:8080
go run ./cmd/gzook-server invite create    # code for a new family
go run ./cmd/gzook-server traffic          # data volume of each family

# offer a version of the child app
go run ./cmd/gzook-server release add -version-code 1 -version-name 1.0.0 child.apk
```

The server also serves the parent app. Build it first, as described in
`../web/README.md`.

Data is stored in `./data`; change it with `-data`. `serve -h` lists all flags.
For access from other devices, put the server behind an HTTPS reverse proxy and
set `-public-url` and `-trust-proxy`.

Listening needs the audio relay when two devices can't connect directly. Turn it
on with `-turn-ip <public IPv4 address>` and open port 3478 (UDP and TCP) and the
UDP ports 49160-49999 in the firewall.

## The live server

`../live` manages the server at gzook.am. Run it without arguments to see its
commands. Set `GZOOK_HOST` and `GZOOK_DOMAIN` to use another machine.

- `./live setup` prepares the machine with the files in `../deploy`: a `gzook`
  user, a systemd service, the firewall and nginx. Run it again after changing
  those files. The certificate must already be in `/etc/ssl/<domain>`.
- `./live deploy` runs the tests first. If the new version doesn't work, the
  version before comes back.
- The last 5 versions stay in `/opt/gzook/releases`. The data is in
  `/var/lib/gzook`.
- `./live rollback server` doesn't undo changes to the database's structure.

## License

AGPL-3.0-or-later. See [LICENSE](LICENSE).
