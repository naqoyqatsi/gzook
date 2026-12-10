# API contract

`api.json` defines every message between the server and the apps, as JSON Schema
(draft 2020-12) with an example for each. `../plan/api.md` explains the methods.

- `methods`: who may call a method, its parameters, its result and an example.
- `events`: the WebSocket events.
- `pushes`: the content of Web Push messages to parents.
- `login_example`: a login signature that every implementation must accept.

The server's tests check all examples, and every call and event they make,
against this file. The apps' tests should do the same. Clients must ignore
fields they don't know.
