import { ctx, fail, LOADING, ok } from './context.js';
import { children, notificationReads } from './storage.js';
import * as repo from './repository.js';
import { combineNotifications } from './models.js';
import { today, weekdayIndex, yearMonth } from './dates.js';

/**
 * After a failed fetch: the cached copy marked as offline when the network or
 * server is at fault, otherwise the error itself.
 */
async function fallback(e, cached) {
  const error = repo.toAppError(e);
  if (repo.isOfflineError(error)) {
    const entry = await cached();
    if (entry) return ok(entry.data, entry.savedAt);
  }
  return fail(error);
}

/**
 * All children's notifications in one list, shared by the children list and
 * the notifications screen so both show the same list and refresh.
 */
export const notificationsModel = {
  state: LOADING,
  refreshing: false,
  gen: 0,
  /** Ids and usernames of the children last loaded; another set means a reload. */
  signature: null,

  start() {
    const check = () => {
      const signature = JSON.stringify(children.list.map((c) => [c.id, c.userName.toLowerCase()]));
      if (signature === this.signature) return;
      this.signature = signature;
      this.load();
    };
    children.subscribe(check);
    check();
  },

  markRead(key) {
    notificationReads.markRead([key]);
    ctx.refresh();
  },

  /**
   * Shows the cached copies at once (unless [refresh]), then fetches every
   * child in parallel. A child whose fetch fails keeps its cached copy; the
   * list is marked offline when that was down to the network or server.
   */
  async load(refresh = false) {
    const gen = ++this.gen;
    const live = () => gen === this.gen;
    const list = children.list;
    try {
      if (list.length === 0) {
        this.state = ok([]);
        return;
      }
      if (!refresh) {
        const cached = (await Promise.all(list.map(async (c) => [c.id, (await repo.notifications.cached(c.id))?.data])))
          .filter(([, items]) => items);
        if (!live()) return;
        this.state = cached.length ? ok(await combineNotifications(cached)) : LOADING;
      }
      this.refreshing = refresh || this.state.kind === 'ok';
      ctx.refresh();
      const next = await this.fetchAll(list);
      if (live()) this.state = next;
    } finally {
      if (live()) {
        this.refreshing = false;
        ctx.refresh();
      }
    }
  },

  async fetchAll(list) {
    const results = await Promise.allSettled(list.map((c) => repo.notifications.fetch(c.id)));
    const lists = [];
    let offlineSince = null;
    let firstError = null;
    let anyFresh = false;
    for (const [i, result] of results.entries()) {
      const child = list[i];
      if (result.status === 'fulfilled') {
        lists.push([child.id, result.value]);
        anyFresh = true;
        continue;
      }
      const error = repo.toAppError(result.reason);
      firstError ??= error;
      const cached = await repo.notifications.cached(child.id);
      if (!cached) continue;
      lists.push([child.id, cached.data]);
      if (repo.isOfflineError(error)) offlineSince = Math.min(offlineSince ?? cached.savedAt, cached.savedAt);
    }
    if (lists.length === 0) return fail(firstError ?? { type: 'unknown' });
    const combined = await combineNotifications(lists);
    // On first use, what is already on the portal is old news; only later arrivals count as new.
    if (anyFresh && !notificationReads.seeded) notificationReads.markRead(combined.map((n) => n.key));
    return ok(combined, offlineSince);
  },
};

/** A loader slot: its state, whether a refresh is running, and a generation that newer loads bump. */
const slot = () => ({ state: LOADING, refreshing: false, gen: 0 });

/** One child's screen: schedule, homework, journal and absences, each loaded on its own. */
export class ChildModel {
  constructor(childId) {
    this.childId = childId;
    this.today = today();
    this.tab = 0;
    this.closed = false;

    this.schedule = slot();
    // Monday .. Friday as 1 .. 5; the weekend opens on Monday.
    this.scheduleDay = weekdayIndex(this.today) < 5 ? weekdayIndex(this.today) + 1 : 1;

    // The API serves homework a month at a time, so months are kept here and
    // filtered down to the selected date.
    this.homework = slot();
    this.date = this.today;
    this.months = new Map();

    // Absences: one report per semester. The semester list comes first, since
    // the server needs a semester id; until one is chosen its preselected one is used.
    this.absences = slot();
    this.semesters = [];
    this.semesterId = null;

    // Journal: one month at a time. As with absences, the month list comes
    // first and its preselected (current) month is used until another is chosen.
    this.journal = slot();
    this.journalMonths = [];
    this.monthId = null;

    this.userName = children.find(childId)?.userName.toLowerCase();
    this.unsubscribe = children.subscribe(() => {
      const userName = children.find(childId)?.userName.toLowerCase();
      if (userName === undefined || userName === this.userName) return;
      // An edit that switches the child to another portal account makes everything shown stale.
      this.userName = userName;
      this.months.clear();
      this.semesters = [];
      this.semesterId = null;
      this.journalMonths = [];
      this.monthId = null;
      this.loadAll();
    });
    this.loadAll();
  }

  get child() {
    return children.find(this.childId);
  }

  dispose() {
    this.closed = true;
    this.unsubscribe();
  }

  loadAll() {
    this.loadSchedule();
    this.loadHomework();
    this.loadJournal();
    this.loadAbsences();
  }

  /** Starts a load on [s]; the returned check is false once a newer load or leaving the screen supersedes it. */
  begin(s) {
    const gen = ++s.gen;
    return () => gen === s.gen && !this.closed;
  }

  setRefreshing(s, live, value) {
    if (!live()) return;
    s.refreshing = value;
    ctx.refresh();
  }

  selectScheduleDay(n) {
    this.scheduleDay = n;
    ctx.refresh();
  }

  /** Shows the cached schedule at once (unless [refresh]), then fetches a fresh one. */
  async loadSchedule(refresh = false) {
    const s = this.schedule;
    const live = this.begin(s);
    try {
      if (!refresh) {
        const cached = await repo.schedule.cached(this.childId);
        if (!live()) return;
        s.state = cached ? ok(cached.data) : LOADING;
      }
      this.setRefreshing(s, live, refresh || s.state.kind === 'ok');
      const data = await repo.schedule.fetch(this.childId);
      if (live()) s.state = ok(data);
    } catch (e) {
      const next = await fallback(e, () => repo.schedule.cached(this.childId));
      if (live()) s.state = next;
    } finally {
      this.setRefreshing(s, live, false);
    }
  }

  selectDate(date) {
    if (date === this.date) return;
    this.date = date;
    this.loadHomework();
  }

  onSelectedDate(state) {
    return ok(state.data.filter((t) => t.date.slice(0, 10) === this.date), state.offlineSince);
  }

  /**
   * A month already fetched while the screen is open is shown from memory.
   * Otherwise the cached copy is shown while a fresh one is fetched.
   */
  async loadHomework(refresh = false) {
    const s = this.homework;
    const month = yearMonth(this.date);
    if (refresh) this.months.clear();
    const known = this.months.get(month);
    const live = this.begin(s);
    if (known && known.offlineSince === null) {
      s.state = this.onSelectedDate(known);
      s.refreshing = false;
      ctx.refresh();
      return;
    }
    const current = () => yearMonth(this.date) === month;
    try {
      if (!refresh) {
        const shown = known ?? await repo.tasks.cached(this.childId, month).then((c) => (c ? ok(c.data) : null));
        if (!live()) return;
        s.state = shown ? this.onSelectedDate(ok(shown.data)) : LOADING;
      }
      this.setRefreshing(s, live, refresh || s.state.kind === 'ok');
      const fresh = ok(await repo.tasks.fetch(this.childId, month));
      if (this.closed) return;
      this.months.set(month, fresh);
      if (live() && current()) s.state = this.onSelectedDate(fresh);
    } catch (e) {
      const next = await fallback(e, () => repo.tasks.cached(this.childId, month));
      if (this.closed) return;
      if (next.kind === 'ok') this.months.set(month, next);
      if (live() && current()) s.state = next.kind === 'ok' ? this.onSelectedDate(next) : next;
    } finally {
      this.setRefreshing(s, live, false);
    }
  }

  selectSemester(id) {
    if (id === this.semesterId) return;
    this.semesterId = id;
    this.loadAbsences();
  }

  /**
   * Shows the cached report at once (unless [refresh]), then fetches a fresh
   * one. Without a chosen semester the list is loaded first (cached, then
   * fresh) and its preselected semester taken.
   */
  loadAbsences(refresh = false) {
    return this.loadFiltered(refresh, {
      slot: this.absences,
      options: repo.semesters,
      data: repo.absences,
      get: () => [this.semesters, this.semesterId],
      set: (list, id) => {
        this.semesters = list;
        this.semesterId = id;
      },
      empty: { total: 0, subjects: [] },
    });
  }

  selectMonth(id) {
    if (id === this.monthId) return;
    this.monthId = id;
    this.loadJournal();
  }

  /** As [loadAbsences], for the journal and its months. */
  loadJournal(refresh = false) {
    return this.loadFiltered(refresh, {
      slot: this.journal,
      options: repo.journalMonths,
      data: repo.journal,
      get: () => [this.journalMonths, this.monthId],
      set: (list, id) => {
        this.journalMonths = list;
        this.monthId = id;
      },
      empty: [],
    });
  }

  /** A data set picked by a filter option from a list the server also serves. */
  async loadFiltered(refresh, { slot: s, options, data, get, set, empty }) {
    const live = this.begin(s);
    // Takes a new option list; a choice no longer in it falls back to the preselected option.
    const useOptions = (list) => {
      const [, id] = get();
      const chosen = list.some((o) => o.id === id) ? id : (list.find((o) => o.preSelected) ?? list.at(-1))?.id ?? null;
      set(list, chosen);
    };
    let selected = get()[1];
    try {
      if (selected === null) {
        s.state = LOADING;
        const cachedOptions = await options.cached(this.childId);
        if (!live()) return;
        if (cachedOptions) useOptions(cachedOptions.data);
        selected = get()[1];
      }
      if (selected !== null && !refresh) {
        const cached = await data.cached(this.childId, selected);
        if (!live()) return;
        s.state = cached ? ok(cached.data) : LOADING;
      }
      this.setRefreshing(s, live, refresh || s.state.kind === 'ok');
      if (refresh || get()[0].length === 0 || selected === null) {
        const list = await options.fetch(this.childId);
        if (!live()) return;
        useOptions(list);
        selected = get()[1];
      }
      const result = selected === null ? empty : await data.fetch(this.childId, selected);
      if (live()) s.state = ok(result);
    } catch (e) {
      const at = selected;
      const next = at === null ? fail(repo.toAppError(e)) : await fallback(e, () => data.cached(this.childId, at));
      if (live()) s.state = next;
    } finally {
      this.setRefreshing(s, live, false);
    }
  }
}
