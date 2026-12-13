// AndroidCraft: Translate page (from BrowserCraft's translate_core.rs). The page's text is
// collected here, AndroidCraft asks Google Translate for it (Translate.kt) and the words
// are swapped in place: the page keeps its look, links and your login; nothing reloads.
// Text the page adds later is translated as it appears. Run again: back to the original.
(function (tl) {
  var post = function (m) { try { window.suppaPage.postMessage(JSON.stringify(m)); } catch (e) {} };
  var T = window.__suppaTr;
  if (T) { T.toggle(); return; }
  T = window.__suppaTr = { on: true, items: [], batches: {}, next: 1, cache: Object.create(null) };
  var SKIP = /^(SCRIPT|STYLE|NOSCRIPT|CODE|PRE|TEXTAREA|KBD|SAMP|VAR|SVG|MATH|IFRAME|OBJECT|CANVAS|TEMPLATE)$/;
  var LETTER = /[A-Za-zÀ-ɏͰ-ϿЀ-ӿ֐-ۿऀ-෿฀-໿ᄀ-ᇿ぀-ヿ㐀-鿿가-힯]/;
  var ATTRS = ['placeholder', 'title', 'aria-label', 'alt'];
  var skipEl = function (e) {
    for (; e; e = e.parentElement) {
      if (SKIP.test(e.tagName) || e.isContentEditable || e.getAttribute('translate') === 'no' || (e.classList && e.classList.contains('notranslate'))) return true;
    }
    return false;
  };
  var queue = [], collecting = false;
  // An item: a text node or an attribute; its original and its translation.
  var add = function (it) {
    var v = it.get();
    if (!v || !LETTER.test(v) || v.length > 4000) return;
    var m = /^(\s*)([\s\S]*?)(\s*)$/.exec(v);
    it.orig = v; it.lead = m[1]; it.core = m[2]; it.trail = m[3]; it.tr = null;
    T.items.push(it);
    // Translated before (pages like YouTube redraw the same words): no new request.
    var known = T.cache[it.core];
    if (known) {
      it.tr = it.lead + known + it.trail;
      if (T.on) { busy = true; it.set(it.tr); busy = false; }
      return;
    }
    queue.push(it);
  };
  var collect = function (root) {
    if (!root || (root.nodeType === 1 && skipEl(root))) return;
    if (root.nodeType === 3) {
      if (!root.__suppaTr && root.parentElement && !skipEl(root.parentElement)) {
        root.__suppaTr = 1;
        add({ get: function () { return root.nodeValue; }, set: function (v) { root.__suppaSet = v; root.nodeValue = v; }, node: root, el: root.parentElement });
      }
      if (!collecting) send();
      return;
    }
    var w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT, {
      acceptNode: function (n) {
        if (n.nodeType === 1) return SKIP.test(n.tagName) || n.isContentEditable || n.getAttribute('translate') === 'no' || n.classList.contains('notranslate') ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_SKIP;
        return n.__suppaTr ? NodeFilter.FILTER_SKIP : NodeFilter.FILTER_ACCEPT;
      }
    });
    var n;
    var texts = [];
    while ((n = w.nextNode())) texts.push(n);
    collecting = true;
    texts.forEach(function (t) { collect(t); });
    collecting = false;
    var els = root.nodeType === 1 ? [root].concat([].slice.call(root.querySelectorAll('[placeholder],[title],[aria-label],img[alt],input[type=submit],input[type=button]'))) : [];
    els.forEach(function (el) {
      if (!el.getAttribute || skipEl(el)) return;
      el.__suppaTrA = el.__suppaTrA || {};
      ATTRS.concat(el.tagName === 'INPUT' && /^(submit|button)$/i.test(el.type) ? ['value'] : []).forEach(function (a) {
        if (el.__suppaTrA[a] || !el.getAttribute(a)) return;
        el.__suppaTrA[a] = 1;
        add({ get: function () { return el.getAttribute(a); }, set: function (v) { el.setAttribute(a, v); }, el: el });
      });
    });
    send();
  };
  // What you see first: texts on the screen, then the rest of the page, then hidden ones
  // (closed menus...). One request at a time goes to Google: page order alone left the
  // screen half done until the last requests.
  var rank = function (it) {
    var e = it.el;
    if (!e || !e.isConnected) return 2;
    var r = e.getBoundingClientRect();
    if (!r.width && !r.height) return 2;
    // (A closed menu over the page: there, but transparent or hidden.)
    if (e.checkVisibility && !e.checkVisibility({ opacityProperty: true, visibilityProperty: true })) return 2;
    return r.bottom > 0 && r.top < innerHeight && r.right > 0 && r.left < innerWidth ? 0 : 1;
  };
  var send = function () {
    if (queue.length > 1) {
      queue.forEach(function (it, i) { it.rank = rank(it); it.i = i; });
      queue.sort(function (a, b) { return a.rank - b.rank || a.i - b.i; });
    }
    // The same text (a menu shown twice, "Add to cart" on every product) is asked for once:
    // its answer goes to every copy.
    var groups = [], byText = Object.create(null);
    queue.forEach(function (it) {
      var g = byText[it.core];
      if (!g) { g = byText[it.core] = { core: it.core, items: [] }; groups.push(g); }
      g.items.push(it);
    });
    queue = [];
    while (groups.length) {
      var batch = [], len = 0;
      while (groups.length && batch.length < 60 && len + groups[0].core.length < 1800) {
        var g = groups.shift();
        batch.push(g);
        len += g.core.length;
      }
      if (!batch.length) batch.push(groups.shift());   // one long text alone
      var id = T.next++;
      T.batches[id] = batch;
      post({ t: 'translate', b: id, tl: tl, q: batch.map(function (x) { return x.core; }) });
    }
  };
  T.apply = function (id, list) {
    var batch = T.batches[id];
    delete T.batches[id];
    if (!batch) return;
    busy = true;
    batch.forEach(function (g, i) {
      if (!list[i]) return;
      T.cache[g.core] = list[i];
      g.items.forEach(function (it) {
        it.tr = it.lead + list[i] + it.trail;
        if (T.on && it.get() === it.orig) it.set(it.tr);
      });
    });
    busy = false;
  };
  T.toggle = function () {
    T.on = !T.on;
    busy = true;
    T.items.forEach(function (it) {
      if (!it.tr) return;
      var now = it.get();
      if (T.on && now === it.orig) it.set(it.tr);
      else if (!T.on && now === it.tr) it.set(it.orig);
    });
    busy = false;
    if (T.on) collect(document.body);
  };
  // New or changed text later on (lazy-loaded lists, menus, live updates).
  var busy = false, pending = [], timer = 0;
  new MutationObserver(function (muts) {
    if (busy || !T.on) return;
    muts.forEach(function (m) {
      if (m.type === 'characterData') {
        var n = m.target;
        if (n.__suppaSet === n.nodeValue) return;
        // A page that keeps writing its own text back: leave that node alone.
        n.__suppaFlips = (n.__suppaFlips || 0) + 1;
        if (n.__suppaFlips > 8) return;
        n.__suppaTr = 0;   // the page wrote new text: translate that
        pending.push(n);
      } else {
        for (var i = 0; i < m.addedNodes.length; i++) pending.push(m.addedNodes[i]);
      }
    });
    clearTimeout(timer);
    timer = setTimeout(function () {
      var list = pending; pending = [];
      list.forEach(function (n) { if (n.isConnected) collect(n); });
    }, 400);
  }).observe(document.documentElement, { childList: true, subtree: true, characterData: true });
  collect(document.body);
  var title = document.querySelector('title');
  if (title) collect(title);
})('__TL__')
