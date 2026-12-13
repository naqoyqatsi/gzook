/**
 * Parsers for the portal's token API responses. Each takes the decoded JSON
 * and tolerates missing or oddly typed fields, as the portal is not strict.
 */

const isObject = (v) => v !== null && typeof v === 'object' && !Array.isArray(v);

/** A JSON scalar as text, or null for objects, arrays and null. */
function text(v) {
  if (typeof v === 'string') return v;
  if (typeof v === 'number' || typeof v === 'boolean') return String(v);
  return null;
}

/** A cell count; the portal sends numbers, occasionally as strings. */
function count(v) {
  if (typeof v === 'number') return Number.isInteger(v) ? v : null;
  const n = Number.parseInt(text(v)?.trim() ?? '', 10);
  return Number.isNaN(n) ? null : n;
}

/**
 * The list payload of a response. The token API returns it bare (`/task`) or
 * wrapped under a named key (`/schedule` → `{"schedule": [...]}`); `data`
 * wrappers are accepted too, one level deep.
 */
export function arrayUnder(json, key) {
  if (Array.isArray(json)) return json;
  if (isObject(json)) {
    const inner = json[key] ?? json.data;
    return inner === undefined ? [] : arrayUnder(inner, key);
  }
  return [];
}

const TokenKeys = ['token', 'access_token', 'accessToken', 'plainTextToken'];
const TokenContainers = ['data', 'authorisation', 'authorization', 'user'];

/**
 * Finds the bearer token in the body of POST /api/{lang}/login, under the
 * usual Sanctum/JWT field names, at the top level or one level down inside a
 * `data`/`authorisation` wrapper.
 */
export function findToken(json) {
  if (!isObject(json)) return null;
  for (const key of TokenKeys) {
    const value = json[key];
    if (typeof value === 'string' && value.trim()) return value;
  }
  for (const key of TokenContainers) {
    const token = findToken(json[key]);
    if (token) return token;
  }
  return null;
}

/**
 * GET /api/{lang}/schedule returns a weekly grid as rows. Row 0 is the header:
 * key "0" is the corner label (a plain string), keys "1".."5" are the weekday
 * headers as {id, title}. Every following row is a lesson period: key "0" is
 * the period {id, title} ("1֊ին ժամ"), keys "1".."5" are the subject
 * {id, title} for Mon..Fri, or absent when there is no lesson in that slot.
 *
 * Returns {cornerLabel, days: [{key, title}], rows: [{period, cells: {dayKey: title|null}}]}.
 */
export function toScheduleGrid(rows) {
  if (!Array.isArray(rows) || rows.length === 0) return { cornerLabel: '', days: [], rows: [] };
  const header = isObject(rows[0]) ? rows[0] : {};
  const cornerLabel = text(header['0']) ?? '';
  const days = Object.keys(header)
    .filter((key) => key !== '0')
    .sort((a, b) => (Number(a) || Infinity) - (Number(b) || Infinity))
    .map((key) => ({ key, title: cellTitle(header[key]) }))
    .filter((d) => d.title !== null);
  const parsed = rows.slice(1).flatMap((row) => {
    if (!isObject(row)) return [];
    const period = cellTitle(row['0']);
    if (period === null) return [];
    const cells = Object.fromEntries(days.map((d) => [d.key, cellTitle(row[d.key])]));
    return [{ period, cells }];
  });
  return { cornerLabel, days, rows: parsed };
}

function cellTitle(v) {
  return isObject(v) ? text(v.title) : null;
}

/**
 * Homework items of GET /api/{lang}/task: `title` is the subject name
 * ("Մաթեմատիկա VI"), `description` an HTML fragment, `date` "yyyy-MM-dd".
 */
export function toTasks(items) {
  return items.flatMap((item) => {
    if (!isObject(item) || item.id === undefined) return [];
    return [{
      id: text(item.id),
      title: text(item.title) ?? '',
      description: text(item.description) ?? '',
      date: text(item.date) ?? '',
    }];
  });
}

/**
 * Filter choices: GET /api/{lang}/filter/semester and /filter/month, both
 * `[{"id": "4", "title": "Առաջին կիսամյակ", "preSelected": false}, ...]`.
 * Months come in school-year order with the current one preselected; a month
 * id is the calendar month number. The whole school year is a semester of its
 * own ("Տարեկան").
 */
export function toFilterOptions(items) {
  return items.flatMap((item) => {
    if (!isObject(item)) return [];
    const id = text(item.id);
    if (id === null) return [];
    return [{ id, title: text(item.title) ?? '', preSelected: item.preSelected === true }];
  });
}

/**
 * Reads GET /api/{lang}/absent?semesterId=…:
 * `{"studentName": "…", "absentInfo": {"52": {"subjectId": 52, "subjectTitle": "Մայրենի VI", "absentCount": 6}, …,
 * "total": {"subjectId": "total", "subjectTitle": "ընդհանուր", "absentCount": 14}}}`.
 * A semester without absences comes back as `[]`. Subjects with the most absences come first.
 */
export function toAbsenceReport(json) {
  const info = isObject(json) && isObject(json.absentInfo) ? json.absentInfo : null;
  if (!info) return { total: 0, subjects: [] };
  const subjects = Object.entries(info)
    .filter(([key, value]) => key !== 'total' && isObject(value))
    .map(([, value]) => ({ subject: text(value.subjectTitle) ?? '', count: count(value.absentCount) ?? 0 }))
    .filter((s) => s.count > 0)
    .sort((a, b) => b.count - a.count);
  const total = (isObject(info.total) ? count(info.total.absentCount) : null)
    ?? subjects.reduce((sum, s) => sum + s.count, 0);
  return { total, subjects };
}

/** The student's full name in an absences response (see [toAbsenceReport]), or null. */
export function toStudentName(json) {
  const name = isObject(json) ? text(json.studentName)?.trim() : null;
  return name || null;
}

export const ABSENT = 'Բ';

const DateKey = /^(\d{1,2})\/(\d{1,2})$/;

/**
 * Reads GET /api/{lang}/journal/data/read?monthId=…, one row per subject keyed
 * by subject id: `{"29": {"subjects": "Մայրենի IV", "11/10": "Բ", "11/14": "7 թեմատիկ"}, …}`.
 * Date keys are "MM/DD" without a year. A month without entries comes back as `[]`.
 *
 * A mark is "Բ" for an absence, or a grade followed by its kind: "7 թեմատիկ",
 * "5 ընթացիկ", "8 բանավոր". Subjects are sorted by title and their marks by day.
 */
export function toJournal(json) {
  if (!isObject(json)) return [];
  return Object.values(json)
    .flatMap((row) => {
      if (!isObject(row)) return [];
      const marks = Object.entries(row).flatMap(([key, value]) => {
        const match = DateKey.exec(key.trim());
        const mark = text(value)?.trim();
        if (!match || !mark) return [];
        const month = Number(match[1]);
        const day = Number(match[2]);
        if (month < 1 || month > 12 || day < 1 || day > 31) return [];
        const space = mark.indexOf(' ');
        return [{
          month,
          day,
          mark,
          isAbsence: mark === ABSENT,
          grade: space < 0 ? mark : mark.slice(0, space),
          kind: space < 0 ? null : mark.slice(space + 1).trim() || null,
        }];
      }).sort((a, b) => a.month * 100 + a.day - (b.month * 100 + b.day));
      return marks.length ? [{ subject: text(row.subjects)?.trim() ?? '', marks }] : [];
    })
    .sort((a, b) => (a.subject < b.subject ? -1 : a.subject > b.subject ? 1 : 0));
}

/**
 * Items of GET /api/{lang}/notification. `subTitle` is "author, yyyy-MM-dd" and
 * `description` an HTML fragment. Every recipient gets their own copy with its
 * own id, so a class-wide notice arrives once per child.
 */
export function toNotifications(items) {
  return items.flatMap((item) => {
    if (!isObject(item)) return [];
    return [{
      id: Number(item.id) || 0,
      title: text(item.title) ?? '',
      subTitle: text(item.subTitle) ?? '',
      description: text(item.description) ?? '',
    }];
  });
}

const IsoDate = /^\d{4}-\d{2}-\d{2}$/;

function notificationDate(item) {
  const tail = item.subTitle.slice(item.subTitle.lastIndexOf(',') + 1).trim();
  return IsoDate.test(tail) ? tail : null;
}

/** The author part of `subTitle`: everything before the trailing date, if there is one. */
function notificationAuthor(item) {
  if (notificationDate(item) === null) return item.subTitle.trim();
  return item.subTitle.slice(0, item.subTitle.lastIndexOf(',')).trim();
}

function plainText(s) {
  return s.replace(/<[^>]*>/g, ' ').replaceAll('&nbsp;', ' ').replaceAll('​', '').replace(/\s+/g, ' ').trim();
}

/**
 * SHA-256 of title, subtitle and text with markup and spacing normalized, so
 * copies that differ only in HTML formatting still match. The subtitle carries
 * the date, which keeps the same text sent on different days apart.
 */
async function contentKey(item) {
  const content = [item.title, item.subTitle, item.description].map(plainText).join('\n');
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(content));
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('');
}

/**
 * Every child's notifications in one list, newest first. [perChild] is
 * `[[childId, items], ...]` in the parent's child order. Copies of one notice
 * sit together, in that order; a child's duplicate copies are dropped.
 *
 * Each result: {key, contentKey, childId, title, author, date, html}. `key` is
 * unique in the list; `contentKey` is equal for copies sent to different children.
 */
export async function combineNotifications(perChild) {
  const seen = new Set();
  const copies = [];
  for (const [order, [childId, items]] of perChild.entries()) {
    for (const item of items) {
      const content = await contentKey(item);
      if (seen.has(`${childId}\n${content}`)) continue;
      seen.add(`${childId}\n${content}`);
      copies.push({ order, childId, item, content, date: notificationDate(item) });
    }
  }
  const newestId = new Map();
  for (const c of copies) newestId.set(c.content, Math.max(newestId.get(c.content) ?? -Infinity, c.item.id));
  copies.sort((a, b) =>
    // Undated items go last.
    (b.date ?? '').localeCompare(a.date ?? '')
    || newestId.get(b.content) - newestId.get(a.content)
    || a.order - b.order);
  return copies.map((c) => ({
    key: `${c.content}-${c.childId}`,
    contentKey: c.content,
    childId: c.childId,
    title: c.item.title.trim(),
    author: notificationAuthor(c.item),
    date: c.date,
    html: c.item.description,
  }));
}
