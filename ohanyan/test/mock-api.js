/*
 * Canned portal responses for trying the app without a school account.
 * Replaces fetch for the portal's host only; any username and password sign in.
 * In the console: `mockApi.offline = true` makes every call fail as with no network,
 * `mockApi.calls` lists the calls made.
 */

const pad = (n) => String(n).padStart(2, '0');
const now = new Date();
const today = `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
const monthDay = `${pad(now.getMonth() + 1)}/${pad(now.getDate())}`;

const lessons = [1, 2, 3, 4, 5, 6].map((n) => ({
  0: { id: n, title: `${n}֊ին ժամ` },
  1: { id: 7, title: 'Մաթեմատիկա VI' },
  2: n === 2 ? undefined : { id: 8, title: 'Մայրենի VI' },
  3: { id: 9, title: n % 2 ? 'Անգլերեն VI' : 'Շախմատ VI' },
  4: n === 6 ? undefined : { id: 10, title: 'Բնություն VI' },
  5: n < 5 ? { id: 11, title: 'Երգարվեստ VI' } : undefined,
}));

const responses = {
  login: { token: 'mock-token' },
  schedule: {
    schedule: [
      { 0: 'Ժամ', 1: { id: 1, title: 'Երկուշաբթի' }, 2: { id: 2, title: 'Երեքշաբթի' }, 3: { id: 3, title: 'Չորեքշաբթի' }, 4: { id: 4, title: 'Հինգշաբթի' }, 5: { id: 5, title: 'Ուրբաթ' } },
      ...lessons,
    ],
  },
  task: [
    {
      id: 1,
      title: 'Մաթեմատիկա VI',
      description: '<p>Էջ 45, վարժ. 3–5</p><p>Տես https://example.org/task</p><script>alert(1)</script><img src=x onerror=alert(2)>',
      date: today,
    },
    { id: 2, title: 'Մայրենի VI', description: '<p><b>Սովորել</b> բանաստեղծությունը</p><ul><li>առաջին տուն</li><li>երկրորդ տուն</li></ul>', date: today },
  ],
  notification: [
    { id: 4, title: 'Ծնողական ժողով', subTitle: 'Տնօրինություն, 2026-11-28', description: '<p>Ժողովը կլինի ուրբաթ, 18:00։</p>' },
    { id: 3, title: 'Էքսկուրսիա', subTitle: 'Դասղեկ, 2026-11-20', description: '<p>Հագուստը՝ սպորտային։</p><p><a href="javascript:alert(3)">հղում</a></p>' },
    { id: 2, title: 'Մրցույթ', subTitle: 'Դասղեկ, 2026-11-10', description: 'Մանրամասները՝ www.example.org' },
    { id: 1, title: 'Արձակուրդ', subTitle: 'Տնօրինություն, 2026-11-01', description: 'Աշնանային արձակուրդ' },
  ],
  'filter/semester': [
    { id: '4', title: 'Առաջին կիսամյակ', preSelected: true },
    { id: '5', title: 'Երկրորդ կիսամյակ', preSelected: false },
    { id: '6', title: 'Տարեկան', preSelected: false },
  ],
  absent: {
    studentName: 'Անի Պետրոսյան',
    absentInfo: {
      52: { subjectId: 52, subjectTitle: 'Մայրենի VI', absentCount: 6 },
      53: { subjectId: 53, subjectTitle: 'Շախմատ VI', absentCount: 2 },
      total: { subjectId: 'total', subjectTitle: 'ընդհանուր', absentCount: 8 },
    },
  },
  'filter/month': [8, 9, 10, 11, 12, 1, 2, 3, 4, 5, 6].map((m) => ({ id: String(m), title: 'x', preSelected: m === now.getMonth() + 1 })),
  'journal/data/read': {
    29: { subjects: 'Մայրենի VI', '11/10': 'Բ', '11/14': '7 թեմատիկ', [monthDay]: '9 ընթացիկ' },
    30: { subjects: 'Մաթեմատիկա VI', '11/12': '8 բանավոր', '11/20': '6 գործնական' },
  },
};

const realFetch = window.fetch.bind(window);

window.mockApi = { offline: false, calls: [] };

window.fetch = async (input, init) => {
  const url = new URL(input instanceof Request ? input.url : input, location.href);
  if (url.host !== 'ohanyan.schoolm.store') return realFetch(input, init);
  const path = url.pathname.replace(/^\/api\/am\//, '');
  window.mockApi.calls.push(`${path}${url.search}`);
  await new Promise((resolve) => { setTimeout(resolve, 400); });
  if (window.mockApi.offline) throw new TypeError('Failed to fetch');
  return new Response(JSON.stringify(responses[path] ?? []), { status: 200, headers: { 'Content-Type': 'application/json' } });
};
