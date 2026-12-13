import { ctx } from '../context.js';
import { children } from '../storage.js';
import { notificationsModel } from '../viewmodels.js';
import { notificationItems } from './notifications.js';
import { avatar, fitTitle, h, icon, iconButton, panel, refreshArea, showMenu } from '../ui.js';

/**
 * How many notifications fit on the first screen, measured once per list:
 * null until measured, then at least one.
 */
let fit = { keys: null, limit: null };

/**
 * The children, then their notifications. Only as many notifications as fit
 * on the first screen are shown; when some are left out, a "Show all" button
 * beside the heading opens the full list.
 */
export function childrenScreen() {
  return {
    render() {
      const { s } = ctx;
      const state = notificationsModel.state;
      const keys = state.kind === 'ok' ? state.data.map((n) => n.key).join() : null;
      if (keys !== fit.keys) fit = { keys, limit: null };
      const total = state.kind === 'ok' ? state.data.length : 0;
      const list = children.list;

      const menu = (e) => showMenu(e.currentTarget, [
        { label: s.addChild, icon: 'add', onSelect: () => ctx.navigate('/add') },
        { label: s.settings, icon: 'settings', onSelect: () => ctx.navigate('/settings') },
        { label: s.about, icon: 'info', onSelect: () => ctx.navigate('/about') },
      ]);

      return h('div', { class: 'screen' },
        refreshArea({
          key: 'children',
          refreshing: notificationsModel.refreshing,
          onRefresh: () => notificationsModel.load(true),
          class: 'home',
        },
        h('div', { class: 'list' },
          h('div', { class: 'home-header' },
            h('h1', { class: 'school-title' }, s.school),
            iconButton('menu', s.menu, menu)),
          list.length === 0 ? emptyChildren() : [
            list.map(childRow),
            h('div', { class: 'section-header' },
              h('h2', null, s.notifications),
              fit.limit !== null && fit.limit < total
                ? h('button', { type: 'button', class: 'btn text', onclick: () => ctx.navigate('/notifications') }, s.showAll(total))
                : null),
            notificationItems(state, fit.limit ?? Infinity),
          ])));
    },

    afterRender(root) {
      fitTitle(root.querySelector('.school-title'));
      if (fit.keys === null || fit.limit !== null) return;
      const scroller = root.querySelector('.scroll');
      if (!scroller || scroller.scrollTop !== 0) return;
      const cards = [...root.querySelectorAll('[data-notification]')];
      if (cards.length === 0) return;
      const bottom = scroller.getBoundingClientRect().bottom - parseFloat(getComputedStyle(scroller).paddingBottom);
      fit.limit = Math.max(1, cards.filter((c) => c.getBoundingClientRect().bottom <= bottom).length);
      if (fit.limit < cards.length) ctx.refresh();
    },
  };
}

function childRow(child) {
  return panel({ onClick: () => ctx.navigate(`/child/${child.id}`), class: 'child-row' },
    avatar(child.fullName),
    h('span', { class: 'child-name' }, child.fullName),
    icon('chevronRight'));
}

function emptyChildren() {
  const { s } = ctx;
  return panel({ class: 'empty-children' },
    h('div', { class: 'empty-icon' }, icon('person', 28)),
    h('h2', null, s.noChildrenTitle),
    h('p', null, s.noChildrenBody),
    h('button', { type: 'button', class: 'btn filled', onclick: () => ctx.navigate('/add') }, icon('add', 18), s.addChild));
}
