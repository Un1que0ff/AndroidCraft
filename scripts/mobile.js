// AndroidCraft - the phone parts of the bar, after ui.js (same page,
// same messages). Edit, then press "Update" in the browser.
//
// Extra messages to the browser:   tabs  tabs_menu {x, y}  hole {top, bottom}
//                                  find {op: text|next|prev|close, text}
//                                  typing {on}  suggest {text, seq}  suggest_open {url, tab}
//                                  swipe_tab {d}  site_info
// Extra messages from the browser: progress {p}  find {open}  find_result {i, n}
//                                  sync {..., count, progress, secure}  suggest {seq, items}
(function () {
  'use strict';
  const row2 = $('row2');

  // ---- tabs button: opens the tabs screen; long press = new tab / incognito / close ----
  const tb = document.createElement('button');
  tb.id = 'tabsbtn';
  tb.className = 'nav';
  tb.title = 'Tabs';
  tb.innerHTML = '<span class="count">1</span>';
  row2.insertBefore(tb, $('menu'));
  tb.onclick = () => post({ cmd: 'tabs' });
  tb.addEventListener('contextmenu', (e) => {
    e.preventDefault();
    const r = tb.getBoundingClientRect();
    post({ cmd: 'tabs_menu', x: r.right, y: r.bottom + 4 });
  });

  // ---- loading line ----
  const pr = document.createElement('div');
  pr.id = 'progress';
  row2.appendChild(pr);
  let prT = 0;
  function progress(p) {
    clearTimeout(prT);
    if (p >= 100) {
      pr.style.width = '100%';
      prT = setTimeout(() => { pr.classList.remove('on'); setTimeout(() => { pr.style.width = '0'; }, 300); }, 200);
    } else {
      pr.classList.add('on');
      pr.style.width = Math.max(8, p) + '%';
    }
  }

  // ---- find in page ----
  const fr = document.createElement('div');
  fr.id = 'findrow';
  fr.innerHTML = '<input id="findq" placeholder="Find in page" spellcheck="false" autocomplete="off"><span class="n" id="findn"></span>' +
    '<button class="nav" id="findp" title="Previous"><svg viewBox="0 0 16 16"><path d="M3.5 10 8 5.5l4.5 4.5"/></svg></button>' +
    '<button class="nav" id="findx" title="Next"><svg viewBox="0 0 16 16"><path d="M3.5 6 8 10.5 12.5 6"/></svg></button>' +
    '<button class="nav" id="findc" title="Close"><svg viewBox="0 0 16 16"><path d="M4 4l8 8M12 4l-8 8"/></svg></button>';
  row2.appendChild(fr);
  const fq = $('findq');
  let fT = 0;
  fq.addEventListener('input', () => { clearTimeout(fT); fT = setTimeout(() => post({ cmd: 'find', op: 'text', text: fq.value }), 120); });
  fq.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') post({ cmd: 'find', op: e.shiftKey ? 'prev' : 'next' });
    else if (e.key === 'Escape') post({ cmd: 'find', op: 'close' });
  });
  $('findp').onclick = () => post({ cmd: 'find', op: 'prev' });
  $('findx').onclick = () => post({ cmd: 'find', op: 'next' });
  $('findc').onclick = () => post({ cmd: 'find', op: 'close' });

  // Buttons never take the focus (☆ would light up the address box as if typing).
  row2.addEventListener('mousedown', (e) => { if (e.target.closest('button')) e.preventDefault(); });

  // ---- typing an address: the field gets the row ----
  const addrEl = $('addr');
  addrEl.setAttribute('inputmode', 'url');
  addrEl.setAttribute('enterkeyhint', 'go');
  addrEl.addEventListener('focus', () => document.body.classList.add('addr-focus'));
  addrEl.addEventListener('blur', () => document.body.classList.remove('addr-focus'));

  // ---- site info: a lock (or a warning) in front of the address ----
  const lock = document.createElement('button');
  lock.id = 'lock';
  lock.title = 'Site info';
  $('addr-box').insertBefore(lock, addrEl);
  lock.addEventListener('mousedown', (e) => e.preventDefault());
  lock.onclick = () => post({ cmd: 'site_info' });
  const LOCK = '<svg viewBox="0 0 16 16"><rect x="3.5" y="7" width="9" height="6.5" rx="1.5"/><path d="M5.5 7V5.2a2.5 2.5 0 0 1 5 0V7"/></svg>';
  const WARN = '<svg viewBox="0 0 16 16"><path d="M8 2.5 14 13H2z"/><path d="M8 6.5v3M8 11.2v.3"/></svg>';

  // ---- suggestions while typing: tabs, bookmarks, history (all on the phone) ----
  // The page steps aside while the field has the focus; the list takes its place.
  const sug = document.createElement('div');
  sug.id = 'sugg';
  document.body.appendChild(sug);
  let sugSeq = 0, sugT = 0, typing = false;
  const ICONS = {
    tab: '<svg viewBox="0 0 16 16"><rect x="2.5" y="3.5" width="11" height="9" rx="1.5"/><path d="M2.5 6.5h11"/></svg>',
    bm: '<svg viewBox="0 0 16 16"><path d="M8 1.8l1.9 3.9 4.3.6-3.1 3 .7 4.3L8 11.6l-3.8 2 .7-4.3-3.1-3 4.3-.6z"/></svg>',
    hist: '<svg viewBox="0 0 16 16"><circle cx="8" cy="8" r="5.5"/><path d="M8 5v3.2l2 1.3"/></svg>',
    clip: '<svg viewBox="0 0 16 16"><rect x="4" y="3" width="8" height="10.5" rx="1.2"/><path d="M6.2 3V2h3.6v1"/></svg>',
    search: '<svg viewBox="0 0 16 16"><circle cx="7" cy="7" r="4.5"/><path d="M10.4 10.4 14 14"/></svg>',
  };
  const KIND = { tab: 'Switch to tab', bm: 'Bookmark', clip: 'Link you copied' };
  function placeSug() {
    const r = $('row2').getBoundingClientRect();
    if (document.body.classList.contains('nav-bottom')) { sug.style.top = '0'; sug.style.bottom = (innerHeight - r.top) + 'px'; }
    else { sug.style.top = r.bottom + 'px'; sug.style.bottom = '0'; }
  }
  function askSug() {
    clearTimeout(sugT);
    // The field still shows this page's address: nothing typed yet (the copied link, most-used sites).
    const text = addrEl.value === state.url ? '' : addrEl.value;
    // (Numbered now: a late answer for the earlier text is never shown over the new one.)
    const seq = ++sugSeq;
    sugT = setTimeout(() => post({ cmd: 'suggest', text, seq }), 60);
  }
  function showSug(items) {
    sug.textContent = '';
    for (const it of items) {
      const b = document.createElement('div');
      b.className = 'sg';
      const ic = document.createElement('span');
      ic.className = 'ic';
      if (it.i && /^https?:/.test(it.i) && it.k !== 'clip') {
        const img = document.createElement('img');
        img.src = it.i;
        img.onerror = () => { ic.innerHTML = ICONS[it.k] || ICONS.hist; };
        ic.appendChild(img);
      } else ic.innerHTML = ICONS[it.k] || ICONS.hist;
      const tx = document.createElement('span');
      tx.className = 'tx';
      const t1 = document.createElement('b');
      t1.textContent = it.t || it.u;
      const t2 = document.createElement('small');
      const bare = it.u.replace(/^https?:\/\/(www\.)?/, '');
      if (it.k === 'clip') t1.textContent = bare;
      // (The kind in the interface language: with the address after it, the line is no text i18n.js knows.)
      const kind = (k) => (window.SuppaI18n ? SuppaI18n.t(KIND[k]) : KIND[k]);
      t2.textContent = it.k === 'clip' ? KIND.clip : (KIND[it.k] ? kind(it.k) + ' · ' : '') + bare;
      if (it.k === 'search') tx.append(t1); else tx.append(t1, t2);
      b.append(ic, tx);
      if (it.k !== 'tab') {
        // ↖: put the address in the field to edit it (like Chrome).
        const up = document.createElement('button');
        up.className = 'fill';
        up.innerHTML = '<svg viewBox="0 0 16 16"><path d="M12 12 4.5 4.5M4.5 10V4.5H10"/></svg>';
        up.addEventListener('click', (e) => { e.stopPropagation(); addrEl.value = it.k === 'search' ? it.t + ' ' : it.u; addrEl.focus(); askSug(); });
        b.appendChild(up);
      }
      b.addEventListener('click', () => {
        post({ cmd: 'suggest_open', url: it.u, tab: it.k === 'tab' ? it.id : 0 });
        addrEl.blur();
      });
      sug.appendChild(b);
    }
  }
  sug.addEventListener('mousedown', (e) => e.preventDefault());
  // Scrolling the list puts the keyboard away, so more of it can be seen.
  sug.addEventListener('touchmove', () => { if (sug.scrollHeight > sug.clientHeight) addrEl.blur(); }, { passive: true });
  addrEl.addEventListener('focus', () => {
    typing = true;
    post({ cmd: 'typing', on: true });
    placeSug();
    document.body.classList.add('suggesting');
    askSug();
  });
  addrEl.addEventListener('blur', () => {
    typing = false;
    document.body.classList.remove('suggesting');
    sug.textContent = '';
    post({ cmd: 'typing', on: false });
  });
  addrEl.addEventListener('input', askSug);
  window.addEventListener('resize', () => { if (typing) placeSug(); });

  // ---- swipe on the address bar: sideways = previous / next tab, toward the page = tabs screen ----
  let swipeOn = true, sw = null, swiped = false;
  row2.addEventListener('touchstart', (e) => {
    swiped = false;
    sw = (!swipeOn || e.touches.length !== 1 || document.activeElement === addrEl || document.body.classList.contains('finding'))
      ? null : { x: e.touches[0].clientX, y: e.touches[0].clientY };
  }, { passive: true });
  row2.addEventListener('touchmove', (e) => {
    if (!sw || swiped) return;
    const dx = e.touches[0].clientX - sw.x, dy = e.touches[0].clientY - sw.y;
    const toPage = document.body.classList.contains('nav-bottom') ? -dy : dy;
    if (Math.abs(dx) > 60 && Math.abs(dx) > 2 * Math.abs(dy)) {
      swiped = true;
      post({ cmd: 'swipe_tab', d: dx < 0 ? 1 : -1 });
    } else if (toPage > 50 && toPage > 2 * Math.abs(dx)) {
      swiped = true;
      post({ cmd: 'tabs' });
    }
  }, { passive: true });
  // A swipe is not a tap: the button or field under the finger does nothing.
  row2.addEventListener('click', (e) => { if (swiped) { e.preventDefault(); e.stopPropagation(); swiped = false; } }, true);
  row2.addEventListener('touchend', (e) => { if (swiped) e.preventDefault(); });

  // ---- where the page goes: the rectangle ui.js leaves free (#hole) ----
  let lastHole = '';
  function report() {
    const h = $('hole');
    const top = parseFloat(h.style.top) || 0, bottom = parseFloat(h.style.bottom) || 0;
    const key = top + ',' + bottom;
    if (key === lastHole) return;
    lastHole = key;
    post({ cmd: 'hole', top, bottom });
  }
  const baseApply = applyRows;
  applyRows = function () { baseApply(); report(); };

  // ---- where the buttons are, for the browser: a tap on one works at once ----
  // All of an app's web views share one engine thread, so while a heavy page loads (or runs
  // a long script) this bar's own script has to wait for it. The browser answers a tap on
  // these buttons itself, from the places given here, without waiting.
  const NATIVE = ['back', 'fwd', 'reload', 'home', 'star', 'dl', 'menu', 'tabsbtn', 'lock'];
  let lastBtns = '', btnT = 0;
  function reportButtons() {
    btnT = 0;
    const list = [];
    // Typing an address or finding in the page: the row is a text field, nothing to answer.
    if (document.activeElement !== addrEl && !document.body.classList.contains('finding')) {
      for (const id of NATIVE) {
        const b = $(id);
        // (A greyed-out button does nothing: the star of an incognito page removed its bookmark.)
        if (!b || b.hidden || b.disabled) continue;
        const r = b.getBoundingClientRect();
        if (r.width < 1 || r.height < 1 || getComputedStyle(b).visibility === 'hidden') continue;
        list.push({ id, x: r.left, y: r.top, w: r.width, h: r.height });
      }
    }
    const key = JSON.stringify(list);
    if (key === lastBtns) return;
    lastBtns = key;
    post({ cmd: 'buttons', list });
  }
  const laterButtons = () => { if (!btnT) btnT = setTimeout(reportButtons, 50); };
  new ResizeObserver(laterButtons).observe(row2);
  new MutationObserver(laterButtons).observe(document.body, { attributes: true, subtree: true, attributeFilter: ['class', 'hidden', 'style', 'disabled'] });
  addrEl.addEventListener('focus', laterButtons);
  addrEl.addEventListener('blur', laterButtons);
  window.addEventListener('resize', laterButtons);

  // The interface scale (Settings -> Appearance) is the page zoom of the bar.
  function setScale(s) {
    let vp = document.querySelector('meta[name=viewport]');
    if (!vp) { vp = document.createElement('meta'); vp.name = 'viewport'; document.head.appendChild(vp); }
    vp.content = 'width=device-width, initial-scale=' + s + ', minimum-scale=' + s + ', maximum-scale=' + s + ', user-scalable=no';
  }

  window.chrome.webview.addEventListener('message', (e) => {
    const m = e.data;
    if (m.type === 'init') {
      if (m.scale) setScale(m.scale);
      document.body.classList.toggle('nav-bottom', !!(m.pos && m.pos.nav === 'bottom'));
      swipeOn = m.swipe !== false;
      lastHole = '';
      report();
      lastBtns = '';
      laterButtons();
    } else if (m.type === 'sync') {
      tb.querySelector('.count').textContent = m.count > 99 ? '∞' : String(m.count || 0);
      tb.title = (m.count || 0) + (m.inc ? ' incognito tabs' : ' tabs');
      if (typeof m.progress === 'number') progress(m.progress);
      lock.hidden = !/^https?:/.test(m.url || '');
      lock.classList.toggle('warn', !m.secure);
      lock.innerHTML = m.secure ? LOCK : WARN;
      lock.title = m.secure ? 'Connection is secure - site info' : 'Not secure - site info';
    } else if (m.type === 'keyboard_closed') {
      if (document.activeElement === addrEl || document.activeElement === fq) document.activeElement.blur();
    } else if (m.type === 'suggest') {
      if (typing && m.seq === sugSeq) showSug(m.items || []);
    } else if (m.type === 'progress') {
      progress(m.p);
    } else if (m.type === 'find') {
      document.body.classList.toggle('finding', !!m.open);
      if (m.open) { fq.value = ''; $('findn').textContent = ''; fq.focus(); } else fq.blur();
    } else if (m.type === 'find_result') {
      $('findn').textContent = m.n ? m.i + '/' + m.n : (fq.value ? '0/0' : '');
    }
  });
})();
