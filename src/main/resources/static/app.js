// iOS Safari only applies :active (the pressed look) once some touch listener exists.
document.addEventListener('touchstart', function () {}, { passive: true });
(function () {
  'use strict';

  var TZ = 'Asia/Amman';            // the syndicate's clock; every time on the page is the one on its picture
  var AMMAN_OFFSET = 3 * 3600e3;    // Jordan keeps UTC+3 all year (since 2022), used to find its midnights
  var DAY = 86400e3;
  var REFRESH = 60e3;

  var NAMES = { k24: '24 karat', k21: '21 karat', k18: '18 karat' };
  var OTHER = { sell: 'buy', buy: 'sell' };
  var WORD = { sell: 'Sell', buy: 'Buy' };

  var data = null;                  // the last answer from /api/prices
  var all = [];                     // every post, oldest first, each with .t (ms)
  var posts = [];                   // the posts with a price for the chosen karat and side
  var karat = readPref('gold.karat', ['k24', 'k21', 'k18'], 'k21');
  var side = readPref('gold.side', ['sell', 'buy'], 'sell');
  var shownId = null;               // the post the price shows, to light it up when a new one arrives
  var fetchedAt = null;
  var offline = false;              // the last fetch failed: what's shown is as of fetchedAt
  var range = readRange();
  var $ = function (id) { return document.getElementById(id); };

  // Small line icons in the text's own colour, drawn on a 16-unit grid.
  var ICONS = {
    clock: '<circle cx="8" cy="8" r="6.2"/><path d="M8 4.6V8l2.4 1.6"/>',
    day: '<rect x="2.2" y="3.2" width="11.6" height="10.6" rx="2"/><path d="M2.2 6.8h11.6M5.4 1.8v2.8M10.6 1.8v2.8"/>',
    out: '<path d="M9.5 2.5h4v4M13.5 2.5l-6 6M12 9.5v3a1 1 0 0 1-1 1H3.5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h3"/>',
    warn: '<path d="M8 2.2l6.3 11.1H1.7z"/><path d="M8 6.6v3M8 11.5v.2"/>'
  };
  function icon(name) {
    var s = document.createElement('span');
    s.className = 'ic';
    s.setAttribute('aria-hidden', 'true');
    s.innerHTML = '<svg viewBox="0 0 16 16">' + ICONS[name] + '</svg>';
    return s;
  }
  // An icon followed by a few words, as one inline group.
  function iconText(el, name, text) {
    el.textContent = '';
    el.appendChild(icon(name));
    el.appendChild(document.createTextNode(text));
  }

  // ── formatting ──

  var fmtTime = new Intl.DateTimeFormat('en-GB', { timeZone: TZ, hour: '2-digit', minute: '2-digit', hour12: false });
  var fmtWeekday = new Intl.DateTimeFormat('en-GB', { timeZone: TZ, weekday: 'short' });
  var fmtParts = new Intl.DateTimeFormat('en-GB', { timeZone: TZ, day: 'numeric', month: 'numeric', weekday: 'short' });
  var MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  // en-GB writes September as "Sept"; three letters for every month keeps the axis even.
  function parts(t) { var o = {}; fmtParts.formatToParts(t).forEach(function (x) { o[x.type] = x.value; }); return o; }
  var fmtMonth = { format: function (t) { return MONTHS[+parts(t).month - 1]; } };
  var fmtDayMonth = { format: function (t) { var o = parts(t); return +o.day + ' ' + MONTHS[+o.month - 1]; } };
  var fmtFull = { format: function (t) { var o = parts(t); return o.weekday + ' ' + (+o.day) + ' ' + MONTHS[+o.month - 1]; } };

  function n3(v) { return v.toFixed(3); }
  function dayStart(t) { return Math.floor((t + AMMAN_OFFSET) / DAY) * DAY - AMMAN_OFFSET; }
  function sameDay(a, b) { return dayStart(a) === dayStart(b); }
  function when(t, now) {
    if (sameDay(t, now)) { return fmtTime.format(t); }
    if (sameDay(t, now - DAY)) { return 'yesterday ' + fmtTime.format(t); }
    if (now - t < 6 * DAY) { return fmtWeekday.format(t) + ' ' + fmtTime.format(t); }
    return fmtDayMonth.format(t) + ' ' + fmtTime.format(t);
  }
  function ago(t, now) {
    var m = Math.max(0, Math.round((now - t) / 60e3));
    if (m < 1) { return 'just now'; }
    if (m < 60) { return m + ' min ago'; }
    var h = Math.floor(m / 60);
    if (h < 24) { return h + ' h ago'; }
    var d = Math.round(h / 24);
    return d === 1 ? 'a day ago' : d + ' days ago';
  }
  // The chosen karat's price on a post: the chosen side, or the side asked for.
  function val(p, s) {
    var x = p && p[karat] && p[karat][s || side];
    return typeof x === 'number' ? x : null;
  }
  function postTime(p) { return Date.parse(p.stampedAt || p.postedAt); }
  function clock() {
    // The server's clock, carried forward from when it answered, so "31 min ago" never depends on the phone's.
    if (!data || !data.now || fetchedAt === null) { return Date.now(); }
    return Date.parse(data.now) + (Date.now() - fetchedAt);
  }

  // A signed change as an arrow and a number, coloured by direction (the arrow says it too, not only the colour).
  function delta(el, d) {
    el.textContent = '';
    if (d === null || d === undefined || isNaN(d)) { el.className = el.className.replace(/ ?\b(up|down|flat)\b/g, ''); return; }
    var cls = Math.abs(d) < .0005 ? 'flat' : d > 0 ? 'up' : 'down';
    el.className = el.className.replace(/ ?\b(up|down|flat)\b/g, '') + ' ' + cls;
    if (cls === 'flat') { el.appendChild(document.createTextNode('±0')); return; }
    var a = document.createElement('span');
    a.className = 'arrow';
    a.setAttribute('aria-hidden', 'true');
    a.textContent = d > 0 ? '▲' : '▼';
    el.appendChild(a);
    el.appendChild(document.createTextNode((d > 0 ? '+' : '−') + n3(Math.abs(d))));
  }

  // ── loading ──

  function load() {
    return fetch('/api/prices', { cache: 'no-store', credentials: 'same-origin' })
      .then(function (r) { return r.ok ? r.json() : Promise.reject(new Error(String(r.status))); })
      .then(function (answer) {
        data = answer;
        fetchedAt = Date.now();
        offline = false;
        all = collect(answer);
        posts = all.filter(function (p) { return val(p) !== null; });
        render();
      })
      .catch(function () {
        offline = true;
        renderStatus(clock());
      });
  }

  function collect(answer) {
    var list = (answer.history || []).slice();
    if (answer.latest && !list.some(function (p) { return p.id === answer.latest.id; })) { list.push(answer.latest); }
    list = list.filter(function (p) { return p && (p.k24 || p.k21 || p.k18); });
    list.forEach(function (p) { p.t = postTime(p); });
    list.sort(function (a, b) { return a.t - b.t; });
    return list;
  }

  // ── drawing ──

  function render() {
    var now = clock();
    renderPicks();
    renderHero(now);
    renderOthers();
    renderChart();
    renderLinks();
    renderStatus(now);
  }

  function renderPicks() {
    document.querySelectorAll('#karats button').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.k === karat)); });
    document.querySelectorAll('#sides button').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.s === side)); });
    $('herolabel').textContent = NAMES[karat] + (side === 'sell' ? ', what shops charge per gram' : ', what shops pay per gram');
    $('charttitle').textContent = NAMES[karat] + ' over time';
    $('otherside').textContent = WORD[OTHER[side]];
  }

  function renderHero(now) {
    var latest = posts[posts.length - 1];
    var price = $('price');
    price.textContent = '';
    if (!latest) {
      var w = document.createElement('span');
      w.className = 'whole';
      w.textContent = '–';
      price.appendChild(w);
      $('posted').textContent = 'No price yet';
      $('buy').textContent = '–';
      ['movepost', 'moveday'].forEach(function (id) { $(id).hidden = true; });
      return;
    }
    var s = n3(val(latest)), dot = s.indexOf('.');
    var whole = document.createElement('span'); whole.className = 'whole'; whole.textContent = s.slice(0, dot);
    var fils = document.createElement('span'); fils.className = 'fils'; fils.textContent = s.slice(dot);
    var unit = document.createElement('span'); unit.className = 'unit'; unit.textContent = 'JD';
    price.appendChild(whole); price.appendChild(fils); price.appendChild(unit);
    price.setAttribute('aria-label', s + ' Jordanian dinars per gram');
    if (shownId && shownId !== latest.id) {
      price.classList.remove('fresh'); void price.offsetWidth; price.classList.add('fresh');
    }
    shownId = latest.id;

    // Since the post before this one.
    var prev = posts[posts.length - 2];
    var mp = $('movepost');
    mp.hidden = !prev;
    if (prev) {
      delta(mp.querySelector('.delta'), val(latest) - val(prev));
      iconText(mp.querySelector('.since'), 'clock', when(prev.t, latest.t).replace('yesterday', 'Yest.'));
      mp.title = 'Since the price before, at ' + when(prev.t, latest.t);
    }
    // Since the last post of the day before.
    var base = null;
    for (var i = posts.length - 1; i >= 0; i--) { if (posts[i].t < dayStart(latest.t)) { base = posts[i]; break; } }
    var md = $('moveday');
    md.hidden = !base;
    if (base) {
      delta(md.querySelector('.delta'), val(latest) - val(base));
      iconText(md.querySelector('.since'), 'day', sameDay(latest.t, now) ? '1 day' : fmtWeekday.format(latest.t));
      md.title = sameDay(latest.t, now) ? "Since yesterday's last price" : 'Over ' + fmtWeekday.format(latest.t);
    }
    var other = val(latest, OTHER[side]);
    $('buy').textContent = other === null ? '–' : n3(other);
    renderPosted(now);
  }

  function renderPosted(now) {
    var latest = posts[posts.length - 1];
    if (!latest) { return; }
    var el = $('posted');
    iconText(el, 'clock', when(latest.t, now) + ' · ' + ago(latest.t, now));
    el.title = 'Posted ' + when(latest.t, now) + ', Amman time';
  }

  function renderOthers() {
    var box = $('others');
    box.textContent = '';
    var latest = posts[posts.length - 1];
    ['k24', 'k21', 'k18'].filter(function (k) { return k !== karat; }).forEach(function (k) {
      var price = function (p, s) { var x = p && p[k] && p[k][s || side]; return typeof x === 'number' ? x : null; };
      var row = document.createElement('button'); row.type = 'button'; row.className = 'row';
      row.setAttribute('aria-label', 'Show ' + NAMES[k]);
      var name = document.createElement('span'); name.className = 'name'; name.textContent = k.slice(1) + 'K';
      var sell = document.createElement('span'); sell.className = 'sell';
      var buy = document.createElement('span'); buy.className = 'rbuy';
      var move = document.createElement('span'); move.className = 'rmove';
      var now = price(latest);
      if (now !== null) {
        sell.textContent = n3(now);
        var u = document.createElement('span'); u.className = 'unit'; u.textContent = 'JD'; sell.appendChild(u);
        var other = price(latest, OTHER[side]);
        buy.textContent = other === null ? '' : WORD[OTHER[side]] + ' ' + n3(other);
        var before = null;
        for (var i = all.length - 1; i >= 0; i--) {
          if (all[i].t < latest.t && price(all[i]) !== null) { before = all[i]; break; }
        }
        if (before) { delta(move, now - price(before)); }
      } else {
        sell.textContent = '–';
        buy.textContent = '';
      }
      row.appendChild(name); row.appendChild(sell); row.appendChild(buy); row.appendChild(move);
      row.onclick = function () { choose(k, side); };
      box.appendChild(row);
    });
  }

  function renderLinks() {
    var nav = $('links');
    nav.textContent = '';
    var latest = data && data.latest;
    if (!latest) { return; }
    if (latest.image) {
      var b = document.createElement('button');
      b.type = 'button';
      var img = document.createElement('img'); img.src = latest.image; img.alt = ''; img.loading = 'lazy';
      b.appendChild(img);
      b.setAttribute('aria-label', 'The official price picture'); b.title = 'The official price picture';
      b.onclick = function () {
        $('photoimg').src = latest.image;
        var d = $('photo');
        if (d.showModal) { d.showModal(); } else { window.open(latest.image, '_blank', 'noopener'); }
      };
      nav.appendChild(b);
    }
    if (latest.url) {
      var a = document.createElement('a');
      a.href = latest.url; a.target = '_blank'; a.rel = 'noopener';
      a.appendChild(icon('out'));
      a.setAttribute('aria-label', 'The post on Facebook'); a.title = 'The post on Facebook';
      nav.appendChild(a);
    }
  }

  // Whether the price is current: a calm dot when Facebook answers, a warning when it or Gold's server doesn't.
  // Its words show on hover, and on a tap for a few seconds.
  function renderStatus(now) {
    var last = data && data.lastCheck ? Date.parse(data.lastCheck) : null;
    var stale = data && data.status && data.status !== 'ok';
    var bad = offline || stale;
    var text = offline ? "Can't reach Gold's server" + (fetchedAt ? '; prices as of ' + fmtTime.format(fetchedAt) : '')
      : stale ? "Facebook hasn't answered" + (last ? ' since ' + when(last, now) : ' for a while') + '; a newer price may be missing'
      : last ? 'Checked Facebook ' + ago(last, now) : 'Checking Facebook';
    $('field').classList.toggle('fail', !!stale);
    var b = $('status');
    b.classList.toggle('bad', !!bad);
    b.title = text;
    b.setAttribute('aria-label', text);
    if (b.dataset.shown !== String(!!bad)) {
      b.dataset.shown = String(!!bad);
      b.textContent = '';
      if (bad) { b.appendChild(icon('warn')); } else { var dot = document.createElement('span'); dot.className = 'live'; b.appendChild(dot); }
    }
    $('statustip').textContent = text;
  }
  var tipTimer = null;
  $('status').addEventListener('click', function (e) {
    e.stopPropagation();
    var tip = $('statustip');
    tip.hidden = !tip.hidden;
    clearTimeout(tipTimer);
    if (!tip.hidden) { tipTimer = setTimeout(function () { tip.hidden = true; }, 5000); }
  });
  document.addEventListener('click', function () { $('statustip').hidden = true; });

  // ── the chart: the chosen price as a step line, since a price holds until the next post ──

  var SVG = 'http://www.w3.org/2000/svg';
  var chartState = null;

  function el(name, attrs, parent) {
    var e = document.createElementNS(SVG, name);
    for (var k in attrs) { e.setAttribute(k, attrs[k]); }
    if (parent) { parent.appendChild(e); }
    return e;
  }

  function niceStep(span, want) {
    var raw = span / want, mag = Math.pow(10, Math.floor(Math.log10(raw)));
    var steps = [1, 2, 5, 10];
    for (var i = 0; i < steps.length; i++) { if (steps[i] * mag >= raw) { return steps[i] * mag; } }
    return 10 * mag;
  }

  function xTicks(t0, t1, days) {
    var out = [], d, label;
    var span = (t1 - t0) / DAY;
    if (span <= 10) {
      for (d = dayStart(t0) + DAY; d < t1; d += DAY) { out.push({ t: d, label: fmtWeekday.format(d) }); }
    } else if (span <= 45) {
      // Mondays.
      for (d = dayStart(t0) + DAY; d < t1; d += DAY) {
        if (fmtWeekday.format(d) === 'Mon') { out.push({ t: d, label: fmtDayMonth.format(d) }); }
      }
    } else {
      var every = span > 240 ? 2 : 1, k = 0;
      for (d = dayStart(t0) + DAY; d < t1; d += DAY) {
        if (fmtDayMonth.format(d).split(' ')[0] === '1') {
          if (k++ % every === 0) { out.push({ t: d, label: fmtMonth.format(d) }); }
        }
      }
    }
    return out;
  }

  function renderChart() {
    var box = $('chart');
    var latest = posts[posts.length - 1];
    box.textContent = '';
    chartState = null;
    document.querySelectorAll('#ranges button').forEach(function (b) { b.setAttribute('aria-pressed', String(+b.dataset.r === range)); });
    var sum = $('chartsum');
    sum.textContent = '';
    if (posts.length < 2) {
      var e = document.createElement('div'); e.className = 'empty';
      e.textContent = posts.length ? 'The chart starts with the next post.' : 'No prices yet.';
      box.appendChild(e);
      return;
    }
    var now = Math.max(clock(), latest.t);
    var t0 = range ? now - range * DAY : posts[0].t;
    t0 = Math.max(t0, posts[0].t);
    // The post in force when the window opens, then every post inside it.
    var vis = [];
    for (var i = 0; i < posts.length; i++) {
      if (posts[i].t <= t0) { vis = [posts[i]]; } else { vis.push(posts[i]); }
    }
    var first = vis[0];
    var startVal = val(first), endVal = val(latest);

    // Summary: the change over the window, and its low and high.
    var lo = vis[0], hi = vis[0];
    vis.forEach(function (p) { if (val(p) < val(lo)) { lo = p; } if (val(p) > val(hi)) { hi = p; } });
    var d = endVal - startVal;
    var b = document.createElement('b'); delta(b, d);
    sum.appendChild(b);
    var pct = startVal ? (d / startVal * 100) : 0;
    var word = { 7: 'this week', 30: 'this month', 90: 'in 3 months', 0: 'since ' + fmtDayMonth.format(posts[0].t) }[range];
    if (Math.abs(d) >= .0005) { sum.appendChild(document.createTextNode(' (' + (pct > 0 ? '+' : '−') + Math.abs(pct).toFixed(1) + '%)')); }

    var W = box.clientWidth, H = box.clientHeight;
    var m = { l: 2, r: 46, t: 18, b: 24 };
    var pw = W - m.l - m.r, ph = H - m.t - m.b;
    var vmin = val(lo), vmax = val(hi);
    if (vmax - vmin < .2) { vmin -= .1; vmax += .1; }
    // Room above the high and below the low for their labels, in pixels, so they never touch an axis.
    var per = (vmax - vmin) / Math.max(40, ph - 40);
    var y0 = vmin - 20 * per, y1 = vmax + 20 * per;
    var step = niceStep(y1 - y0, 4);
    var X = function (t) { return m.l + (t - t0) / (now - t0) * pw; };
    var Y = function (v) { return m.t + (1 - (v - y0) / (y1 - y0)) * ph; };

    var svg = el('svg', { viewBox: '0 0 ' + W + ' ' + H, role: 'img',
      'aria-label': NAMES[karat] + ' ' + side + ' price ' + word + ': from ' + n3(startVal) + ' to ' + n3(endVal) + ' JD, low ' + n3(val(lo)) + ', high ' + n3(val(hi)) + '.' });
    var gid = 'g' + Math.random().toString(36).slice(2, 8);
    var defs = el('defs', {}, svg);
    var lg = el('linearGradient', { id: gid, x1: 0, y1: 0, x2: 0, y2: 1 }, defs);
    el('stop', { offset: 0, 'stop-color': 'var(--line)', 'stop-opacity': .22 }, lg);
    el('stop', { offset: 1, 'stop-color': 'var(--line)', 'stop-opacity': 0 }, lg);

    // Grid and value ticks on the right.
    var precise = step < .1 ? 2 : step < 1 ? 1 : 0;
    var tickTop = m.t + 4;
    for (var v = Math.ceil(y0 / step) * step; v <= y1 + 1e-9; v += step) {
      var y = Math.round(Y(v)) + .5;
      if (y < tickTop) { continue; }
      el('line', { class: 'grid', x1: m.l, x2: m.l + pw, y1: y, y2: y }, svg);
      el('text', { class: 'tick', x: W - m.r + 8, y: y + 4 }, svg).textContent = v.toFixed(precise);
    }
    xTicks(t0, now, range).forEach(function (tk) {
      var x = X(tk.t);
      if (x < m.l + 14 || x > m.l + pw - 14) { return; }
      el('text', { class: 'tick', x: x, y: H - 6, 'text-anchor': 'middle' }, svg).textContent = tk.label;
    });

    // The step line, from the window's start to now.
    var path = 'M' + X(t0).toFixed(1) + ' ' + Y(val(first)).toFixed(1);
    for (var j = 1; j < vis.length; j++) {
      path += 'H' + X(vis[j].t).toFixed(1) + 'V' + Y(val(vis[j])).toFixed(1);
    }
    path += 'H' + X(now).toFixed(1);
    el('path', { d: path + 'V' + (m.t + ph) + 'H' + X(t0).toFixed(1) + 'Z', fill: 'url(#' + gid + ')' }, svg);
    el('path', { class: 'line', d: path }, svg);

    // The high and the low, labelled; the latest as a dot at the end.
    function mark(p, above) {
      // Centred on the point, or held inside the plot by its nearer end near either edge.
      var x = X(Math.max(p.t, t0)), anchor = 'middle';
      if (x < m.l + 40) { x = Math.max(m.l, x - 4); anchor = 'start'; }
      else if (x > m.l + pw - 40) { x = Math.min(m.l + pw, x + 4); anchor = 'end'; }
      el('text', { class: 'tick mark', x: x, y: above ? Y(val(p)) - 8 : Y(val(p)) + 16, 'text-anchor': anchor }, svg)
        .textContent = (above ? 'High ' : 'Low ') + n3(val(p));
    }
    if (hi !== lo) { mark(hi, true); mark(lo, false); }
    el('circle', { class: 'dot', cx: X(now), cy: Y(endVal), r: 4.5 }, svg);

    var cross = el('line', { class: 'cross', y1: m.t - 6, y2: m.t + ph, visibility: 'hidden' }, svg);
    var hot = el('circle', { class: 'dot', r: 5, visibility: 'hidden' }, svg);
    box.appendChild(svg);
    var tip = document.createElement('div'); tip.className = 'tip'; tip.hidden = true;
    box.appendChild(tip);
    chartState = { vis: vis, X: X, Y: Y, t0: t0, now: now, m: m, pw: pw, W: W, cross: cross, hot: hot, tip: tip, idx: -1 };
  }

  // Hover, touch and arrow keys all land on the nearest post.
  function showAt(i) {
    var s = chartState;
    if (!s || i < 0 || i >= s.vis.length) { return; }
    s.idx = i;
    var p = s.vis[i], x = s.X(Math.max(p.t, s.t0)), y = s.Y(val(p));
    s.cross.setAttribute('x1', x); s.cross.setAttribute('x2', x); s.cross.setAttribute('visibility', 'visible');
    s.hot.setAttribute('cx', x); s.hot.setAttribute('cy', y); s.hot.setAttribute('visibility', 'visible');
    s.tip.textContent = '';
    var bb = document.createElement('b'); bb.textContent = n3(val(p)) + ' JD';
    s.tip.appendChild(bb);
    var other = val(p, OTHER[side]);
    s.tip.appendChild(document.createTextNode((other === null ? '' : WORD[OTHER[side]] + ' ' + n3(other) + ' · ') +
      fmtFull.format(p.t) + ', ' + fmtTime.format(p.t)));
    s.tip.hidden = false;
    var tw = s.tip.offsetWidth;
    var left = x + 12 + tw > s.W - 4 ? x - 12 - tw : x + 12;
    s.tip.style.left = Math.max(0, left) + 'px';
  }
  function hide() {
    var s = chartState;
    if (!s) { return; }
    s.cross.setAttribute('visibility', 'hidden'); s.hot.setAttribute('visibility', 'hidden'); s.tip.hidden = true; s.idx = -1;
  }
  function nearest(clientX) {
    var s = chartState, r = $('chart').getBoundingClientRect(), x = clientX - r.left, best = 0, bd = Infinity;
    s.vis.forEach(function (p, i) { var dx = Math.abs(s.X(Math.max(p.t, s.t0)) - x); if (dx < bd) { bd = dx; best = i; } });
    return best;
  }
  var chartBox = $('chart');
  chartBox.tabIndex = 0;
  chartBox.addEventListener('pointermove', function (e) { if (chartState) { showAt(nearest(e.clientX)); } });
  chartBox.addEventListener('pointerdown', function (e) { if (chartState) { showAt(nearest(e.clientX)); } });
  chartBox.addEventListener('pointerleave', hide);
  chartBox.addEventListener('pointercancel', hide);
  chartBox.addEventListener('pointerup', function (e) { if (e.pointerType !== 'mouse') { setTimeout(hide, 1600); } });
  chartBox.addEventListener('blur', hide);
  chartBox.addEventListener('keydown', function (e) {
    if (!chartState) { return; }
    var i = chartState.idx < 0 ? chartState.vis.length - 1 : chartState.idx;
    if (e.key === 'ArrowLeft') { showAt(Math.max(0, i - 1)); e.preventDefault(); }
    if (e.key === 'ArrowRight') { showAt(Math.min(chartState.vis.length - 1, i + 1)); e.preventDefault(); }
    if (e.key === 'Escape') { hide(); }
  });

  function readRange() {
    try { var v = localStorage.getItem('gold.range'); if (v !== null && [7, 30, 90, 0].indexOf(+v) >= 0) { return +v; } } catch (e) { /* private mode */ }
    return 30;
  }
  function readPref(key, allowed, fallback) {
    try { var v = localStorage.getItem(key); if (allowed.indexOf(v) >= 0) { return v; } } catch (e) { /* private mode */ }
    return fallback;
  }
  function choose(k, s) {
    karat = k; side = s;
    try { localStorage.setItem('gold.karat', k); localStorage.setItem('gold.side', s); } catch (e) { /* private mode */ }
    posts = all.filter(function (p) { return val(p) !== null; });
    // A new choice is not a new price: don't flash it as one.
    shownId = null;
    render();
  }
  $('karats').addEventListener('click', function (e) { var b = e.target.closest('button'); if (b) { choose(b.dataset.k, side); } });
  $('sides').addEventListener('click', function (e) { var b = e.target.closest('button'); if (b) { choose(karat, b.dataset.s); } });
  $('ranges').addEventListener('click', function (e) {
    var b = e.target.closest('button');
    if (!b) { return; }
    range = +b.dataset.r;
    try { localStorage.setItem('gold.range', String(range)); } catch (err) { /* private mode */ }
    renderChart();
  });
  var lastW = 0;
  window.addEventListener('resize', function () { var w = chartBox.clientWidth; if (w !== lastW) { lastW = w; renderChart(); } });
  $('photo').addEventListener('click', function (e) { if (e.target === this) { this.close(); } });

  // ── notifications, only in the home-screen app (iOS allows them nowhere else), asked for from a tap ──

  function standalone() {
    return window.navigator.standalone === true || window.matchMedia('(display-mode: standalone)').matches;
  }

  function setUpPush() {
    if (!standalone() || !('serviceWorker' in navigator) || !('PushManager' in window) || !('Notification' in window)) { return; }
    navigator.serviceWorker.register('/sw.js').then(function (reg) {
      if (Notification.permission === 'granted') { subscribe(reg); return; }
      askForPush(reg, Notification.permission === 'denied');
    }).catch(function () {});
  }

  function askForPush(reg, denied) {
    var say = $('pushsay'), btn = $('pushon');
    btn.hidden = denied;
    say.hidden = !denied;
    say.textContent = denied ? 'Notifications are off for Gold. Turn them on in Settings › Notifications › Gold.' : '';
    btn.onclick = function () {
      // Straight from the tap, or iOS refuses to ask.
      Notification.requestPermission().then(function (p) {
        if (p === 'granted') {
          btn.hidden = true;
          subscribe(reg).then(function (ok) {
            say.hidden = false;
            say.textContent = ok ? "You'll get a notification with each new price." : "Notifications are allowed, but signing up didn't work. Gold tries again next time it opens.";
            setTimeout(function () { say.hidden = true; }, 6000);
          });
        } else { askForPush(reg, p === 'denied'); }
      });
    };
  }

  function subscribe(reg) {
    return fetch('/api/push/key', { credentials: 'same-origin', cache: 'no-store' })
      .then(function (r) { return r.ok ? r.json() : Promise.reject(new Error('no key')); })
      .then(function (answer) {
        var key = bytes(answer.key);
        return reg.pushManager.getSubscription().then(function (sub) {
          // Signed up with another key (the server's was replaced): sign up again, or nothing arrives.
          if (sub && sub.options.applicationServerKey && !same(new Uint8Array(sub.options.applicationServerKey), key)) {
            return sub.unsubscribe().then(function () { return null; });
          }
          return sub;
        }).then(function (sub) {
          return sub || reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: key });
        });
      })
      .then(function (sub) { return send('PUT', '/api/push/subscription', sub.toJSON()); })
      .then(function () { return true; })
      .catch(function () { return false; });
  }

  // The page has no login, so a plain request; if the server ever asks for a CSRF token, fetch one and retry.
  function send(method, path, body, token) {
    var headers = { 'Content-Type': 'application/json' };
    if (token) { headers[token.headerName] = token.token; }
    return fetch(path, { method: method, credentials: 'same-origin', headers: headers, body: JSON.stringify(body) })
      .then(function (r) {
        if (r.status === 403 && !token) {
          return fetch('/api/csrf', { credentials: 'same-origin' })
            .then(function (c) { return c.ok ? c.json() : Promise.reject(new Error('forbidden')); })
            .then(function (t) { return send(method, path, body, t); });
        }
        return r.ok ? r.json() : Promise.reject(new Error(String(r.status)));
      });
  }

  function bytes(b64url) {
    var s = atob(b64url.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((b64url.length + 3) % 4));
    var out = new Uint8Array(s.length);
    for (var i = 0; i < s.length; i++) { out[i] = s.charCodeAt(i); }
    return out;
  }

  function same(a, b) {
    if (a.length !== b.length) { return false; }
    for (var i = 0; i < a.length; i++) { if (a[i] !== b[i]) { return false; } }
    return true;
  }

  // ── keeping it current ──

  // Every minute while the page is in view; at once on coming back to it (the phone's app switcher).
  setInterval(function () { if (!document.hidden) { load(); } }, REFRESH);
  // "31 min ago" moves on between fetches.
  setInterval(function () { if (!document.hidden && data) { var now = clock(); renderPosted(now); renderStatus(now); } }, 20e3);
  document.addEventListener('visibilitychange', function () { if (!document.hidden) { load(); } });
  load();
  setUpPush();
})();
