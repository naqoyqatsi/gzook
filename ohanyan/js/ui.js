/**
 * DOM helpers shared by the screens: an element builder, icons, the common
 * blocks (panels, states, tabs, day cells), sanitized HTML, menus, dialogs,
 * sharing and pull-to-refresh.
 */

const SVG_NS = 'http://www.w3.org/2000/svg';

/**
 * Builds an element. [props]: `class`, `style` (an object), `on<event>`
 * handlers, `dataset`, DOM properties (value, checked, disabled…) and
 * attributes. Children may be nodes, strings, numbers, arrays or nullish.
 */
export function h(tag, props, ...children) {
  const el = document.createElement(tag);
  for (const [name, value] of Object.entries(props ?? {})) {
    if (value === null || value === undefined) continue;
    // False clears a boolean property (spellcheck, disabled…) and leaves anything else out.
    if (value === false) {
      if (!name.startsWith('on') && typeof el[name] === 'boolean') el[name] = false;
      continue;
    }
    if (name === 'class') el.className = Array.isArray(value) ? value.flat(Infinity).filter(Boolean).join(' ') : value;
    else if (name === 'style') Object.assign(el.style, value);
    else if (name === 'dataset') Object.assign(el.dataset, value);
    else if (name.startsWith('on')) el.addEventListener(name.slice(2).toLowerCase(), value);
    else if (name in el && name !== 'list' && name !== 'form') el[name] = value;
    else el.setAttribute(name, value === true ? '' : value);
  }
  append(el, children);
  return el;
}

function append(el, children) {
  for (const child of children) {
    if (child === null || child === undefined || child === false) continue;
    if (Array.isArray(child)) append(el, child);
    else el.append(child instanceof Node ? child : String(child));
  }
}

const IconPaths = {
  back: 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z',
  menu: 'M3 18h18v-2H3v2zm0-5h18v-2H3v2zm0-7v2h18V6H3z',
  more: 'M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z',
  add: 'M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z',
  settings: 'M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.488.488 0 0 0-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54a.484.484 0 0 0-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z',
  info: 'M11 7h2v2h-2zm0 4h2v6h-2zm1-9C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z',
  chevronRight: 'M10 6 8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z',
  chevronLeft: 'M15.41 7.41 14 6l-6 6 6 6 1.41-1.41L10.83 12z',
  share: 'M18 16.08c-.76 0-1.44.3-1.96.77L8.91 12.7c.05-.23.09-.46.09-.7s-.04-.47-.09-.7l7.05-4.11c.54.5 1.25.81 2.04.81 1.66 0 3-1.34 3-3s-1.34-3-3-3-3 1.34-3 3c0 .24.04.47.09.7L8.04 9.81C7.5 9.31 6.79 9 6 9c-1.66 0-3 1.34-3 3s1.34 3 3 3c.79 0 1.5-.31 2.04-.81l7.12 4.16c-.05.21-.08.43-.08.65 0 1.61 1.31 2.92 2.92 2.92s2.92-1.31 2.92-2.92-1.31-2.92-2.92-2.92z',
  calendar: 'M9 11H7v2h2v-2zm4 0h-2v2h2v-2zm4 0h-2v2h2v-2zm2-7h-1V2h-2v2H8V2H6v2H5c-1.11 0-1.99.9-1.99 2L3 20a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zm0 16H5V9h14v11z',
  edit: 'M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a.996.996 0 0 0 0-1.41l-2.34-2.34a.996.996 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z',
  delete: 'M16 9v10H8V9h8m-1.5-6h-5l-1 1H5v2h14V4h-3.5l-1-1zM18 7H6v12c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7z',
  check: 'M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z',
  checkCircle: 'M16.59 7.58 10 14.17l-3.59-3.58L5 12l5 5 8-8zM12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z',
  warning: 'M12 5.99 19.53 19H4.47L12 5.99M12 2 1 21h22L12 2zm1 14h-2v2h2v-2zm0-6h-2v4h2v-4z',
  bell: 'M12 22c1.1 0 2-.9 2-2h-4c0 1.1.9 2 2 2zm6-6v-5c0-3.07-1.63-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.64 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2zm-2 1H8v-6c0-2.48 1.51-4.5 4-4.5s4 2.02 4 4.5v6z',
  logout: 'M17 7l-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z',
  person: 'M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z',
  visibility: 'M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z',
  visibilityOff: 'M12 7c2.76 0 5 2.24 5 5 0 .65-.13 1.26-.36 1.83l2.92 2.92c1.51-1.26 2.7-2.89 3.43-4.75-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74.25-3.98.7l2.16 2.16C10.74 7.13 11.35 7 12 7zM2 4.27l2.28 2.28.46.46A11.804 11.804 0 0 0 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-.3 4.38-.84l.42.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55c-.05.21-.08.43-.08.65 0 1.66 1.34 3 3 3 .22 0 .44-.03.65-.08l1.55 1.55c-.67.33-1.41.53-2.2.53-2.76 0-5-2.24-5-5 0-.79.2-1.53.53-2.2zm4.31-.78 3.15 3.15.02-.16c0-1.66-1.34-3-3-3l-.17.01z',
};

export function icon(name, size = 24) {
  const svg = document.createElementNS(SVG_NS, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('width', size);
  svg.setAttribute('height', size);
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('class', 'icon');
  const path = document.createElementNS(SVG_NS, 'path');
  path.setAttribute('d', IconPaths[name]);
  svg.append(path);
  return svg;
}

export function iconButton(name, label, onClick, { disabled = false } = {}) {
  return h('button', { class: 'icon-btn', type: 'button', 'aria-label': label, title: label, disabled, onclick: onClick }, icon(name));
}

/** The bar at the top of every screen but the children list. */
export function topBar(title, { onBack, backLabel, actions = [] }) {
  return h('header', { class: 'top-bar' },
    iconButton('back', backLabel, onBack),
    h('div', { class: 'top-bar-title' }, title),
    actions);
}

/**
 * A labelled password input with a show/hide button. [s] supplies the
 * field label and the button's two labels.
 */
export function passwordField(s, value = '') {
  let shown = false;
  const input = h('input', {
    name: 'password', value, required: true, spellcheck: false,
    type: 'password', autocomplete: 'current-password', autocapitalize: 'off',
  });
  const toggle = h('button', {
    type: 'button',
    class: 'icon-btn field-action',
    'aria-label': s.showPassword,
    title: s.showPassword,
    onclick: () => {
      shown = !shown;
      input.type = shown ? 'text' : 'password';
      const label = shown ? s.hidePassword : s.showPassword;
      toggle.setAttribute('aria-label', label);
      toggle.title = label;
      toggle.replaceChildren(icon(shown ? 'visibilityOff' : 'visibility'));
    },
  }, icon('visibility'));
  return h('label', { class: 'field' }, h('span', { class: 'field-label' }, s.password), input, toggle);
}

/** Scales the school name to fill its row on one line. */
export function fitTitle(el) {
  if (!el) return;
  let size = 40;
  el.style.fontSize = `${size}px`;
  while (size > 18 && el.scrollWidth > el.clientWidth) {
    size -= 1;
    el.style.fontSize = `${size}px`;
  }
}

export function loadingBox() {
  return h('div', { class: 'loading-box' }, h('div', { class: 'spinner' }));
}

/** Centered icon and message, for empty and error states. */
export function messageBox(iconName, message, action = null) {
  return h('div', { class: 'message-box' },
    h('div', { class: 'message-icon' }, icon(iconName, 26)),
    h('p', null, message),
    action);
}

export function errorBox(message, retryLabel, onRetry) {
  return messageBox('warning', message, h('button', { class: 'btn outlined', type: 'button', onclick: onRetry }, retryLabel));
}

export function offlineBanner(text) {
  return h('div', { class: 'offline-banner', role: 'status' }, icon('info', 18), h('span', null, text));
}

/**
 * Flat card with a hairline border. [highlighted] tints it with the accent;
 * with [onClick] it is a button.
 */
export function panel({ onClick, highlighted = false, class: extra, ...rest } = {}, ...children) {
  const cls = ['panel', highlighted && 'highlighted', onClick && 'clickable', extra];
  if (onClick) return h('button', { class: cls, type: 'button', onclick: onClick, ...rest }, children);
  return h('div', { class: cls, ...rest }, children);
}

/** Circle with up to two initials of [name]. */
export function avatar(name, small = false) {
  const initials = name.split(' ').filter((p) => p.trim()).slice(0, 2).map((p) => [...p][0].toUpperCase()).join('') || '?';
  return h('div', { class: ['avatar', small && 'small'], 'aria-hidden': 'true' }, initials);
}

/** Pill-shaped switch. Segments are sized by label length, so long labels keep their room. */
export function segmentedTabs(options, selected, onSelect) {
  return h('div', { class: ['segmented', options.length > 3 && 'dense'], role: 'tablist' },
    options.map((label, index) => h('button', {
      type: 'button',
      role: 'tab',
      'aria-selected': String(index === selected),
      class: index === selected ? 'selected' : '',
      style: { flexGrow: String(label.length + 4) },
      onclick: () => onSelect(index),
    }, h('span', null, label))));
}

/**
 * A day in a day picker. With a [number] it shows the weekday small and the
 * day of month large; without, the weekday is the main label. Today gets a dot.
 */
export function dayCell({ label, number = null, selected, isToday, onClick }) {
  return h('button', {
    type: 'button',
    class: ['day-cell', selected && 'selected', isToday && 'today'],
    'aria-pressed': String(selected),
    onclick: onClick,
  },
  number !== null ? [h('span', { class: 'day-label' }, label), h('span', { class: 'day-number' }, number)]
    : h('span', { class: 'day-main' }, label),
  h('span', { class: 'day-dot' }));
}

export function chip(label, selected, onClick) {
  return h('button', { type: 'button', class: ['chip', selected && 'selected'], 'aria-pressed': String(selected), onclick: onClick },
    selected ? icon('check', 18) : null, label);
}

// --- HTML from the portal ---

const AllowedTags = new Set([
  'P', 'BR', 'B', 'STRONG', 'I', 'EM', 'U', 'S', 'STRIKE', 'DEL', 'SUB', 'SUP', 'SPAN', 'DIV', 'A',
  'UL', 'OL', 'LI', 'BLOCKQUOTE', 'H1', 'H2', 'H3', 'H4', 'H5', 'H6', 'PRE', 'CODE', 'HR',
  'TABLE', 'THEAD', 'TBODY', 'TR', 'TD', 'TH',
]);
const DroppedWithContent = new Set(['SCRIPT', 'STYLE', 'TEMPLATE', 'IFRAME', 'OBJECT', 'EMBED', 'SVG', 'MATH', 'NOSCRIPT', 'TITLE', 'HEAD']);
const SafeLink = /^(https?:|mailto:|tel:)/i;
const BareUrl = /\b(?:https?:\/\/|www\.)[^\s<>"']+[^\s<>"'.,;:!?)\]]/gi;

/**
 * An HTML fragment from the portal (homework and notification texts) as safe
 * DOM: only formatting tags survive, every attribute is dropped except web,
 * mail and phone link targets. Bare web addresses become links when the HTML
 * has no links of its own.
 */
export function richText(html) {
  const doc = new DOMParser().parseFromString(`<body>${html}</body>`, 'text/html');
  const out = h('div', { class: 'rich-text' });
  copyClean(doc.body, out);
  if (!out.querySelector('a')) linkify(out);
  trimEdges(out);
  return out;
}

function copyClean(from, to) {
  for (const node of from.childNodes) {
    if (node.nodeType === Node.TEXT_NODE) {
      to.append(node.data.replaceAll('​', ''));
    } else if (node.nodeType === Node.ELEMENT_NODE) {
      if (DroppedWithContent.has(node.tagName)) continue;
      if (!AllowedTags.has(node.tagName)) {
        copyClean(node, to);
        continue;
      }
      const el = document.createElement(node.tagName);
      if (node.tagName === 'A') {
        const href = node.getAttribute('href')?.trim() ?? '';
        if (SafeLink.test(href)) {
          el.href = href;
          el.target = '_blank';
          el.rel = 'noopener noreferrer';
        }
      }
      copyClean(node, el);
      to.append(el);
    }
  }
}

function linkify(root) {
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  const texts = [];
  while (walker.nextNode()) texts.push(walker.currentNode);
  for (const node of texts) {
    const value = node.data;
    BareUrl.lastIndex = 0;
    if (!BareUrl.test(value)) continue;
    BareUrl.lastIndex = 0;
    const parts = [];
    let last = 0;
    for (const match of value.matchAll(BareUrl)) {
      parts.push(value.slice(last, match.index));
      const url = match[0];
      parts.push(h('a', { href: url.startsWith('www.') ? `https://${url}` : url, target: '_blank', rel: 'noopener noreferrer' }, url));
      last = match.index + url.length;
    }
    parts.push(value.slice(last));
    node.replaceWith(...parts);
  }
}

/** Drops empty paragraphs and line breaks at the start and end, which editors leave behind. */
function trimEdges(root) {
  const blank = (n) => n && ((n.nodeType === Node.TEXT_NODE && !n.data.trim())
    || (n.nodeType === Node.ELEMENT_NODE && (n.tagName === 'BR' || (!n.textContent.trim() && !n.querySelector('hr')))));
  while (blank(root.firstChild)) root.firstChild.remove();
  while (blank(root.lastChild)) root.lastChild.remove();
}

/**
 * Plain text of an HTML fragment with line breaks kept, for sharing:
 * paragraphs and breaks become new lines, runs of blank lines collapse.
 */
export function htmlToPlainText(html) {
  const doc = new DOMParser().parseFromString(`<body>${html}</body>`, 'text/html');
  const lines = [];
  let line = '';
  const Block = new Set(['P', 'DIV', 'LI', 'TR', 'H1', 'H2', 'H3', 'H4', 'H5', 'H6', 'BLOCKQUOTE', 'PRE', 'UL', 'OL', 'TABLE']);
  const flush = () => {
    lines.push(line);
    line = '';
  };
  const walk = (node) => {
    for (const child of node.childNodes) {
      if (child.nodeType === Node.TEXT_NODE) line += child.data.replace(/\s+/g, ' ');
      else if (child.nodeType === Node.ELEMENT_NODE) {
        if (DroppedWithContent.has(child.tagName)) continue;
        if (child.tagName === 'BR') {
          flush();
          continue;
        }
        const block = Block.has(child.tagName);
        if (block && line.trim()) flush();
        if (child.tagName === 'LI') line += '• ';
        walk(child);
        if (block) {
          flush();
          if (child.tagName === 'P') lines.push('');
        }
      }
    }
  };
  walk(doc.body);
  flush();
  return lines
    .map((l) => l.replaceAll('​', '').replaceAll(' ', ' ').trim())
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

// --- Overlays ---

let openMenu = null;

export function closeMenu() {
  openMenu?.remove();
  openMenu = null;
}

/** A dropdown of [items] ({label, icon, onSelect}) under [anchor], kept outside the re-rendered tree. */
export function showMenu(anchor, items) {
  closeMenu();
  const rect = anchor.getBoundingClientRect();
  const menu = h('div', { class: 'menu', role: 'menu' },
    items.map((item) => h('button', {
      type: 'button',
      role: 'menuitem',
      class: item.danger ? 'danger' : '',
      onclick: () => {
        closeMenu();
        item.onSelect();
      },
    }, item.icon ? icon(item.icon, 22) : null, h('span', null, item.label), item.trailing ?? null)));
  const scrim = h('div', { class: 'menu-scrim', onclick: closeMenu }, menu);
  document.body.append(scrim);
  openMenu = scrim;
  const width = menu.offsetWidth;
  const left = Math.min(Math.max(8, rect.right - width), window.innerWidth - width - 8);
  menu.style.left = `${left}px`;
  const below = rect.bottom + 4;
  menu.style.top = `${below + menu.offsetHeight > window.innerHeight - 8 ? Math.max(8, rect.top - menu.offsetHeight - 4) : below}px`;
  menu.querySelector('button')?.focus();
}

document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') closeMenu();
});

/** A modal confirmation; resolves true when [confirmLabel] is chosen. */
export function confirmDialog({ title, body, confirmLabel, cancelLabel, danger = false }) {
  return new Promise((resolve) => {
    const dialog = h('dialog', { class: 'dialog' },
      h('h2', null, title),
      h('p', null, body),
      h('div', { class: 'dialog-actions' },
        h('button', { type: 'button', class: 'btn text', onclick: () => dialog.close('cancel') }, cancelLabel),
        h('button', { type: 'button', class: ['btn text', danger && 'danger'], onclick: () => dialog.close('ok') }, confirmLabel)));
    dialog.addEventListener('close', () => {
      dialog.remove();
      resolve(dialog.returnValue === 'ok');
    });
    dialog.addEventListener('click', (e) => {
      if (e.target === dialog) dialog.close('cancel');
    });
    document.body.append(dialog);
    dialog.showModal();
  });
}

let toastTimer = 0;

export function toast(message) {
  document.querySelector('.toast')?.remove();
  const el = h('div', { class: 'toast', role: 'status' }, message);
  document.body.append(el);
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.remove(), 2500);
}

/** Opens the system share sheet with [text]; without one, copies it to the clipboard. */
export async function shareText(text, copiedMessage) {
  if (navigator.share) {
    try {
      await navigator.share({ text });
      return;
    } catch (e) {
      if (e.name === 'AbortError') return;
    }
  }
  try {
    await navigator.clipboard.writeText(text);
    toast(copiedMessage);
  } catch {
    // No clipboard access either; nothing left to offer.
  }
}

// --- Pull to refresh ---

const PULL_TRIGGER = 72;

/**
 * Lets the parent pull [scroller] down from its top to call [onRefresh].
 * The indicator is a sibling placed over the scroller's top edge.
 */
export function pullToRefresh(scroller, indicator, onRefresh) {
  let startY = null;
  let pulled = 0;
  scroller.addEventListener('touchstart', (e) => {
    startY = scroller.scrollTop <= 0 && e.touches.length === 1 ? e.touches[0].clientY : null;
    pulled = 0;
  }, { passive: true });
  scroller.addEventListener('touchmove', (e) => {
    if (startY === null) return;
    pulled = Math.max(0, e.touches[0].clientY - startY);
    if (pulled > 0 && scroller.scrollTop <= 0) {
      const shown = Math.min(pulled * 0.5, PULL_TRIGGER);
      indicator.style.transform = `translate(-50%, ${shown}px) rotate(${pulled * 2}deg)`;
      indicator.style.opacity = String(Math.min(1, shown / PULL_TRIGGER));
      indicator.classList.add('pulling');
    }
  }, { passive: true });
  const end = () => {
    if (startY === null) return;
    startY = null;
    indicator.classList.remove('pulling');
    indicator.style.transform = '';
    indicator.style.opacity = '';
    if (pulled * 0.5 >= PULL_TRIGGER) onRefresh();
    pulled = 0;
  };
  scroller.addEventListener('touchend', end);
  scroller.addEventListener('touchcancel', end);
}

/**
 * A scrollable content area with pull-to-refresh and a progress bar while
 * [refreshing]. [key] names it so the app keeps its scroll position across re-renders.
 */
export function refreshArea({ key, refreshing, onRefresh, class: extra }, ...children) {
  const scroller = h('div', { class: ['scroll', extra], dataset: { scrollKey: key } }, children);
  const indicator = h('div', { class: 'pull-indicator', 'aria-hidden': 'true' }, h('div', { class: 'spinner small' }));
  pullToRefresh(scroller, indicator, onRefresh);
  return h('div', { class: 'refresh-area' },
    refreshing ? h('div', { class: 'progress', role: 'progressbar', 'aria-busy': 'true' }) : null,
    indicator,
    scroller);
}
