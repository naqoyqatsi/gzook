# gzook

gzook helps a child stay organized. Parents and children plan together when the
phone is for play and when it rests for school and sleep, and the child's Android
phone follows the plan.

See it at [gzook.am](https://gzook.am), where you can also try an example day.

## Status

| Part | Directory | State |
|---|---|---|
| Server, in Go | [`server`](server) | works |
| Parent app, a web app in Preact | [`web`](web) | works |
| Child app for Android, the child's home screen included | [`android`](android) | in progress |
| Ohanyan school web apps, for parents and students | [`ohanyan`](ohanyan) | works |

## What it does

- Opens and locks the phone on a weekly schedule, with bonus and break time.
- Lets each app be allowed, follow the schedule, or be blocked.
- Shows parents the screen time and notifications of the child's phone.
- Lets a parent listen through the child's phone. The child always sees who is
  listening, and nothing is recorded.
- Tells every parent who changed what.

## Run your own

A gzook server can read the data of its families, so you may prefer to run your
own. It is one program with one database file. See
[`server/README.md`](server/README.md) and [`web/README.md`](web/README.md).

## How it is designed

- [`plan/requirements.md`](plan/requirements.md): what was decided
- [`plan/api.md`](plan/api.md) and [`contract`](contract): how the apps and the
  server talk
- [`plan/db.md`](plan/db.md): what the server stores
- [`plan/child-features.md`](plan/child-features.md): requests, tasks, stars and
  rewards for the child (a proposal)

## License

The server and the parent app are licensed under
[AGPL-3.0-or-later](LICENSE). The Android apps are licensed under
[GPL-3.0-or-later](android/LICENSE).

The Ohanyan Educational Complex web apps in [`ohanyan`](ohanyan), online at
[ohanyan-parent.gzook.am](https://ohanyan-parent.gzook.am) and
[ohanyan-student.gzook.am](https://ohanyan-student.gzook.am), are not part of
gzook. They are licensed under [GPL-3.0-or-later](ohanyan/LICENSE). The student's Android app,
on the other hand, is a gzook app: the `ohanyan` module in [`android`](android).
