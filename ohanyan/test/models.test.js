import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  arrayUnder, combineNotifications, findToken, toAbsenceReport, toFilterOptions, toJournal, toNotifications, toScheduleGrid, toStudentName, toTasks,
} from '../js/models.js';
import { addDays, mondayOf, schoolYearDate, weekdayIndex } from '../js/dates.js';
import { s } from '../js/strings.js';
import { subject } from '../js/subjects.js';

test('findToken looks at the top level and one wrapper down', () => {
  assert.equal(findToken({ token: 'a' }), 'a');
  assert.equal(findToken({ data: { access_token: 'b' } }), 'b');
  assert.equal(findToken({ authorisation: { plainTextToken: 'c' } }), 'c');
  assert.equal(findToken({ token: ' ' }), null);
  assert.equal(findToken({ message: 'Invalid credentials' }), null);
});

test('arrayUnder accepts bare, named and data-wrapped lists', () => {
  assert.deepEqual(arrayUnder([1], 'x'), [1]);
  assert.deepEqual(arrayUnder({ schedule: [2] }, 'schedule'), [2]);
  assert.deepEqual(arrayUnder({ data: [3] }, 'tasks'), [3]);
  assert.deepEqual(arrayUnder({ other: 1 }, 'tasks'), []);
});

test('toScheduleGrid reads the header row and lesson rows', () => {
  const grid = toScheduleGrid([
    { 0: 'Ժամ', 1: { id: 1, title: 'Երկուշաբթի' }, 2: { id: 2, title: 'Երեքշաբթի' } },
    { 0: { id: 1, title: '1֊ին ժամ' }, 1: { id: 7, title: 'Մաթեմատիկա VI' } },
    { 0: { id: 2, title: '2֊րդ ժամ' }, 2: { id: 8, title: 'Մայրենի VI' } },
    'junk',
  ]);
  assert.equal(grid.cornerLabel, 'Ժամ');
  assert.deepEqual(grid.days.map((d) => d.key), ['1', '2']);
  assert.equal(grid.rows.length, 2);
  assert.deepEqual(grid.rows[0].cells, { 1: 'Մաթեմատիկա VI', 2: null });
  assert.equal(grid.rows[1].period, '2֊րդ ժամ');
});

test('toTasks keeps items with an id', () => {
  const tasks = toTasks([{ id: 687432, title: 'Մաթեմատիկա VI', description: '<p>x</p>', date: '2026-12-01', href: 'task/687432' }, { title: 'no id' }]);
  assert.deepEqual(tasks, [{ id: '687432', title: 'Մաթեմատիկա VI', description: '<p>x</p>', date: '2026-12-01' }]);
});

test('toFilterOptions reads ids, titles and the preselected flag', () => {
  assert.deepEqual(toFilterOptions([{ id: '4', title: 'Առաջին կիսամյակ', preSelected: true }, { title: 'no id' }]),
    [{ id: '4', title: 'Առաջին կիսամյակ', preSelected: true }]);
});

test('toAbsenceReport sorts subjects and takes the total row', () => {
  const report = toAbsenceReport({
    studentName: 'x',
    absentInfo: {
      52: { subjectId: 52, subjectTitle: 'Մայրենի VI', absentCount: 6 },
      53: { subjectId: 53, subjectTitle: 'Շախմատ VI', absentCount: '8' },
      54: { subjectId: 54, subjectTitle: 'Երգարվեստ VI', absentCount: 0 },
      total: { subjectId: 'total', subjectTitle: 'ընդհանուր', absentCount: 14 },
    },
  });
  assert.equal(report.total, 14);
  assert.deepEqual(report.subjects.map((s) => s.count), [8, 6]);
  assert.deepEqual(toAbsenceReport([]), { total: 0, subjects: [] });
});

test('toStudentName reads the name of an absences response', () => {
  assert.equal(toStudentName({ studentName: ' Անի Պետրոսյան ', absentInfo: {} }), 'Անի Պետրոսյան');
  assert.equal(toStudentName({ studentName: ' ' }), null);
  assert.equal(toStudentName([]), null);
});

test('toJournal reads marks by date key, sorted', () => {
  const rows = toJournal({
    29: { subjects: 'Մայրենի IV', '11/14': '7 թեմատիկ', '11/10': 'Բ', other: 'x' },
    30: { subjects: 'Անգլերեն IV' },
  });
  assert.equal(rows.length, 1);
  assert.deepEqual(rows[0].marks.map((m) => [m.day, m.grade, m.kind, m.isAbsence]), [[10, 'Բ', null, true], [14, '7', 'թեմատիկ', false]]);
  assert.deepEqual(toJournal([]), []);
});

test('combineNotifications merges copies and orders newest first', async () => {
  const notice = { id: 10, title: 'Ժողով', subTitle: 'Տնօրեն, 2026-11-20', description: '<p>Վաղը</p>' };
  const sameAgain = { ...notice, id: 11, description: '<p> Վաղը </p>' };
  const newer = { id: 5, title: 'Նոր', subTitle: 'Ուսուցիչ, 2026-11-25', description: 'x' };
  const list = await combineNotifications([
    ['a', toNotifications([notice, notice])],
    ['b', toNotifications([sameAgain, newer])],
  ]);
  assert.deepEqual(list.map((n) => [n.title, n.childId]), [['Նոր', 'b'], ['Ժողով', 'a'], ['Ժողով', 'b']]);
  assert.equal(list[1].contentKey, list[2].contentKey);
  assert.notEqual(list[1].key, list[2].key);
  assert.equal(list[1].author, 'Տնօրեն');
  assert.equal(list[1].date, '2026-11-20');
});

test('dates: weekdays, weeks and school-year dates', () => {
  assert.equal(weekdayIndex('2026-12-02'), 2);
  assert.equal(mondayOf('2026-12-06'), '2026-11-30');
  assert.equal(addDays('2026-12-30', 7), '2027-01-06');
  assert.equal(schoolYearDate(11, 10, '2026-12-02'), '2026-11-10');
  assert.equal(schoolYearDate(2, 3, '2026-12-02'), '2027-02-03');
  assert.equal(schoolYearDate(9, 1, '2027-03-01'), '2026-09-01');
});

test('strings: dates, months and semesters', () => {
  assert.equal(s.dayMonth('2026-12-02', '2026-12-02'), '2 դեկտեմբերի');
  assert.equal(s.dayMonth('2025-12-02', '2026-12-02'), '2 դեկտեմբերի 2025');
  assert.equal(s.dayMonthShort('2026-11-28', '2026-12-02'), '28 նոյ');
  assert.equal(s.month('12', 'Դեկտեմբեր'), 'Դեկ');
  assert.equal(s.month('x', 'Ամբողջ տարի'), 'Ամբողջ տարի');
  assert.equal(s.semester('Առաջին կիսամյակ'), 'Ա կիսամյակ');
  assert.equal(s.message({ type: 'server', code: 503 }), 'Սերվերի սխալ (503)');
  assert.equal(s.weekday('2026-12-02'), 'Չորեքշաբթի');
});

test('subject titles have stray whitespace collapsed', () => {
  assert.equal(subject(' Մաթեմատիկա   VI '), 'Մաթեմատիկա VI');
});
