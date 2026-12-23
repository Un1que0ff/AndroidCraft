// AndroidCraft - "Web only" on Google search (from BrowserCraft's unlocked.js).
// A switch on Google's result pages: on, every search shows plain web results
// (udm=14: no AI Overview, no ads, no "People also ask" boxes) until you turn
// it off; AndroidCraft remembers it (Settings -> Browsing -> Google: Web only).
// Only on the "All" tab: Images, Videos, News... stay as they are.
// AndroidCraft puts window.__acGoogle ({webOnly, accent}) in front of this file.
// Edit, then reload the page.
(function () {
  if (window.top !== window || window.__acGoogleInit) return;
  if (!/^(www\.)?google\.(com|cat|[a-z]{2}|co\.[a-z]{2}|com\.[a-z]{2})$/.test(location.hostname) || location.pathname !== '/search') return;
  window.__acGoogleInit = true;
  const OPT = Object.assign({ webOnly: false, accent: '#5b9dff' }, window.__acGoogle || {});
  const url = new URL(location.href);
  const p = url.searchParams;
  if (!p.get('q')) return;
  // Google's own "Web" tab is udm=web now (it was udm=14).
  const isWeb = p.get('udm') === '14' || p.get('udm') === 'web';
  const allTab = !p.has('udm') && !p.has('tbm');
  // Switched on: plain web results for a new search (once, so Google's "All" link still works after).
  if (OPT.webOnly && allTab && !sessionStorage.getItem('ac-webonly-' + p.get('q'))) {
    sessionStorage.setItem('ac-webonly-' + p.get('q'), '1');
    p.set('udm', '14');
    location.replace(url.toString());
    return;
  }
  if (!isWeb && !allTab) return;   // Images, Videos, News...

  const ink = (() => {
    const n = parseInt(String(OPT.accent).slice(1), 16);
    if (isNaN(n)) return '#ffffff';
    const l = 0.299 * (n >> 16) + 0.587 * ((n >> 8) & 255) + 0.114 * (n & 255);
    return l > 150 ? '#000000' : '#ffffff';
  })();

  // Google's ads in the results: hidden while Web only is on.
  const ADS = ['#tads', '#tadsb', '#bottomads', '#taw [data-text-ad]', 'div[data-text-ad]', '.commercial-unit-desktop-top',
    '.commercial-unit-mobile-top', '.cu-container', '.pla-unit', 'div[data-pla]', '[aria-label="Ads"]', '[aria-label="Sponsored"]'];
  function hideAds() {
    const css = ADS.map((x) => x + '{display:none!important}').join('\n');
    try {
      const sheet = new CSSStyleSheet();   // allowed by Google's page rules, unlike a <style> tag
      sheet.replaceSync(css);
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
    } catch (e) {}
  }

  function button() {
    if (document.getElementById('ac-webonly')) return;
    const on = isWeb;
    const u = new URL(url.toString());
    u.searchParams.delete('tbm');
    if (on) u.searchParams.delete('udm'); else u.searchParams.set('udm', '14');
    const b = document.createElement('a');
    b.id = 'ac-webonly';
    b.href = u.toString();
    b.setAttribute('role', 'switch');
    b.setAttribute('aria-checked', on ? 'true' : 'false');
    // (In the interface language: AndroidCraft gives the texts.)
    const TX = OPT.text || {};
    b.title = on
      ? TX.on || 'Web only is on: plain web results, without AI Overview and ads, for every search. Tap to turn it off'
      : TX.off || 'Web only: plain web results, without AI Overview and ads. Tap to turn it on for every search';
    b.textContent = TX.label || 'Web only';
    const dot = document.createElement('span');
    dot.style.cssText = 'display:inline-block;width:8px;height:8px;border-radius:50%;margin-right:7px;vertical-align:1px;'
      + 'background:' + (on ? ink : OPT.accent) + ';';
    b.prepend(dot);
    b.style.cssText = 'position:fixed;right:12px;bottom:calc(16px + env(safe-area-inset-bottom));z-index:2147483000;'
      + 'padding:9px 14px;border-radius:20px;font:500 14px/1 arial,sans-serif;text-decoration:none;'
      + 'box-shadow:0 2px 8px rgba(0,0,0,.3);-webkit-tap-highlight-color:transparent;'
      + (on ? 'background:' + OPT.accent + ';color:' + ink + ';' : 'background:#303134;color:#e8eaed;');
    b.addEventListener('click', (e) => {
      e.preventDefault();
      try { window.suppaPage.postMessage(JSON.stringify({ t: 'web_only', on: !on })); } catch (x) {}
      sessionStorage.setItem('ac-webonly-' + p.get('q'), '1');
      location.href = u.toString();
    });
    document.body.appendChild(b);
  }
  const start = () => { button(); if (isWeb) hideAds(); };
  if (document.body) start(); else document.addEventListener('DOMContentLoaded', start, { once: true });
})();
