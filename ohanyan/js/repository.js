import { cache, children } from './storage.js';
import {
  arrayUnder, findToken, toAbsenceReport, toFilterOptions, toJournal, toNotifications, toScheduleGrid, toStudentName, toTasks,
} from './models.js';
import { month as monthOf } from './dates.js';

/** The school portal's token API. Every child has their own token. */
export const API_BASE = 'https://ohanyan.schoolm.store/api/am/';

export class HttpError extends Error {
  constructor(status) {
    super(`HTTP ${status}`);
    this.status = status;
  }
}
export class NetworkError extends Error {}
export class DuplicateChildError extends Error {}
export class MissingTokenError extends Error {}
export class ChildNotFoundError extends Error {}

async function request(path, { token, body } = {}) {
  const headers = { Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest' };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body) headers['Content-Type'] = 'application/json';
  let response;
  try {
    response = await fetch(new URL(path, API_BASE), {
      method: body ? 'POST' : 'GET',
      headers,
      body: body ? JSON.stringify(body) : undefined,
      signal: AbortSignal.timeout(20_000),
      credentials: 'omit',
      cache: 'no-store',
    });
  } catch {
    throw new NetworkError();
  }
  if (!response.ok) throw new HttpError(response.status);
  try {
    return await response.json();
  } catch {
    throw new NetworkError();
  }
}

async function login(userName, password) {
  const json = await request('login', { body: { user_name: userName, password } });
  const token = findToken(json);
  if (!token) throw new MissingTokenError();
  return token;
}

const sameUser = (a, b) => a.toLowerCase() === b.toLowerCase();

/**
 * The student's full name, from the portal: only the absences carry it, and
 * they need a semester, so the semester the portal preselects is asked for.
 * Null when the portal doesn't say.
 */
async function nameOf(token) {
  const semesters = toFilterOptions(arrayUnder(await request('filter/semester', { token }), 'semesters'));
  const semester = semesters.find((o) => o.preSelected) ?? semesters[0];
  if (!semester) return null;
  return toStudentName(await request(`absent?semesterId=${encodeURIComponent(semester.id)}`, { token }));
}

/** [nameOf], or null when asking fails, so a name never stands in the way of an account. */
const tryNameOf = (token) => nameOf(token).catch(() => null);

/**
 * Signs in with the given credentials first, so only working accounts are
 * saved, under the name the portal gives, else the username.
 */
export async function addChild(userName, password) {
  const user = userName.trim();
  if (children.list.some((c) => sameUser(c.userName, user))) throw new DuplicateChildError();
  const token = await login(user, password);
  const fullName = await tryNameOf(token) ?? user;
  await children.update((list) => [...list, { id: crypto.randomUUID(), fullName, userName: user, password, token }]);
}

/**
 * Saves new credentials for child [id]. Changed credentials are checked by
 * signing in first; a different account also drops the old account's cached
 * data. The name is read from the portal again.
 */
export async function updateChild(id, userName, password) {
  const user = userName.trim();
  const current = children.find(id);
  if (!current) throw new ChildNotFoundError();
  if (children.list.some((c) => c.id !== id && sameUser(c.userName, user))) throw new DuplicateChildError();
  const token = user !== current.userName || password !== current.password ? await login(user, password) : current.token;
  if (!sameUser(user, current.userName)) await cache.clear(id);
  const fresh = token ? await tryNameOf(token) : null;
  const fullName = fresh ?? (sameUser(user, current.userName) ? current.fullName : user);
  await children.update((list) => list.map((c) => (c.id === id ? { ...c, fullName, userName: user, password, token } : c)));
}

/** Keeps child [id]'s name as the portal last gave it. */
async function rename(id, fullName) {
  if (!fullName || children.find(id)?.fullName === fullName) return;
  await children.update((list) => list.map((c) => (c.id === id ? { ...c, fullName } : c)));
}

export async function removeChild(id) {
  await children.update((list) => list.filter((c) => c.id !== id));
  await cache.clear(id);
}

/** Sign-ins in progress, by child id, so parallel calls that hit a 401 share one. */
const refreshing = new Map();

function refreshToken(child) {
  if (!refreshing.has(child.id)) {
    const job = (async () => {
      const token = await login(child.userName, child.password);
      await children.update((list) => list.map((c) => (c.id === child.id ? { ...c, token } : c)));
      return token;
    })().finally(() => refreshing.delete(child.id));
    refreshing.set(child.id, job);
  }
  return refreshing.get(child.id);
}

/** Calls [path] with the child's token, signing in again once if the token was rejected. */
async function authed(childId, path) {
  const child = children.find(childId);
  if (!child) throw new ChildNotFoundError();
  const token = child.token ?? await refreshToken(child);
  try {
    return await request(path, { token });
  } catch (e) {
    if (!(e instanceof HttpError) || e.status !== 401) throw e;
    return request(path, { token: await refreshToken(child) });
  }
}

/**
 * One API resource: `fetch(childId, ...args)` calls the API, caches the raw
 * response and returns it parsed; `cached(childId, ...args)` returns the last
 * cached copy as {data, savedAt}, or null.
 */
function resource(pathOf, keyOf, parse, onFetched = null) {
  return {
    async fetch(childId, ...args) {
      const raw = await authed(childId, pathOf(...args));
      await cache.write(childId, keyOf(...args), raw);
      await onFetched?.(childId, raw);
      return parse(raw);
    },
    async cached(childId, ...args) {
      const entry = await cache.read(childId, keyOf(...args));
      return entry ? { data: parse(entry.data), savedAt: entry.savedAt } : null;
    },
  };
}

export const schedule = resource(() => 'schedule', () => 'schedule', (raw) => toScheduleGrid(arrayUnder(raw, 'schedule')));

/**
 * Homework for one month, given as "yyyy-MM". The API takes only the month
 * number, and serves that month of the current school year.
 */
export const tasks = resource(
  (yearMonth) => `task?monthId=${monthOf(`${yearMonth}-01`)}`,
  (yearMonth) => `tasks-${yearMonth}`,
  (raw) => toTasks(arrayUnder(raw, 'tasks')),
);

export const notifications = resource(() => 'notification', () => 'notifications', (raw) => toNotifications(arrayUnder(raw, 'notifications')));

export const semesters = resource(() => 'filter/semester', () => 'semesters', (raw) => toFilterOptions(arrayUnder(raw, 'semesters')));

/**
 * Missed lessons per subject in one semester. The id is required: without it
 * the server answers 422. The response names the student, which renames the child.
 */
export const absences = resource(
  (semesterId) => `absent?semesterId=${encodeURIComponent(semesterId)}`,
  (semesterId) => `absences-${semesterId}`,
  toAbsenceReport,
  (childId, raw) => rename(childId, toStudentName(raw)),
);

export const journalMonths = resource(() => 'filter/month', () => 'months', (raw) => toFilterOptions(arrayUnder(raw, 'months')));

export const journal = resource(
  (monthId) => `journal/data/read?monthId=${encodeURIComponent(monthId)}`,
  (monthId) => `journal-${monthId}`,
  toJournal,
);

/** A failure as the UI reports it: {type, code?}, turned into text by strings.message. */
export function toAppError(e) {
  if (e instanceof HttpError) {
    if (e.status === 401) return { type: 'wrongCredentials' };
    if (e.status === 422) return { type: 'fillAll' };
    if (e.status >= 500) return { type: 'server', code: e.status };
    return { type: 'http', code: e.status };
  }
  if (e instanceof DuplicateChildError) return { type: 'duplicate' };
  if (e instanceof MissingTokenError) return { type: 'noToken' };
  if (e instanceof NetworkError) return { type: 'noNetwork' };
  return { type: 'unknown' };
}

/** Whether the cached copy should stand in: the network or the server is at fault. */
export const isOfflineError = (error) => error.type === 'noNetwork' || error.type === 'server';
