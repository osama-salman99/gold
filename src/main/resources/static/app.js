// iOS Safari only applies :active (the pressed look) once some touch listener exists.
document.addEventListener('touchstart', function () {}, { passive: true });
(function () {
  'use strict';

  var AMMAN_OFFSET = 3 * 3600e3;    // the syndicate's clock (every time on the page is the one on its picture): Jordan keeps UTC+3 all year since 2022
  var DAY = 86400e3;
  var REFRESH = 60e3;

  var NAMES = { k24: '24 karat', k21: '21 karat', k18: '18 karat' };
  var OTHER = { sell: 'buy', buy: 'sell' };
  var WORD = { sell: 'Sell', buy: 'Buy' };

  var data = null;                  // the last answer from /api/prices
  var all = [];                     // every post, oldest first, each with .t (ms)
  var posts = [];                   // the posts with a price for the chosen karat and side
  // Every visit opens the same way, 21K at the buy price over a week: choices last only while the page is open.
  var karat = 'k21';
  // Prices from your side: buy is what you pay a shop, sell what a shop pays you.
  var side = 'buy';
  var shownId = null;               // the post the price shows, to count across when a new one arrives
  var fetchedAt = null;
  var offline = false;              // the last fetch failed: what's shown is as of fetchedAt
  var range = 7;
  // Until v42 the choices were kept between visits; clear what an earlier version stored.
  try { ['gold.karat', 'gold.price', 'gold.range', 'gold.tab'].forEach(function (k) { localStorage.removeItem(k); }); } catch (e) { /* private mode */ }
  // The page's three speeds and two curves, the same as in app.css: a small change, a panel or a screen; arriving, leaving.
  var QUICK = 180, MOVE = 280, ARRIVE = 'cubic-bezier(.2, .8, .2, 1)', LEAVE = 'cubic-bezier(.4, 0, 1, 1)';
  var $ = function (id) { return document.getElementById(id); };

  // Small line icons in the text's own colour, drawn on a 16-unit grid.
  var ICONS = {
    clock: '<circle cx="8" cy="8" r="6.2"/><path d="M8 4.6V8l2.4 1.6"/>',
    day: '<rect x="2.2" y="3.2" width="11.6" height="10.6" rx="2"/><path d="M2.2 6.8h11.6M5.4 1.8v2.8M10.6 1.8v2.8"/>',
    out: '<path d="M9.5 2.5h4v4M13.5 2.5l-6 6M12 9.5v3a1 1 0 0 1-1 1H3.5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h3"/>',
    warn: '<path d="M8 2.2l6.3 11.1H1.7z"/><path d="M8 6.6v3M8 11.5v.2"/>',
    scale: '<path d="M8 2.4v11.2M4.4 13.6h7.2M2.6 4.4h10.8"/><path d="M4.2 4.4L2 9.2a2.2 2.2 0 0 0 4.4 0zM11.8 4.4L9.6 9.2a2.2 2.2 0 0 0 4.4 0z"/>',
    receipt: '<path d="M3.4 1.8h9.2v12.4l-2.3-1.4-2.3 1.4-2.3-1.4-2.3 1.4z"/><path d="M5.8 5.4h4.4M5.8 8.4h4.4"/>',
    tag: '<path d="M2 2h5.6l6.4 6.4-5.6 5.6L2 7.6z"/><circle cx="5.2" cy="5.2" r="1"/>',
    trash: '<path d="M2.6 4.2h10.8M6.2 4.2V2.6h3.6v1.6M4 4.2l.7 9.2h6.6l.7-9.2"/>',
    lock: '<rect x="3" y="7" width="10" height="7" rx="1.6"/><path d="M5.2 7V5a2.8 2.8 0 0 1 5.6 0v2"/>',
    plus: '<path d="M8 3v10M3 8h10"/>',
    gem: '<path d="M4.6 2.6h6.8L14 6l-6 7.4L2 6z"/><path d="M2 6h12M6.4 2.6L5.6 6 8 13.4 10.4 6l-.8-3.4"/>',
    trend: '<g stroke-width="1"><path d="M1.6 9.4l3.2-3.2 3.2 3.2 5.6-5.6"/><path d="M10.8 3.4h3.2v3.2"/>'
      + '<path d="M3 11.6v2.6M6.4 11.4v2.8M9.8 11v3.2M13.2 8v6.2"/></g>',
    chest: '<path d="M2.2 7.4V6.2a3.4 3.4 0 0 1 3.4-3.4h4.8a3.4 3.4 0 0 1 3.4 3.4v1.2"/>'
      + '<path d="M2.2 7.4h11.6v5.2a1.2 1.2 0 0 1-1.2 1.2H3.4a1.2 1.2 0 0 1-1.2-1.2z"/>'
      + '<rect x="6.7" y="6.1" width="2.6" height="3.6" rx=".8" fill="currentColor" stroke="none"/>'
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

  // Times are written by hand on Amman's clock (UTC+3 all year, as above). The browser's time-zone formatting loads its
  // zone tables on first use, which cost the opening ~70-130 ms of a slowed phone-like test before any price was drawn.
  var MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  var WEEKDAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
  function amman(t) { return new Date(+t + AMMAN_OFFSET); }   // read with the getUTC… methods
  function pad2(v) { return (v < 10 ? '0' : '') + v; }
  var fmtTime = { format: function (t) { var d = amman(t); return pad2(d.getUTCHours()) + ':' + pad2(d.getUTCMinutes()); } };
  var fmtWeekday = { format: function (t) { return WEEKDAYS[amman(t).getUTCDay()]; } };
  var fmtYear = { format: function (t) { return String(amman(t).getUTCFullYear()); } };
  var fmtMonth = { format: function (t) { return MONTHS[amman(t).getUTCMonth()]; } };
  var fmtDayMonth = { format: function (t) { var d = amman(t); return d.getUTCDate() + ' ' + MONTHS[d.getUTCMonth()]; } };
  var fmtFull = { format: function (t) { var d = amman(t); return WEEKDAYS[d.getUTCDay()] + ' ' + d.getUTCDate() + ' ' + MONTHS[d.getUTCMonth()]; } };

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

  // The version tag of the prices last drawn. While it stays the same the server answers "not modified" and the
  // browser hands back its stored copy, which still carries the old clock: nothing is parsed or redrawn then.
  var shownTag = null;
  // Never answered yet: ask again soon (3 s, then 6, 12... up to the minute) rather than leave an empty page for a minute.
  var firstRetry = 3000, firstTimer = null;

  // Opening from the home screen draws the prices this phone was last shown at once, instead of waiting a round trip for
  // them (the shared opening keeps them, osmosisSnap). They are last time's, so until the server answers the dot beside
  // the post time is grey and says the price is being checked; the post's own time and "ago" say how old the price is.
  // Posts come twice a day: kept longer than 12 hours, a price would as likely be old as not, so the page waits then.
  var KEPT_FOR = 12 * 3600e3;
  var kept = false;      // what is shown is the kept answer: the server hasn't answered since the page opened
  var shownText = null;  // the answer drawn, as text
  // The posts in an answer, as text: the clock and the last check come first, so what follows them is the prices.
  function postsOf(text) { var i = text ? text.indexOf('"latest":') : -1; return i < 0 ? null : text.slice(i); }
  function keepPrices(text) { try { if (window.osmosisSnap) { window.osmosisSnap.keep('prices', text); } } catch (e) {} }
  function drawKept() {
    var text = null;
    try { text = window.osmosisSnap ? window.osmosisSnap.get('prices', KEPT_FOR) : null; } catch (e) {}
    if (!text) { return; }
    try {
      var answer = JSON.parse(text);
      // Its clock is last time's: "ago" counts from the phone's until the server answers, and "as of" says when it was.
      fetchedAt = Date.parse(answer.now) || null;
      answer.now = null;
      data = answer;
      all = collect(answer);
      posts = all.filter(function (p) { return val(p) !== null; });
      kept = true;
      shownText = text;
      render();
      window.osmosisSnap.drawn();
    } catch (e) { data = null; all = []; posts = []; kept = false; shownText = null; fetchedAt = null; }
  }

  // The first ask after opening skips the stored copy, so the clock it carries is always fresh.
  function askPrices() { return fetch('/api/prices', { cache: shownTag ? 'no-cache' : 'no-store', credentials: 'same-origin' }); }
  function load() {
    // The first load takes the answer the page asked for at the top of its head; only once, and if that ask
    // failed (no connection then) it asks again.
    var early = window.__boot;
    window.__boot = null;
    return (early ? early.catch(askPrices) : askPrices())
      .then(function (r) {
        if (!r.ok) { return Promise.reject(new Error(String(r.status))); }
        var tag = r.headers.get('ETag');
        if (tag && tag === shownTag && data) { return null; }
        return r.text().then(function (text) { shownTag = tag; return text; });
      })
      .then(function (text) {
        var got = Date.now();
        if (text === null) { offline = false; renderStatus(clock()); renderPosted(clock()); return; }
        var answer = JSON.parse(text);
        keepPrices(text);
        var wasKept = kept;
        kept = false;
        offline = false;
        // The same posts as on screen (only the clock or the last check moved): only the dot and the times change.
        if (data && postsOf(text) === postsOf(shownText)) {
          data = answer;
          fetchedAt = got;
          shownText = text;
          var now = clock();
          renderStatus(now);
          renderPosted(now);
          return;
        }
        function draw() {
          data = answer;
          fetchedAt = got;
          shownText = text;
          all = collect(answer);
          posts = all.filter(function (p) { return val(p) !== null; });
          var latest = posts[posts.length - 1];
          // A new price while the page is up counts across to it, and its chart fades over, as picking a karat does.
          if (shownId && latest && latest.id !== shownId && !document.hidden) { tweenNext = true; morphCharts(render); }
          else { render(); }
        }
        // Opened on the kept prices: a newer post goes in once the opening has set the page down, never mid-move.
        if (wasKept && window.osmosisStartDone) { renderStatus(clock()); return window.osmosisStartDone.then(draw); }
        draw();
      })
      .catch(function () {
        offline = true;
        // Never answered at all: the faint shapes give way to the empty page and its warning (kept prices stay up).
        if (!data || kept) {
          if (!data) {
            document.querySelectorAll('.ghost, #pricesview .mshapes').forEach(function (g) { g.remove(); });
            renderHero(clock());
            drawChart(priceChart);
          }
          clearTimeout(firstTimer);
          firstTimer = setTimeout(load, firstRetry);
          firstRetry = Math.min(firstRetry * 2, REFRESH);
        }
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
    renderChart();
    renderLinks();
    renderStatus(now);
    renderMine();
  }

  function renderPicks() {
    document.querySelectorAll('#karats button').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.k === karat)); });
    document.querySelectorAll('#sides button').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.s === side)); });
    $('herolabel').textContent = NAMES[karat] + (side === 'buy' ? ', what you pay per gram' : ', what shops pay you per gram');
    $('charttitle').textContent = NAMES[karat] + ' over time';
    $('otherside').textContent = WORD[OTHER[side]];
  }

  // Moves or fades one part by the numbers registered in app.css (which says why): x in px, show from 0 to 1, and in
  // `more` a frame's plain styles (a height, a padding). The styles it needs stay on it only while it runs. An iPhone moves
  // it by the real thing instead: nothing blinks there, and that runs smoothly beside a busy page, which a number does not.
  var SMOOTH = window.CSS && CSS.supports('-webkit-touch-callout', 'none');
  function paintMove(el, frames, opts) {
    var moves = 'x' in frames[0], fades = 'show' in frames[0];
    function wear(on) {
      if (SMOOTH) { return; }
      el.style.translate = on && moves ? 'var(--slide-x) 0' : '';
      el.style.opacity = on && fades ? 'var(--show)' : '';
    }
    if (el.paintMove) { el.paintMove.cancel(); }
    wear(true);
    var a = el.animate(frames.map(function (f) {
      var o = Object.assign({}, f.more);
      if (moves) { if (SMOOTH) { o.translate = f.x + 'px 0'; } else { o['--slide-x'] = f.x + 'px'; } }
      if (fades) { o[SMOOTH ? 'opacity' : '--show'] = f.show; }
      return o;
    }), opts);
    el.paintMove = a;
    a.finished.catch(function () {}).then(function () {
      if (el.paintMove === a && !opts.fill) { wear(false); }
    });
    return a;
  }

  // Picking another karat or side counts the numbers across to the new price instead of swapping them
  // (a fade for anyone who asks for less motion), and so does a new price arriving from the server.
  var tweenNext = false, heroShown = null, buyShown = null, counting = {};
  function count(key, from, to, draw) {
    var n = counting[key] = (counting[key] || 0) + 1;
    if (from === null || from === to) { draw(to); return; }
    if (matchMedia('(prefers-reduced-motion: reduce)').matches) {
      draw(to);
      var box = key === 'hero' ? $('price') : $('buy');
      paintMove(box, [{ show: .35 }, { show: 1 }], { duration: QUICK, easing: ARRIVE });
      return;
    }
    var start = performance.now(), ms = MOVE;
    (function step(t) {
      if (counting[key] !== n) { return; }
      var k = Math.min(1, (t - start) / ms), e = 1 - Math.pow(1 - k, 3);
      draw(k < 1 ? from + (to - from) * e : to);
      if (k < 1) { requestAnimationFrame(step); }
    })(start);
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
      $('posted').textContent = offline ? "Can't reach Gold's server yet" : 'No price yet';
      $('buy').textContent = '–';
      ['movepost', 'moveday'].forEach(function (id) { $(id).hidden = true; });
      return;
    }
    var v = val(latest), s = n3(v);
    var whole = document.createElement('span'); whole.className = 'whole';
    var fils = document.createElement('span'); fils.className = 'fils';
    var unit = document.createElement('span'); unit.className = 'unit'; unit.textContent = 'JD';
    price.appendChild(whole); price.appendChild(fils); price.appendChild(unit);
    var tweening = tweenNext;
    tweenNext = false;
    count('hero', tweening ? heroShown : null, v, function (x) { var t = n3(x), d = t.indexOf('.'); whole.textContent = t.slice(0, d); fils.textContent = t.slice(d); });
    heroShown = v;
    price.setAttribute('aria-label', s + ' Jordanian dinars per gram');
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
    // Over the latest post's day: since the last post of an earlier day. Shown only when that is not the post before,
    // else it would repeat the move above (every morning before the second post).
    var base = null;
    for (var i = posts.length - 1; i >= 0; i--) { if (posts[i].t < dayStart(latest.t)) { base = posts[i]; break; } }
    var md = $('moveday');
    md.hidden = !base || base === prev;
    // Its faint opening shapes go with it, so the shared opening never waits on them.
    if (md.hidden) { md.querySelectorAll('.ghost').forEach(function (g) { g.remove(); }); }
    else {
      var today = sameDay(latest.t, now);
      delta(md.querySelector('.delta'), val(latest) - val(base));
      iconText(md.querySelector('.since'), 'day', today ? 'Today' : fmtWeekday.format(latest.t));
      md.title = (today ? 'Over today' : 'Over ' + fmtWeekday.format(latest.t)) + ', since the last price on ' + fmtWeekday.format(base.t);
    }
    var other = val(latest, OTHER[side]);
    if (other === null) { $('buy').textContent = '–'; } else { count('buy', tweening ? buyShown : null, other, function (x) { $('buy').textContent = n3(x); }); }
    buyShown = other;
    renderPosted(now);
  }

  function renderPosted(now) {
    var latest = posts[posts.length - 1];
    if (!latest) { return; }
    var el = $('posted');
    var at = when(latest.t, now), since = ago(latest.t, now);
    // Built once; after that only its two texts change, so the clock icon isn't redrawn every time the times are.
    var a = el.querySelector('.ago');
    if (a && a.previousSibling && a.previousSibling.nodeType === 3) {
      if (a.previousSibling.data !== at) { a.previousSibling.data = at; }
      if (a.textContent !== since) { a.textContent = since; }
    } else {
      iconText(el, 'clock', at);
      a = document.createElement('span'); a.className = 'ago'; a.textContent = since; el.appendChild(a);
    }
    el.title = 'Posted ' + at + ', Amman time';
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
    var text = offline ? "Can't reach Gold's server" + (fetchedAt ? '; prices as of ' + when(fetchedAt, now) : '')
      : kept ? 'Checking for a newer price'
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
    var live = b.querySelector('.live');
    if (live) { live.classList.toggle('wait', kept); }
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

  // ── charts: a value as a step line, since a price holds until the next post ──
  // One drawer for both tabs. A chart is given its box, its range buttons and summary line, and a list of points
  // oldest first, each { t, v } with an optional second line w (what you paid, on the Locket).

  var SVG = 'http://www.w3.org/2000/svg';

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

  // The window split into calendar periods: days for a week, weeks (from Monday) for a month, months for three, years
  // beyond. Each period is a band between two separators, named by a label in its middle.
  function xBands(t0, t1) {
    var span = (t1 - t0) / DAY;
    var unit = span <= 10 ? 'day' : span <= 45 ? 'week' : span <= 400 ? 'month' : 'year';
    function starts(d) {
      if (unit === 'day') { return true; }
      if (unit === 'week') { return fmtWeekday.format(d) === 'Mon'; }
      var day = fmtDayMonth.format(d);
      return unit === 'month' ? day.split(' ')[0] === '1' : day === '1 Jan';
    }
    function name(d) {
      if (unit === 'day') { return fmtWeekday.format(d); }
      if (unit === 'month') { return fmtMonth.format(d); }
      if (unit === 'year') { return fmtYear.format(d); }
      while (!starts(d)) { d -= DAY; }   // a week is named by its Monday, even when the window opens mid-week
      return fmtDayMonth.format(d);
    }
    var cuts = [];
    for (var d = dayStart(t0) + DAY; d < t1; d += DAY) { if (starts(d)) { cuts.push(d); } }
    var edges = [t0].concat(cuts, [t1]), bands = [];
    for (var i = 0; i + 1 < edges.length; i++) { bands.push({ a: edges[i], b: edges[i + 1], label: name(dayStart(edges[i])) }); }
    return { cuts: cuts, bands: bands };
  }

  // Ticks in thousands get a separator (1,640 for a locket); prices stay as they are.
  function tickText(v, precise) { return Math.abs(v) >= 1000 ? Math.round(v).toLocaleString('en-GB') : v.toFixed(precise); }

  function drawChart(c) {
    var box = c.box;
    if (!box.clientWidth) { return; }   // hidden: drawn when its tab opens
    var pts = c.points();
    box.textContent = '';
    c.drawn = [box.clientWidth, box.clientHeight];
    c.state = null;
    c.ranges.querySelectorAll('button').forEach(function (b) { b.setAttribute('aria-pressed', String(+b.dataset.r === c.range)); });
    var sum = c.sum;
    sum.textContent = '';
    if (pts.length < 2) {
      var e = document.createElement('div'); e.className = 'empty';
      e.textContent = c.empty(pts);
      box.appendChild(e);
      return;
    }
    var latest = pts[pts.length - 1];
    var now = Math.max(clock(), latest.t);
    var t0 = c.range ? now - c.range * DAY : pts[0].t;
    t0 = Math.max(t0, pts[0].t);
    // The point in force when the window opens, then every point inside it.
    var vis = [];
    for (var i = 0; i < pts.length; i++) {
      if (pts[i].t <= t0) { vis = [pts[i]]; } else { vis.push(pts[i]); }
    }
    var first = vis[0];
    var two = first.w !== undefined;

    var lo = vis[0], hi = vis[0];
    vis.forEach(function (p) { if (p.v < lo.v) { lo = p; } if (p.v > hi.v) { hi = p; } });
    var word = { 7: 'this week', 30: 'this month', 90: 'in 3 months', 0: 'since ' + fmtDayMonth.format(pts[0].t) }[c.range];
    c.summary(sum, first, latest, t0 === pts[0].t);

    var W = box.clientWidth, H = box.clientHeight;
    var m = { l: 2, r: 46, t: 18, b: 24 };
    var pw = W - m.l - m.r, ph = H - m.t - m.b;
    var vmin = lo.v, vmax = hi.v;
    if (two) { vis.forEach(function (p) { vmin = Math.min(vmin, p.w); vmax = Math.max(vmax, p.w); }); }
    var least = c.minSpan(vmax);
    if (vmax - vmin < least) { vmin -= least / 2; vmax += least / 2; }
    // Room above the high and below the low for their labels, in pixels, so they never touch an axis.
    var per = (vmax - vmin) / Math.max(40, ph - 40);
    var y0 = vmin - 20 * per, y1 = vmax + 20 * per;
    var step = niceStep(y1 - y0, 4);
    var X = function (t) { return m.l + (t - t0) / (now - t0) * pw; };
    var Y = function (v) { return m.t + (1 - (v - y0) / (y1 - y0)) * ph; };

    var svg = el('svg', { viewBox: '0 0 ' + W + ' ' + H, role: 'img', 'aria-label': c.aria(first, latest, lo, hi, word) });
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
      el('text', { class: 'tick', x: W - m.r + 8, y: y + 4 }, svg).textContent = tickText(v, precise);
    }
    // Each period's name in the middle of its band, when the band is wide enough for it and clear of the last one.
    var bands = xBands(t0, now), lastRight = -Infinity;
    bands.bands.forEach(function (bd) {
      var xa = X(bd.a), xb = X(bd.b), w = bd.label.length * 6.5;
      var x = (xa + xb) / 2;
      if (xb - xa < w + 4 || x - w / 2 < lastRight + 6) { return; }
      lastRight = x + w / 2;
      el('text', { class: 'tick', x: x, y: H - 6, 'text-anchor': 'middle' }, svg).textContent = bd.label;
    });

    // A step line from the window's start to now.
    function steps(get) {
      var d = 'M' + X(t0).toFixed(1) + ' ' + Y(get(first)).toFixed(1);
      for (var j = 1; j < vis.length; j++) { d += 'H' + X(vis[j].t).toFixed(1) + 'V' + Y(get(vis[j])).toFixed(1); }
      return d + 'H' + X(now).toFixed(1);
    }
    var path = steps(function (p) { return p.v; });
    el('path', { d: path + 'V' + (m.t + ph) + 'H' + X(t0).toFixed(1) + 'Z', fill: 'url(#' + gid + ')' }, svg);
    // Where each period starts, over the fill so it shows the whole height, and just into the labels below.
    // The high and the low, labelled: centred on the point, or held inside the plot by its nearer end near either edge.
    function markAt(p, above) {
      var x = X(Math.max(p.t, t0)), anchor = 'middle';
      if (x < m.l + 40) { x = Math.max(m.l, x - 4); anchor = 'start'; }
      else if (x > m.l + pw - 40) { x = Math.min(m.l + pw, x + 4); anchor = 'end'; }
      var text = (above ? 'High ' : 'Low ') + c.markText(p.v), w = text.length * 6.5;
      var y = above ? Y(p.v) - 8 : Y(p.v) + 16;
      var left = anchor === 'start' ? x : anchor === 'end' ? x - w : x - w / 2;
      return { x: x, y: y, anchor: anchor, text: text, l: left - 4, r: left + w + 4, top: y - 12, bottom: y + 4 };
    }
    var marks = c.marks && hi !== lo ? [markAt(hi, true), markAt(lo, false)] : [];
    // A period's line breaks where a label sits on it, so it never runs through the text.
    bands.cuts.forEach(function (t) {
      var x = Math.round(X(t)) + .5, from = m.t, to = m.t + ph + 5;
      marks.filter(function (k) { return x > k.l && x < k.r; }).sort(function (a, b) { return a.top - b.top; }).forEach(function (k) {
        if (k.top > from + 2) { el('line', { class: 'sep', x1: x, x2: x, y1: from, y2: k.top }, svg); }
        from = Math.max(from, k.bottom);
      });
      if (to > from + 2) { el('line', { class: 'sep', x1: x, x2: x, y1: from, y2: to }, svg); }
    });
    if (two) { el('path', { class: 'line paid', d: steps(function (p) { return p.w; }) }, svg); }
    el('path', { class: 'line', d: path }, svg);

    // The high and the low; the latest as a dot at the end.
    marks.forEach(function (k) { el('text', { class: 'tick mark', x: k.x, y: k.y, 'text-anchor': k.anchor }, svg).textContent = k.text; });
    el('circle', { class: 'dot', cx: X(now), cy: Y(latest.v), r: 4.5 }, svg);

    var cross = el('line', { class: 'cross', y1: m.t - 6, y2: m.t + ph, visibility: 'hidden' }, svg);
    var hot = el('circle', { class: 'dot', r: 5, visibility: 'hidden' }, svg);
    box.appendChild(svg);
    var tip = document.createElement('div'); tip.className = 'tip'; tip.hidden = true;
    box.appendChild(tip);
    c.state = { vis: vis, X: X, Y: Y, t0: t0, W: W, cross: cross, hot: hot, tip: tip, idx: -1 };
  }

  // Hover, touch and arrow keys all land on the nearest point.
  function makeChart(c) {
    c.state = null;
    function showAt(i) {
      var s = c.state;
      if (!s || i < 0 || i >= s.vis.length) { return; }
      s.idx = i;
      var p = s.vis[i], x = s.X(Math.max(p.t, s.t0)), y = s.Y(p.v);
      s.cross.setAttribute('x1', x); s.cross.setAttribute('x2', x); s.cross.setAttribute('visibility', 'visible');
      s.hot.setAttribute('cx', x); s.hot.setAttribute('cy', y); s.hot.setAttribute('visibility', 'visible');
      s.tip.textContent = '';
      c.tip(s.tip, p, s.vis[s.vis.length - 1]);
      s.tip.hidden = false;
      var tw = s.tip.offsetWidth;
      var left = x + 12 + tw > s.W - 4 ? x - 12 - tw : x + 12;
      s.tip.style.left = Math.max(0, left) + 'px';
    }
    function hide() {
      var s = c.state;
      if (!s) { return; }
      s.cross.setAttribute('visibility', 'hidden'); s.hot.setAttribute('visibility', 'hidden'); s.tip.hidden = true; s.idx = -1;
    }
    function nearest(clientX) {
      var s = c.state, r = c.box.getBoundingClientRect(), x = clientX - r.left, best = 0, bd = Infinity;
      s.vis.forEach(function (p, i) { var dx = Math.abs(s.X(Math.max(p.t, s.t0)) - x); if (dx < bd) { bd = dx; best = i; } });
      return best;
    }
    var box = c.box;
    box.tabIndex = 0;
    box.addEventListener('pointermove', function (e) { if (c.state) { showAt(nearest(e.clientX)); } });
    box.addEventListener('pointerdown', function (e) { if (c.state) { showAt(nearest(e.clientX)); } });
    box.addEventListener('pointerleave', hide);
    box.addEventListener('pointercancel', hide);
    box.addEventListener('pointerup', function (e) { if (e.pointerType !== 'mouse') { setTimeout(hide, 1600); } });
    box.addEventListener('blur', hide);
    box.addEventListener('keydown', function (e) {
      if (!c.state) { return; }
      var i = c.state.idx < 0 ? c.state.vis.length - 1 : c.state.idx;
      if (e.key === 'ArrowLeft') { showAt(Math.max(0, i - 1)); e.preventDefault(); }
      if (e.key === 'ArrowRight') { showAt(Math.min(c.state.vis.length - 1, i + 1)); e.preventDefault(); }
      if (e.key === 'Escape') { hide(); }
    });
    c.ranges.addEventListener('click', function (e) {
      var b = e.target.closest('button');
      if (!b) { return; }
      c.range = +b.dataset.r;
      morphCharts(function () { drawChart(c); });
    });
    // Redrawn whenever its box changes size: the window's width, or (on a tall wide screen) the height it is given.
    // It goes by the size last drawn at (drawn, set by drawChart): the box can still change between that drawing and the
    // first look here, which left the locket's chart a small picture in the middle of its box on a tablet.
    new ResizeObserver(function () {
      if (c.drawn && box.clientWidth && (box.clientWidth !== c.drawn[0] || box.clientHeight !== c.drawn[1])) { drawChart(c); }
    }).observe(box);
    return c;
  }

  // The prices tab: the chosen karat and side.
  var priceChart = makeChart({
    box: $('chart'), ranges: $('ranges'), sum: $('chartsum'), range: 90, marks: true,
    points: function () { return posts.map(function (p) { return { t: p.t, v: val(p), post: p }; }); },
    empty: function (pts) {
      return pts.length ? 'The chart starts with the next post.' : offline ? "Prices show as soon as Gold's server answers." : 'No prices yet.';
    },
    minSpan: function () { return .2; },
    markText: n3,
    // The change over the window.
    summary: function (sum, first, last) {
      var d = last.v - first.v;
      var b = document.createElement('b'); delta(b, d);
      sum.appendChild(b);
      var pct = first.v ? (d / first.v * 100) : 0;
      if (Math.abs(d) >= .0005) { sum.appendChild(document.createTextNode(' (' + (pct > 0 ? '+' : '−') + Math.abs(pct).toFixed(1) + '%)')); }
    },
    aria: function (first, last, lo, hi, word) {
      return NAMES[karat] + ' ' + side + ' price ' + word + ': from ' + n3(first.v) + ' to ' + n3(last.v) + ' JD, low ' + n3(lo.v) + ', high ' + n3(hi.v) + '.';
    },
    tip: function (tip, p, last) {
      var bb = document.createElement('b'); bb.textContent = n3(p.v) + ' JD';
      tip.appendChild(bb);
      var other = val(p.post, OTHER[side]);
      if (other !== null) { var o = document.createElement('div'); o.textContent = WORD[OTHER[side]] + ' ' + n3(other) + ' JD'; tip.appendChild(o); }
      var d = document.createElement('div'); d.className = 'tipwhen'; d.textContent = fmtFull.format(p.t) + ' at ' + fmtTime.format(p.t); tip.appendChild(d);
      // How today's price compares with that day's, so "was it cheaper then?" is one drag away.
      if (last && last !== p) {
        var since = document.createElement('div'); since.className = 'tipsince';
        var dd = document.createElement('span'); delta(dd, last.v - p.v); since.appendChild(dd);
        since.appendChild(document.createTextNode(' since then')); tip.appendChild(since);
      }
    }
  });
  function renderChart() { drawChart(priceChart); }

  // A chart drawn afresh (another range, karat or side) crossfades from the old drawing instead of swapping in
  // one frame: only the charts are named for this short view transition, the rest of the page stays live. That is the
  // iPhone's: elsewhere a view transition blanked the page for a moment, so there the new chart shows at once and fades in.
  // The last tap wins: one that comes while something still moves ends that move and shows its own result at once.
  var morphing = 0, moving = null;
  function move(update) {
    var vt = moving = document.startViewTransition(update);
    function done() { if (moving === vt) { moving = null; } }
    vt.ready.catch(function () {});   // a move cut short says so here; nothing to do
    vt.finished.then(done, done);
    return vt;
  }
  function morphCharts(update) {
    if (moving) { moving.skipTransition(); update(); return; }
    var boxes = [$('chart'), $('mchart')];
    if (!SMOOTH) {
      update();
      boxes.forEach(function (b) { if (b.offsetWidth) { paintMove(b, [{ show: .4 }, { show: 1 }], { duration: MOVE, easing: ARRIVE }); } });
      return;
    }
    if (!document.startViewTransition) { update(); return; }
    boxes.forEach(function (b, i) { b.style.viewTransitionName = 'tx-chart' + i; });
    var n = ++morphing, root = document.documentElement;
    root.classList.add('tx-quiet');
    function done() { if (n === morphing) { morphing = 0; root.classList.remove('tx-quiet'); boxes.forEach(function (b) { b.style.viewTransitionName = ''; }); } }
    try { move(update).finished.then(done, done); } catch (e) { done(); update(); }
  }

  function choose(k, s) {
    karat = k; side = s;
    posts = all.filter(function (p) { return val(p) !== null; });
    tweenNext = true;
    morphCharts(render);
  }
  $('karats').addEventListener('click', function (e) { var b = e.target.closest('button'); if (b) { choose(b.dataset.k, side); } });
  $('sides').addEventListener('click', function (e) { var b = e.target.closest('button'); if (b) { choose(karat, b.dataset.s); } });
  // The picture fades away before it closes: a tap beside it, its Close button, or Escape.
  function closePhoto() {
    var d = $('photo');
    if (!d.open || d.classList.contains('closing')) { return; }
    d.classList.add('closing');
    var a = d.getAnimations().filter(function (x) { return x.animationName === 'photo-out' || x.animationName === 'side-out'; })[0];
    function end() { d.close(); d.classList.remove('closing'); }
    if (a) { a.finished.then(end, end); } else { end(); }
  }
  $('photo').addEventListener('click', function (e) { if (e.target === this) { closePhoto(); } });
  $('photo').querySelector('form').addEventListener('submit', function (e) { e.preventDefault(); closePhoto(); });
  $('photo').addEventListener('cancel', function (e) { e.preventDefault(); closePhoto(); });

  // ── your gold: what you bought, and what it would sell for at today's price ──
  // Personal, so it lives behind the login: signed out, /api/purchases answers with a redirect to the
  // login, and the page shows only a lock in the bar that signs you in. Signed in without a Gold privilege it answers
  // 403; the same card then leads to the page that says to ask the owner.

  var KARAT_LABEL = { k24: '24K', k21: '21K', k18: '18K' };
  var mine = null;                  // your purchases, newest first; null until /api/purchases has answered
  var csrf = null;
  var adding = false;               // the form is open: for a new purchase, or for the one in editing
  var editing = null;               // the id of the purchase being put right, or null for a new one
  var formKarat = 'k21';
  var addKarat = 'k21';             // the karat a new purchase starts on: the last one added, not the last one edited
  // A purchase just deleted, kept here for five seconds so Undo can bring it back; the server only hears about it when
  // the time is up, another delete comes, or the app goes to the background.
  var gone = null;
  var fmtBought = { format: function (iso) { var p = iso.split('-'); return +p[2] + ' ' + MONTHS[+p[1] - 1] + ' ' + p[0]; } };
  function jd(v) { return v.toLocaleString('en-GB', { minimumFractionDigits: 3, maximumFractionDigits: 3 }); }

  // What a karat sells for today: what the newest post says shops pay you per gram (78.500 for 21K, say).
  // With 'buy', what you would pay for it today instead, to set beside what you did pay.
  function priceOf(k, s) {
    for (var i = all.length - 1; i >= 0; i--) {
      var x = all[i][k] && all[i][k][s || 'sell'];
      if (typeof x === 'number') { return x; }
    }
    return null;
  }

  var mineAnswer = null;   // the server's last answer, as text
  // Why the locket is closed, when it is: 'out' (signed out), 'noaccess' (signed in, but this account has no Gold), or
  // 'unreachable' (the server did not answer before anything was shown).
  var mineWhy = null;
  function forgetKept() { try { if (window.osmosisSnap) { window.osmosisSnap.forget(); } } catch (e) {} }
  function closeLocket(why) { mine = false; mineWhy = why; renderMine(); }
  // Whether this account may change the purchases (gold:edit) or only see them (gold:view), from the login service.
  // Asked once, beside the first list; until it answers, or if it can't, the controls show and the server decides.
  var canEdit = true, accessAsked = null;
  function loadAccess() {
    if (!accessAsked) {
      var early = window.__bootMe;
      window.__bootMe = null;
      var ask = function () { return fetch('/osmosis/me', { credentials: 'same-origin', redirect: 'manual', cache: 'no-store' }); };
      accessAsked = (early ? early.catch(ask) : ask())
        .then(function (r) { return r.ok ? r.json() : null; })
        .then(function (me) {
          if (!me) { accessAsked = null; return; }
          var held = me.privileges || [];
          canEdit = me.owner === true || ['*', 'gold:*', 'gold:edit'].some(function (x) { return held.indexOf(x) >= 0; });
        })
        .catch(function () { accessAsked = null; });
    }
    return accessAsked;
  }
  function loadMine() {
    // Who you are is asked at the same time as your purchases, not after them, so the card fills one answer sooner.
    loadAccess();
    var early = window.__bootMine;
    window.__bootMine = null;
    var ask = function () { return fetch('/api/purchases', { cache: 'no-store', credentials: 'same-origin', redirect: 'manual' }); };
    return (early ? early.catch(ask) : ask())
      .then(function (r) {
        // Signed out, or no Gold: nothing this phone kept for the app stays. Gold keeps only
        // the public prices, so a later answer may keep them again; nothing of the account is ever kept.
        if (r.type === 'opaqueredirect' || r.status === 0 || r.status === 302) { forgetKept(); closeLocket('out'); return; }
        if (r.status === 403) { forgetKept(); closeLocket('noaccess'); return; }
        if (!r.ok) { throw new Error('unreachable'); }
        return Promise.all([r.json(), loadAccess()]).then(function (got) {
          var answer = got[0];
          // Coming back to the app asks again; an unchanged answer keeps the list as drawn, so nothing flickers.
          var text = JSON.stringify(answer);
          if (text === mineAnswer && mine) { return; }
          mineAnswer = text;
          mineWhy = null;
          mine = (answer.purchases || []).filter(function (p) { return !gone || p.id !== gone.p.id; });
          renderMine();
          restoreDraft();
        });
      })
      // Offline or the server down: what is shown stays; with nothing shown yet, the card says so and offers a retry.
      .catch(function () { if (!mine) { closeLocket('unreachable'); } });
  }

  // Why a change did not reach the server, in words; a sign-out also keeps what was typed (see keepDraft).
  var UNREACHABLE = "Can't reach Gold's server, so nothing was saved. Try again in a moment.";
  function signedOut() { var e = new Error('Signed out, so this was not saved yet. Sign in and it will be here.'); e.signedOut = true; return e; }
  function csrfToken(force) {
    if (csrf && !force) { return Promise.resolve(csrf); }
    return fetch('/api/csrf', { credentials: 'same-origin', redirect: 'manual' })
      .catch(function () { throw new Error(UNREACHABLE); })
      .then(function (r) {
        if (r.ok) { return r.json(); }
        throw r.type === 'opaqueredirect' || r.status === 0 || r.status === 302 ? signedOut() : new Error(UNREACHABLE);
      })
      .then(function (token) { csrf = token; return token; });
  }

  // Every change answers with all your purchases; the panel redraws from them.
  function send(method, path, body, retry) {
    return csrfToken(retry).then(function (token) {
      var headers = {};
      headers[token.headerName] = token.token;
      if (body !== undefined) { headers['Content-Type'] = 'application/json'; }
      return fetch(path, { method: method, credentials: 'same-origin', redirect: 'manual', headers: headers,
        body: body === undefined ? undefined : JSON.stringify(body) }).catch(function () { throw new Error(UNREACHABLE); });
    }).then(function (r) {
      // The token lives in one copy of the server; after a deploy the other copy asks for a fresh one.
      if (r.status === 403 && !retry) { return { again: true }; }
      if (r.type === 'opaqueredirect' || r.status === 0) { throw signedOut(); }
      if (!r.ok) {
        return r.json().catch(function () { return {}; }).then(function (e) {
          throw new Error(e.message || (r.status === 403 ? 'This account can only look at the locket, not change it.'
            : 'That did not save (' + r.status + ').'));
        });
      }
      return r.json();
    }).then(function (answer) {
      // The second try draws the purchases itself; drawing its "true" again here emptied the list.
      if (answer.again) { return send(method, path, body, true); }
      mine = (answer.purchases || []).filter(function (p) { return !gone || p.id !== gone.p.id; });
      renderMine();
      return true;
    });
  }

  // ── the locket's chart: what your gold would sell for at every post since you bought it, against what you paid ──
  // Each purchase counts from the start of the day you bought it. Only official prices: before the first post on
  // record nothing is drawn, so a purchase older than that joins the line where the prices begin.
  function locketPoints() {
    if (!mine || !mine.length || !all.length) { return []; }
    var buys = mine.map(function (p) {
      var a = p.boughtOn.split('-');
      return { t: Date.UTC(+a[0], a[1] - 1, +a[2]) - AMMAN_OFFSET, p: p };
    }).sort(function (a, b) { return a.t - b.t; });
    var times = [], seen = {};
    function at(t) { if (!seen[t]) { seen[t] = true; times.push(t); } }
    buys.forEach(function (b) { at(Math.max(b.t, all[0].t)); });
    all.forEach(function (post) { if (post.t > buys[0].t) { at(post.t); } });
    times.sort(function (a, b) { return a - b; });
    var price = {}, grams = {}, paid = 0, pi = 0, bi = 0, out = [];
    times.forEach(function (t) {
      for (; pi < all.length && all[pi].t <= t; pi++) {
        ['k24', 'k21', 'k18'].forEach(function (k) { var x = all[pi][k] && all[pi][k].sell; if (typeof x === 'number') { price[k] = x; } });
      }
      var bought = [];
      for (; bi < buys.length && buys[bi].t <= t; bi++) {
        var b = buys[bi].p;
        grams[b.karat] = (grams[b.karat] || 0) + b.grams;
        paid += b.paid;
        bought.push(b);
      }
      var worth = 0, known = true;
      Object.keys(grams).forEach(function (k) { if (price[k] === undefined) { known = false; } else { worth += grams[k] * price[k]; } });
      if (known) { out.push({ t: t, v: worth, w: paid, bought: bought }); }
    });
    return out;
  }
  var locketChart = makeChart({
    box: $('mchart'), ranges: $('mranges'), sum: $('mchartsum'), range: 90, marks: false,
    points: locketPoints,
    empty: function () { return 'The chart starts with the next post.'; },
    minSpan: function (top) { return Math.max(1, top * .01); },
    markText: jd,
    // How much the gain moved over the window: the price's doing, since new money adds to both lines alike.
    // From the first purchase on, it is the whole gain, the same as the total above.
    summary: function (sum, first, last, whole) {
      var b = document.createElement('b'); delta(b, (last.v - last.w) - (whole ? 0 : first.v - first.w));
      sum.appendChild(b);
      sum.appendChild(document.createTextNode(' JD'));
    },
    aria: function (first, last, lo, hi, word) {
      return 'Your gold ' + word + ': worth ' + jd(first.v) + ' to ' + jd(last.v) + ' JD, against ' + jd(last.w) + ' JD paid.';
    },
    tip: function (tip, p) {
      var bb = document.createElement('b'); bb.textContent = jd(p.v) + ' JD';
      tip.appendChild(bb);
      var o = document.createElement('div'); o.textContent = 'Paid ' + jd(p.w) + ' JD'; tip.appendChild(o);
      var g = document.createElement('div'); g.className = 'tipgain'; delta(g, p.v - p.w); tip.appendChild(g);
      if (p.bought.length) {
        var gb = 0; p.bought.forEach(function (x) { gb += x.grams; });
        var n = document.createElement('div'); n.textContent = 'Bought ' + gb.toFixed(3).replace(/\.?0+$/, '') + ' g'; tip.appendChild(n);
      }
      var d = document.createElement('div'); d.className = 'tipwhen';
      d.textContent = fmtFull.format(p.t) + (p.bought.length && p.t === dayStart(p.t) ? '' : ' at ' + fmtTime.format(p.t));
      tip.appendChild(d);
    }
  });

  // The card at the foot of the prices: what all your gold sells for now and the gain since you paid, one tap from the
  // locket. Only once your purchases have come and every one of them has a price.
  function renderGlance() {
    var g = $('glance'), paid = 0, worth = 0, priced = !!(mine && mine.length);
    (mine || []).forEach(function (p) {
      var price = priceOf(p.karat);
      paid += p.paid;
      if (price === null) { priced = false; } else { worth += p.grams * price; }
    });
    g.hidden = !priced;
    if (!priced) { return; }
    g.textContent = '';
    g.appendChild(icon('chest'));
    g.appendChild(document.createTextNode(Math.round(worth).toLocaleString('en-GB')));
    var u = document.createElement('span'); u.className = 'unit'; u.textContent = 'JD'; g.appendChild(u);
    var d = worth - paid, words = 'Your gold is worth ' + jd(worth) + ' JD at today\'s price';
    if (paid > 0 && Math.abs(d) >= .0005) {
      var pc = document.createElement('span'); pc.className = 'pct ' + (d > 0 ? 'up' : 'down');
      pc.textContent = (d > 0 ? '▲ +' : '▼ −') + Math.abs(d / paid * 100).toFixed(1) + '%';
      g.appendChild(pc);
      words += ', ' + (d > 0 ? 'up ' : 'down ') + Math.abs(d / paid * 100).toFixed(1) + '% on the ' + jd(paid) + ' JD you paid';
    }
    g.setAttribute('aria-label', words + '. Opens your locket.');
    g.title = words;
  }

  function renderMine() {
    renderGlance();
    var panel = $('mine'), locked = $('locked');
    $('mineghost').hidden = mine !== null;
    if (mine !== null) { $('mineghost').querySelectorAll('.ghost').forEach(function (g) { g.className = 'mshapes'; }); }
    locked.hidden = mine !== false;
    if (mine === false && locked.dataset.why !== mineWhy) {
      locked.dataset.why = mineWhy;
      var lt = $('lockedtext');
      lt.textContent = mineWhy === 'noaccess' ? "This account can't open a locket here. Ask the owner for access."
        : mineWhy === 'unreachable' ? "Can't reach Gold's server to open your locket." : 'Sign in to open your locket.';
      lt.prepend(icon(mineWhy === 'unreachable' ? 'warn' : 'lock'));
      $('lockedin').hidden = mineWhy !== 'out';
      $('lockedretry').hidden = mineWhy !== 'unreachable';
    }
    panel.hidden = !mine;
    if (!mine) { return; }

    var sum = $('minesum'), stats = $('minestats');
    sum.textContent = '';
    stats.textContent = '';
    var paid = 0, worth = 0, grams = 0, priced = true, karats = {};
    mine.forEach(function (p) {
      var price = priceOf(p.karat);
      paid += p.paid;
      grams += p.grams;
      karats[p.karat] = true;
      if (price === null) { priced = false; } else { worth += p.grams * price; }
    });

    if (!mine.length) {
      var e = document.createElement('p'); e.className = 'mineempty';
      e.appendChild(icon('scale'));
      e.appendChild(document.createTextNode(canEdit ? 'Add the gold you bought to see what it sells for today.'
        : 'Nothing in the locket yet.'));
      sum.appendChild(e);
    } else {
      // What it would sell for now, big, with the gain or loss against what you paid beside it.
      var top = document.createElement('div'); top.className = 'worth';
      var big = document.createElement('p'); big.className = 'total';
      big.textContent = priced ? jd(worth) : '–';
      var u = document.createElement('span'); u.className = 'unit'; u.textContent = 'JD'; big.appendChild(u);
      top.appendChild(big);
      if (priced) { top.appendChild(gainChip(worth - paid, paid, 'Worth ' + jd(worth) + ' JD at today\'s price, paid ' + jd(paid))); }
      sum.appendChild(top);

      // Paid against worth as one bar: gold up to the smaller of the two, then the gain in green or the loss in red.
      if (priced && paid > 0) {
        var bar = document.createElement('div'); bar.className = 'pbar';
        var full = Math.max(paid, worth);
        var base = document.createElement('span'); base.className = 'pbase';
        base.style.width = (Math.min(paid, worth) / full * 100) + '%';
        var diff = document.createElement('span'); diff.className = 'pdiff ' + (worth >= paid ? 'gain' : 'loss');
        diff.style.width = (Math.abs(worth - paid) / full * 100) + '%';
        bar.appendChild(base); bar.appendChild(diff);
        bar.title = worth >= paid ? 'Gold is what you paid, green what it has gained since'
          : 'Gold is what it is worth now, red what it has lost since';
        stats.appendChild(bar);
      }

      var chips = document.createElement('div'); chips.className = 'chips';
      var ks = Object.keys(karats);
      chips.appendChild(chip('scale', grams.toFixed(3).replace(/\.?0+$/, '') + ' g', 'All the gold you bought'));
      if (ks.length === 1) { chips.appendChild(chip('gem', KARAT_LABEL[ks[0]], 'All of it is ' + KARAT_LABEL[ks[0]] + ' gold')); }
      chips.appendChild(chip('receipt', jd(paid) + ' JD', 'What you paid in all'));
      if (ks.length === 1 && grams > 0) {
        var now = priceOf(ks[0], 'buy');
        chips.appendChild(chip('tag', jd(paid / grams) + ' / g', 'What you paid per gram on average'
          + (now === null ? '' : ', against ' + jd(now) + ' to buy today')));
      }
      stats.appendChild(chips);
    }

    $('minechart').hidden = !mine.length;
    drawChart(locketChart);

    var list = $('buys');
    list.textContent = '';
    mine.forEach(function (p) {
      var price = priceOf(p.karat);
      var li = document.createElement('li'); li.className = 'buyrow' + (editing === p.id ? ' editing' : '');
      li.dataset.id = p.id;
      // The whole row is the way to put it right: it opens the form above, filled in with this purchase.
      var edit = document.createElement('button'); edit.type = 'button'; edit.className = 'bedit';
      edit.hidden = !canEdit;
      edit.setAttribute('aria-label', 'Edit ' + p.grams.toFixed(3).replace(/\.?0+$/, '') + ' g ' + KARAT_LABEL[p.karat]
        + ' bought ' + fmtBought.format(p.boughtOn));
      edit.title = 'Edit';
      edit.onclick = function () { openForm(p); };
      li.appendChild(edit);
      var what = document.createElement('div'); what.className = 'bwhat';
      var g = document.createElement('b'); g.textContent = p.grams.toFixed(3).replace(/\.?0+$/, '') + ' g';
      var k = document.createElement('span'); k.className = 'kchip'; k.textContent = KARAT_LABEL[p.karat];
      what.appendChild(g); what.appendChild(k);
      var on = document.createElement('div'); on.className = 'bwhen';
      iconText(on, 'day', fmtBought.format(p.boughtOn));
      var cost = document.createElement('div'); cost.className = 'bpaid';
      cost.textContent = jd(p.paid);
      var cu = document.createElement('span'); cu.className = 'unit'; cu.textContent = 'JD'; cost.appendChild(cu);
      cost.title = jd(p.paid / p.grams) + ' JD per gram';
      var move = document.createElement('div'); move.className = 'bmove';
      if (price !== null) {
        var w = p.grams * price;
        move.appendChild(gainChip(w - p.paid, p.paid, 'Worth ' + jd(w) + ' JD now at ' + jd(price) + ' per gram'));
      }
      // How long you've held it, and the gain or loss spread over those months. A month or more only:
      // a few days' swing stretched to a monthly rate would read as far more than it is.
      var days = daysHeld(p.boughtOn);
      var held = document.createElement('div'); held.className = 'bheld';
      iconText(held, 'clock', heldFor(days));
      var rate = document.createElement('div'); rate.className = 'brate';
      if (price !== null && days >= 30) {
        var d = p.grams * price - p.paid, months = days / 30.4375;
        var r = document.createElement('span'), cls = Math.abs(d / months) < .0005 ? 'flat' : d > 0 ? 'up' : 'down';
        r.className = 'gain ' + cls;
        r.textContent = (cls === 'flat' ? '±0' : (d > 0 ? '+' : '−') + jd(Math.abs(d / months))) + ' / mo';
        r.title = (d >= 0 ? 'Gained ' : 'Lost ') + jd(Math.abs(d)) + ' JD over ' + months.toFixed(1) + ' months';
        rate.appendChild(r);
      }
      li.appendChild(what); li.appendChild(cost); li.appendChild(on); li.appendChild(move);
      li.appendChild(held); li.appendChild(rate);
      list.appendChild(li);
    });

    var add = $('addbtn');
    add.hidden = !canEdit;
    add.classList.toggle('away', adding);
    if (!add.firstChild) { add.appendChild(icon('plus')); }
    reveal($('addform'), adding);
    $('fdelete').hidden = editing === null;
    if (adding) { renderPaidHint(); }   // new prices change the hint too
    document.querySelectorAll('#fkarats button').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.k === formKarat)); });
  }

  // The form opens by growing from nothing under the total, and closes the same way, so what sits below it glides
  // instead of jumping (a fade only for anyone who asks for less motion).
  function reveal(el, show) {
    var want = show ? 'in' : 'out';
    if (el.dataset.going === want || (!el.dataset.going && el.hidden === !show)) { return; }
    var still = matchMedia('(prefers-reduced-motion: reduce)').matches;
    el.getAnimations().forEach(function (x) { x.cancel(); });
    if (show) { el.hidden = false; }
    var h = el.offsetHeight;
    var frames = still ? [{ show: 0 }, { show: 1 }]
      : [{ show: 0, more: { height: '0px', marginTop: '0px', paddingTop: '0px' } }, { show: 1, more: { height: h + 'px' } }];
    if (!show) { frames.reverse(); }
    el.dataset.going = want;
    var a = paintMove(el, frames, { duration: show ? MOVE : QUICK, easing: show ? ARRIVE : LEAVE });
    a.onfinish = function () { if (el.dataset.going === want) { delete el.dataset.going; if (!show) { el.hidden = true; } } };
  }

  // A gain or a loss as a coloured pill: arrow, dinars, and the share of what was paid.
  function gainChip(d, paid, title) {
    var c = document.createElement('span');
    var cls = Math.abs(d) < .0005 ? 'flat' : d > 0 ? 'up' : 'down';
    c.className = 'gain ' + cls;
    if (cls !== 'flat') {
      var a = document.createElement('span'); a.className = 'arrow'; a.setAttribute('aria-hidden', 'true');
      a.textContent = d > 0 ? '▲' : '▼';
      c.appendChild(a);
    }
    c.appendChild(document.createTextNode(cls === 'flat' ? '±0' : (d > 0 ? '+' : '−') + jd(Math.abs(d))));
    if (paid > 0 && cls !== 'flat') {
      var pc = document.createElement('span'); pc.className = 'pct';
      pc.textContent = (d > 0 ? '+' : '−') + Math.abs(d / paid * 100).toFixed(1) + '%';
      c.appendChild(pc);
    }
    c.title = title;
    return c;
  }
  function chip(name, text, title) {
    var c = document.createElement('span'); c.className = 'chip';
    iconText(c, name, text);
    c.title = title;
    return c;
  }

  // Numbers as typed on a phone: Arabic digits, a comma for the decimal point, or commas between thousands.
  function number(text) {
    var t = String(text).trim().replace(/[٠-٩]/g, function (d) { return String(d.charCodeAt(0) - 0x660); })
      .replace(/٫/g, '.').replace(/\s/g, '');
    if (t.indexOf('.') >= 0) { t = t.replace(/,/g, ''); }
    else if (/^\d{1,3}(,\d{3})+$/.test(t)) { t = t.replace(/,/g, ''); }
    else { t = t.replace(',', '.'); }
    return /^\d+(\.\d+)?$/.test(t) ? parseFloat(t) : null;
  }
  function daysHeld(iso) {
    var a = iso.split('-'), b = today().split('-');
    return Math.max(0, Math.round((Date.UTC(+b[0], b[1] - 1, +b[2]) - Date.UTC(+a[0], a[1] - 1, +a[2])) / 864e5));
  }
  // 0 days → "Today", under a month in days, then months, then years and months.
  function heldFor(days) {
    if (days === 0) { return 'Today'; }
    if (days < 31) { return days + (days === 1 ? ' day' : ' days'); }
    var m = Math.floor(days / 30.4375), y = Math.floor(m / 12);
    m -= y * 12;
    var mo = m ? m + (m === 1 ? ' month' : ' months') : '';
    return y ? y + (y === 1 ? ' year' : ' years') + (mo ? ' ' + mo : '') : mo;
  }
  function today() {
    var d = amman(Date.now());
    return d.getUTCFullYear() + '-' + pad2(d.getUTCMonth() + 1) + '-' + pad2(d.getUTCDate());
  }
  // A sign-out adds the way back in, after the words.
  function showProblem(text, signIn) {
    var el = $('problem');
    el.textContent = text || '';
    if (text && signIn) {
      var a = document.createElement('a'); a.href = '/mine'; a.className = 'signin'; a.textContent = 'Sign in';
      el.appendChild(document.createTextNode(' ')); el.appendChild(a);
    }
    el.hidden = !text;
  }
  // What was typed when a save found you signed out, kept on this phone for an hour, so signing in brings it back to
  // the form instead of losing it. Taken (and cleared) the first time the locket opens after.
  var DRAFT = 'gold-draft';
  function keepDraft() {
    try {
      localStorage.setItem(DRAFT, JSON.stringify({ at: Date.now(), editing: editing, grams: $('fgrams').value,
        paid: $('fpaid').value, date: $('fdate').value, karat: formKarat }));
    } catch (e) { /* private mode: nothing kept */ }
  }
  function restoreDraft() {
    var d = null;
    try { d = JSON.parse(localStorage.getItem(DRAFT) || 'null'); localStorage.removeItem(DRAFT); } catch (e) { return; }
    if (!d || Date.now() - d.at > 36e5 || !canEdit || adding) { return; }
    var p = null;
    if (d.editing !== null) {
      mine.forEach(function (m) { if (m.id === d.editing) { p = m; } });
      if (!p) { return; }   // deleted meanwhile: nothing left to put right
    }
    openForm(p);
    $('fgrams').value = d.grams; $('fpaid').value = d.paid; $('fdate').value = d.date;
    if (KARAT_LABEL[d.karat]) { formKarat = d.karat; }
    renderPerGram();
    renderMine();
  }
  // The paid box's hint is what the grams typed (10 until then) would cost at today's buy price for the karat.
  function renderPaidHint() {
    var g = number($('fgrams').value) || 10, now = priceOf(formKarat, 'buy');
    $('fpaid').placeholder = now === null ? 'JD' : jd(g * now) + ' JD';
  }
  // What the two numbers come to per gram, so a slipped digit shows before it is saved.
  function renderPerGram() {
    renderPaidHint();
    var g = number($('fgrams').value), p = number($('fpaid').value), el = $('pergram');
    el.textContent = '';
    if (!g || !p) { return; }
    iconText(el, 'tag', jd(p / g) + ' JD per gram');
    var now = priceOf(formKarat, 'buy');
    if (now !== null) {
      var t = document.createElement('span'); t.className = 'ago'; t.textContent = jd(now) + ' to buy today'; el.appendChild(t);
    }
  }

  // The form's fields are labelled by icons; the words stay for screen readers and as the hover line.
  document.querySelectorAll('.addform .fic').forEach(function (f) { f.appendChild(icon(f.dataset.ic)); });
  // The form, empty for a new purchase or filled with one to put right. Typing starts at once for a new one; an edit
  // scrolls up to the form and waits, since the slip may be in the day or the karat rather than a number.
  function openForm(p) {
    adding = true;
    editing = p ? p.id : null;
    $('fgrams').value = p ? String(p.grams) : '';
    $('fpaid').value = p ? String(p.paid) : '';
    $('fdate').value = p ? p.boughtOn : today(); $('fdate').max = today();
    formKarat = p ? p.karat : addKarat;
    showProblem(null);
    renderPerGram();
    renderMine();
    if (p) { $('page').scrollTo({ top: 0, behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' }); }
    else { $('fgrams').focus(); }
  }
  function closeForm() { adding = false; editing = null; showProblem(null); renderMine(); }

  // Deleting takes the purchase away at once and offers Undo for five seconds, rather than asking first.
  function deleteLater(id) {
    flushDelete();
    var at = -1;
    mine.forEach(function (m, k) { if (m.id === id) { at = k; } });
    if (at < 0) { return; }
    csrfToken().catch(function () {});
    var p = mine.splice(at, 1)[0];
    gone = { p: p, at: at, timer: setTimeout(flushDelete, 5000) };
    var after = glideOut(id);
    $('toast-what').textContent = 'Deleted ' + p.grams.toFixed(3).replace(/\.?0+$/, '') + ' g ' + KARAT_LABEL[p.karat]
      + ', ' + fmtBought.format(p.boughtOn);
    var t = $('toast');
    t.classList.remove('closing');
    t.hidden = false;
    closeForm();
    after();
  }
  // A row that goes folds away and one that comes back unfolds, so the rows below glide instead of jumping. The list is
  // redrawn whole, so the going row is a copy left in its place while it folds.
  function glideOut(id) {
    var list = $('buys'), old = list.querySelector('.buyrow[data-id="' + id + '"]');
    if (!old) { return function () {}; }
    var at = [].indexOf.call(list.children, old), ghost = old.cloneNode(true), h = old.offsetHeight;
    ghost.classList.add('leaving');
    ghost.removeAttribute('data-id');
    return function () {
      list.insertBefore(ghost, list.children[at] || null);
      var a = paintMove(ghost, matchMedia('(prefers-reduced-motion: reduce)').matches ? [{ show: 1 }, { show: 0 }]
        : [{ show: 1, more: { height: h + 'px' } }, { show: 0, more: { height: '0px', paddingTop: '0px', paddingBottom: '0px' } }],
        { duration: QUICK, easing: LEAVE, fill: 'forwards' });
      a.onfinish = function () { ghost.remove(); };
    };
  }
  function glideIn(id) {
    var li = $('buys').querySelector('.buyrow[data-id="' + id + '"]');
    if (!li) { return; }
    var h = li.offsetHeight;
    li.classList.add('arriving');
    var a = paintMove(li, matchMedia('(prefers-reduced-motion: reduce)').matches ? [{ show: 0 }, { show: 1 }]
      : [{ show: 0, more: { height: '0px', paddingTop: '0px', paddingBottom: '0px' } }, { show: 1, more: { height: h + 'px' } }],
      { duration: MOVE, easing: ARRIVE });
    a.onfinish = function () { li.classList.remove('arriving'); };
  }
  function flushDelete() {
    if (!gone) { return; }
    var g = gone;
    gone = null;
    clearTimeout(g.timer);
    hideToast();
    send('DELETE', '/api/purchases/' + g.p.id).catch(function (err) {
      // It is still there: put it back where it was and say why.
      if (mine && !mine.some(function (m) { return m.id === g.p.id; })) { mine.splice(Math.min(g.at, mine.length), 0, g.p); }
      renderMine();
      openForm(g.p);
      showProblem(err.message, err.signedOut);
    });
  }
  function hideToast() {
    var t = $('toast');
    if (t.hidden || t.classList.contains('closing')) { return; }
    t.classList.add('closing');
    var a = t.getAnimations()[0];
    function end() { t.hidden = true; t.classList.remove('closing'); }
    if (a) { a.finished.then(end, end); } else { end(); }
  }
  $('undo').addEventListener('click', function () {
    if (!gone) { return; }
    var g = gone;
    gone = null;
    clearTimeout(g.timer);
    hideToast();
    mine.splice(Math.min(g.at, mine.length), 0, g.p);
    renderMine();
    glideIn(g.p.id);
  });
  $('fdelete').addEventListener('click', function () { if (editing !== null) { deleteLater(editing); } });
  $('addbtn').addEventListener('click', function () { openForm(null); });
  $('lockedretry').addEventListener('click', function () {
    var b = $('lockedretry');
    b.disabled = true;
    loadMine().finally(function () { b.disabled = false; });
  });
  $('fcancel').addEventListener('click', closeForm);
  $('fkarats').addEventListener('click', function (e) {
    var b = e.target.closest('button');
    if (b) { formKarat = b.dataset.k; renderPerGram(); renderMine(); }
  });
  $('fgrams').addEventListener('input', renderPerGram);
  $('fpaid').addEventListener('input', renderPerGram);
  $('addform').addEventListener('submit', function (e) {
    e.preventDefault();
    var g = number($('fgrams').value), p = number($('fpaid').value);
    if (!g) { showProblem('Enter how many grams you bought.'); $('fgrams').focus(); return; }
    if (!p) { showProblem('Enter what you paid in dinars.'); $('fpaid').focus(); return; }
    var save = $('fsave');
    save.disabled = true;
    var body = { boughtOn: $('fdate').value || null, karat: formKarat, grams: g, paid: p };
    if (editing === null) { addKarat = formKarat; }
    var before = (mine || []).map(function (m) { return m.id; });
    (editing === null ? send('POST', '/api/purchases', body) : send('PUT', '/api/purchases/' + editing, body))
      .then(function () {
        closeForm();
        // A new purchase unfolds into its place, as one brought back by Undo does, rather than appearing at once.
        (mine || []).forEach(function (m) { if (before.indexOf(m.id) < 0) { glideIn(m.id); } });
      })
      .catch(function (err) { if (err.signedOut) { keepDraft(); } showProblem(err.message, err.signedOut); })
      .then(function () { save.disabled = false; });
  });

  // ── tabs: Prices, and Locket, the gold you own ──
  // Prices, unless the address says Locket (#locket), so the sign-in link returns straight to it.
  var tab = location.hash === '#locket' ? 'locket' : 'prices';
  // Faint shapes hold the opening only in the tab it opens on. The locket's, behind Prices, kept every open waiting
  // for the purchases and the account, which Prices doesn't show (about 100 ms); they still shimmer, as 'mshapes'.
  document.querySelectorAll(tab === 'locket' ? '#pricesview .ghost' : '#locketview .ghost')
    .forEach(function (g) { g.className = 'mshapes'; });
  // From 1120px wide the prices and the locket show side by side (app.css).
  var BOTH = matchMedia('(min-width: 1120px)');
  function showTab(t) {
    tab = t;
    history.replaceState(null, '', t === 'locket' ? '#locket' : location.pathname + location.search);
    $('pricesview').hidden = t !== 'prices';
    $('locketview').hidden = t !== 'locket';
    document.querySelectorAll('#tabs button').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.t === t)); });
    $('page').scrollTop = 0;
    // The charts measure their width, which is nothing while hidden, so the tab coming into view is drawn again. Only
    // that tab: the other is out of sight, and drawing both made every switch wait twice as long.
    if (data) {
      if (BOTH.matches) { render(); }
      else if (t === 'locket') { renderMine(); }
      else { var now = clock(); renderPicks(); renderHero(now); renderChart(); renderLinks(); renderStatus(now); renderGlance(); }
    }
    var on = $('tabs').querySelector('button[aria-pressed="true"]');
    pill.style.left = on.offsetLeft + 'px';
    pill.style.width = on.offsetWidth + 'px';
  }
  // A tap runs a view transition that slides the pill across and fades the page (see "Switching tabs" in
  // app.css). The page is named only while one runs, and only the newest switch takes the name off again.
  // asked is the tab last asked for, which wins: it ends a move still running and shows at once.
  // On an iPhone the bar, the version tag and the pill take part in the transition; elsewhere only the page does, which has
  // a drawing of its own for good (app.css), and the pill slides by the numbers: anything else lifted out for it blinked.
  var switches = 0, asked = tab;
  function switchTab(t) {
    var n = ++switches;
    asked = t;
    if (moving) {
      moving.skipTransition();
      $('page').style.viewTransitionName = '';
      if (pill.paintMove) { pill.paintMove.cancel(); }
      if (t !== tab) { showTab(t); }
      return;
    }
    var dir = matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : order.indexOf(t) > order.indexOf(tab) ? 1 : -1;
    if (document.startViewTransition) {
      document.documentElement.style.setProperty('--tx-dir', dir);
      try {
        $('page').style.viewTransitionName = 'tx-page';
        move(function () {
          if (n !== switches) { return; }
          var from = pill.getBoundingClientRect().left;
          showTab(t);
          if (!SMOOTH && dir) { paintMove(pill, [{ x: from - pill.getBoundingClientRect().left }, { x: 0 }], { duration: 340, easing: 'cubic-bezier(.3, 1.3, .5, 1)' }); }
        }).finished.finally(function () {
          if (n === switches) { $('page').style.viewTransitionName = ''; }
        });
        return;
      } catch (e) { $('page').style.viewTransitionName = ''; }
    }
    showTab(t);
  }
  // The selected tab's pill is its own element behind the icons, so a switch can carry it from one to the other.
  var pill = document.createElement('span');
  pill.className = 'tabpill';
  $('tabs').prepend(pill);
  $('tabs').classList.add('pilled');
  // The tabs are icons: a rising arrow over bars for the prices, a treasure chest for your locket.
  document.querySelectorAll('#tabs button').forEach(function (b) { b.appendChild(icon(b.dataset.t === 'locket' ? 'chest' : 'trend')); });
  $('glance').addEventListener('click', function () { if (asked !== 'locket') { switchTab('locket'); } });
  $('tabs').addEventListener('click', function (e) { var b = e.target.closest('button'); if (b && b.dataset.t !== asked) { switchTab(b.dataset.t); } });
  // While a switch is moving the browser gives every tap to the page as a whole, not to the button under it (the
  // iPhone sends no click at all), so a quick second tap was lost. Such a tap is matched to its button by where the
  // finger goes down and up, and pressed for it; the click that may still follow is dropped.
  var finger = null, pressed = null;
  function buttonAt(x, y) {
    if (document.querySelector('dialog[open]')) { return null; }
    return Array.prototype.filter.call(document.querySelectorAll('.ranges button'), function (b) {
      var r = b.getBoundingClientRect();
      return r.width > 0 && x >= r.left && x <= r.right && y >= r.top && y <= r.bottom;
    })[0] || null;
  }
  document.addEventListener('pointerdown', function (e) {
    if (!e.isPrimary) { return; }
    pressed = null;
    var b = e.button === 0 ? buttonAt(e.clientX, e.clientY) : null;
    finger = b && { id: e.pointerId, b: b, x: e.clientX, y: e.clientY, moving: !!moving };
  }, true);
  document.addEventListener('pointerup', function (e) {
    var f = finger;
    if (!f || e.pointerId !== f.id) { return; }
    finger = null;
    if (!(f.moving || moving) || buttonAt(e.clientX, e.clientY) !== f.b || Math.hypot(e.clientX - f.x, e.clientY - f.y) > 10) { return; }
    f.b.click();
    pressed = { b: f.b, at: performance.now() };
  }, true);
  document.addEventListener('pointercancel', function () { finger = null; }, true);
  document.addEventListener('click', function (e) {
    if (pressed && e.isTrusted && e.detail > 0 && performance.now() - pressed.at < 500 && pressed.b.contains(e.target)) {
      e.preventDefault(); e.stopPropagation();
    }
    if (e.isTrusted) { pressed = null; }
  }, true);
  showTab(tab);

  // Swiping the page left or right moves to the other tab. Only a clear sideways flick counts:
  // 60px, mostly sideways, within 600ms. Left alone: swipes that start on the tabs, in a form field, in
  // anything that scrolls sideways, on anything marked data-noswipe (the chart, which a sideways drag reads),
  // or within 24px of the screen edge, where the browser's own back/forward swipe lives.
  var order = ['prices', 'locket'], swipe = null;
  function scrollsSideways(el) {
    for (; el && el !== document.body; el = el.parentElement) {
      var ox = getComputedStyle(el).overflowX;
      if ((ox === 'auto' || ox === 'scroll') && el.scrollWidth > el.clientWidth + 1) { return true; }
    }
    return false;
  }
  document.addEventListener('touchstart', function (e) {
    swipe = null;
    if (e.touches.length !== 1) { return; }
    var t = e.touches[0];
    if (t.clientX < 24 || t.clientX > window.innerWidth - 24) { return; }
    if (e.target.closest('#tabs, input, textarea, select, [contenteditable], [data-noswipe]')) { return; }
    if (scrollsSideways(e.target)) { return; }
    swipe = { x: t.clientX, y: t.clientY, at: Date.now() };
  }, { passive: true });
  document.addEventListener('touchcancel', function () { swipe = null; }, { passive: true });
  document.addEventListener('touchend', function (e) {
    var s = swipe;
    swipe = null;
    if (!s || e.touches.length) { return; }
    var t = e.changedTouches[0], dx = t.clientX - s.x, dy = t.clientY - s.y;
    if (Math.abs(dx) < 60 || Math.abs(dx) < 2 * Math.abs(dy) || Date.now() - s.at > 600) { return; }
    var sel = window.getSelection && window.getSelection();
    if (sel && !sel.isCollapsed) { return; }   // selecting text, not swiping
    if (BOTH.matches) { return; }   // both tabs are on screen side by side: nothing to swipe to
    var next = order[order.indexOf(asked) + (dx < 0 ? 1 : -1)];
    if (next) { switchTab(next); }
  }, { passive: true });

  // ── keeping it current ──

  // Every minute while the page is in view; at once on coming back to it (the phone's app switcher).
  setInterval(function () { if (!document.hidden) { load(); if (mineWhy === 'unreachable') { loadMine(); } } }, REFRESH);
  // "31 min ago" moves on between fetches.
  setInterval(function () { if (!document.hidden && data) { var now = clock(); renderPosted(now); renderStatus(now); } }, 20e3);
  // Back in the app: "5 min ago" from before it was put away is put right at once, before the server is asked.
  function retime() { if (data) { var now = clock(); renderPosted(now); renderStatus(now); } }
  document.addEventListener('visibilitychange', function () { if (document.hidden) { flushDelete(); } else { retime(); load(); loadMine(); } });
  // Back or forward to the page from the browser's memory of it: the same.
  window.addEventListener('pageshow', function (e) { if (e.persisted) { retime(); load(); loadMine(); } });
  window.addEventListener('pagehide', flushDelete);
  renderPicks();   // which karat and side are chosen shows from the first frame, not only once a price has come
  drawKept();
  load();
  // The prices tab doesn't show your purchases: they are asked for once the opening is over, not during it.
  if (tab === 'locket' || !window.osmosisStartDone) { loadMine(); } else { window.osmosisStartDone.then(loadMine); }
})();
