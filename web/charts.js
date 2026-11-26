/** Small SVG charts. Width follows the container so text stays readable on phones. */
const Charts = {
  frame(el, max, labels) {
    const W = Math.max(260, el.clientWidth), H = 240, L = 40, B = 24, T = 10;
    const nice = Math.max(4, (() => { const p = 10 ** Math.floor(Math.log10(max || 1)); return Math.ceil((max || 1) / p) * p; })());
    const x = i => L + (labels.length < 2 ? 0 : i * (W - L - 8) / (labels.length - 1));
    const y = v => T + (H - T - B) * (1 - v / nice);
    let g = '';
    for (let k = 0; k <= 4; k++) {
      const v = nice * k / 4;
      g += `<line x1="${L}" x2="${W - 8}" y1="${y(v)}" y2="${y(v)}" stroke="#e3e8f2"/><text x="${L - 6}" y="${y(v) + 4}" text-anchor="end">${Math.round(v)}</text>`;
    }
    const step = Math.max(1, Math.ceil(labels.length / (W / 75)));
    labels.forEach((l, i) => {
      if (i % step === 0) g += `<text x="${x(i)}" y="${H - 6}" text-anchor="${i === 0 ? 'start' : x(i) > W - 40 ? 'end' : 'middle'}">${esc(l)}</text>`;
    });
    return { W, H, x, y, g };
  },
  path: (points, f) => points.map(([i, v], k) => `${k ? 'L' : 'M'}${f.x(i)},${f.y(v)}`).join(''),
  draw(el, f, body) {
    el.innerHTML = `<svg class="chart" viewBox="0 0 ${f.W} ${f.H}" role="img" aria-label="${esc(el.dataset.label || 'Chart')}">${f.g}${body}</svg>`;
  },
  dot: (f, i, v, color, tip) => `<circle cx="${f.x(i)}" cy="${f.y(v)}" r="3" fill="${color}"/><circle cx="${f.x(i)}" cy="${f.y(v)}" r="9" fill="transparent"><title>${esc(tip)}</title></circle>`,
  movement(el, trend) {
    const f = this.frame(el, Math.max(...trend.map(t => Math.max(t.sold, t.received))), trend.map(t => shortDate(t.date)));
    const line = (key, color, dash) => `<path d="${this.path(trend.map((t, i) => [i, t[key]]), f)}" fill="none" stroke="${color}" stroke-width="2" ${dash}/>` +
      trend.map((t, i) => this.dot(f, i, t[key], color, `${shortDate(t.date)}: ${t[key]} ${key}`)).join('');
    this.draw(el, f, line('sold', '#3454d1', '') + line('received', '#d97706', 'stroke-dasharray="5 4"'));
  },
  forecast(el, history, future) {
    const all = [...history, ...future], n = history.length;
    const f = this.frame(el, Math.max(1, ...history.map(h => h.units), ...future.map(h => h.high)), all.map(a => shortDate(a.week)));
    let body = '';
    if (future.length) {
      const band = [...future.map((p, i) => [n + i, p.high]), ...future.map((p, i) => [n + i, p.low]).reverse()];
      body += `<path d="${this.path(band, f)}Z" fill="#d97706" opacity=".18"/>`;
      body += `<path d="${this.path([[n - 1, history[n - 1].units], ...future.map((p, i) => [n + i, p.units])], f)}" fill="none" stroke="#d97706" stroke-width="2.5" stroke-dasharray="6 4"/>`;
    }
    body += `<path d="${this.path(history.map((h, i) => [i, h.units]), f)}" fill="none" stroke="#3454d1" stroke-width="2.5"/>`;
    body += history.map((h, i) => this.dot(f, i, h.units, '#3454d1', `Week of ${shortDate(h.week)}: ${h.units} sold`)).join('');
    body += future.map((p, i) => this.dot(f, n + i, p.units, '#d97706', `Week of ${shortDate(p.week)}: ${Math.round(p.units)} expected`)).join('');
    this.draw(el, f, body);
  },
  bars(rows, format) {
    const max = Math.max(...rows.map(r => r[1]), 0.0001);
    return rows.map(([name, v]) => `<div class="hbar"><span>${esc(name)}</span><div><i style="width:${v / max * 100}%"></i></div><b>${esc(format(v))}</b></div>`).join('') || '<p class="empty">No data yet</p>';
  }
};
function shortDate(iso) { return new Date(iso + 'T00:00:00').toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }); }
