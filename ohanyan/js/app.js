import { ctx } from './context.js';
import { children, notificationReads, settings } from './storage.js';
import { notificationsModel } from './viewmodels.js';
import { removeChild } from './repository.js';
import {
  avatar, closeMenu, confirmDialog, h, icon, iconButton, showMenu,
} from './ui.js';
import { childrenScreen } from './screens/children.js';
import { notificationsScreen } from './screens/notifications.js';
import { addChildScreen } from './screens/add.js';
import { childScreen } from './screens/child.js';
import { signInScreen } from './screens/signin.js';
import { settingsScreen } from './screens/settings.js';
import { aboutScreen } from './screens/about.js';

const isStudent = self.APP.kind === 'student';

/**
 * Parent routes: "#/" children list, "#/notifications", "#/settings", "#/about",
 * "#/add", "#/edit/<id>", "#/child/<id>". Each history entry records its
 * depth, so Back knows whether an earlier screen of the app is there to return to.
 */
function parentRoute(path) {
  const [, name = '', id = null] = path.split('/');
  switch (name) {
    case 'notifications': return () => notificationsScreen();
    case 'settings': return () => settingsScreen({ startScreen: true });
    case 'about': return () => aboutScreen();
    case 'add': return () => addChildScreen();
    case 'edit': return children.find(id) ? () => addChildScreen(id) : null;
    case 'child': return children.find(id) ? () => childScreen(id, parentHeader) : null;
    case '': return () => childrenScreen();
    default: return null;
  }
}

/** The child's name and avatar, with a menu to edit or remove the child. */
function parentHeader(child) {
  const { s } = ctx;
  const confirmRemove = async () => {
    const confirmed = await confirmDialog({
      title: s.removeTitle,
      body: s.removeBody(child.fullName),
      confirmLabel: s.remove,
      cancelLabel: s.cancel,
      danger: true,
    });
    if (!confirmed) return;
    await removeChild(child.id);
    ctx.back();
  };
  return {
    onBack: ctx.back,
    title: [avatar(child.fullName, true), h('span', null, child.fullName)],
    titleClass: 'with-avatar',
    actions: iconButton('more', s.more, (e) => showMenu(e.currentTarget, [
      { label: s.edit, icon: 'edit', onSelect: () => ctx.navigate(`/edit/${child.id}`) },
      { label: s.remove, icon: 'delete', onSelect: confirmRemove },
    ])),
  };
}

/**
 * Student routes: "#/" sign-in, or the student's tabs once signed in;
 * "#/notifications", "#/settings", "#/about" only while signed in.
 */
function studentRoute(path) {
  const [, name = ''] = path.split('/');
  const account = children.list[0];
  if (!account) return name === '' ? () => signInScreen() : null;
  switch (name) {
    case 'notifications': return () => notificationsScreen();
    case 'settings': return () => settingsScreen();
    case 'about': return () => aboutScreen();
    case '': return () => childScreen(account.id, studentHeader);
    default: return null;
  }
}

/** The school's name, a bell with the unread count, and a menu with sign-out. */
function studentHeader(account) {
  const { s } = ctx;
  const state = notificationsModel.state;
  const unread = state.kind === 'ok' ? state.data.filter((n) => !notificationReads.has(n)).length : 0;
  const bellLabel = unread ? s.unreadNotifications(unread) : s.notifications;
  const signOut = async () => {
    const confirmed = await confirmDialog({
      title: s.signOutTitle,
      body: s.signOutBody,
      confirmLabel: s.signOut,
      cancelLabel: s.cancel,
      danger: true,
    });
    if (!confirmed) return;
    await removeChild(account.id);
    notificationReads.clear();
    ctx.home();
  };
  return {
    onBack: null,
    title: s.school,
    actions: [
      h('button', {
        type: 'button', class: 'icon-btn with-badge', 'aria-label': bellLabel, title: bellLabel, onclick: () => ctx.navigate('/notifications'),
      }, icon('bell'), unread ? h('span', { class: 'badge', 'aria-hidden': 'true' }, unread > 99 ? '99+' : unread) : null),
      iconButton('more', s.more, (e) => showMenu(e.currentTarget, [
        { label: s.settings, icon: 'settings', onSelect: () => ctx.navigate('/settings') },
        { label: s.about, icon: 'info', onSelect: () => ctx.navigate('/about') },
        { label: s.signOut, icon: 'logout', onSelect: signOut },
      ])),
    ],
  };
}

const route = isStudent ? studentRoute : parentRoute;

const currentPath = () => location.hash.replace(/^#/, '') || '/';
const depth = () => history.state?.depth ?? 0;

const root = document.getElementById('app');
let screen = null;
let screenPath = null;
let pending = 0;
/** Scroll offsets by scroll key and path, so returning to a screen finds its place. */
const scrolls = new Map();

ctx.navigate = (path) => {
  history.pushState({ depth: depth() + 1 }, '', `#${path}`);
  show();
};

ctx.back = () => {
  if (depth() > 0) history.back();
  else {
    history.replaceState({ depth: 0 }, '', '#/');
    show();
  }
};

ctx.home = () => {
  history.replaceState({ depth: 0 }, '', '#/');
  screenPath = null;
  show();
};

ctx.refresh = () => {
  if (!pending) pending = requestAnimationFrame(render);
};

function show() {
  closeMenu();
  const path = currentPath();
  const make = route(path);
  if (!make) {
    // A child that was removed, or an unknown address: back to the start screen.
    history.replaceState({ depth: 0 }, '', '#/');
    return show();
  }
  if (path !== screenPath) {
    saveScrolls();
    screen?.dispose?.();
    screen = make();
    screenPath = path;
    root.replaceChildren();
  }
  render();
}

function saveScrolls() {
  root.querySelectorAll('[data-scroll-key]').forEach((el) => {
    scrolls.set(`${screenPath} ${el.dataset.scrollKey}`, [el.scrollTop, el.scrollLeft]);
  });
}

function render() {
  cancelAnimationFrame(pending);
  pending = 0;
  applyTheme();
  if (!screen) return;
  if (screen.static && root.firstChild) return;
  saveScrolls();
  root.replaceChildren(screen.render());
  root.querySelectorAll('[data-scroll-key]').forEach((el) => {
    const saved = scrolls.get(`${screenPath} ${el.dataset.scrollKey}`);
    if (saved) [el.scrollTop, el.scrollLeft] = saved;
  });
  screen.afterRender?.(root);
}

const ThemeColors = { light: '#F6F6F3', dark: '#101214', solarized: '#FDF6E3' };
const darkQuery = matchMedia('(prefers-color-scheme: dark)');

function applyTheme() {
  const theme = settings.theme;
  const resolved = theme === 'system' ? (darkQuery.matches ? 'dark' : 'light') : theme;
  const html = document.documentElement;
  html.dataset.theme = resolved;
  html.style.colorScheme = resolved === 'dark' ? 'dark' : 'light';
  document.querySelector('meta[name=theme-color]').content = ThemeColors[resolved];
  document.title = ctx.s.appName;
}

async function start() {
  await children.load();
  addEventListener('popstate', show);
  darkQuery.addEventListener('change', ctx.refresh);
  addEventListener('resize', ctx.refresh);
  notificationsModel.start();

  // Only a fresh launch opens the chosen child, over the list so Back still reaches it.
  if (!history.state && !isStudent) {
    history.replaceState({ depth: 0 }, '', '#/');
    const startChild = settings.startChild;
    if (startChild && children.find(startChild)) history.pushState({ depth: 1 }, '', `#/child/${startChild}`);
  }
  if (!history.state) history.replaceState({ depth: 0 }, '', '#/');
  show();
}

if ('serviceWorker' in navigator) {
  navigator.serviceWorker.register('./sw.js').then((registration) => {
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'visible') registration.update().catch(() => {});
    });
  }).catch(() => {});
}

start();
