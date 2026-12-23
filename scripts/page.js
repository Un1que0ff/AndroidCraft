// AndroidCraft - runs at the start of every web page (and frame).
// Talks to AndroidCraft through window.suppaPage, which only answers for this page's
// own origin:
//   -> {t:'hello'}                       <- {t:'css', css}  site-specific ad hiding
//                                         <- {t:'proc', rules}  procedural hiding (uBlock's :has-text...)
//                                         <- {t:'pw_fill', items:[{user, pass}]}  saved passwords
//   -> {t:'pw_submit', user, pass}       a sign-in form was sent (AndroidCraft offers to save it)
//   -> {t:'af_open', kinds}              a form's "Fill in" button: AndroidCraft shows its list
//                                        <- {t:'af_fill', kind, data}  the entry you chose
//   -> {t:'af_submit', kind, data}       a form with an address or card was sent (offer to save)
//   <- {t:'blob', url, token, name}      -> {t:'blob_data', token, data, name}  download of a blob: link
//   -> {t:'own_touch', pull}             this touch is the page's own (pull: only no pull to reload)
//   -> {t:'media', playing}              sound starts / stops (pages keep running in the background while it plays)
//   -> {t:'notif_q'} / {t:'notif_ask'}   <- {t:'notif_perm', p}  site notifications: the answer for this site / ask
//   -> {t:'notif_show', id, title, body, tag, icon}  <- {t:'notif_click', id}   -> {t:'notif_close', id, tag}
// Edit, then press Update in the browser.
(function () {
  if (window.__suppaPage || !window.suppaPage || /^suppa\./.test(location.hostname)) return;
  window.__suppaPage = true;
  var host = window.suppaPage;
  var send = function (m) { try { host.postMessage(JSON.stringify(m)); } catch (e) {} };

  // ---- sound: AndroidCraft pauses pages in the background, unless one is playing ----
  (function () {
    var last = false;
    var report = function () {
      var playing = false;
      var all = document.querySelectorAll('video, audio');
      for (var i = 0; i < all.length; i++) {
        var m = all[i];
        if (!m.paused && !m.ended && !m.muted && m.volume > 0) { playing = true; break; }
      }
      if (playing !== last) { last = playing; send({ t: 'media', playing: playing }); }
    };
    ['play', 'playing', 'pause', 'ended', 'volumechange', 'emptied'].forEach(function (e) {
      document.addEventListener(e, function () { setTimeout(report, 0); }, true);
    });
  })();

  // ---- site notifications: window.Notification (Android's WebView has none) ----
  // They become Android notifications; AndroidCraft asks once per site (main page only).
  if (window === window.top && !window.Notification && /^https?:$/.test(location.protocol)) (function () {
    var perm = 'default', waiting = [], nid = 0, live = {};
    var fire = function (n, type) {
      var e = new Event(type);
      try { if (typeof n['on' + type] === 'function') n['on' + type].call(n, e); } catch (x) { setTimeout(function () { throw x; }); }
      n.dispatchEvent(e);
    };
    var abs = function (u) { try { return u ? new URL(u, location.href).href : ''; } catch (e) { return ''; } };
    class Notification extends EventTarget {
      constructor(title, options) {
        super();
        if (arguments.length < 1) throw new TypeError("Failed to construct 'Notification': 1 argument required, but only 0 present.");
        var o = options || {};
        this.title = String(title);
        this.body = o.body ? String(o.body) : '';
        this.tag = o.tag ? String(o.tag) : '';
        this.icon = abs(o.icon);
        this.badge = abs(o.badge);
        this.image = abs(o.image);
        this.lang = o.lang || '';
        this.dir = o.dir || 'auto';
        this.data = o.data === undefined ? null : o.data;
        this.silent = !!o.silent;
        this.renotify = !!o.renotify;
        this.requireInteraction = !!o.requireInteraction;
        this.timestamp = o.timestamp || Date.now();
        this.actions = [];
        this.onclick = this.onshow = this.onclose = this.onerror = null;
        var me = this, id = ++nid;
        this._id = id;
        setTimeout(function () {
          if (perm !== 'granted') { fire(me, 'error'); return; }
          for (var k in live) if (me.tag && live[k].tag === me.tag) { delete live[k]; }
          live[id] = me;
          send({ t: 'notif_show', id: id, title: me.title, body: me.body, tag: me.tag, icon: me.icon, silent: me.silent, renotify: me.renotify });
          fire(me, 'show');
        }, 0);
      }
      close() {
        if (!live[this._id]) return;
        delete live[this._id];
        send({ t: 'notif_close', id: this._id, tag: this.tag });
        fire(this, 'close');
      }
      static get permission() { return perm; }
      static get maxActions() { return 0; }
      static requestPermission(cb) {
        return new Promise(function (resolve) {
          var done = function (p) { if (typeof cb === 'function') { try { cb(p); } catch (e) {} } resolve(p); };
          if (perm !== 'default') return done(perm);
          waiting.push(done);
          if (waiting.length === 1) send({ t: 'notif_ask' });
        });
      }
    }
    Object.defineProperty(window, 'Notification', { value: Notification, writable: true, configurable: true });
    // Notifications a service worker shows for its page (no push messages: only while the page is open).
    if (window.ServiceWorkerRegistration) {
      ServiceWorkerRegistration.prototype.showNotification = function (title, options) {
        if (perm !== 'granted') return Promise.reject(new TypeError('No notification permission has been granted for this origin.'));
        new Notification(title, options);
        return Promise.resolve();
      };
      ServiceWorkerRegistration.prototype.getNotifications = function () { return Promise.resolve([]); };
    }
    if (navigator.permissions && navigator.permissions.query) {
      var query = navigator.permissions.query.bind(navigator.permissions);
      navigator.permissions.query = function (d) {
        if (d && (d.name === 'notifications' || d.name === 'push')) {
          return Promise.resolve(Object.assign(new EventTarget(), { name: d.name, state: perm === 'default' ? 'prompt' : perm, onchange: null }));
        }
        return query(d);
      };
    }
    host.addEventListener('message', function (e) {
      var m;
      try { m = JSON.parse(e.data); } catch (x) { return; }
      if (m.t === 'notif_perm') {
        perm = m.p === 'granted' || m.p === 'denied' ? m.p : 'default';
        var w = waiting; waiting = [];
        w.forEach(function (f) { f(perm); });
      } else if (m.t === 'notif_click') {
        var n = live[m.id];
        if (n) { delete live[m.id]; fire(n, 'click'); }
      }
    });
    send({ t: 'notif_q' });
  })();

  function addStyle(css) {
    var s = document.createElement('style');
    s.textContent = css;
    (document.head || document.documentElement).appendChild(s);
  }

  // ---- procedural hiding rules (uBlock syntax: :has-text, :upward, :remove, :style...) ----
  var OPS = ['has-text', 'contains', 'upward', 'nth-ancestor', 'remove', 'style', 'min-text-length', 'matches-css',
    'matches-css-before', 'matches-css-after', 'matches-attr', 'matches-path', 'matches-media', 'remove-attr',
    'remove-class', 'watch-attr'];
  function textRe(a) {
    a = (a || '').trim();
    var m = /^\/(.+)\/([imsu]*)$/.exec(a);
    if (m) { try { return new RegExp(m[1], m[2]); } catch (e) { return null; } }
    if (/^".*"$/.test(a) || /^'.*'$/.test(a)) a = a.slice(1, -1);
    return new RegExp(a.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'));
  }
  // "base:op(arg):op(arg)" -> {base, ops:[[name, arg]]}, or null when it can't be read.
  function parseProc(sel) {
    var ops = [], base = null, i = 0, depth = 0, q = '';
    while (i < sel.length) {
      var c = sel[i];
      if (q) { if (c === '\\') i++; else if (c === q) q = ''; i++; continue; }
      if (c === '"' || c === "'") { q = c; i++; continue; }
      if (c === '(' || c === '[') depth++;
      else if (c === ')' || c === ']') depth--;
      else if (c === ':' && depth === 0) {
        var m = /^:([a-z-]+)\(/.exec(sel.slice(i));
        if (m && OPS.indexOf(m[1]) >= 0) {
          if (base === null) base = sel.slice(0, i).trim();
          // The argument, up to its closing bracket.
          var j = i + m[0].length, d = 1, qq = '';
          for (; j < sel.length; j++) {
            var cj = sel[j];
            if (qq) { if (cj === '\\') j++; else if (cj === qq) qq = ''; continue; }
            if (cj === '"' || cj === "'") qq = cj;
            else if (cj === '(') d++;
            else if (cj === ')' && --d === 0) break;
          }
          if (d !== 0) return null;
          ops.push([m[1], sel.slice(i + m[0].length, j)]);
          i = j + 1;
          // Only more operators may follow.
          if (i < sel.length && sel[i] !== ':') return null;
          continue;
        }
        if (base !== null) return null;
      }
      i++;
    }
    if (!base || !ops.length) return null;
    for (var k = 0; k < ops.length; k++) if (/:(has-text|contains|upward|remove|style|matches-|min-text)/.test(ops[k][1]) && ops[k][0] !== 'style') return null;
    try { document.querySelector(base); } catch (e) { return null; }
    return { base: base, ops: ops };
  }
  function runProc(r) {
    var els;
    try { els = Array.prototype.slice.call(document.querySelectorAll(r.base)); } catch (e) { return; }
    var action = ['hide'];
    for (var k = 0; k < r.ops.length && els.length; k++) {
      var op = r.ops[k][0], arg = r.ops[k][1], re, n;
      if (op === 'has-text' || op === 'contains') {
        re = textRe(arg); if (!re) return;
        els = els.filter(function (el) { return re.test(el.textContent); });
      } else if (op === 'min-text-length') {
        n = parseInt(arg, 10) || 0;
        els = els.filter(function (el) { return el.textContent.length >= n; });
      } else if (op === 'matches-css' || op === 'matches-css-before' || op === 'matches-css-after') {
        var pi = arg.indexOf(':');
        if (pi < 0) return;
        var prop = arg.slice(0, pi).trim(), raw = arg.slice(pi + 1).trim();
        var val = /^\/.*\/[imsu]*$/.test(raw) ? textRe(raw) : new RegExp('^' + raw.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '$');
        if (!val) return;
        var pseudo = op === 'matches-css' ? null : '::' + op.slice(12);
        els = els.filter(function (el) { return val.test(getComputedStyle(el, pseudo).getPropertyValue(prop)); });
      } else if (op === 'matches-attr') {
        var eq = arg.indexOf('=');
        var an = textRe(eq < 0 ? arg : arg.slice(0, eq)), av = eq < 0 ? null : textRe(arg.slice(eq + 1));
        els = els.filter(function (el) {
          for (var a = 0; a < el.attributes.length; a++) {
            var at = el.attributes[a];
            if (an.test(at.name) && (!av || av.test(at.value))) return true;
          }
          return false;
        });
      } else if (op === 'matches-path') {
        re = textRe(arg);
        if (!re || !re.test(location.pathname + location.search)) return;
      } else if (op === 'matches-media') {
        try { if (!matchMedia(arg).matches) return; } catch (e) { return; }
      } else if (op === 'upward' || op === 'nth-ancestor') {
        n = /^\d+$/.test(arg.trim()) ? parseInt(arg, 10) : 0;
        els = els.map(function (el) {
          if (n) { for (var u = 0; u < n && el; u++) el = el.parentElement; return el; }
          return el.parentElement && el.parentElement.closest(arg);
        }).filter(Boolean);
      } else if (op === 'remove' || op === 'style' || op === 'remove-attr' || op === 'remove-class') {
        action = [op, arg];
      }
    }
    els.forEach(function (el) {
      if (action[0] === 'hide') el.style.setProperty('display', 'none', 'important');
      else if (action[0] === 'remove') el.remove();
      else if (action[0] === 'style') action[1].split(';').forEach(function (d) {
        var c = d.indexOf(':');
        if (c > 0) el.style.setProperty(d.slice(0, c).trim(), d.slice(c + 1).replace(/!important/, '').trim(), 'important');
      });
      else if (action[0] === 'remove-attr') action[1].split('|').forEach(function (a) { el.removeAttribute(a.trim()); });
      else if (action[0] === 'remove-class') action[1].split('|').forEach(function (a) { el.classList.remove(a.trim()); });
    });
  }
  function procedural(list) {
    var rules = [];
    (list || []).forEach(function (sel) {
      var r = parseProc(sel);
      if (!r) return;
      // Only a style for a plain selector: a style sheet does it.
      if (r.ops.length === 1 && r.ops[0][0] === 'style') {
        addStyle(r.base + '{' + r.ops[0][1].split(';').filter(function (d) { return d.trim(); }).map(function (d) { return d.replace(/!important/, '') + ' !important'; }).join(';') + '}');
        return;
      }
      rules.push(r);
    });
    if (!rules.length) return;
    var run = function () { rules.forEach(function (r) { try { runProc(r); } catch (e) {} }); };
    var timer = 0;
    var start = function () {
      run();
      new MutationObserver(function () { if (!timer) timer = setTimeout(function () { timer = 0; run(); }, 150); })
        .observe(document.documentElement, { childList: true, subtree: true, characterData: true });
    };
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start, { once: true }); else start();
  }

  // ---- passwords: fill in, and offer to save after signing in ----
  var creds = [];
  function visible(el) { return !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length); }
  function userFieldFor(pw) {
    var list = Array.prototype.slice.call((pw.form || document).querySelectorAll('input'));
    var i = list.indexOf(pw);
    for (var k = i - 1; k >= 0; k--) {
      var t = (list[k].type || 'text').toLowerCase();
      if ((t === 'text' || t === 'email' || t === 'tel') && visible(list[k])) return list[k];
    }
    return null;
  }
  function setValue(el, v) {
    var proto = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
    proto.set.call(el, v);
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }
  function fill() {
    if (!creds.length) return;
    var c = creds[0];
    document.querySelectorAll('input[type=password]').forEach(function (pw) {
      if (!visible(pw) || pw.value || pw.autocomplete === 'new-password') return;
      var u = userFieldFor(pw);
      if (u && !u.value && c.user) setValue(u, c.user);
      setValue(pw, c.pass);
    });
  }
  var lastSent = '';
  function capture(scope) {
    var pws = (scope || document).querySelectorAll('input[type=password]');
    for (var i = 0; i < pws.length; i++) {
      var pw = pws[i];
      if (!pw.value) continue;
      var u = userFieldFor(pw);
      var user = u ? u.value : '';
      var key = user + '\n' + pw.value;
      if (key === lastSent) return;
      lastSent = key;
      send({ t: 'pw_submit', user: user, pass: pw.value });
      return;
    }
  }
  document.addEventListener('submit', function (e) { capture(e.target); }, true);
  // Sign-in pages that never send a real form: the button next to the password.
  document.addEventListener('click', function (e) {
    var b = e.target.closest && e.target.closest('button, input[type=submit], [role=button]');
    if (b && document.querySelector('input[type=password]')) setTimeout(function () { capture(); }, 0);
  }, true);
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Enter' && e.target && e.target.type === 'password') capture();
  }, true);

  // ---- pull down to reload: only when the page itself does not use the touch ----
  // (an inner list that is scrolled down, a map, a game, overscroll-behavior: none...)
  if (window === window.top) {
    var vetoed = false;
    var scrolledUp = function (el) {
      // (the body counts too: some sites scroll it instead of the page)
      for (; el && el !== document.documentElement; el = el.parentElement) {
        if (el.scrollTop > 0) {
          var o = getComputedStyle(el).overflowY;
          if (o === 'auto' || o === 'scroll' || o === 'overlay') return true;
        }
      }
      return false;
    };
    var noPull = function () {
      var r = document.documentElement, b = document.body;
      var ob = function (el) { return el ? getComputedStyle(el).overscrollBehaviorY : ''; };
      return ob(r) === 'none' || ob(r) === 'contain' || ob(b) === 'none' || ob(b) === 'contain';
    };
    // A place that doesn't scroll up and down with the finger (touch-action: none, pan-x...):
    // a signature or drawing pad, a map, a slider. Many draw with pointer events, which never
    // mark the touch as their own: the address bar followed the finger and the page moved.
    var noPanY = function (el) {
      for (; el && el.nodeType === 1; el = el.parentElement) {
        var ta = getComputedStyle(el).touchAction;
        if (ta && ta !== 'auto' && ta !== 'manipulation' && !/pan-y|pan-up|pan-down/.test(ta)) return true;
        if (el === document.body) break;
      }
      return false;
    };
    window.addEventListener('touchstart', function (e) {
      vetoed = false;
      if (e.touches.length > 1 || scrolledUp(e.target) || noPanY(e.target)) { vetoed = true; send({ t: 'own_touch' }); }
      // overscroll-behavior: no pull to reload, but the address bar still follows the finger.
      else if (noPull()) send({ t: 'own_touch', pull: true });
    }, { capture: true, passive: true });
    // After the page's own handlers (these are added first, on window, bubbling: they run last).
    // A drawing pad that keeps the touch from its very start.
    window.addEventListener('touchstart', function (e) {
      if (!vetoed && e.defaultPrevented) { vetoed = true; send({ t: 'own_touch' }); }
    }, { passive: true });
    window.addEventListener('touchmove', function (e) {
      if (!vetoed && e.defaultPrevented) { vetoed = true; send({ t: 'own_touch' }); }
    }, { passive: true });
  }

  // ---- strong passwords for sign-up forms ----
  function strongPassword() {
    var sets = ['ABCDEFGHJKLMNPQRSTUVWXYZ', 'abcdefghijkmnopqrstuvwxyz', '23456789', '%$&#@!?*+-'];
    var all = sets.join(''), out = [], r = new Uint32Array(16);
    crypto.getRandomValues(r);
    for (var i = 0; i < 16; i++) out.push((i < 4 ? sets[i] : all)[r[i] % (i < 4 ? sets[i].length : all.length)]);
    for (var j = out.length - 1; j > 0; j--) { var k = r[j] % (j + 1); var t = out[j]; out[j] = out[k]; out[k] = t; }
    return out.join('');
  }
  var chip = null, chipFor = null;
  function hideChip() { if (chip) { chip.remove(); chip = null; chipFor = null; } }
  function placeChip() {
    if (!chip || !chipFor) return;
    var r = chipFor.getBoundingClientRect();
    chip.style.left = Math.max(4, r.left) + 'px';
    chip.style.top = (r.bottom + 4) + 'px';
  }
  function isNewPassword(el) {
    if (!el || el.tagName !== 'INPUT' || el.type !== 'password') return false;
    if (el.autocomplete === 'new-password') return true;
    // Two password fields in one form (password + repeat) = signing up.
    var f = el.form || document;
    return f.querySelectorAll('input[type=password]').length >= 2 && !el.value;
  }
  document.addEventListener('focusin', function (e) {
    var el = e.target;
    hideChip();
    if (!isNewPassword(el) || el.value) return;
    var pw = strongPassword();
    chip = document.createElement('div');
    chip.textContent = '🔑  ' + ((window.__acText && window.__acText.strong) || 'Use a strong password:') + ' ' + pw;
    chipFor = el;
    chip.style.cssText = 'all:initial;position:fixed;z-index:2147483647;' +
      'max-width:calc(100vw - 8px);box-sizing:border-box;padding:9px 12px;border-radius:10px;background:#1f1f1f;color:#ececec;' +
      'font:500 14px system-ui,sans-serif;box-shadow:0 4px 16px rgba(0,0,0,.35);white-space:nowrap;overflow:hidden;text-overflow:ellipsis';
    chip.addEventListener('mousedown', function (ev) { ev.preventDefault(); });
    chip.addEventListener('click', function (ev) {
      ev.preventDefault();
      var f = el.form || document;
      f.querySelectorAll('input[type=password]').forEach(function (p) { if (!p.value || p === el) setValue(p, pw); });
      hideChip();
    });
    document.documentElement.appendChild(chip);
    placeChip();
  }, true);
  document.addEventListener('focusout', function () { setTimeout(hideChip, 200); }, true);
  // The field moves (the keyboard opens, the page scrolls): the offer moves with it.
  window.addEventListener('scroll', placeChip, { passive: true });
  window.addEventListener('resize', placeChip);

  // ---- addresses and payment methods (Settings -> Addresses and payments) ----
  // This page never sees the saved list: the "Fill in" button asks AndroidCraft,
  // which shows its own list; only the entry you choose comes back (af_fill).
  if (window.__acAutofill) (function () {
    var AC = {
      'given-name': 'given', 'first-name': 'given', 'additional-name': '', 'family-name': 'family', 'name': 'name',
      'organization': 'org', 'street-address': 'street', 'address-line1': 'line1', 'address-line2': 'line2',
      'address-line3': '', 'address-level2': 'city', 'address-level1': 'state', 'postal-code': 'zip',
      'country': 'country', 'country-name': 'country', 'tel': 'tel', 'tel-national': 'tel', 'email': 'email',
      'cc-name': 'cc-name', 'cc-number': 'cc-number', 'cc-exp': 'cc-exp', 'cc-exp-month': 'cc-month',
      'cc-exp-year': 'cc-year', 'cc-csc': 'cc-csc'
    };
    // Guesses from the field's name, id, placeholder and label (English, Russian, German, Spanish, Chinese).
    var GUESS = [
      ['cc-csc', /cvc|cvv|csc|cvn|security.?code|card.?code|pr[uü]fnummer|c[oó]digo.?de.?seguridad|код.?безопасност|安全码/],
      ['cc-exp', /mm\s*\/\s*(yy|jj|aa|гг)|exp.{0,4}(mm|month).{0,4}(yy|year)/],
      ['cc-number', /card.?(num|no\b|nr)|cc.?num|ccno|cardnum|credit.?card|\bpan\b|kartennummer|n[uú]mero.?de.?(la.?)?tarjeta|номер.?карт|卡号/],
      ['cc-name', /(card|cc).?(holder|owner|name)|name.?on.?card|cardholder|karteninhaber|titular|держател|имя.?на.?карт|持卡人/],
      ['cc-month', /(exp|ablauf|g[uü]ltig|venc|срок|有效).{0,12}(month|mon\b|mm\b|monat|mes\b|месяц)|cc.?month|exp.?m(m|onth)?\b/],
      ['cc-year', /(exp|ablauf|g[uü]ltig|venc|срок|有效).{0,12}(year|yy|jahr|a[nñ]o|год)|cc.?year|exp.?y(y|yyy|ear)?\b/],
      ['cc-exp', /expir|exp.?date|valid.?(thru|until)|mm.?\/.?yy|ablaufdatum|g[uü]ltig.?bis|vencimiento|caducidad|срок.?действ|有效期/],
      ['email', /e.?mail|почт|correo|邮箱|电子邮件/],
      ['tel', /phone|\btel\b|telephone|mobile|handy|telefon|телефон|tel[eé]fono|m[oó]vil|电话|手机/],
      ['zip', /zip|postal|post.?code|postleitzahl|\bplz\b|индекс|c[oó]digo.?postal|邮编|邮政编码/],
      ['line2', /address.?(line)?.?2|addr2|apartment|\bapt\b|suite|\bunit\b|adresszusatz|квартир|piso|apartamento|depto/],
      ['line1', /address|street|addr|stra(ss|ß)e|адрес|улиц|direcci[oó]n|calle|domicilio|地址|街道/],
      ['city', /city|town|locality|stadt|\bort\b|город|населен|ciudad|localidad|municipio|城市|市/],
      ['state', /state|province|region|county|bundesland|област|регион|край|provincia|estado|省/],
      ['country', /country|\bland\b|страна|pa[ií]s|国家/],
      ['org', /company|organi[sz]ation|firma|unternehmen|организац|компани|empresa|公司/],
      ['family', /last.?name|surname|family.?name|lname|nachname|фамили|apellido|姓(?!名)/],
      ['given', /first.?name|given.?name|fname|vorname|^имя|nombre(?!.*(usuario|completo))|名(?!称)/],
      ['name', /full.?name|^name$|your.?name|полное.?имя|^фио|nombre.?completo|姓名/]
    ];
    var SKIP = /^(hidden|submit|button|checkbox|radio|password|file|search|image|reset|range|color|date|time|datetime-local|week|url|number)$/;
    function words(el) {
      var t = [el.name, el.id, el.getAttribute('placeholder'), el.getAttribute('aria-label'), el.getAttribute('data-testid')];
      try { if (el.labels && el.labels[0]) t.push(el.labels[0].textContent); } catch (e) {}
      return t.filter(Boolean).join(' ').toLowerCase().replace(/\s+/g, ' ').trim();
    }
    function kindOf(el) {
      if (!el || (el.tagName !== 'INPUT' && el.tagName !== 'SELECT')) return '';
      if (el.tagName === 'INPUT' && SKIP.test((el.type || 'text').toLowerCase()) && el.type !== 'number') return '';
      var ac = (el.getAttribute('autocomplete') || '').toLowerCase().split(/\s+/).filter(function (w) {
        return !/^(section-|shipping|billing|home|work|mobile)/.test(w);
      }).pop();
      if (ac && AC[ac] !== undefined) return AC[ac];
      if (ac === 'off' || ac === 'username' || ac === 'current-password' || ac === 'new-password' || ac === 'one-time-code') return '';
      if (el.type === 'email') return 'email';
      if (el.type === 'tel') return 'tel';
      var w = words(el);
      if (!w || /user.?name|login|логин|пользоват|usuario|benutzer|search|coupon|promo|gift|captcha/.test(w)) return '';
      if (el.type === 'number' && !/cc|card|exp|zip|postal|tarjeta|karte|карт/.test(w)) return '';
      for (var i = 0; i < GUESS.length; i++) if (GUESS[i][1].test(w)) return GUESS[i][0];
      return '';
    }
    var isCard = function (k) { return k.indexOf('cc-') === 0; };
    function scopeOf(el) { return el.form || el.closest('form') || document; }
    function fields(scope) {
      var out = [];
      scope.querySelectorAll('input, select').forEach(function (f) {
        var k = kindOf(f);
        if (k && visible(f)) out.push([f, k]);
      });
      return out;
    }
    function paypalField(el, k) {
      return k === 'email' && (/(^|\.)paypal\.com$/.test(location.hostname) || /paypal/.test(words(el)));
    }
    // Which saved kinds fit this field: a card field, an address form (3 or more
    // address fields: a lone e-mail box is not one), a PayPal e-mail box.
    function kindsFor(el) {
      var k = kindOf(el);
      if (!k) return [];
      if (isCard(k)) return k === 'cc-csc' ? [] : ['card'];
      var out = [];
      if (paypalField(el, k)) out.push('paypal');
      var n = fields(scopeOf(el)).filter(function (x) { return !isCard(x[1]); }).length;
      if (n >= 3) out.push('address');
      return out;
    }

    var box = null, boxFor = null, scope = null, focused = null;
    function hide() { if (box) { box.remove(); box = null; boxFor = null; } }
    function place() {
      if (!box || !boxFor) return;
      var r = boxFor.getBoundingClientRect();
      box.style.left = Math.max(4, Math.min(r.left, innerWidth - box.offsetWidth - 4)) + 'px';
      box.style.top = (r.bottom + 4) + 'px';
    }
    document.addEventListener('focusin', function (e) {
      var el = e.target;
      hide();
      var kinds = kindsFor(el);
      if (!kinds.length || isNewPassword(el)) return;
      box = document.createElement('div');
      var T = typeof window.__acAutofill === 'object' ? window.__acAutofill : {};
      box.textContent = (kinds[0] === 'address' ? '🏠  ' : '💳  ') + (T[kinds[0]] || (kinds[0] === 'card' ? 'Fill in a card' : kinds[0] === 'paypal' ? 'Fill in PayPal' : 'Fill in an address'));
      box.style.cssText = 'all:initial;position:fixed;z-index:2147483647;padding:9px 12px;border-radius:10px;background:#1f1f1f;color:#ececec;' +
        'font:500 14px system-ui,sans-serif;box-shadow:0 4px 16px rgba(0,0,0,.35);white-space:nowrap;cursor:pointer';
      boxFor = el;
      box.addEventListener('mousedown', function (ev) { ev.preventDefault(); });
      box.addEventListener('click', function (ev) {
        ev.preventDefault();
        focused = el;
        scope = scopeOf(el);
        hide();
        send({ t: 'af_open', kinds: kinds });
      });
      document.documentElement.appendChild(box);
      place();
    }, true);
    document.addEventListener('focusout', function () { setTimeout(function () { if (box && document.activeElement !== boxFor) hide(); }, 200); }, true);
    window.addEventListener('scroll', place, { passive: true });
    window.addEventListener('resize', place);

    // ---- filling ----
    var COUNTRY = { us: 'united states', gb: 'united kingdom', de: 'germany', ru: 'russia', es: 'spain', cn: 'china', fr: 'france', it: 'italy', ca: 'canada', ua: 'ukraine', md: 'moldova', ro: 'romania', pl: 'poland', nl: 'netherlands', at: 'austria', ch: 'switzerland', mx: 'mexico', ar: 'argentina', br: 'brazil', in: 'india', jp: 'japan', au: 'australia' };
    function pickOption(sel, wants) {
      wants = wants.filter(Boolean).map(function (w) { return String(w).toLowerCase().trim(); });
      for (var pass = 0; pass < 2; pass++) {
        for (var i = 0; i < sel.options.length; i++) {
          var o = sel.options[i], v = o.value.toLowerCase().trim(), t = o.textContent.toLowerCase().trim();
          for (var j = 0; j < wants.length; j++) {
            var w = wants[j];
            if (pass === 0 ? (v === w || t === w) : (w.length > 2 && (t.indexOf(w) === 0 || v.indexOf(w) === 0))) {
              sel.selectedIndex = i;
              sel.dispatchEvent(new Event('input', { bubbles: true }));
              sel.dispatchEvent(new Event('change', { bubbles: true }));
              return true;
            }
          }
        }
      }
      return false;
    }
    function valueFor(k, d, f) {
      var m = String(d.month || '').replace(/^0/, ''), y = String(d.year || '');
      var mm = m ? ('0' + m).slice(-2) : '';
      switch (k) {
        case 'given': return d.given;
        case 'family': return d.family;
        case 'name': return [d.given, d.family].filter(Boolean).join(' ');
        case 'street': return [d.line1, d.line2].filter(Boolean).join(f.tagName === 'TEXTAREA' ? '\n' : ', ');
        case 'line1': return d.line1;
        case 'line2': return d.line2;
        case 'cc-name': return d.name;
        case 'cc-number': return d.number;
        case 'cc-month': return f.tagName === 'SELECT' ? [mm, m] : mm;
        case 'cc-year': return f.tagName === 'SELECT' ? [y, y.slice(-2)] : ((+f.maxLength > 0 && +f.maxLength <= 2) || /\byy\b/i.test(f.placeholder || '') ? y.slice(-2) : y);
        case 'cc-exp': return mm && y ? mm + '/' + (/yyyy/i.test(f.placeholder || '') || +f.maxLength >= 7 ? y : y.slice(-2)) : '';
        case 'country': return f.tagName === 'SELECT' ? [d.country, COUNTRY[String(d.country || '').toLowerCase()]] : d.country;
        default: return d[k];
      }
    }
    function fillWith(kind, d) {
      var sc = scope && scope.isConnected !== false ? scope : document;
      // The card's own frame (payment forms in an iframe) has only the card fields.
      var list = fields(sc);
      if (focused && list.every(function (x) { return x[0] !== focused; })) { var k0 = kindOf(focused); if (k0) list.push([focused, k0]); }
      if (kind === 'card') d.email = undefined;
      list.forEach(function (x) {
        var f = x[0], k = x[1];
        if (kind === 'card' ? !isCard(k) : isCard(k)) return;
        if (kind === 'paypal' && k !== 'email') return;
        if (f !== focused && f.value && f.tagName !== 'SELECT') return;
        var v = valueFor(k, d, f);
        if (v == null || v === '' || (Array.isArray(v) && !v.filter(Boolean).length)) return;
        if (f.tagName === 'SELECT') pickOption(f, Array.isArray(v) ? v : [v]);
        else setValue(f, Array.isArray(v) ? v[0] : String(v));
      });
    }

    // ---- offer to save what a form sends ----
    var lastAf = '';
    function collect(sc) {
      var addr = {}, card = {}, n = 0;
      fields(sc || document).forEach(function (x) {
        var f = x[0], k = x[1];
        var v = f.tagName === 'SELECT' ? (f.selectedIndex > 0 ? f.options[f.selectedIndex].textContent.trim() : '') : f.value.trim();
        if (!v) return;
        if (k === 'cc-name') card.name = v;
        else if (k === 'cc-number') card.number = v;
        else if (k === 'cc-month') card.month = v.replace(/\D/g, '');
        else if (k === 'cc-year') card.year = v.replace(/\D/g, '').length === 2 ? '20' + v.replace(/\D/g, '') : v.replace(/\D/g, '');
        else if (k === 'cc-exp') { var p = v.split(/\D+/).filter(Boolean); if (p.length >= 2) { card.month = p[0]; card.year = p[1].length === 2 ? '20' + p[1] : p[1]; } }
        else if (k === 'cc-csc') return;   // never
        else if (k === 'name') { var s = v.split(' '); addr.family = s.length > 1 ? s.pop() : ''; addr.given = s.join(' '); n++; }
        else if (k === 'street') { addr.line1 = v.split(/\n|, /)[0]; n++; }
        else { addr[k] = v; n++; }
      });
      var sent = false;
      if (card.number) {
        var key = 'c' + card.number;
        if (key !== lastAf) { lastAf = key; send({ t: 'af_submit', kind: 'card', data: card }); }
        sent = true;
      }
      if (!sent && n >= 3 && addr.line1) {
        var key2 = 'a' + addr.line1 + addr.zip;
        if (key2 !== lastAf) { lastAf = key2; send({ t: 'af_submit', kind: 'address', data: addr }); }
      }
    }
    document.addEventListener('submit', function (e) { collect(e.target); }, true);
    document.addEventListener('click', function (e) {
      var b = e.target.closest && e.target.closest('button, input[type=submit], [role=button]');
      if (b) setTimeout(function () { collect(b.form || b.closest('form') || document); }, 0);
    }, true);

    host.addEventListener('message', function (e) {
      var m;
      try { m = JSON.parse(e.data); } catch (x) { return; }
      if (m.t === 'af_fill' && m.data) fillWith(m.kind, m.data);
    });
  })();

  // ---- downloads of blob: links ----
  function blobDownload(m) {
    fetch(m.url).then(function (r) { return r.blob(); }).then(function (b) {
      var fr = new FileReader();
      fr.onload = function () { send({ t: 'blob_data', token: m.token, data: fr.result, name: m.name }); };
      fr.readAsDataURL(b);
    }).catch(function () { send({ t: 'blob_data', token: m.token, data: '', name: m.name }); });
  }

  host.addEventListener('message', function (e) {
    var m;
    try { m = JSON.parse(e.data); } catch (x) { return; }
    if (m.t === 'css') {
      if (document.documentElement) addStyle(m.css);
      else document.addEventListener('DOMContentLoaded', function () { addStyle(m.css); });
    } else if (m.t === 'proc') {
      procedural(m.rules);
    } else if (m.t === 'pw_fill') {
      creds = m.items || [];
      fill();
      document.addEventListener('DOMContentLoaded', fill);
      // Sign-in forms drawn later by the page's own scripts.
      var n = 0;
      var t = setInterval(function () { fill(); if (++n > 20) clearInterval(t); }, 500);
    } else if (m.t === 'blob') {
      blobDownload(m);
    }
  });
  send({ t: 'hello' });
})();
