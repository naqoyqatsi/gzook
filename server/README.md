# gzook server

The design is in `../plan`: `requirements.md`, `api.md`, `db.md` and
`server-steps.md`.

```sh
go test ./...
go run ./cmd/gzook-server serve            # http://localhost:8080
go run ./cmd/gzook-server invite create    # code for a new family
go run ./cmd/gzook-server traffic          # data volume of each family
```

The server also serves the parent app. Build it first, as described in
`../web/README.md`.

Data is stored in `./data`; change it with `-data`. `serve -h` lists all flags.
For access from other devices, put the server behind an HTTPS reverse proxy and
set `-public-url` and `-trust-proxy`.

Listening needs the audio relay when two devices can't connect directly. Turn it
on with `-turn-ip <public IPv4 address>` and open port 3478 (UDP and TCP) and the
UDP ports 49160-49999 in the firewall.

## License

AGPL-3.0-or-later. See [LICENSE](LICENSE).
