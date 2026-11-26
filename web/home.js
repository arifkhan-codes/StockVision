const menu = $('.menu-btn'), nav = $('.top nav');
const setMenu = open => { nav.classList.toggle('open', open); menu.setAttribute('aria-expanded', open); menu.textContent = open ? '✕' : '☰'; };
menu.onclick = () => setMenu(!nav.classList.contains('open'));
nav.onclick = e => { if (e.target.tagName === 'A') setMenu(false); };
$$('.feature').forEach(card => card.onclick = () => {
  const more = $('.more', card);
  more.hidden = !more.hidden;
  card.setAttribute('aria-expanded', !more.hidden);
});
$('#year').textContent = new Date().getFullYear();
onSubmit($('#contactForm'), async data => {
  await api('contact', data);
  $('#contactForm').reset();
  return 'Thank you. Your message has been saved.';
});
// Logged in visitors get a dashboard button in place of log in and sign up.
api('me').then(() => { $$('.guest').forEach(e => e.hidden = true); $$('.member').forEach(e => e.hidden = false); }).catch(() => {});
