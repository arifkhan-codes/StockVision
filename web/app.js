const PAGES = {
  dashboard: ['📊', 'Dashboard'], products: ['📦', 'Products'], movements: ['🔄', 'Stock movements'],
  velocity: ['⚡', 'Fast / slow movers'], shortage: ['🚨', 'Shortage analysis'], turnover: ['🔁', 'Inventory turnover'],
  forecast: ['📈', 'Demand forecast'], import: ['⬆️', 'Import data'], reports: ['⬇️', 'Reports'], settings: ['⚙️', 'Settings']
};
let me, data, moves, chart = null;
const tables = {}, filters = { speed: 'All', status: 'Needs action', type: 'All', category: 'All', product: null, weeks: 4 };
const view = $('#view'), modal = $('#modal');

const num = (v, d = 0) => v == null ? '—' : Number(v).toLocaleString('en-IN', { maximumFractionDigits: d });
const money = v => '₹' + num(v);
const TONE = { Healthy: 'good', 'Low Stock': 'warn', 'Out of Stock': 'bad', Fast: 'good', Medium: 'info', Slow: 'warn', Dead: 'bad', IN: 'good', OUT: 'info' };
const badge = (v, text = v) => `<span class="badge ${TONE[v]}">${esc(text)}</span>`;
const card = (title, body) => `<div class="card"><h2>${title}</h2>${body}</div>`;
const kpi = (label, value, hint, href) => `<${href ? `a href="${href}"` : 'div'} class="card kpi"><span>${label}</span><b>${value}</b><small>${hint}</small></${href ? 'a' : 'div'}>`;
const find = id => data.products.find(p => p.id === Number(id));

function toast(text, bad) {
  const t = $('#toast');
  t.textContent = text; t.className = bad ? 'bad' : ''; t.hidden = false;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => t.hidden = true, 3500);
}

/* ---------- Sortable, searchable, paged table ---------- */
function table(host, id, cols, getRows, search = true) {
  const t = tables[id] ||= { q: '', page: 0, sort: null, dir: 1 };
  host.innerHTML = (search ? `<div class="tools"><input type="search" placeholder="Search…" aria-label="Search" value="${esc(t.q)}"></div>` : '') + '<div></div>';
  const body = host.lastElementChild;
  const draw = () => {
    let rows = getRows().filter(r => !t.q || Object.values(r).join(' ').toLowerCase().includes(t.q.toLowerCase()));
    if (t.sort !== null) {
      const key = cols[t.sort].key;
      rows = [...rows].sort((a, b) => {
        const x = key(a), y = key(b);
        return (x == null) - (y == null) || (typeof x === 'string' ? x.localeCompare(y) : x - y) * t.dir;
      });
    }
    const pages = Math.max(1, Math.ceil(rows.length / 10));
    t.page = Math.min(t.page, pages - 1);
    body.innerHTML = `<div class="scroll"><table class="stack"><thead><tr>${cols.map((c, i) =>
      `<th class="${c.num ? 'n' : ''}">${c.key ? `<button data-sort="${i}">${c.label} ${t.sort === i ? (t.dir > 0 ? '▲' : '▼') : '↕'}</button>` : c.label}</th>`).join('')}</tr></thead><tbody>${
      rows.slice(t.page * 10, t.page * 10 + 10).map(r => `<tr>${cols.map(c => `<td class="${c.num ? 'n' : ''}" data-l="${c.label}"><div>${c.html(r)}</div></td>`).join('')}</tr>`).join('')
    }</tbody></table></div>${rows.length ? '' : '<p class="empty">No records found.</p>'}
    <div class="pager"><span>${rows.length} records · page ${t.page + 1} of ${pages}</span><span class="row-actions">
    <button class="btn ghost sm" data-page="-1" ${t.page ? '' : 'disabled'}>Previous</button><button class="btn ghost sm" data-page="1" ${t.page < pages - 1 ? '' : 'disabled'}>Next</button></span></div>`;
  };
  body.addEventListener('click', e => {
    const b = e.target.closest('button');
    if (!b) return;
    if (b.dataset.sort) { const i = Number(b.dataset.sort); t.dir = t.sort === i ? -t.dir : 1; t.sort = i; draw(); }
    if (b.dataset.page) { t.page += Number(b.dataset.page); draw(); }
  });
  if (search) $('input', host).oninput = e => { t.q = e.target.value; t.page = 0; draw(); };
  draw();
}

const nameCol = { label: 'Product', key: p => p.name, html: p => `<b>${esc(p.name)}</b><small>${esc(p.sku)} · ${esc(p.category)}</small>` };
const col = (label, field, format = v => num(v)) => ({ label, num: true, key: r => r[field], html: r => format(r[field]) });
const statusCol = { label: 'Status', key: p => p.status, html: p => badge(p.status) };
const speedCol = { label: 'Movement', key: p => p.speed, html: p => badge(p.speed) };
const actionCol = list => ({ label: 'Actions', num: true, html: r => `<span class="row-actions">${list.map(([a, text]) =>
  `<button class="btn ghost sm" data-act="${a}" data-id="${r.id}">${text}</button>`).join('')}</span>` });

function chips(name, options) {
  return `<div class="chips">${options.map(o => `<button class="chip ${filters[name] === o ? 'on' : ''}" data-filter="${name}" data-value="${o}">${o}</button>`).join('')}</div>`;
}

/* ---------- Pages ---------- */
const render = {
  dashboard() {
    const s = data.summary;
    const urgent = data.products.filter(p => p.status !== 'Healthy').sort((a, b) => a.stock - b.stock).slice(0, 6);
    const top = [...data.products].sort((a, b) => b.sold - a.sold).slice(0, 6);
    view.innerHTML = `<div class="kpis">
      ${kpi('Stock value (at cost)', money(s.stockValue), `${s.products} products`, '#products')}
      ${kpi('Sales revenue', money(s.revenue), `${num(s.unitsSold)} units sold`, '#movements')}
      ${kpi('Inventory turnover', num(s.turnover, 1) + '×', 'per year', '#turnover')}
      ${kpi('Need reorder', s.lowStock + s.outOfStock, `${s.outOfStock} out · ${s.lowStock} low`, '#shortage')}</div>
      <div class="card"><h2>Product movement</h2><div id="chart" data-label="Units sold and received per day"></div>
      <div class="legend"><span><i style="background:#3454d1"></i>Units sold</span><span><i style="background:#d97706"></i>Units received (dashed)</span></div></div>
      <div class="two">${card('Top selling products', Charts.bars(top.map(p => [p.name, p.sold]), v => num(v)))}
      ${card('Shortage alerts', `<div class="list">${urgent.map(p => `<a href="#shortage"><span><b>${esc(p.name)}</b><br><small>${p.stock} in stock · reorder at ${p.reorderPoint}</small></span>${badge(p.status)}</a>`).join('') || '<p class="empty">All products are healthy.</p>'}</div>`)}</div>`;
    chart = () => Charts.movement($('#chart'), data.trend);
    chart();
  },
  products() {
    const cats = ['All', ...new Set(data.products.map(p => p.category))];
    if (!cats.includes(filters.category)) filters.category = 'All';
    view.innerHTML = `<div class="card"><div class="tools"><select id="cat" aria-label="Category">${cats.map(c => `<option ${c === filters.category ? 'selected' : ''} value="${esc(c)}">${c === 'All' ? 'All categories' : esc(c)}</option>`).join('')}</select>
      <button class="btn" data-act="add">+ Add product</button></div><div id="tbl"></div></div>`;
    table($('#tbl'), 'products', [nameCol, col('Cost', 'cost', money), col('Price', 'price', money), col('Stock', 'stock'), statusCol,
      actionCol([['stock', 'Stock'], ['edit', 'Edit'], ['delete', 'Delete']])],
      () => data.products.filter(p => filters.category === 'All' || p.category === filters.category));
    $('#cat').onchange = e => { filters.category = e.target.value; tables.products.page = 0; show(); };
  },
  async movements() {
    moves ||= await api('movements');
    if (page() !== 'movements') return;
    view.innerHTML = `<div class="card"><div class="tools">${chips('type', ['All', 'IN', 'OUT'])}<button class="btn" data-act="stock">+ Record movement</button></div><div id="tbl"></div></div>`;
    table($('#tbl'), 'movements', [
      { label: 'Date', key: m => m.date, html: m => esc(shortDate(m.date) + ' ' + m.date.slice(0, 4)) },
      { label: 'Product', key: m => m.name, html: m => `<b>${esc(m.name)}</b><small>${esc(m.sku)}</small>` },
      { label: 'Type', key: m => m.type, html: m => badge(m.type, m.type === 'IN' ? 'Stock in' : 'Stock out') },
      col('Quantity', 'qty'), { label: 'Note', html: m => esc(m.note || '—') }],
      () => moves.filter(m => filters.type === 'All' || m.type === filters.type));
  },
  velocity() {
    const count = s => data.products.filter(p => p.speed === s).length;
    view.innerHTML = `<div class="kpis">${[['Fast', 'Turnover 15× or more'], ['Medium', 'Between 8× and 15×'], ['Slow', 'Turnover 8× or less'], ['Dead', 'No sales in period']]
      .map(([s, h]) => kpi(s + ' moving', count(s), h)).join('')}</div>
      <div class="card"><div class="tools">${chips('speed', ['All', 'Fast', 'Medium', 'Slow', 'Dead'])}</div><div id="tbl"></div></div>`;
    table($('#tbl'), 'velocity', [nameCol, col('Units sold', 'sold'), col('Per day', 'avgDaily', v => num(v, 1)), col('Turnover', 'turnover', v => num(v, 1) + '×'),
      { label: 'Last sale', key: p => p.lastSale, html: p => p.lastSale ? shortDate(p.lastSale) : 'Never' }, speedCol],
      () => data.products.filter(p => filters.speed === 'All' || p.speed === filters.speed));
  },
  shortage() {
    const need = data.products.filter(p => p.status !== 'Healthy');
    view.innerHTML = `<div class="kpis">
      ${kpi('Out of stock', data.summary.outOfStock, 'No units left')}${kpi('Low stock', data.summary.lowStock, 'At or below reorder point')}
      ${kpi('Units to order', num(need.reduce((a, p) => a + p.suggested, 0)), 'Covers lead time + 30 days')}
      ${kpi('Reorder cost', money(need.reduce((a, p) => a + p.reorderCost, 0)), 'Estimated at cost price')}</div>
      <div class="card"><div class="tools">${chips('status', ['Needs action', 'Out of Stock', 'Low Stock', 'Healthy', 'All'])}</div><div id="tbl"></div>
      <p class="note">Reorder point = average daily sales × lead time + safety stock. Changing the period changes the sales average.</p></div>`;
    table($('#tbl'), 'shortage', [nameCol, col('Stock', 'stock'), col('Reorder point', 'reorderPoint'), col('Days left', 'daysCover', v => num(v, 1)),
      col('Order qty', 'suggested'), statusCol, actionCol([['reorder', 'Receive stock']])],
      () => data.products.filter(p => filters.status === 'All' || (filters.status === 'Needs action' ? p.status !== 'Healthy' : p.status === filters.status)));
  },
  turnover() {
    const s = data.summary;
    view.innerHTML = `<div class="kpis">${kpi('Overall turnover', num(s.turnover, 1) + '×', 'Annualised')}
      ${kpi('Days of inventory', s.turnover > 0 ? num(365 / s.turnover) : '—', 'Average days to sell stock')}
      ${kpi('Cost of goods sold', money(data.products.reduce((a, p) => a + p.cogs, 0)), `Last ${data.days} days`)}
      ${kpi('Current stock value', money(s.stockValue), 'At cost price')}</div>
      <div class="two">${card('Turnover by category', Charts.bars(data.categories.map(c => [c.category, c.turnover]), v => num(v, 1) + '×'))}
      ${card('Stock value by category', Charts.bars(data.categories.map(c => [c.category, c.stockValue]), money))}</div>
      <div class="card"><h2>Product turnover</h2><div id="tbl"></div><p class="note">Turnover = cost of goods sold ÷ average inventory value × (365 ÷ days).</p></div>`;
    table($('#tbl'), 'turnover', [nameCol, col('COGS', 'cogs', money), col('Avg stock', 'avgStock'), col('Turnover', 'turnover', v => num(v, 1) + '×'),
      col('Days of inventory', 'daysInventory'), speedCol], () => data.products);
  },
  async forecast() {
    if (!data.products.length) { view.innerHTML = card('Demand forecast', '<p class="empty">Add a product first.</p>'); return; }
    if (!find(filters.product)) filters.product = data.products[0].id;
    const asked = `forecast?id=${filters.product}&weeks=${filters.weeks}`;
    const f = await api(asked);
    if (page() !== 'forecast' || asked !== `forecast?id=${filters.product}&weeks=${filters.weeks}`) return;
    view.innerHTML = `<div class="card"><div class="tools">
      <select id="fp" aria-label="Product" style="flex:1">${data.products.map(p => `<option value="${p.id}" ${p.id === filters.product ? 'selected' : ''}>${esc(p.name)} (${esc(p.sku)})</option>`).join('')}</select>
      <select id="fw" aria-label="Forecast length">${[2, 4, 8, 12].map(w => `<option value="${w}" ${w === filters.weeks ? 'selected' : ''}>Next ${w} weeks</option>`).join('')}</select></div></div>` +
      (f.enough ? `<div class="kpis">${kpi('Expected demand', num(f.total) + ' units', `Next ${filters.weeks} weeks`)}
        ${kpi('Weekly trend', (f.trendPerWeek >= 0 ? '▲ ' : '▼ ') + num(Math.abs(f.trendPerWeek), 1), 'Units change per week')}
        ${kpi('Back test accuracy', f.accuracy == null ? '—' : num(f.accuracy) + '%', 'Last 4 weeks')}
        ${kpi('Suggested purchase', num(f.recommended) + ' units', `Stock ${f.stock} · safety ${f.safety}`)}</div>
        <div class="card"><h2>Weekly demand</h2><div id="chart" data-label="Weekly sales history and forecast"></div>
        <div class="legend"><span><i style="background:#3454d1"></i>Actual sales</span><span><i style="background:#d97706"></i>Forecast (dashed) and likely range</span></div></div>
        <div class="card"><h2>Forecast table</h2><div id="tbl"></div><p class="note">Method: Holt linear trend smoothing on weekly sales. The range is approximate (about 80%).</p></div>`
        : card('Not enough history', '<p class="empty">A forecast needs at least 4 full weeks of history for this product.</p>'));
    $('#fp').onchange = e => { filters.product = Number(e.target.value); show(); };
    $('#fw').onchange = e => { filters.weeks = Number(e.target.value); show(); };
    if (!f.enough) return;
    chart = () => Charts.forecast($('#chart'), f.history, f.forecast);
    chart();
    table($('#tbl'), 'forecast', [{ label: 'Week starting', html: r => shortDate(r.week) }, col('Expected units', 'units'), col('Low', 'low'), col('High', 'high')], () => f.forecast, false);
  },
  import() {
    const box = (id, title, help, extra = '') => `<form class="card form" id="${id}"><h2>${title}</h2><p class="note" style="margin:0">${help}</p>
      <button type="button" class="btn ghost" data-act="template" data-id="${id}">Download template</button>${extra}
      <label>CSV file<input type="file" name="file" accept=".csv,text/csv" required></label>
      <div class="error" role="status"></div><button class="btn" type="submit">Upload</button></form>`;
    view.innerHTML = `<div class="two">${box('impProducts', '1. Products list', 'Columns: sku, name, category, supplier, cost, price, safety, leadDays, stock. An existing SKU is updated, but its stock is not changed.')}
      ${box('impMovements', '2. Sales and purchases', 'Columns: date, sku, type (IN or OUT), qty, note. Import products first.',
        `<label>What is in this file?<select name="mode"><option value="history">Old history, before products were added (stock stays same)</option><option value="new">New entries, on or after the added date (stock changes)</option></select></label>`)}</div>
      <p class="note">In Excel use File → Save As → CSV. Dates: DD-MM-YYYY or YYYY-MM-DD. Upload each file only once.</p>
      ${card('Remove all inventory data', '<p class="note" style="margin:0 0 14px">Deletes every product and movement, including sample data. Do this before adding your own data.</p><button class="btn danger" data-act="clear">Delete all data</button>')}`;
    const wire = (id, path) => onSubmit($('#' + id), async d => {
      if (!/\.csv$/i.test(d.file.name)) throw new Error('Choose a .csv file. In Excel use Save As → CSV.');
      const res = await api(path, { csv: await d.file.text(), mode: d.mode || '' });
      data = await api('report?days=' + $('#period').value);
      moves = null;
      $('#' + id).reset();
      return res.message;
    });
    wire('impProducts', 'import/products');
    wire('impMovements', 'import/movements');
  },
  reports() {
    view.innerHTML = `<div class="two">${Object.entries(REPORTS).map(([k, r]) => card(r[0], `<p class="note" style="margin:0 0 14px">${r[1]}</p><button class="btn" data-act="export" data-id="${k}">Download CSV</button>`)).join('')}
      ${card('Print summary', `<p class="note" style="margin:0 0 14px">Print the dashboard or save it as PDF.</p><button class="btn ghost" data-act="print">Open dashboard and print</button>`)}</div>`;
  },
  settings() {
    view.innerHTML = `<div class="two"><form class="card form" id="profile"><h2>Profile</h2>
      <label>Full name<input name="name" required maxlength="60" value="${esc(me.name)}"></label>
      <label>Email<input value="${esc(me.email)}" disabled></label><div class="error" role="status"></div><button class="btn" type="submit">Save profile</button></form>
      <form class="card form" id="password"><h2>Change password</h2>
      <label>Current password<input name="current" type="password" required autocomplete="current-password"></label>
      <label>New password<input name="next" type="password" required minlength="8" autocomplete="new-password"></label>
      <div class="error" role="status"></div><button class="btn" type="submit">Update password</button></form></div>`;
    onSubmit($('#profile'), async d => { await api('profile', d); me = await api('me'); setUser(); return 'Profile saved.'; });
    onSubmit($('#password'), async d => { await api('password', d); $('#password').reset(); return 'Password updated.'; });
  }
};

/* ---------- Reports ---------- */
const REPORTS = {
  inventory: ['Inventory report', 'All products with stock and value.', ['sku', 'name', 'category', 'supplier', 'cost', 'price', 'stock', 'stockValue', 'status']],
  velocity: ['Product movement report', 'Fast, medium, slow and dead stock.', ['sku', 'name', 'sold', 'avgDaily', 'turnover', 'speed', 'lastSale']],
  shortage: ['Reorder report', 'Products that need restocking.', ['sku', 'name', 'supplier', 'stock', 'reorderPoint', 'suggested', 'reorderCost', 'status']],
  turnover: ['Turnover report', 'COGS, average stock and turnover.', ['sku', 'name', 'cogs', 'avgStock', 'turnover', 'daysInventory']],
  movements: ['Movement history', 'Every stock in and stock out entry.', ['date', 'sku', 'name', 'type', 'qty', 'note']]
};
async function exportCsv(kind) {
  const fields = REPORTS[kind][2];
  let rows = data.products;
  if (kind === 'movements') rows = await api('movements');
  if (kind === 'shortage') rows = rows.filter(p => p.status !== 'Healthy');
  const cell = v => {
    let s = String(v ?? '');
    if (typeof v === 'string' && /^[=+\-@]/.test(s)) s = "'" + s; // stops spreadsheet formulas
    return `"${s.replace(/"/g, '""')}"`;
  };
  const csv = [fields.join(','), ...rows.map(r => fields.map(f => cell(r[f])).join(','))].join('\r\n');
  const a = document.createElement('a');
  a.href = URL.createObjectURL(new Blob(['﻿' + csv], { type: 'text/csv' }));
  a.download = `stockvision-${kind}.csv`;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
  toast('Report downloaded');
}

function downloadTemplate(id) {
  const day = n => { const d = new Date(Date.now() - n * 86400000); return [d.getDate(), d.getMonth() + 1].map(x => String(x).padStart(2, '0')).join('-') + '-' + d.getFullYear(); };
  const lines = id === 'impProducts'
    ? ['sku,name,category,supplier,cost,price,safety,leadDays,stock', 'GR-101,Sugar 1kg,Grocery,Sharma Traders,40,48,20,3,100', 'GR-102,Wheat Flour 5kg,Grocery,Sharma Traders,190,230,10,4,50']
    : ['date,sku,type,qty,note', `${day(2)},GR-101,OUT,12,Sales`, `${day(1)},GR-101,OUT,9,Sales`];
  const a = document.createElement('a');
  a.href = URL.createObjectURL(new Blob([lines.join('\r\n')], { type: 'text/csv' }));
  a.download = id === 'impProducts' ? 'products-template.csv' : 'sales-template.csv';
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

/* ---------- Dialogs ---------- */
function dialog(title, fields, submitText, handler, danger) {
  modal.innerHTML = `<form><h2>${title}</h2><div class="fields">${fields}</div><div class="error" role="status"></div>
    <div class="end"><button type="button" class="btn ghost" data-close>Cancel</button><button type="submit" class="btn ${danger ? 'danger' : ''}">${submitText}</button></div></form>`;
  $('[data-close]', modal).onclick = () => modal.close();
  onSubmit($('form', modal), async d => {
    const message = await handler(d);
    modal.close();
    await reload();
    toast(message);
  });
  modal.showModal();
}
const input = (label, name, value = '', attrs = '', cls = '') => `<label class="${cls}">${label}<input name="${name}" value="${esc(value)}" required ${attrs}></label>`;

function productDialog(p) {
  dialog(p ? 'Edit product' : 'Add product',
    input('SKU', 'sku', p?.sku, 'maxlength="20"') + input('Product name', 'name', p?.name, 'maxlength="80"') +
    input('Category', 'category', p?.category, 'maxlength="40"') + input('Supplier', 'supplier', p?.supplier, 'maxlength="60"') +
    input('Cost price (₹)', 'cost', p?.cost, 'type="number" min="0.01" step="0.01"') + input('Selling price (₹)', 'price', p?.price, 'type="number" min="0.01" step="0.01"') +
    input('Safety stock', 'safety', p?.safety ?? 10, 'type="number" min="0"') + input('Lead time (days)', 'leadDays', p?.leadDays ?? 7, 'type="number" min="0" max="365"') +
    (p ? '' : input('Opening stock', 'stock', 0, 'type="number" min="0"', 'full')),
    'Save product', async d => { await api(p ? 'products/update' : 'products', p ? { ...d, id: p.id } : d); return p ? 'Product updated' : 'Product added'; });
}

function stockDialog(p, type = 'IN', qty = '') {
  if (!data.products.length) return toast('Add a product first', true);
  const now = new Date(), today = new Date(now - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
  dialog('Record stock movement',
    `<label class="full">Product<select name="id">${data.products.map(x => `<option value="${x.id}" ${x.id === p?.id ? 'selected' : ''}>${esc(x.name)} — ${x.stock} in stock</option>`).join('')}</select></label>
    <label>Type<select name="type"><option value="IN" ${type === 'IN' ? 'selected' : ''}>Stock in (purchase)</option><option value="OUT" ${type === 'OUT' ? 'selected' : ''}>Stock out (sale)</option></select></label>` +
    input('Quantity', 'qty', qty, 'type="number" min="1"') + input('Date', 'date', today, `type="date" max="${today}"`) +
    '<label>Note<input name="note" maxlength="100"></label>',
    'Save movement', async d => { await api('movements', d); return 'Stock updated'; });
}

/* ---------- Actions ---------- */
view.addEventListener('click', e => {
  const b = e.target.closest('[data-act], [data-filter]');
  if (!b) return;
  if (b.dataset.filter) {
    filters[b.dataset.filter] = b.dataset.value;
    Object.values(tables).forEach(t => t.page = 0);
    return show();
  }
  const { act, id } = b.dataset, p = find(id);
  if (act === 'add') productDialog();
  if (act === 'edit') productDialog(p);
  if (act === 'stock') stockDialog(p, p ? 'OUT' : 'IN');
  if (act === 'reorder') stockDialog(p, 'IN', p.suggested || '');
  if (act === 'delete') dialog('Delete product?', `<p class="full"><b>${esc(p.name)}</b> and its movement history will be permanently deleted.</p>`,
    'Delete', async () => { await api('products/delete', { id: p.id }); return 'Product deleted'; }, true);
  if (act === 'template') downloadTemplate(id);
  if (act === 'clear') dialog('Delete all inventory data?', '<p class="full">All products and movements will be removed. A copy is kept in the data folder.</p>' + input('Type DELETE to confirm', 'confirm', '', 'autocomplete="off"', 'full'),
    'Delete all', async d => { await api('data/clear', d); return 'All inventory data deleted'; }, true);
  if (act === 'export') exportCsv(id).catch(err => toast(err.message, true));
  if (act === 'print') { location.hash = 'dashboard'; setTimeout(() => window.print(), 400); }
});

/* ---------- Routing ---------- */
const page = () => PAGES[location.hash.slice(1)] ? location.hash.slice(1) : 'dashboard';

async function show() {
  if (!data) return; // pages are drawn after the first load finishes
  const name = page();
  chart = null;
  $('#pageTitle').textContent = PAGES[name][1];
  $('#period').hidden = ['movements', 'forecast', 'import', 'settings'].includes(name);
  $('#nav').innerHTML = Object.entries(PAGES).map(([k, [icon, label]]) => `<a class="nav ${k === name ? 'on' : ''}" href="#${k}">${icon} ${label}</a>`).join('');
  try { await render[name](); }
  catch (err) { view.innerHTML = card('Could not load this page', `<p class="error">${esc(err.message)}</p><button class="btn" id="retry">Try again</button>`); $('#retry').onclick = () => reload().catch(x => toast(x.message, true)); }
}

async function reload() {
  data = await api('report?days=' + $('#period').value);
  moves = null;
  await show();
}

function drawer(open) { $('#side').classList.toggle('open', open); $('#scrim').hidden = !open; }
function setUser() { $('#avatar').textContent = me.name.charAt(0).toUpperCase(); }

$('#menu').onclick = () => drawer(true);
$('#scrim').onclick = () => drawer(false);
$('#side').addEventListener('click', e => { if (e.target.closest('a')) drawer(false); });
$('#period').onchange = () => reload().catch(err => toast(err.message, true));
$('#logout').onclick = async () => {
  try { await api('logout', {}); location.href = '/'; } catch (err) { toast(err.message, true); }
};
window.addEventListener('hashchange', () => { drawer(false); window.scrollTo(0, 0); show(); });
let resizeTimer;
window.addEventListener('resize', () => { clearTimeout(resizeTimer); resizeTimer = setTimeout(() => chart?.(), 150); });
// Going back after logout must not show a cached dashboard.
window.addEventListener('pageshow', e => { if (e.persisted) location.reload(); });

(async () => {
  try { me = await api('me'); setUser(); await reload(); }
  catch (err) { view.innerHTML = `<p class="empty">${esc(err.message)}</p>`; }
})();
