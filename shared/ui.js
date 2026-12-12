// AndroidCraft - the bar: address row and saved tabs. The phone parts (tabs
// button, find, suggestions...) are in mobile.js. Edit, then press "Update" in the browser.
//
// Messages to the browser:   post({cmd: ...})
//   navigate {text}  run {name}  star  menu {which, x, y}  focus_page  ready
//   set_theme {dark, bg}  accent {color}
//   saved_open {path, how}  saved_folder {path}  saved_menu {path}  saved_move {path, kind, target}
// Messages from the browser (event "message"):
//   init {dark, accent, saved, rows, order, pos, ...}
//   sync {active, url, back, fwd, inc, star}   saved {items:[{t,u,i} | {f,n}]}
//   dl {show, active, p}  dl_open  update {available}  focus_address
'use strict';

const $ = (id) => document.getElementById(id);
const post = (msg) => window.chrome.webview.postMessage(msg);

// Selected-tab accent colour cycles like the tabs in Aviatema Tools
// (Settings -> Accent colour: rainbow = cycle, or one fixed colour).
// [dark theme, light theme]
const ACCENTS = [
  ['#b07cff', '#7048e8'], // violet
  ['#4cd37b', '#2f9e44'], // green
  ['#3cd6e0', '#0c8599'], // cyan
  ['#ffd43b', '#f08c00'], // yellow
  ['#ff8a8a', '#ec6a6a'], // red
  ['#5b9dff', '#2f6fed'], // blue
  ['#ff9a3c', '#e8590c'], // orange
];

let dark = true;
let accent = 'cycle';
let lastAccent = '';
let state = { active: 0, url: '', back: false, fwd: false, inc: false };

// Text on accent backgrounds: Settings -> Text on accent (auto / black / white).
let onAccent = 'auto';
function onColor(hex) {
  if (onAccent === 'black') return '#1c1c1c';
  if (onAccent === 'white') return '#ffffff';
  const n = parseInt(hex.slice(1), 16);
  const r = n >> 16, g = (n >> 8) & 255, b = n & 255;
  return 0.299 * r + 0.587 * g + 0.114 * b > 160 ? '#1c1c1c' : '#ffffff';
}

function applyAccent() {
  const a = accent === 'cycle' ? ACCENTS[state.active % ACCENTS.length][dark ? 0 : 1] : accent;
  document.body.style.setProperty('--accent', a);
  document.body.style.setProperty('--on-accent', onColor(a));
  if (a !== lastAccent) { lastAccent = a; post({ cmd: 'accent', color: a }); }
}

// Settings -> Pro settings -> Colors: custom colours on top of the theme.
const COLOR_NAMES = ['bg', 'panel', 'field', 'btn', 'btn-hover', 'fg', 'muted', 'border', 'incognito'];
function applyColors(c) {
  for (const n of COLOR_NAMES) {
    if (c && c[n]) document.body.style.setProperty('--' + n, c[n]);
    else document.body.style.removeProperty('--' + n);
  }
}

function setTheme(isDark, notify) {
  dark = isDark;
  const was = document.body.classList.contains('light');
  document.body.classList.toggle('light', !dark);
  if (was !== !dark) retoneIcons();
  applyAccent();
  if (notify) post({ cmd: 'set_theme', dark, bg: getComputedStyle(document.body).getPropertyValue('--bg').trim() });
}

// Site icons in AndroidCraft's theme (light / dark), not the system's:
//  * An SVG icon that changes colour by itself (Rust's: white on dark systems)
//    follows the system setting, so it is shown as a copy set to AndroidCraft's theme.
//  * An icon of one plain colour on a see-through background (GitHub's white
//    cat, a black logo) gets class "ic-w" (white) or "ic-b" (black); the page
//    inverts "ic-w" in the light theme and "ic-b" in the dark one.
//  * Coloured icons and icons with their own background are left alone.
// Only icons whose site allows reading them can be checked (most icon servers do).
const ICON_TONE = new Map();
function iconTone(url) {
  return new Promise((done) => {
    const probe = new Image();
    probe.onerror = () => done('');
    probe.onload = () => {
      try {
        const c = document.createElement('canvas');
        c.width = c.height = 24;
        const g = c.getContext('2d');
        g.drawImage(probe, 0, 0, 24, 24);
        const d = g.getImageData(0, 0, 24, 24).data;
        let clear = 0, solid = 0, white = 0, black = 0, colour = 0;
        for (let i = 0; i < d.length; i += 4) {
          if (d[i + 3] < 60) { clear++; continue; }
          solid++;
          const l = 0.299 * d[i] + 0.587 * d[i + 1] + 0.114 * d[i + 2];
          if (Math.max(d[i], d[i + 1], d[i + 2]) - Math.min(d[i], d[i + 1], d[i + 2]) > 40) colour++;
          else if (l > 200) white++;
          else if (l < 60) black++;
        }
        const see = clear / (clear + solid) > 0.2 && colour < solid * 0.08;
        done(!see || !solid ? '' : white > solid * 0.85 ? 'w' : black > solid * 0.85 ? 'b' : '');
      } catch (e) { done(''); }
    };
    probe.src = url;
  });
}
// -> { tone: '' | 'w' | 'b', src: address to show (a themed copy for adaptive SVGs) }
async function checkIcon(src, light) {
  try {
    const r = await fetch(src, { mode: 'cors', credentials: 'omit' });
    if (!r.ok) return { tone: '', src };
    const blob = await r.blob();
    if (/svg/.test(blob.type) || /\.svg(\?|$)/i.test(src)) {
      const text = await blob.text();
      if (/prefers-color-scheme/i.test(text)) {
        // Set the icon's own light/dark choice to AndroidCraft's theme.
        const yes = 'min-width: 0px', no = 'max-width: 0px) and (min-width: 1px';
        const fixed = text
          .replace(/prefers-color-scheme\s*:\s*dark/gi, light ? no : yes)
          .replace(/prefers-color-scheme\s*:\s*light/gi, light ? yes : no);
        return { tone: '', src: URL.createObjectURL(new Blob([fixed], { type: 'image/svg+xml' })) };
      }
    }
    return { tone: await iconTone(URL.createObjectURL(blob)), src };
  } catch (e) {
    return { tone: '', src };   // the site does not allow reading its icon
  }
}
function toneIcon(img, src) {
  if (!/^https?:/.test(src)) return;
  img._tone = src;
  const light = document.body.classList.contains('light');
  const key = src + (light ? ' light' : ' dark');
  img._key = key;
  // only the answer for the current theme counts (an older check may finish later)
  const set = (v) => {
    if (img._key !== key || !v) return;
    img.classList.toggle('ic-w', v.tone === 'w');
    img.classList.toggle('ic-b', v.tone === 'b');
    if (img.getAttribute('src') !== v.src) img.src = v.src;
  };
  let t = ICON_TONE.get(key);
  if (t === undefined) {
    t = checkIcon(src, light);
    ICON_TONE.set(key, t);
    t.then((v) => ICON_TONE.set(key, v));
  }
  if (t instanceof Promise) t.then(set); else set(t);
}
// The theme changed: check the shown icons again (after the new colours apply).
function retoneIcons() {
  setTimeout(() => document.querySelectorAll('img').forEach((i) => { if (i._tone) toneIcon(i, i._tone); }), 60);
}

let addrTab = -1;   // the tab whose address the field shows
function renderState() {
  const addr = $('addr');
  // While typing, the field is left alone; another tab always shows its own address.
  if (document.activeElement !== addr || addrTab !== state.active) addr.value = state.url;
  addrTab = state.active;
  const star = $('star');
  star.classList.toggle('on', !!state.star);
  star.disabled = !state.url || !!state.inc;
  star.title = state.star ? 'Saved - tap to remove from the saved tabs bar' : 'Save this website to the saved tabs bar';
  $('back').disabled = !state.back;
  $('fwd').disabled = !state.fwd;
  document.body.classList.toggle('inc', !!state.inc);
}

// ---------- saved tabs (row 3) ----------
// Saved-tab icons follow the icon style (class "ico"; "f" = filled in Filled/Duotone).
const FOLDER_ICON = '<svg class="ico" viewBox="0 0 16 16"><path class="f" d="M1.8 4A1.3 1.3 0 0 1 3.1 2.7h3l1.5 1.6h5.3a1.3 1.3 0 0 1 1.3 1.3V12a1.3 1.3 0 0 1-1.3 1.3H3.1A1.3 1.3 0 0 1 1.8 12z"/></svg>';
const GLOBE_ICON = '<svg class="ico" viewBox="0 0 16 16" style="stroke-width:calc(var(--ic-w) * .8)"><circle class="d" cx="8" cy="8" r="6.3"/><path d="M1.7 8h12.6M8 1.7c2 2 2 10.6 0 12.6M8 1.7c-2 2-2 10.6 0 12.6"/></svg>';
let saved = [];
const isFolder = (n) => n && n.f !== undefined;

function renderSaved() {
  const box = $('saved');
  box.textContent = '';
  if (!saved.length) {
    const h = document.createElement('span');
    h.className = 'saved-hint';
    h.textContent = 'Tap ☆ to save the open site here';
    box.appendChild(h);
    return;
  }
  saved.forEach((n, i) => {
    const el = document.createElement('div');
    el.className = 'saved-item' + (isFolder(n) ? ' folder' : '');
    el.dataset.index = i;
    if (isFolder(n)) {
      el.insertAdjacentHTML('beforeend', FOLDER_ICON);
      el.title = n.f + ' (' + n.n + ')';
    } else if (n.i) {
      const img = document.createElement('img');
      img.src = n.i;
      img.onerror = () => { img.replaceWith(document.createRange().createContextualFragment(GLOBE_ICON)); };
      toneIcon(img, n.i);
      el.appendChild(img);
      el.title = n.t + '\n' + n.u;
    } else {
      el.insertAdjacentHTML('beforeend', GLOBE_ICON);
      el.title = n.t + '\n' + n.u;
    }
    const t = document.createElement('span');
    t.className = 'title';
    t.textContent = isFolder(n) ? n.f : n.t;
    el.appendChild(t);
    box.appendChild(el);
  });
}

function savedEls() { return [...$('saved').querySelectorAll('.saved-item')]; }

// Drag: press and move. Drop between items = move there; on the middle of a
// link = new folder with both; on the middle of a folder = put it inside.
// While dragging, the item follows the finger and the others slide aside to
// open a gap where it will land (positions measured once, before anything moves).
let drag = null;
function clearMarks() {
  savedEls().forEach((e) => { e.classList.remove('drop-into'); e.style.transform = ''; });
}
function dropTarget(x) {
  const rects = drag.rects;
  const from = drag.i;
  const dragged = saved[from];
  for (let k = 0; k < rects.length; k++) {
    const r = rects[k];
    if (x > r.right + 1 && k < rects.length - 1) continue;
    const rel = (x - r.left) / r.width;
    if (k !== from && !isFolder(dragged) && rel > 0.28 && rel < 0.72) {
      return { kind: isFolder(saved[k]) ? 'into' : 'merge', target: k };
    }
    const before = rel < 0.5 ? k : k + 1;
    if (before === from || before === from + 1) return null;   // same place
    return { kind: 'before', target: before };
  }
  return null;
}
function showDrop(x) {
  const els = savedEls();
  const d = drag;
  d.drop = dropTarget(x);
  els.forEach((el, k) => {
    if (k === d.i) return;
    let shift = 0;
    if (d.drop && d.drop.kind === 'before') {
      const t = d.drop.target;
      if (k > d.i && k < t) shift = -d.w;          // moving right: items in between slide left
      else if (k < d.i && k >= t) shift = d.w;     // moving left: items in between slide right
    }
    el.style.transform = shift ? 'translateX(' + shift + 'px)' : '';
    el.classList.toggle('drop-into', !!(d.drop && d.drop.kind !== 'before' && d.drop.target === k));
  });
}
$('saved').addEventListener('pointerdown', (e) => {
  const el = e.target.closest('.saved-item');
  if (!el || e.button !== 0) return;
  drag = { el, i: +el.dataset.index, x: e.clientX, y: e.clientY, on: false, drop: null, ctrl: e.ctrlKey, shift: e.shiftKey };
  el.setPointerCapture(e.pointerId);
});
$('saved').addEventListener('pointermove', (e) => {
  if (!drag) return;
  if (!drag.on && Math.hypot(e.clientX - drag.x, e.clientY - drag.y) < 5) return;
  if (!drag.on) {
    drag.on = true;
    drag.rects = savedEls().map((x) => x.getBoundingClientRect());
    drag.w = drag.rects[drag.i].width + 2;     // item size + gap
    drag.el.classList.add('dragging');
  }
  drag.el.style.transform = 'translateX(' + (e.clientX - drag.x) + 'px)';
  showDrop(e.clientX);
});
function endDrag(e, cancelled) {
  if (!drag) return;
  const d = drag;
  drag = null;
  if (cancelled || !d.on) {
    clearMarks();
    d.el.classList.remove('dragging');
    d.el.style.transform = '';
    if (cancelled) return;
  }
  if (d.on) {
    const drop = d.drop;
    if (drop && drop.kind === 'before') {
      // Reorder right away (the browser confirms with the same order).
      const els = savedEls();
      const before = d.el.getBoundingClientRect().left;
      els.forEach((x) => { x.style.transition = 'none'; x.style.transform = ''; });
      const to = drop.target > d.i ? drop.target - 1 : drop.target;
      const [item] = saved.splice(d.i, 1);
      saved.splice(to, 0, item);
      renderSaved();
      // Glide the dropped item from where it was let go into its place.
      const el = savedEls()[to];
      if (el) {
        el.style.transition = 'none';
        el.style.transform = 'translateX(' + (before - el.getBoundingClientRect().left) + 'px)';
        void el.offsetWidth;
        el.style.transition = '';
        el.style.transform = '';
      }
    } else {
      clearMarks();
      d.el.classList.remove('dragging');
      d.el.style.transform = '';
    }
    if (drop) post({ cmd: 'saved_move', path: [d.i], kind: drop.kind, target: drop.target });
    return;
  }
  if (isFolder(saved[d.i])) post({ cmd: 'saved_folder', path: [d.i] });
  else post({ cmd: 'saved_open', path: [d.i], how: d.ctrl ? 'bg' : d.shift ? 'new' : 'same' });
}
$('saved').addEventListener('pointerup', (e) => endDrag(e, false));
$('saved').addEventListener('pointercancel', (e) => endDrag(e, true));
$('saved').addEventListener('auxclick', (e) => {
  const el = e.target.closest('.saved-item');
  if (el && e.button === 1 && !isFolder(saved[+el.dataset.index])) post({ cmd: 'saved_open', path: [+el.dataset.index], how: 'bg' });
});
$('row3').addEventListener('contextmenu', (e) => {
  e.preventDefault();
  const el = e.target.closest('.saved-item');
  post({ cmd: 'saved_menu', path: el ? [+el.dataset.index] : null });
});

// ---------- rows: the address bar and the saved tabs, each at the top or bottom ----------
// Sizes and places come from Settings -> Layout. The bar fills the whole screen behind
// the page; the page covers the rest (#hole, which mobile.js reports to the browser).
let rows = [0, 46, 30];                  // [no tab row on a phone, address bar, saved tabs]
let order = ['nav', 'saved'];            // rows at the same edge are stacked in this order
let pos = { nav: 'top', saved: 'top' };
const ROW_EL = { nav: 'row2', saved: 'row3' };
function applyRows() {
  const st = document.documentElement.style;
  st.setProperty('--row2', rows[1] + 'px');
  st.setProperty('--row3', rows[2] + 'px');
  const h = { nav: rows[1], saved: rows[2] };
  const vis = order.filter((k) => k !== 'saved' || document.body.classList.contains('saved'));
  let top = 0;
  for (const k of vis.filter((k) => pos[k] === 'top')) {
    $(ROW_EL[k]).style.top = top + 'px';
    top += h[k];
  }
  const bot = vis.filter((k) => pos[k] === 'bottom');
  const bottom = bot.reduce((a, k) => a + h[k], 0);
  let below = bottom;
  for (const k of bot) {
    $(ROW_EL[k]).style.top = 'calc(100% - ' + below + 'px)';
    below -= h[k];
  }
  const hole = $('hole');
  hole.style.top = top + 'px';
  hole.style.bottom = bottom + 'px';
}

// ---------- messages from the browser ----------
window.chrome.webview.addEventListener('message', (e) => {
  const m = e.data;
  if (m.type === 'init') {
    accent = m.accent || 'cycle';
    onAccent = m.on_accent || 'auto';
    applyColors(m.colors);
    document.body.classList.toggle('saved', !!m.saved);
    if (Array.isArray(m.order)) order = m.order.filter((k) => k === 'nav' || k === 'saved');
    if (m.pos) pos = { nav: m.pos.nav || 'top', saved: m.pos.saved || 'top' };
    // Icon style, corner style
    for (const p of ['bold', 'sharp', 'filled', 'duotone']) document.body.classList.toggle('ic-' + p, m.icons === p);
    document.body.classList.toggle('squircle', !!m.squircle);
    if (typeof m.radius === 'number') {
      // Squircle corners look smaller than round ones of the same size, so they get a bigger radius.
      const r = m.squircle ? Math.round(m.radius * 1.6) : m.radius;
      document.documentElement.style.setProperty('--radius', r + 'px');
    }
    if (m.rows) rows = m.rows.slice();
    applyRows();
    setTheme(m.dark, true);
  } else if (m.type === 'sync') {
    state = m;
    renderState();
    applyAccent();
  } else if (m.type === 'saved') {
    const items = m.items || [];
    if (JSON.stringify(items) === JSON.stringify(saved) && $('saved').childElementCount) return;  // already shown
    saved = items;
    renderSaved();
  } else if (m.type === 'dl') {
    // Download button next to the address bar (≡ -> Show download button);
    // the accent fills it clockwise with the progress of running downloads.
    const b = $('dl');
    b.hidden = !m.show;
    clearTimeout(b._done);
    if (m.active > 0) {
      if (!b.classList.contains('busy')) {
        // A new round: start from empty, without animating back.
        b.classList.add('reset');
        b.style.setProperty('--p', 0);
        void b.offsetWidth;
        b.classList.remove('reset');
        b.classList.add('busy');
      }
      // Size unknown: a small wedge so it still shows something is running.
      b.style.setProperty('--p', m.p >= 0 ? Math.min(1, m.p) : 0.12);
    } else if (b.classList.contains('busy')) {
      // Finished: fill up, then fade back to a normal button.
      b.style.setProperty('--p', 1);
      b._done = setTimeout(() => b.classList.remove('busy'), 900);
    }
    b.title = m.active > 0 ? 'Downloads - ' + m.active + ' running' : 'Downloads';
  } else if (m.type === 'dl_open') {
    // A download started: its popup opens under this button (or ≡).
    const b = $('dl').hidden || !$('dl').offsetWidth ? $('menu') : $('dl');
    const r = b.getBoundingClientRect();
    post({ cmd: 'menu', which: 'downloads', x: r.right, y: r.bottom + 4 });
  } else if (m.type === 'update') {
    // A new version, or files changed in the scripts folder: "Update" and an accent ring on ≡.
    $('menu').classList.toggle('hot', !!m.available);
  } else if (m.type === 'focus_address') {
    const a = $('addr');
    a.focus();
    a.select();
  }
});

// ---------- buttons ----------
const run = (name) => post({ cmd: 'run', name });
$('back').onclick = () => run('back');
$('fwd').onclick = () => run('forward');
$('reload').onclick = () => run('reload');
$('home').onclick = () => run('home');
$('star').onclick = () => post({ cmd: 'star' });
$('dl').onclick = () => {
  const r = $('dl').getBoundingClientRect();
  post({ cmd: 'menu', which: 'downloads', x: r.right, y: r.bottom + 4 });
};
$('menu').onclick = () => {
  const r = $('menu').getBoundingClientRect();
  post({ cmd: 'menu', which: 'main', x: r.right, y: r.bottom + 4 });
};

// ---------- address bar ----------
const addr = $('addr');
let selectOnClick = false;
addr.addEventListener('focus', () => { selectOnClick = true; });
addr.addEventListener('mouseup', () => {
  if (selectOnClick && addr.selectionStart === addr.selectionEnd) addr.select();
  selectOnClick = false;
});
addr.addEventListener('keydown', (e) => {
  if (e.key === 'Enter') {
    let text = addr.value.trim();
    if (e.ctrlKey && text && !/[.\s]/.test(text)) text = 'https://www.' + text + '.com';
    if (text) post({ cmd: 'navigate', text });
    addr.blur();
  } else if (e.key === 'Escape') {
    addr.value = state.url;
    addr.blur();
    post({ cmd: 'focus_page' });
  }
});
addr.addEventListener('blur', () => { addr.value = state.url; });

// No browser context menu (long press) on the bar itself, only in the address field.
document.addEventListener('contextmenu', (e) => { if (e.target !== addr) e.preventDefault(); });

post({ cmd: 'ready' });
