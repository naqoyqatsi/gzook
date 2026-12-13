import { ctx } from '../context.js';
import { children, requestPersistence } from '../storage.js';
import { addChild, toAppError, updateChild } from '../repository.js';
import { h, passwordField, topBar } from '../ui.js';

/**
 * Adds a child, or edits the stored one when [editId] is given. The form owns
 * its DOM after the first render, so typing never loses focus to a re-render.
 */
export function addChildScreen(editId = null) {
  const existing = editId ? children.find(editId) : null;
  let loading = false;
  let root = null;

  return {
    static: true,

    render() {
      const { s } = ctx;
      const field = (name, label, value, attrs) => h('label', { class: 'field' },
        h('span', { class: 'field-label' }, label),
        h('input', { name, value, required: true, spellcheck: false, ...attrs }));

      const password = passwordField(s, existing?.password ?? '');

      const form = h('form', { class: 'form', novalidate: true, onsubmit: (e) => submit(e) },
        h('p', { class: 'hint' }, s.newChildHint),
        field('fullName', s.fullName, existing?.fullName ?? '', { autocomplete: 'off', autocapitalize: 'words' }),
        field('userName', s.userName, existing?.userName ?? '', { autocomplete: 'username', autocapitalize: 'off', inputmode: 'email' }),
        password,
        h('p', { class: 'form-error', role: 'alert' }),
        h('button', { type: 'submit', class: 'btn filled wide' }, h('span', { class: 'label' }, existing ? s.save : s.add)));
      form.addEventListener('input', () => showError(null));

      root = h('div', { class: 'screen' },
        topBar(existing ? s.editChild : s.newChild, { onBack: ctx.back, backLabel: s.back }),
        h('div', { class: 'scroll', dataset: { scrollKey: 'form' } }, form));
      return root;
    },
  };

  function showError(error) {
    root.querySelector('.form-error').textContent = error ? ctx.s.message(error) : '';
  }

  function setLoading(value) {
    loading = value;
    root.querySelectorAll('input, button[type=submit]').forEach((el) => { el.disabled = value; });
    const button = root.querySelector('button[type=submit]');
    button.classList.toggle('loading', value);
    button.replaceChildren(value ? h('span', { class: 'spinner small on-primary' })
      : h('span', { class: 'label' }, existing ? ctx.s.save : ctx.s.add));
  }

  async function submit(e) {
    e.preventDefault();
    if (loading) return;
    const form = e.currentTarget;
    const fullName = form.elements.fullName.value;
    const userName = form.elements.userName.value;
    const password = form.elements.password.value;
    if (!fullName.trim() || !userName.trim() || !password.trim()) {
      showError({ type: 'fillAll' });
      return;
    }
    showError(null);
    setLoading(true);
    try {
      if (existing) await updateChild(existing.id, fullName, userName, password);
      else await addChild(fullName, userName, password);
      requestPersistence();
      ctx.back();
    } catch (err) {
      setLoading(false);
      showError(toAppError(err));
    }
  }
}
