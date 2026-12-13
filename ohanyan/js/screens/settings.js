import { ctx } from '../context.js';
import { children, settings } from '../storage.js';
import { h, icon, panel, topBar } from '../ui.js';

const Themes = ['system', 'light', 'dark', 'solarized'];

/** Theme, and with [startScreen] the parent app's choice of the screen it opens on. */
export function settingsScreen({ startScreen = false } = {}) {
  return {
    render() {
      const { s } = ctx;
      const themeLabel = { system: s.themeSystem, light: s.themeLight, dark: s.themeDark, solarized: s.themeSolarized };
      const list = children.list;
      return h('div', { class: 'screen' },
        topBar(s.settings, { onBack: ctx.back, backLabel: s.back }),
        h('div', { class: 'scroll', dataset: { scrollKey: 'settings' } },
          h('div', { class: 'list settings' },
            startScreen && list.length ? startScreenPicker(list) : null,
            optionGroup(s.theme, Themes.map((theme) => ({
              label: themeLabel[theme],
              selected: settings.theme === theme,
              leading: h('span', { class: 'swatch', dataset: { theme } }, h('span')),
              onSelect: () => {
                settings.theme = theme;
                ctx.refresh();
              },
            }))))));
    },
  };
}

/** The screen the app opens on: the children list or one child. */
function startScreenPicker(list) {
  const { s } = ctx;
  const current = list.some((c) => c.id === settings.startChild) ? settings.startChild : '';
  return h('label', { class: 'option-group' },
    h('span', { class: 'group-title' }, s.mainScreen),
    h('div', { class: 'select-wrap' },
      h('select', {
        class: 'select',
        onchange: (e) => {
          settings.startChild = e.target.value || null;
          ctx.refresh();
        },
      },
      h('option', { value: '', selected: current === '' }, s.childrenList),
      list.map((c) => h('option', { value: c.id, selected: current === c.id }, c.fullName))),
      icon('chevronRight')));
}

/** A titled panel of mutually exclusive choices; the current one carries a check mark. */
function optionGroup(title, options) {
  return h('section', { class: 'option-group' },
    h('h2', { class: 'group-title' }, title),
    panel({ class: 'options', role: 'radiogroup', 'aria-label': title },
      options.map((o) => h('button', {
        type: 'button',
        role: 'radio',
        'aria-checked': String(o.selected),
        class: 'option',
        onclick: o.onSelect,
      },
      o.leading ?? null,
      h('span', { class: 'option-label' }, o.label),
      o.selected ? icon('check', 22) : null))));
}
