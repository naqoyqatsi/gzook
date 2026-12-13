import { ctx } from '../context.js';
import { children, notificationReads } from '../storage.js';
import { notificationsModel } from '../viewmodels.js';
import { today } from '../dates.js';
import {
  errorBox, h, htmlToPlainText, icon, loadingBox, messageBox, offlineBanner, panel, refreshArea, richText, shareText, topBar,
} from '../ui.js';

/** Keys of the cards the parent has opened; kept while the app runs. */
const expanded = new Set();

/**
 * The notification list's states: loading, error, offline banner, empty
 * message or cards, only the first [limit] of them.
 */
export function notificationItems(state, limit = Infinity) {
  const { s } = ctx;
  switch (state.kind) {
    case 'loading': return [loadingBox()];
    case 'error': return [errorBox(s.message(state.error), s.retry, () => notificationsModel.load())];
    default: return [
      state.offlineSince !== null ? offlineBanner(s.offlineSince(new Date(state.offlineSince), today())) : null,
      state.data.length === 0
        ? messageBox('bell', s.noNotifications)
        : state.data.slice(0, limit).map(notificationCard),
    ];
  }
}

/**
 * A notification. Collapsed: the title, after a dot while unread, then the
 * date and issuer. Tapping expands it to the child's name (when the account
 * has one), the full text and a share button; expanding counts as reading.
 */
function notificationCard(n) {
  const { s } = ctx;
  const open = expanded.has(n.key);
  const unread = !notificationReads.has(n);
  const date = n.date ? s.dayMonthShort(n.date, today()) : '';
  const child = children.find(n.childId);
  const toggle = () => {
    if (open) expanded.delete(n.key);
    else {
      expanded.add(n.key);
      notificationsModel.markRead(n.key);
    }
    ctx.refresh();
  };
  return panel({ class: ['notification', open && 'open'], dataset: { notification: n.key } },
    h('button', { type: 'button', class: 'notification-head', 'aria-expanded': String(open), onclick: toggle },
      h('div', { class: 'notification-title' },
        unread ? h('span', { class: 'unread-dot', 'aria-hidden': 'true' }) : null,
        h('span', { class: ['title', unread && 'unread'] }, n.title)),
      h('div', { class: 'notification-meta' },
        h('span', null, date),
        h('span', { class: 'author' }, n.author))),
    open ? h('div', { class: 'notification-body' },
      // Only the parent app has several children to tell apart.
      child?.fullName && self.APP.kind === 'parent' ? h('div', { class: 'notification-child' }, child.fullName) : null,
      richText(n.html),
      h('button', { type: 'button', class: 'btn text share', onclick: () => shareText(shareTextOf(n, date), s.copied) },
        icon('share', 18), s.share)) : null);
}

/** Title, date and issuer, then the text with its line breaks kept, for messengers. */
function shareTextOf(n, date) {
  const meta = [date, n.author.trim()].filter(Boolean).join(' · ');
  const body = htmlToPlainText(n.html);
  return [n.title, meta && `\n${meta}`, body && `\n\n${body}`].filter(Boolean).join('');
}

/** Every child's notifications, newest first. */
export function notificationsScreen() {
  return {
    render() {
      const { s } = ctx;
      return h('div', { class: 'screen' },
        topBar(s.notifications, { onBack: ctx.back, backLabel: s.back }),
        refreshArea({
          key: 'notifications',
          refreshing: notificationsModel.refreshing,
          onRefresh: () => notificationsModel.load(true),
        }, h('div', { class: 'list' }, notificationItems(notificationsModel.state))));
    },
  };
}
