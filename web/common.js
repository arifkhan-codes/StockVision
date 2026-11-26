const $ = (s, el = document) => el.querySelector(s);
const $$ = (s, el = document) => [...el.querySelectorAll(s)];
const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

async function api(path, data) {
  let res;
  try {
    res = await fetch('/api/' + path, data ? { method: 'POST', body: new URLSearchParams(data) } : {});
  } catch {
    throw new Error('Server is not reachable. Check that it is running.');
  }
  const json = await res.json().catch(() => ({}));
  if (res.status === 401 && location.pathname === '/app') { location.href = '/login'; }
  if (!res.ok) throw new Error(json.error || 'Request failed');
  return json;
}

/** Runs a form submit, disables the button and shows errors inside the form. */
function onSubmit(form, handler) {
  form.addEventListener('submit', async e => {
    e.preventDefault();
    const btn = $('[type=submit]', form), msg = $('.error, .ok', form);
    btn.disabled = true;
    if (msg) { msg.className = 'error'; msg.textContent = ''; }
    try {
      const done = await handler(Object.fromEntries(new FormData(form)));
      if (done && msg) { msg.className = 'ok'; msg.textContent = done; }
    } catch (err) {
      if (msg) { msg.className = 'error'; msg.textContent = err.message; }
    } finally {
      btn.disabled = false;
    }
  });
}
