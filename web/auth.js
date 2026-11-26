const isRegister = location.pathname === '/register';
const form = $('#authForm'), f = form.elements;
$('#title').textContent = isRegister ? 'Create your account' : 'Welcome back';
$('#go').textContent = isRegister ? 'Sign up' : 'Log in';
$('#switch').innerHTML = isRegister ? 'Already have an account? <a href="/login">Log in</a>' : 'New here? <a href="/register">Create an account</a>';
$('#nameRow').hidden = $('#confirmRow').hidden = !isRegister;
$('#demo').hidden = isRegister;
f.name.required = f.confirm.required = isRegister;
f.password.autocomplete = isRegister ? 'new-password' : 'current-password';
if (isRegister) f.password.minLength = 8;
if (new URLSearchParams(location.search).has('registered')) {
  $('.error', form).className = 'ok';
  $('.ok', form).textContent = 'Account created. Please log in.';
}
$('#show').onclick = e => {
  const hidden = f.password.type === 'password';
  f.password.type = f.confirm.type = hidden ? 'text' : 'password';
  e.target.textContent = hidden ? 'Hide' : 'Show';
};
$('#fill').onclick = () => { f.email.value = 'demo@stockvision.com'; f.password.value = 'demo1234'; };
onSubmit(form, async data => {
  if (isRegister) {
    if (data.password !== data.confirm) throw new Error('Passwords do not match');
    await api('register', data);
    location.href = '/login?registered';
  } else {
    await api('login', data);
    location.href = '/app';
  }
});
