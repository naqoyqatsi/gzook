/**
 * Local calendar dates as "yyyy-MM-dd" strings, the format the portal uses.
 * Date objects are built at local midnight, so no time zone shift applies.
 */

const pad = (n) => String(n).padStart(2, '0');

export function iso(date) {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

export function today() {
  return iso(new Date());
}

export function fromIso(s) {
  const [y, m, d] = s.split('-').map(Number);
  return new Date(y, m - 1, d);
}

export function addDays(s, days) {
  const date = fromIso(s);
  date.setDate(date.getDate() + days);
  return iso(date);
}

/** 0 for Monday .. 6 for Sunday. */
export function weekdayIndex(s) {
  return (fromIso(s).getDay() + 6) % 7;
}

export function mondayOf(s) {
  return addDays(s, -weekdayIndex(s));
}

export const year = (s) => Number(s.slice(0, 4));
export const month = (s) => Number(s.slice(5, 7));
export const day = (s) => Number(s.slice(8, 10));

/** "yyyy-MM": the month a date falls in. */
export const yearMonth = (s) => s.slice(0, 7);

export function clock(date) {
  return `${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

/** Minutes since midnight. */
export function minuteOfDay(date) {
  return date.getHours() * 60 + date.getMinutes();
}

/**
 * The journal's dates carry no year. The school year starts in August, so
 * August to December belong to the year it starts and the rest to the next.
 */
export function schoolYearDate(monthNumber, dayNumber, todayIso) {
  const start = month(todayIso) >= 8 ? year(todayIso) : year(todayIso) - 1;
  const y = monthNumber >= 8 ? start : start + 1;
  return `${y}-${pad(monthNumber)}-${pad(dayNumber)}`;
}
