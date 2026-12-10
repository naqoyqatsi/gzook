# gzook server: build steps

1. **Core (done):** database, login, joining, family, rules, WebSocket, rate limits,
   invite codes from the command line.
2. **Child data (done):** reports, commands, family export, the daily cleanup of old
   data, data volume tracking, JSON Schema files with example messages.
3. **Reaching people (done):** Web Push, listening, TURN relay.
4. **Shipping:** releases and the download from the public server, built-in
   HTTPS, Docker image, open signup with proof-of-work, backups.

The parent app (done) is in `../web`. The server's binary includes it.
