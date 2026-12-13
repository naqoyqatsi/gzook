import { clock, day, iso, month, weekdayIndex, year } from './dates.js';

const HyMonthGenitive = [
  'հունվարի', 'փետրվարի', 'մարտի', 'ապրիլի', 'մայիսի', 'հունիսի',
  'հուլիսի', 'օգոստոսի', 'սեպտեմբերի', 'հոկտեմբերի', 'նոյեմբերի', 'դեկտեմբերի',
];

/** The standard Armenian three-letter month abbreviations. */
const HyMonthShort = ['հնվ', 'փտվ', 'մրտ', 'ապր', 'մյս', 'հնս', 'հլս', 'օգս', 'սեպ', 'հոկ', 'նոյ', 'դեկ'];

/** Copy that only the parent app shows. */
const parentCopy = {
  appName: 'Ohanyan - Parent',
  aboutNote: 'Այս հավելվածը բաց կոդով է՝ ստեղծված ծնողի կողմից ծնողների համար։ Հաջողություն ձեզ և ձեր երեխաներին։',
};

/** Copy that only the student app shows. */
const studentCopy = {
  appName: 'Ohanyan - Student',
  aboutNote: 'Այս հավելվածը բաց կոդով է՝ ստեղծված ծնողի կողմից աշակերտների համար։ Հաջողություն ուսման մեջ։',
  signIn: 'Մուտք',
  signInHint: 'Մուտքագրեք այն օգտանունը և գաղտնաբառը, որոնցով մտնում եք դպրոցի կայք։ Դրանք պահվում են միայն այս սարքում՝ գաղտնագրված։',
  signOut: 'Դուրս գալ',
  signOutTitle: 'Դուրս գա՞լ',
  signOutBody: 'Մուտքի տվյալները և պահված տվյալները կջնջվեն այս սարքից։',
  unreadNotifications: (count) => `Ծանուցումներ, ${count} չկարդացված`,
};

/** All UI copy, in Armenian. config.js names the app, which picks its own copy. */
export const s = {
  school: 'Օհանյան կրթահամալիր',
  addChild: 'Ավելացնել աշակերտ',
  noChildrenTitle: 'Դեռ աշակերտ չկա',
  noChildrenBody: 'Ավելացրեք աշակերտին՝ դպրոցի կայքի նրա օգտանունով և գաղտնաբառով։',

  newChild: 'Նոր աշակերտ',
  newChildHint: 'Մուտքագրեք այն տվյալները, որոնցով աշակերտը մտնում է դպրոցի կայք։ Նրա անունը կվերցվի կայքից։ Տվյալները պահվում են միայն այս սարքում՝ գաղտնագրված։',
  userName: 'Օգտանուն',
  password: 'Գաղտնաբառ',
  showPassword: 'Ցույց տալ գաղտնաբառը',
  hidePassword: 'Թաքցնել գաղտնաբառը',
  add: 'Ավելացնել',
  editChild: 'Խմբագրել աշակերտին',
  save: 'Պահպանել',

  back: 'Հետ',
  more: 'Այլ գործողություններ',
  menu: 'Ընտրացանկ',
  schedule: 'Դասացուցակ',
  homework: 'Տնային',
  absences: 'Բացականեր',
  journal: 'Մատյան',
  edit: 'Խմբագրել',
  remove: 'Հեռացնել',
  removeTitle: 'Հեռացնե՞լ աշակերտին',
  removeBody: (name) => `«${name}» — մուտքի տվյալները կջնջվեն այս սարքից։`,
  cancel: 'Չեղարկել',

  today: 'Այսօր',
  pickDate: 'Ընտրել ամսաթիվ',
  prevWeek: 'Նախորդ շաբաթ',
  nextWeek: 'Հաջորդ շաբաթ',
  freePeriod: 'Ազատ ժամ',
  noLessons: 'Այս օրը դասեր չկան',
  emptySchedule: 'Դասացուցակը դատարկ է',
  noHomework: 'Այս օրվա համար տնային աշխատանք չկա',
  share: 'Կիսվել',
  shareSchedule: 'Կիսվել դասացուցակով',
  copied: 'Պատճենվեց',

  noAbsences: 'Բացականեր չկան',
  absencesTotal: 'Բաց թողնված դասեր',
  semester: (title) => ({
    'Առաջին կիսամյակ': 'Ա կիսամյակ',
    'Երկրորդ կիսամյակ': 'Բ կիսամյակ',
  })[title.trim()] ?? title,

  noJournal: 'Այս ամսում գրառումներ չկան',
  absentMark: 'Բ — բացակա',
  month: (id, title) => {
    const n = Number(id);
    if (!(Number.isInteger(n) && n >= 1 && n <= 12)) return title;
    const short = HyMonthShort[n - 1];
    return short[0].toUpperCase() + short.slice(1);
  },

  notifications: 'Ծանուցումներ',
  noNotifications: 'Դեռ ծանուցումներ չկան',
  showAll: (count) => `Ցույց տալ բոլորը (${count})`,

  offlineSince(at, todayIso) {
    const d = iso(at);
    const dayText = d === todayIso ? 'այսօր' : this.dayMonth(d, todayIso);
    return `Անցանց · թարմացվել է ${dayText}, ${clock(at)}`;
  },

  settings: 'Կարգավորումներ',
  theme: 'Թեմա',
  mainScreen: 'Գլխավոր էկրան',
  childrenList: 'Աշակերտների ցուցակ',
  themeSystem: 'Համակարգային',
  themeLight: 'Լուսավոր',
  themeDark: 'Մութ',
  themeSolarized: 'Solarized',

  about: 'Հավելվածի մասին',
  version: 'Տարբերակ',
  server: 'Սերվեր',
  storage: 'Տվյալների պահպանում',
  storagePersistent: 'Մշտական',
  storageBestEffort: 'Դիտարկիչը կարող է ջնջել',
  sourceCode: 'Ելակետային կոդը GitHub-ում',

  retry: 'Կրկնել',
  fillAll: 'Լրացրեք բոլոր դաշտերը',
  wrongCredentials: 'Սխալ օգտանուն կամ գաղտնաբառ',
  duplicate: 'Այս աշակերտն արդեն ավելացված է',
  noNetwork: 'Կապ չկա։ Ստուգեք ինտերնետը և փորձեք կրկին։',
  noToken: 'Սերվերը մուտքի բանալի չվերադարձրեց',
  unknownError: 'Ինչ-որ բան սխալ ստացվեց',
  serverError: (code) => `Սերվերի սխալ (${code})`,
  httpError: (code) => `Սխալ (${code})`,

  weekdayFull: ['Երկուշաբթի', 'Երեքշաբթի', 'Չորեքշաբթի', 'Հինգշաբթի', 'Ուրբաթ', 'Շաբաթ', 'Կիրակի'],
  weekdayShort: ['Երկ', 'Երք', 'Չրք', 'Հնգ', 'Ուրբ', 'Շբթ', 'Կիր'],

  dayMonth(d, todayIso) {
    const base = `${day(d)} ${HyMonthGenitive[month(d) - 1]}`;
    return year(d) === year(todayIso) ? base : `${base} ${year(d)}`;
  },
  dayMonthShort(d, todayIso) {
    const base = `${day(d)} ${HyMonthShort[month(d) - 1]}`;
    return year(d) === year(todayIso) ? base : `${base} ${year(d)}`;
  },
};

Object.assign(s, globalThis.APP?.kind === 'student' ? studentCopy : parentCopy);

s.weekday = (d) => s.weekdayFull[weekdayIndex(d)];

s.message = (error) => {
  switch (error.type) {
    case 'wrongCredentials': return s.wrongCredentials;
    case 'fillAll': return s.fillAll;
    case 'duplicate': return s.duplicate;
    case 'noNetwork': return s.noNetwork;
    case 'noToken': return s.noToken;
    case 'server': return s.serverError(error.code);
    case 'http': return s.httpError(error.code);
    default: return s.unknownError;
  }
};
