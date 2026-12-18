# gzook for the child: requests, tasks, stars and rewards

Status: proposal. Once we agree on a part, its decisions move to
`requirements.md`, its methods to `api.md` and `../contract/api.json`, and its
tables to `db.md`.

## 1. Why

Everything gzook does so far is something parents do to the child's phone. A
child who only sees locks will treat gzook as an opponent and look for ways
around it. gzook should also be something the child uses for themselves:

- to ask for things instead of begging or arguing;
- to see and plan their own day;
- to earn things they want by doing what they agreed to do.

## 2. Principles

- **K1. Nothing here takes anything away.** Requests, tasks, stars and rewards
  can only add time, unblock apps or give rewards. They never lock the phone or
  shorten play time. The schedule and break time stay the only ways to do that.
- **K2. Stars only go up.** The parent app has no button that takes stars away
  as a punishment. A parent can undo a mistake (section 5) for 24 hours, and
  stars are spent only on rewards the child chooses.
- **K3. A parent always decides.** Every request and every reward goes through
  a parent. Rewards that are real things, like a trip to the cinema, never happen
  by themselves.
- **K4. The child sees what parents see.** Their stars, the history of their
  stars, their tasks and the answers to their requests are on their phone.
- **K5. No pressure.** There are no loot boxes, random rewards, countdowns to
  "buy now" or notifications that guilt the child. A reminder for a task is
  sent once.
- **K6. Not everything earns stars.** Stars work best for chores and for habits
  the child is still learning. The parent app says so when a parent adds a task,
  and a task can have 0 stars.

## 3. Requests

A child asks for something from their phone, and the parents answer.

- **Kinds:**
  - `time`: bonus time of 15, 30 or 60 minutes.
  - `app`: use of an app that is blocked, or that follows the schedule while the
    phone is locked.
  - `reward`: a reward from the family's list (section 6).
  - `other`: free text, such as "Can I stay up until 22:00 on Friday?"
- The child can add a note of up to 200 characters, such as "I'm finishing a
  level".
- Every parent gets the request, with a push if their app is closed. The first
  answer counts. The others see who answered.
- **Answers:** `approved` or `declined`, with an optional reply of up to 200
  characters.
  - Approving `time` adds bonus time, exactly like the parent's "Add time". The
    parent can change the number of minutes first.
  - Approving `app` sets the app's mode. The parent chooses `follow` or
    `allowed`; the change is permanent, like any other app mode change.
  - Approving `other` changes nothing by itself. The parent changes the rules if
    needed.
- The child gets a notification and a message with the answer and the reply.
- **Limits**, so that requests don't become nagging:
  - A device has at most 3 open requests at once.
  - After a decline, the same request can't be sent again for 15 minutes.
  - The child can withdraw an open request.
- **Expiry:** a `time` request expires after 1 hour, because it is about now.
  Other requests expire after 24 hours. The child is told when a request expires.

## 4. Tasks

A task is something the child should do: "Homework", "Tidy your room", "Walk
the dog", "Read for 20 minutes". The child's to-do list is their tasks.

- A task belongs to a child member, not to a device, so it shows on all of the
  child's devices.
- **Only parents add, change and delete tasks.** A child who wants a task
  changed, such as a later start, agrees it with a parent in person, and the
  parent changes it.
- **Fields:**
  - a title of up to 100 characters;
  - stars, from 0 to 20;
  - when: one day, or the same weekdays every week;
  - an optional start, such as 16:00, the device's local time;
  - an optional duration, from 5 minutes to 4 hours, such as 30 minutes. It
    needs a start;
  - proof: `none`, `photo`, or `file`, which also takes a photo.
- The list is in the order of the start, and tasks without a start come last.
- **Doing a task:** the child marks it as done on their phone, and adds the
  proof if the task asks for it (section 4a).
  - A task without proof is confirmed at once, and its stars are added.
  - A task with proof waits until a parent confirms it. The stars are added
    then.
  - A parent who doesn't confirm a task sends it back with a reply, such as "The
    desk is still full". It is no longer done, and no stars are taken.
  - The child can unmark a task until it is confirmed.
- A parent can react to any done task (section 4b).
- A repeating task is done or not done separately on each day. A day is the
  child device's local date.
- If a task has a start, the child gets one notification when it starts, unless
  it is already done.
- A task that wasn't done is simply not done. It doesn't look late, and nothing
  is taken away (K1, K2, K5).
- **Tasks never unlock the phone** (K1). The camera for proof opens inside the
  child app, so it works while the phone is locked.

### 4a. Proof

- The child takes a photo in the child app, or, for `file`, also chooses a file
  such as a PDF from the phone. One task day has at most 3 pieces of proof.
- The child app shrinks a photo to at most 1600 pixels on its long side, as a
  JPEG of about 300 KB. A file can be at most 10 MB.
- Proof is sent with `proof.upload` (section 9) before `task.done`, so that a
  task is never done without its proof. While the phone is offline, the child
  app keeps the proof and the mark, and sends both when it is back online.
- Only the family's parents and the child's devices can see the proof.
- The server deletes proof 30 days after the task day is confirmed or sent
  back, and at once when the child unmarks the task.

### 4b. Reactions

A parent's reaction counts for more than stars, so a parent can answer any done
task with one:

- a sticker from a fixed set of about 12, such as 👏 ⭐ 💪 🎉 😍 🤩 🚀 🏆;
- an optional message of up to 200 characters, such as "Wow, the desk looks
  great!".
- A parent can react while confirming, or later, to a task without proof. There
  is one reaction per task day; a later one replaces the earlier one.
- The child gets a notification with the reaction and sees it on the task.

### 4c. On the home screen

While the child has tasks left for today, a small character sits next to the
Ask button on the launcher's home screen. Tapping it opens the to-do list.

- It is a gzook character of our own, such as a snail with a little backpack.
  It carries one item for each task left.
- Every 20 to 30 seconds it blinks, yawns or waves. It doesn't move in between.
- It never gets more urgent: no red, no shaking, no counter of late tasks (K5).
- When the last task of the day is done, it dances once and then naps until the
  next day's tasks.
- It doesn't move when Android's "Remove animations" is on.
- It is drawn and animated in Compose, without a new library.

## 5. Stars

- Each child member has a balance of stars. It can't go below 0.
- **Earning:** confirmed tasks, and stars a parent gives with a note, such as
  "For helping Grandma".
- **Spending:** rewards (section 6).
- **Undo:** a parent can undo a confirmed task or a gift for 24 hours, for
  example after tapping the wrong child. The child sees the undo in their
  history. There is no other way to take stars away (K2).
- The child and the parents see the balance and the history of the last 90
  days.

## 6. Rewards

The family keeps a list of rewards that stars can buy. Parents fill it.

- **Fields:** a title of up to 100 characters, an emoji, a price from 1 to 1,000
  stars, and a kind:
  - `time`: bonus time of a set number of minutes.
  - `other`: anything else, such as "Choose the movie", "Pizza night" or "1,000
    dram of pocket money".
- The list is the same for all children of the family.
- **Buying:** the child chooses a reward on their phone. This sends a `reward`
  request (section 3), and its price is held from the child's balance at once,
  so the same stars can't be spent twice.
  - Approved: the stars are spent. A `time` reward adds its bonus time to the
    device that asked.
  - Declined, withdrawn or expired: the stars go back.
- The child sees what they can afford now and how many stars they still need
  for the rest.

## 7. "My day" on the child's phone

The launcher's home screen shows the child's day, not only the phone's mode:

- the day as a timeline, with the locked and open parts, and a line such as
  "Open in 25 minutes" or "Open until 20:30";
- today's tasks, with their stars and times, and a button to mark each one done;
- the child's balance of stars, which opens the rewards;
- an "Ask" button for requests.

The launcher doesn't talk to the server. The child app gives it what it needs
through `StateProvider`, as it already does for the mode, and does what the
child chose in the launcher.

## 8. Parent app

- **Home:** open requests and tasks waiting for a check, with a badge, above the
  devices. Each can be answered in one tap. A task waiting for a check shows its
  proof, with buttons to confirm, with a sticker if the parent likes, or to send
  it back.
- **Each child:** their tasks, their stars and history, and buttons to add a
  task or give stars. Today's done tasks can get a reaction.
- **Family:** the list of rewards.

## 9. API

Follows the conventions of `api.md`. IDs in `*_id` parameters that the caller
chooses make repeated calls harmless, as with `command_id`. **child** means a
child device, acting for its member.

### Requests

| Method | Who | Parameters | Result |
|---|---|---|---|
| `request.create` | child | `request_id`, `kind`, `minutes`, `package`, `reward_id`, `text`, `note` | the request |
| `request.cancel` | child | `request_id` | |
| `request.list` | parent, child | | `requests` |
| `request.answer` | parent | `request_id`, `answer`, `reply`, `app_mode`, `rules_version`, `until` | `request`, `rules_version` |

- `request.list` gives a parent the family's requests and a child device its
  member's requests, from the last 7 days.
- The server can't compute bonus time, because the schedule logic is in the apps.
  So for an approved `time` request or `time` reward, the parent app computes the
  new override with its `addTime`, the same way "Add time" does, and passes
  `rules_version` and `until`. The server saves the answer and the override in one
  transaction. An out-of-date `rules_version` gives `version_conflict`, and the
  parent app repeats the answer with the new version by itself.
- Approving `app` passes `rules_version` and `app_mode`, and works the same way.
- An answer to a request that is no longer open fails with a new code,
  `already_answered` (409), which includes the request.
- `request.create` fails with `rate_limited` when the device has 3 open
  requests or repeats a declined one within 15 minutes, and with
  `not_enough_stars` (400) when a reward costs more than the balance.

### Tasks

| Method | Who | Parameters | Result |
|---|---|---|---|
| `task.list` | parent, child | `member_id`, `from_day`, `to_day` | `tasks`, and their `days` in that range |
| `task.save` | parent | `task_id`, `member_id`, `title`, `stars`, `weekdays` or `day`, `start`, `minutes`, `proof` | |
| `task.delete` | parent | `task_id` | |
| `task.done` | child | `task_id`, `day`, `done`, `proof_ids` | |
| `task.check` | parent | `task_id`, `day`, `ok`, `reply`, `sticker`, `message` | |
| `task.react` | parent | `task_id`, `day`, `sticker`, `message` | |
| `proof.upload` | child | `proof_id`, `task_id`, `day`, `name`, `type`, `data` | |
| `proof.get` | parent, child | `proof_id` | `name`, `type`, `data` |

- `start` is a local time such as `16:00`, or null. `minutes` needs `start`.
  `weekdays` uses ISO numbers, as in a schedule.
- `task.done` with `done` true fails with `invalid_params` when the task asks
  for proof and `proof_ids` is empty, or names proof that wasn't uploaded for
  that task and day.
- `task.check` with `ok` true may carry a reaction. `task.react` adds or
  replaces the reaction of a done task day.
- `proof.upload` and `proof.get` carry the file as base64 in `data`. These two
  methods take a body of up to 14 MiB, for a 10 MB file; every other method
  keeps the limit of 1 MiB. `type` is `image/jpeg`, `image/png` or
  `application/pdf`.
- Deleting a task keeps the stars it already earned, and deletes its proof.

### Stars and rewards

| Method | Who | Parameters | Result |
|---|---|---|---|
| `stars.get` | parent, child | `member_id` | `balance`, `held`, `entries` of the last 90 days |
| `stars.give` | parent | `entry_id`, `member_id`, `stars`, `note` | `balance` |
| `stars.undo` | parent | `entry_id` | `balance` |
| `reward.list` | parent, child | | `rewards` |
| `reward.save` | parent | `reward_id`, `title`, `emoji`, `price`, `kind`, `minutes` | |
| `reward.delete` | parent | `reward_id` | |

- `stars.give` takes 1 to 100 stars.
- `stars.undo` works on a gift or a confirmed task for 24 hours, and only if the
  balance stays at 0 or more. Otherwise it fails with `invalid_params`.
- Deleting a reward declines its open requests, and the stars go back.

### Events

| Event | Sent to | Fields | Push to parents |
|---|---|---|---|
| `request.added` | parents | `request_id`, `member_id`, `device_id` | yes |
| `request.changed` | parents, the device that asked | `request_id`, `device_id`, `status`, `by_member_id` | no |
| `tasks.changed` | the child's devices, parents | `member_id`, `by_member_id` | only when a task waits for a check |
| `stars.changed` | the child's devices, parents | `member_id`, `balance` | no |
| `rewards.changed` | the family's devices | | no |

"The child's devices" are all child devices of that member.

## 10. Database

```sql
-- The balance is kept here, so that it outlives the 90 days of star_entries.
ALTER TABLE members ADD COLUMN stars INTEGER NOT NULL DEFAULT 0 CHECK (stars >= 0);

CREATE TABLE rewards (
  id          TEXT PRIMARY KEY,
  family_id   TEXT NOT NULL REFERENCES families ON DELETE CASCADE,
  title       TEXT NOT NULL,
  emoji       TEXT NOT NULL,
  price       INTEGER NOT NULL CHECK (price BETWEEN 1 AND 1000),
  kind        TEXT NOT NULL CHECK (kind IN ('time', 'other')),
  minutes     INTEGER CHECK (minutes BETWEEN 5 AND 240),
  created_at  INTEGER NOT NULL,
  UNIQUE (family_id, id),
  CHECK ((kind = 'time') = (minutes IS NOT NULL))
) STRICT;

CREATE TABLE requests (
  id               TEXT PRIMARY KEY,
  family_id        TEXT NOT NULL,
  member_id        TEXT NOT NULL,       -- the child
  device_id        TEXT NOT NULL,       -- the device that asked
  kind             TEXT NOT NULL CHECK (kind IN ('time', 'app', 'reward', 'other')),
  minutes          INTEGER,             -- time
  package          TEXT,                -- app
  reward_id        TEXT REFERENCES rewards ON DELETE SET NULL,
                                        -- reward; NULL once the reward is deleted
  held_stars       INTEGER NOT NULL DEFAULT 0,  -- the reward's price when asked
  text             TEXT,                -- other
  note             TEXT,
  status           TEXT NOT NULL DEFAULT 'open'
                   CHECK (status IN ('open', 'approved', 'declined', 'cancelled', 'expired')),
  reply            TEXT,
  answered_by      TEXT,                -- member ID of the parent
  created_at       INTEGER NOT NULL,
  expires_at       INTEGER NOT NULL,
  answered_at      INTEGER,
  FOREIGN KEY (family_id, member_id)
    REFERENCES members (family_id, id) ON DELETE CASCADE,
  FOREIGN KEY (family_id, device_id)
    REFERENCES devices (family_id, id) ON DELETE CASCADE
) STRICT;

CREATE INDEX requests_open ON requests (family_id, status, expires_at);

CREATE TABLE tasks (
  id          TEXT PRIMARY KEY,
  family_id   TEXT NOT NULL,
  member_id   TEXT NOT NULL,            -- the child
  title       TEXT NOT NULL,
  stars       INTEGER NOT NULL CHECK (stars BETWEEN 0 AND 20),
  weekdays    TEXT CHECK (json_valid(weekdays)),  -- [1, 3, 5], or NULL for one day
  day         TEXT,                     -- 2026-12-14, when weekdays is NULL
  start       TEXT,                     -- 16:00, the device's local time
  minutes     INTEGER CHECK (minutes BETWEEN 5 AND 240),
  proof       TEXT NOT NULL CHECK (proof IN ('none', 'photo', 'file')),
  created_by  TEXT NOT NULL,            -- member ID of the parent
  created_at  INTEGER NOT NULL,
  deleted_at  INTEGER,                  -- kept for the history of its stars
  UNIQUE (family_id, id),
  CHECK ((weekdays IS NULL) != (day IS NULL)),
  CHECK (minutes IS NULL OR start IS NOT NULL),
  FOREIGN KEY (family_id, member_id)
    REFERENCES members (family_id, id) ON DELETE CASCADE
) STRICT;

CREATE INDEX tasks_by_member ON tasks (family_id, member_id);

-- One row per task and day on which it was marked done.
CREATE TABLE task_days (
  task_id       TEXT NOT NULL REFERENCES tasks ON DELETE CASCADE,
  day           TEXT NOT NULL,          -- the device's local date
  status        TEXT NOT NULL CHECK (status IN ('waiting', 'confirmed', 'returned')),
  reply         TEXT,
  done_at       INTEGER NOT NULL,
  checked_by    TEXT,                   -- member ID of the parent
  checked_at    INTEGER,
  sticker       TEXT,                   -- the parent's reaction
  message       TEXT,
  reacted_by    TEXT,                   -- member ID of the parent
  reacted_at    INTEGER,
  PRIMARY KEY (task_id, day)
) STRICT;

-- The files are in a folder next to the database, named by id.
CREATE TABLE proofs (
  id          TEXT PRIMARY KEY,
  task_id     TEXT NOT NULL REFERENCES tasks ON DELETE CASCADE,
  day         TEXT NOT NULL,
  name        TEXT NOT NULL,            -- the file's name on the phone
  type        TEXT NOT NULL CHECK (type IN ('image/jpeg', 'image/png', 'application/pdf')),
  size        INTEGER NOT NULL CHECK (size BETWEEN 1 AND 10000000),
  created_at  INTEGER NOT NULL,
  delete_at   INTEGER                   -- set when the day is confirmed or sent back
) STRICT;

CREATE INDEX proofs_by_day ON proofs (task_id, day);

CREATE TABLE star_entries (
  id          TEXT PRIMARY KEY,
  family_id   TEXT NOT NULL,
  member_id   TEXT NOT NULL,            -- the child
  delta       INTEGER NOT NULL,         -- + earned, - spent or undone
  kind        TEXT NOT NULL CHECK (kind IN ('task', 'gift', 'reward', 'undo')),
  task_id     TEXT,
  day         TEXT,                     -- with task_id
  request_id  TEXT,                     -- with kind = reward
  undoes_id   TEXT,                     -- with kind = undo
  note        TEXT,                     -- the gift's note or the task's title
  by_member   TEXT,                     -- the parent, or NULL for the child
  created_at  INTEGER NOT NULL,
  FOREIGN KEY (family_id, member_id)
    REFERENCES members (family_id, id) ON DELETE CASCADE
) STRICT;

CREATE INDEX star_entries_by_member ON star_entries (family_id, member_id, created_at);
```

- A star entry and the change to `members.stars` are written in one
  transaction.
- Held stars aren't a separate column: they are the sum of `held_stars` of the
  member's open `reward` requests, and `stars.get` subtracts them from what can be
  spent.
- **Retention:** answered requests are kept for 7 days, `task_days` and
  `star_entries` for 90 days, and deleted tasks until they have no `task_days`
  left. The daily job also expires open requests.
- `family.export` includes all of these tables.

## 11. Build steps

1. **Requests (done):** `time`, `app` and `other`, in the server, both apps
   and the launcher's "Ask" button. It is small and changes the most.
   `requirements.md`, `api.md` and `db.md` describe what is built.
2. **Tasks (done, except on a real phone):** parents' tasks with start and
   duration, the child's to-do list, the character on the home screen and the
   start notification. `requirements.md`, `api.md` and `db.md` describe what is
   built.
3. **Proof, checks and reactions:** uploads, confirming and sending back, and
   stickers with a message.
4. **Stars and rewards:** stars for confirmed tasks, gifts, undo, the child's
   history, the family's reward list and buying, with `time` rewards first.
5. **"My day"** on the launcher's home screen.

Each step updates `requirements.md`, `api.md`, `db.md`, the contract and its
example messages, and `child-steps.md`.

## 12. Later

- **Family chat:** a group chat for the whole family and one-on-one chats between
  any two members. It builds on every device knowing the family's names and
  devices (`family.get` works for a child device).
- **Plan together:** the child proposes a change to their schedule, and a parent
  approves it.
- **Focus timer** for homework, which can count as a task.
- **Streaks:** a few gentle ones, such as "In bed on time 5 nights in a row".
- **Making the phone theirs:** launcher themes and an avatar that stars unlock.
- **The child's own tasks:** the child adds tasks for themselves, without
  stars, and suggests changes to a parent's tasks, which a parent approves.
- **"Things I did":** an album of the child's confirmed proof, kept longer than
  30 days if the parents choose.
- **Voice reactions:** a parent records a short voice note as a reaction.
- **Stickers on answers:** a parent adds a sticker to the answer to a request.
- **A family goal:** stars that siblings save together for one reward, such as
  a trip.

## 13. Open questions

- **Instant time rewards.** Should a child be able to buy bonus time without
  waiting for a parent? The server would then have to check the override that
  the child device computes, or compute it itself, which means the schedule
  logic in Go as well as in TypeScript and Kotlin.
- **Temporary app access.** Approving `app` changes the mode for good. Should
  an approval be for today only? That needs an end time per app mode.
- **Tasks that unlock the phone.** Many parents want "play after homework".
  That gives tasks power over the lock, which K1 rules out for now.
- **Rewards per child.** Different prices or rewards for children of different
  ages.
- **Shared tasks** for siblings, such as "Clear the table", done by either.
- **Time zones.** Tasks use the child device's local date. A child with two
  devices in different time zones is rare, and the first device to report
  decides.
- **Data protection.** Tasks and notes are new data about a child. They need the
  same legal review as the rest (S7).
