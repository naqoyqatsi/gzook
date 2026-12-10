# gzook server

The design is in `../plan`: `requirements.md`, `api.md`, `db.md` and
`server-steps.md`.

```sh
go test ./...
go run ./cmd/gzook-server serve            # http://localhost:8080
go run ./cmd/gzook-server invite create    # code for a new family
go run ./cmd/gzook-server traffic          # data volume of each family
```

Data is stored in `./data`; change it with `-data`. `serve -h` lists all flags.
For access from other devices, put the server behind an HTTPS reverse proxy and
set `-public-url` and `-trust-proxy`.

## License

AGPL-3.0-or-later. See [LICENSE](LICENSE).
