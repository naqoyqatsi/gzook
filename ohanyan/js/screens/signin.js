import { ctx } from '../context.js';
import { requestPersistence } from '../storage.js';
import { addChild, toAppError } from '../repository.js';
import { fitTitle, h, passwordField } from '../ui.js';

/**
 * The student app's first screen: the student's portal username and password,
 * checked by signing in before they are saved. Like the add-child form, it owns
 * its DOM after the first render, so typing never loses focus.
 */
export function signInScreen() {
  let loading = false;
  let root = null;

  return {
    static: true,

    render() {
      const { s } = ctx;
      const form = h('form', { class: 'form', novalidate: true, onsubmit: (e) => submit(e) },
        h('p', { class: 'hint' }, s.signInHint),
        h('label', { class: 'field' },
          h('span', { class: 'field-label' }, s.userName),
          h('input', {
            name: 'userName', required: true, spellcheck: false, autocomplete: 'username', autocapitalize: 'off', inputmode: 'email',
          })),
        passwordField(s),
        h('p', { class: 'form-error', role: 'alert' }),
        h('button', { type: 'submit', class: 'btn filled wide' }, h('span', { class: 'label' }, s.signIn)));
      form.addEventListener('input', () => showError(null));

      root = h('div', { class: 'screen' },
        h('div', { class: 'scroll home', dataset: { scrollKey: 'signin' } },
          h('div', { class: 'list' },
            h('div', { class: 'home-header' }, h('h1', { class: 'school-title' }, s.school)),
            form)));
      return root;
    },

    afterRender() {
      fitTitle(root.querySelector('.school-title'));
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
    button.replaceChildren(value ? h('span', { class: 'spinner small on-primary' }) : h('span', { class: 'label' }, ctx.s.signIn));
  }

  async function submit(e) {
    e.preventDefault();
    if (loading) return;
    const form = e.currentTarget;
    const userName = form.elements.userName.value;
    const password = form.elements.password.value;
    if (!userName.trim() || !password.trim()) {
      showError({ type: 'fillAll' });
      return;
    }
    showError(null);
    setLoading(true);
    try {
      await addChild('', userName, password);
      requestPersistence();
      ctx.home();
    } catch (err) {
      setLoading(false);
      showError(toAppError(err));
    }
  }
}
