import { ctx } from '../context.js';
import { ChildModel } from '../viewmodels.js';
import { subject } from '../subjects.js';
import {
  addDays, clock, day as dayOf, minuteOfDay, mondayOf, schoolYearDate, today, weekdayIndex,
} from '../dates.js';
import {
  chip, dayCell, errorBox, h, htmlToPlainText, iconButton, loadingBox, messageBox,
  offlineBanner, panel, refreshArea, richText, segmentedTabs, shareText,
} from '../ui.js';

const offline = (state) => (state.offlineSince !== null
  ? offlineBanner(ctx.s.offlineSince(new Date(state.offlineSince), today()))
  : null);

/** Loading, error or the content [render] makes of the data, after an offline banner if it is a cached copy. */
function stateItems(state, onRetry, render) {
  const { s } = ctx;
  if (state.kind === 'loading') return [loadingBox()];
  if (state.kind === 'error') return [errorBox(s.message(state.error), s.retry, onRetry)];
  return [offline(state), render(state.data)];
}

/**
 * One account's four tabs. [header] gives the top bar for the account:
 * {onBack, title, titleClass, actions}; without onBack there is no back button.
 */
export function childScreen(childId, header) {
  const vm = new ChildModel(childId);
  // The schedule marks the lesson in progress, so the screen redraws on each minute boundary.
  let ticker = 0;
  const tick = () => {
    ticker = setTimeout(() => {
      ctx.refresh();
      tick();
    }, 60_000 - (Date.now() % 60_000));
  };
  tick();

  return {
    dispose() {
      clearTimeout(ticker);
      vm.dispose();
    },

    render() {
      const { s } = ctx;
      const child = vm.child;
      if (!child) return h('div', { class: 'screen' });
      const { onBack, title, titleClass, actions } = header(child);
      const tabs = [scheduleTab, homeworkTab, journalTab, absencesTab];
      return h('div', { class: 'screen' },
        h('header', { class: 'top-bar' },
          onBack ? iconButton('back', s.back, onBack) : null,
          h('div', { class: ['top-bar-title', titleClass, !onBack && 'no-back'] }, title),
          actions),
        h('div', { class: 'tabs-wrap' },
          segmentedTabs([s.schedule, s.homework, s.journal, s.absences], vm.tab, (i) => {
            vm.tab = i;
            ctx.refresh();
          })),
        tabs[vm.tab](vm));
    },

    afterRender(root) {
      if (vm.tab === 2) scrollToSelectedChip(root, vm, 'journalMonths', 'monthId');
      if (vm.tab === 3) scrollToSelectedChip(root, vm, 'semesters', 'semesterId');
    },
  };
}

/**
 * The filter lists run in school-year order (August to June), so the chosen
 * option may start off screen; it is brought into view, with its neighbour
 * before it, whenever the list or the choice changes.
 */
function scrollToSelectedChip(root, vm, listName, idName) {
  const sig = `${vm[listName].map((o) => o.id).join()}|${vm[idName]}`;
  const key = `scrolled-${listName}`;
  if (vm[key] === sig) return;
  vm[key] = sig;
  const row = root.querySelector('.chip-row');
  const index = vm[listName].findIndex((o) => o.id === vm[idName]);
  if (!row || index <= 0) return;
  const target = row.children[index - 1];
  row.scrollTo({ left: target.offsetLeft - row.offsetLeft - 16, behavior: 'smooth' });
}

// --- Schedule ---

const FIRST_BELL = 9 * 60;
const LESSON_MINUTES = 40;
const BREAK_MINUTES = 5;

/** Bell times: the first lesson starts at 9:00, lessons last 40 minutes with 5-minute breaks. */
function bells(number) {
  const start = FIRST_BELL + (number - 1) * (LESSON_MINUTES + BREAK_MINUTES);
  return { start, end: start + LESSON_MINUTES };
}

function hhmm(minutes) {
  const d = new Date(2000, 0, 1, Math.floor(minutes / 60), minutes % 60);
  return clock(d);
}

const times = (number) => {
  const { start, end } = bells(number);
  return `${hhmm(start)}–${hhmm(end)}`;
};

/** Lessons of one weekday column; free periods after the last lesson are dropped. */
function lessonsFor(grid, dayKey) {
  const lessons = grid.rows.map((row, index) => ({
    number: Number(/\d+/.exec(row.period)?.[0]) || index + 1,
    subject: row.cells[dayKey] ?? null,
  }));
  while (lessons.length && lessons.at(-1).subject === null) lessons.pop();
  return lessons;
}

/** Plain-text list of one day's lessons for messengers: a "child — weekday" header, then numbered lessons with bell times. */
function scheduleText(childName, weekday, lessons) {
  const { s } = ctx;
  const lines = lessons.map((l) => `${l.number}. ${times(l.number)}  ${l.subject ? subject(l.subject) : s.freePeriod}`);
  return `${childName || s.schedule} — ${weekday}\n\n${lines.join('\n')}`;
}

function scheduleTab(vm) {
  const { s } = ctx;
  const { state } = vm.schedule;
  const now = new Date();
  const todayNumber = weekdayIndex(vm.today) + 1;
  const grid = state.kind === 'ok' ? state.data : null;
  const dayKey = grid?.days[vm.scheduleDay - 1]?.key;
  const lessons = grid && dayKey ? lessonsFor(grid, dayKey) : [];
  const isToday = vm.scheduleDay === todayNumber;
  const minute = minuteOfDay(now);

  const header = grid && grid.days.length ? h('div', { class: 'day-strip schedule-days' },
    grid.days.map((d, index) => dayCell({
      label: s.weekdayShort[index] ?? d.title.slice(0, 3),
      selected: index + 1 === vm.scheduleDay,
      isToday: index + 1 === todayNumber,
      onClick: () => vm.selectScheduleDay(index + 1),
    })),
    iconButton('share', s.shareSchedule, () => {
      const weekday = s.weekdayFull[vm.scheduleDay - 1] ?? '';
      shareText(scheduleText(vm.child?.fullName ?? '', weekday, lessons), s.copied);
    }, { disabled: lessons.length === 0 })) : null;

  return [header, refreshArea({ key: 'child-schedule', refreshing: vm.schedule.refreshing, onRefresh: () => vm.loadSchedule(true) },
    h('div', { class: 'list tight' }, stateItems(state, () => vm.loadSchedule(), (data) => {
      if (lessons.length === 0) return messageBox('calendar', data.rows.length === 0 ? s.emptySchedule : s.noLessons);
      return lessons.map((lesson) => {
        const { start, end } = bells(lesson.number);
        return lessonRow(lesson, isToday && minute >= start && minute < end);
      });
    })))];
}

/** A lesson; a free period is drawn without a card unless it is the one in progress. */
function lessonRow(lesson, current) {
  const { s } = ctx;
  const free = lesson.subject === null;
  const content = [
    h('span', { class: 'lesson-number' }, lesson.number),
    h('span', { class: 'lesson-subject' }, free ? s.freePeriod : subject(lesson.subject)),
    h('span', { class: 'lesson-times' }, times(lesson.number)),
  ];
  if (free && !current) return h('div', { class: 'lesson free' }, content);
  return panel({ highlighted: current, class: ['lesson', free && 'free', current && 'current'], 'aria-current': current ? 'time' : null }, content);
}

// --- Homework ---

const BlankLines = /\n\s*\n+/g;

/** Plain-text digest of one day's homework for messengers: a "child — weekday, date" header, then each subject with its description. */
function homeworkText(childName, date, today, tasks) {
  const { s } = ctx;
  const parts = [`${childName || s.homework} — ${s.weekday(date)}, ${s.dayMonth(date, today)}`];
  for (const task of tasks) {
    const description = htmlToPlainText(task.description).replace(BlankLines, '\n').split('\n').map((l) => l.trim()).join('\n').trim();
    parts.push(description ? `${subject(task.title)}\n${description}` : subject(task.title));
  }
  return parts.join('\n\n');
}

function homeworkTab(vm) {
  const { s } = ctx;
  const { state } = vm.homework;
  const tasks = state.kind === 'ok' ? state.data : [];
  const date = vm.date;
  const today = vm.today;

  const picker = h('input', {
    type: 'date',
    class: 'date-input',
    value: date,
    tabindex: '-1',
    'aria-hidden': 'true',
    onchange: (e) => {
      if (e.target.value) vm.selectDate(e.target.value);
    },
  });
  const openPicker = () => {
    try {
      picker.showPicker();
    } catch {
      picker.focus();
      picker.click();
    }
  };

  const monday = mondayOf(date);
  return [
    h('div', { class: 'date-header' },
      h('button', { type: 'button', class: 'date-title', onclick: openPicker },
        h('span', { class: 'date-weekday' }, date === today ? `${s.weekday(date)} · ${s.today}` : s.weekday(date)),
        h('span', { class: 'date-day' }, s.dayMonth(date, today))),
      picker,
      date !== today ? h('button', { type: 'button', class: 'btn text', onclick: () => vm.selectDate(today) }, s.today) : null,
      iconButton('calendar', s.pickDate, openPicker),
      iconButton('share', s.share, () => shareText(homeworkText(vm.child?.fullName ?? '', date, today, tasks), s.copied),
        { disabled: tasks.length === 0 })),
    h('div', { class: 'day-strip week' },
      iconButton('chevronLeft', s.prevWeek, () => vm.selectDate(addDays(date, -7))),
      h('div', { class: 'week-days' },
        s.weekdayShort.map((label, offset) => {
          const d = addDays(monday, offset);
          return dayCell({ label, number: dayOf(d), selected: d === date, isToday: d === today, onClick: () => vm.selectDate(d) });
        })),
      iconButton('chevronRight', s.nextWeek, () => vm.selectDate(addDays(date, 7)))),
    refreshArea({ key: 'child-homework', refreshing: vm.homework.refreshing, onRefresh: () => vm.loadHomework(true) },
      h('div', { class: 'list' }, stateItems(state, () => vm.loadHomework(true), (data) => (data.length === 0
        ? messageBox('checkCircle', s.noHomework)
        : data.map((task) => panel({ class: 'homework' },
          h('h3', null, subject(task.title)),
          task.description.trim() ? richText(task.description) : null)))))),
  ];
}

// --- Journal ---

function journalTab(vm) {
  const { s } = ctx;
  const { state } = vm.journal;
  return [
    vm.journalMonths.length ? h('div', { class: 'chip-row', dataset: { scrollKey: 'journal-months' } },
      vm.journalMonths.map((m) => chip(s.month(m.id, m.title), m.id === vm.monthId, () => vm.selectMonth(m.id)))) : null,
    refreshArea({ key: 'child-journal', refreshing: vm.journal.refreshing, onRefresh: () => vm.loadJournal(true) },
      h('div', { class: 'list tight' }, stateItems(state, () => vm.loadJournal(), (rows) => {
        if (rows.length === 0) return messageBox('calendar', s.noJournal);
        return [
          rows.map((row) => panel({ class: 'journal-subject' },
            h('h3', null, subject(row.subject)),
            h('div', { class: 'marks' }, row.marks.map((mark) => markCell(mark, vm.today))))),
          rows.some((row) => row.marks.some((m) => m.isAbsence)) ? h('p', { class: 'legend' }, s.absentMark) : null,
        ];
      }))),
  ];
}

/** Weekday and day of month over the mark: absences in the error colour, grades in the accent with their kind beside them. */
function markCell(mark, today) {
  const { s } = ctx;
  const date = schoolYearDate(mark.month, mark.day, today);
  return h('div', { class: ['mark', mark.isAbsence && 'absence'] },
    h('span', { class: 'mark-day' }, `${s.weekdayShort[weekdayIndex(date)]} ${mark.day}`),
    h('span', { class: 'mark-value' },
      h('span', { class: 'mark-grade' }, mark.isAbsence ? mark.mark : mark.grade),
      mark.kind ? h('span', { class: 'mark-kind' }, mark.kind) : null));
}

// --- Absences ---

function absencesTab(vm) {
  const { s } = ctx;
  const { state } = vm.absences;
  return [
    vm.semesters.length ? h('div', { class: 'chip-row', dataset: { scrollKey: 'semesters' } },
      vm.semesters.map((m) => chip(s.semester(m.title), m.id === vm.semesterId, () => vm.selectSemester(m.id)))) : null,
    refreshArea({ key: 'child-absences', refreshing: vm.absences.refreshing, onRefresh: () => vm.loadAbsences(true) },
      h('div', { class: 'list tight' }, stateItems(state, () => vm.loadAbsences(), (report) => {
        if (report.total <= 0 && report.subjects.length === 0) return messageBox('checkCircle', s.noAbsences);
        return [
          panel({ highlighted: true, class: 'absence-total' },
            h('span', null, s.absencesTotal), h('strong', null, report.total)),
          report.subjects.map((a) => panel({ class: 'absence-row' },
            h('span', null, subject(a.subject)), h('span', { class: 'count' }, a.count))),
        ];
      }))),
  ];
}
