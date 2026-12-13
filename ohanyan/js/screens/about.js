import { ctx } from '../context.js';
import { API_BASE } from '../repository.js';
import { h, icon, panel, topBar } from '../ui.js';

const SOURCE_URL = 'https://github.com/naqoyqatsi/ohanyans-educational-complex';

/** Whether the browser has promised to keep the app's data; null until asked. */
let persisted = null;

export function aboutScreen() {
  navigator.storage?.persisted?.().then((value) => {
    if (value !== persisted) {
      persisted = value;
      ctx.refresh();
    }
  }).catch(() => {});

  return {
    render() {
      const { s } = ctx;
      const rows = [
        [s.version, self.APP_VERSION],
        [s.server, new URL(API_BASE).host],
        persisted === null ? null : [s.storage, persisted ? s.storagePersistent : s.storageBestEffort],
      ].filter(Boolean);
      return h('div', { class: 'screen' },
        topBar(s.about, { onBack: ctx.back, backLabel: s.back }),
        h('div', { class: 'scroll', dataset: { scrollKey: 'about' } },
          h('div', { class: 'list about' },
            h('div', { class: 'about-head' },
              h('h2', null, s.appName),
              h('p', null, s.school)),
            panel({ class: 'rows' },
              rows.map(([name, value]) => h('div', { class: 'row' }, h('span', { class: 'row-name' }, name), h('span', { class: 'row-value' }, value)))),
            h('a', { class: 'panel clickable link-row', href: SOURCE_URL, target: '_blank', rel: 'noopener noreferrer' },
              h('div', null,
                h('div', { class: 'link-title' }, s.sourceCode),
                h('div', { class: 'link-url' }, SOURCE_URL.replace('https://', ''))),
              icon('chevronRight')),
            h('p', { class: 'about-note' }, s.aboutNote))));
    },
  };
}
