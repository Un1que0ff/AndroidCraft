// AndroidCraft - answers cookie banners for you.
// Runs on every page (Settings -> Privacy -> Cookie popups):
//   "necessary" (default): clicks "Reject all" / "Only necessary"; if the banner
//                has no such button, its close (×) button (= no consent).
//   "all":       clicks "Accept all".
// AndroidCraft puts window.__suppaCookieMode in front of this file.
// Edit, then press Update in the browser.
(function () {
  if (window.__suppaCookies) return;
  window.__suppaCookies = true;
  var MODE = window.__suppaCookieMode === 'all' ? 'all' : 'necessary';

  // "Reject" / "only necessary" buttons of known consent tools.
  var REJECT_SELECTORS = [
    '#onetrust-reject-all-handler', '.ot-pc-refuse-all-handler', '#CybotCookiebotDialogBodyButtonDecline',
    '#CybotCookiebotDialogBodyLevelButtonLevelOptinDeclineAll', '#didomi-notice-disagree-button',
    '.didomi-continue-without-agreeing', 'button[data-testid="uc-deny-all-button"]', '#W0wltc',
    'button.sp_choice_type_13', '.fc-cta-do-not-consent', '[data-cookiefirst-action="reject"]', '.cky-btn-reject',
    '.cc-deny', '.cc-dismiss-necessary', '#rejectAllCookies', '#reject-all-cookies', '#cookiescript_reject',
    '.iubenda-cs-reject-btn', '.osano-cm-denyAll', '#hs-eu-decline-button', '.cmpboxbtnno', '#gdpr-cookie-reject',
    '.moove-gdpr-infobar-reject-btn', '.cookie-consent-reject-all', '[data-action="reject-all"]', '[data-qa="reject-all"]',
    'button[aria-label="Reject all"]', 'button[aria-label="Reject all cookies"]', 'button[aria-label="Decline all"]',
    'button[aria-label="Only necessary"]', '#truste-consent-required', '.qc-cmp2-summary-buttons button[mode="secondary"]:first-child'
  ];
  var REJECT_WORDS = /^(reject( all)?( cookies)?|(reject|decline|refuse|deny)( all)? (optional|non-essential|non-necessary|additional|other|unnecessary)( cookies)?|atsisakyti( visų| visus)?( slapukų)?|nesutinku|nepriimti|atmesti (visus )?(nebūtinus|papildomus|kitus)( slapukus)?|je refuse|отказаться|не принимать|nie zgadzam się|decline( all)?( cookies)?|deny( all)?|refuse( all)?|disagree|i disagree|do not (accept|agree|consent)|don'?t (accept|allow)|no,? thanks|(use )?(only|strictly) (necessary|essential|required)( cookies)?( only)?|(necessary|essential|required) (cookies )?only|accept (only )?(necessary|essential|required)( cookies)?( only)?|allow (only )?(necessary|essential|required)( cookies)?|continue without (accepting|agreeing)|alle ablehnen|ablehnen|nur (notwendige|erforderliche|essenzielle)( cookies)?( akzeptieren| zulassen)?|tout refuser|refuser( tout)?|continuer sans accepter|rechazar( todo| todas)?|solo (necesarias|esenciales)|rifiuta( tutto| tutti)?|solo necessari|atmesti( visus)?|tik (būtini|būtinieji)|отклонить( все)?|только (необходимые|обязательные)|odrzuć( wszystkie)?|tylko niezbędne|alles weigeren|weigeren|alleen noodzakelijk|avvisa alla|endast nödvändiga|hylkää kaikki|rejeitar( tudo| todos)?|apenas necessários|odmítnout vše|pouze nezbytné|reddet)$/i;
  var CLOSE_SELECTORS = 'button[aria-label*="close" i], button[aria-label*="dismiss" i], button[title*="close" i], [class*="close" i][role="button"], button[class*="close" i]';
  var closeTries = 0;
  var saveTries = 0;
  var tried = new WeakSet();

  // Known consent tools: exact buttons (checked first).
  var SELECTORS = [
    '#onetrust-accept-btn-handler', '#accept-recommended-btn-handler',
    '#CybotCookiebotDialogBodyLevelButtonLevelOptinAllowAll', '#CybotCookiebotDialogBodyButtonAccept',
    '#didomi-notice-agree-button', '.qc-cmp2-summary-buttons button[mode="primary"]',
    '#truste-consent-button', '.fc-cta-consent', 'button[data-testid="uc-accept-all-button"]',
    '#L2AGLb', 'button.sp_choice_type_11', '[data-cookiefirst-action="accept"]', '.cky-btn-accept',
    '#cookie_action_close_header', '.cc-allow', '.cc-accept-all', '#acceptAllCookies',
    '#accept-all-cookies', '#cookiescript_accept', '.iubenda-cs-accept-btn', '.osano-cm-accept-all',
    '#hs-eu-confirmation-button', '.cmpboxbtnyes', '#gdpr-cookie-accept', '.moove-gdpr-infobar-allow-all',
    '.cookie-consent-accept-all', '[data-action="accept-all"]', '[data-qa="accept-all"]',
    'button[aria-label="Accept all"]', 'button[aria-label="Accept all cookies"]', 'button[aria-label="Allow all"]'
  ];

  // Button texts (many languages, incl. Lithuanian).
  var WORDS = /^(accept all( cookies)?|allow all( cookies)?|accept( cookies)?|i accept|agree|i agree|agree and (close|continue)|accept and (close|continue)|got it|ok(ay)?|yes,? i agree|continue with all cookies|alle akzeptieren|alle cookies akzeptieren|akzeptieren|zustimmen|tout accepter|accepter( et fermer)?|j'accepte|aceptar( todo| todas)?|accetta( tutto| tutti)?|sutinku( su visais)?|priimti( visus| visus slapukus| slapukus)?|leisti visus|patvirtinti visus|принять( все)?|согласен|я согласен|zgadzam się|akceptuję( wszystkie)?|alles accepteren|accepteren|godkänn alla|acceptera alla|hyväksy kaikki|aceitar( tudo| todos)?|souhlasím|přijmout vše|kabul et)$/i;
  // Only buttons inside something that looks like a cookie notice.
  var CONTEXT = /cookie|consent|gdpr|privacy|privacidad|datenschutz|confidentialit|slapuk|privatum|cmp|tracking/i;

  // "Confirm selected" / "Save my choices": with only the necessary kinds ticked, it gives no
  // consent (banners with no "Reject" button, like "Patvirtinti pažymėtus").
  var SAVE_WORDS = /^((confirm|save|accept|allow|submit|apply)( my| the| current)? (choices?|selection|selected|preferences|settings|consent)|allow selection|accept selected|save and (close|exit)|patvirtinti (pažymėtus|pasirinktus|pasirinkimą|pasirinkimus)|išsaugoti( pasirinkimą| pasirinkimus| nustatymus)?|leisti pasirinktus|auswahl (bestätigen|speichern|erlauben|akzeptieren)|einstellungen speichern|speichern|(enregistrer|confirmer|valider)( mes| les)? (choix|paramètres|préférences|sélection)|guardar( preferencias| configuración| selección| cambios)?|(salva|conferma)( le)? (preferenze|scelte|selezione)|сохранить( настройки| выбор)?|подтвердить( выбор| выбранное| выбранные)?|(zapisz|potwierdź)( ustawienia| wybór| zaznaczone)?|(keuze|voorkeuren|instellingen) opslaan|opslaan|(spara|bekräfta)( val| mina val| inställningar)?|tallenna( valinnat| asetukset)?|(salvar|confirmar)( preferências| escolhas| seleção)?|(uložit|potvrdit)( nastavení| výběr)?|seçimleri (kaydet|onayla)|kaydet)$/i;
  // Kinds of cookies a banner's boxes name (one of them must, or the boxes are not a cookie choice).
  var KINDS = /cookie|slapuk|necess|essential|required|strictly|technic|tecnic|būtin|statist|analyt|analít|marketing|rinkodar|reklam|advertis|publicit|personali|performance|preferen|function|funkc|social|targeting|tracking|werbung|notwendig|erforderlich|mesure|estad|необходим|маркет|аналит|статист|niezbędn|noodzakelijk|nödvändig|välttämät|necessári|nezbytn|zorunlu|pazarlama|istatistik/i;
  var NECESSARY = /necess|essential|required|strictly|technic|tecnic|būtin|privalom|notwendig|erforderlich|essenziell|nécessaire|essentiel|necesari|esencial|imprescindib|necessar|необходим|обязательн|технич|niezbędn|noodzakelijk|nödvändig|välttämät|necessári|nezbytn|zorunlu|gerekli/i;
  var NOT_NECESSARY = /non[- ]?(necess|essential)|not (strictly )?necess|unnecess|nebūtin|nicht (notwendig|erforderlich)|non nécessaire|no necesari|non necessar|необязательн|nieniezbędn|niet noodzakelijk/i;
  var TOGGLES = 'input[type="checkbox"], [role="switch"], [role="checkbox"]';

  var done = false;
  var started = Date.now();

  function clean(s) { return (s || '').replace(/\s+/g, ' ').trim().replace(/[.!]$/, ''); }

  function inContext(el) {
    if (/^consent\./.test(location.hostname)) return true;
    for (var n = el, i = 0; n && i < 10; n = n.parentElement, i++) {
      var tag = (n.id || '') + ' ' + (typeof n.className === 'string' ? n.className : '') + ' ' + (n.getAttribute && (n.getAttribute('aria-label') || '') || '');
      if (CONTEXT.test(tag)) return true;
    }
    var box = el.closest('[role="dialog"],dialog,[aria-modal="true"],aside,footer,form,div');
    return !!(box && box.textContent && box.textContent.length < 4000 && CONTEXT.test(box.textContent));
  }

  function click(el) {
    try { el.click(); done = true; } catch (e) {}
  }

  function shown(el) {
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  }

  // On top of the page (fixed or sticky, or a dialog): a banner, not a settings form of the site.
  function onTop(el) {
    for (var n = el, i = 0; n && n.nodeType === 1 && n !== document.documentElement && i < 15; n = n.parentElement, i++) {
      if (n.tagName === 'DIALOG' || n.getAttribute('role') === 'dialog' || n.getAttribute('aria-modal') === 'true') return true;
      var p = getComputedStyle(n).position;
      if (p === 'fixed' || p === 'sticky') return true;
    }
    return false;
  }
  function labelOf(el) {
    var t = (el.id || '') + ' ' + (el.getAttribute('name') || '') + ' ' + (el.getAttribute('aria-label') || '');
    if (el.labels) for (var i = 0; i < el.labels.length; i++) t += ' ' + el.labels[i].textContent;
    var l = el.closest('label');
    if (l) t += ' ' + l.textContent;
    // (Its parent's text only if it holds no other box: else it names the other kinds too.)
    else if (el.parentElement && el.parentElement.querySelectorAll(TOGGLES).length === 1) t += ' ' + el.parentElement.textContent.slice(0, 200);
    else if (el.nextElementSibling) t += ' ' + el.nextElementSibling.textContent.slice(0, 200);
    return t;
  }
  function isOn(el) { return el.getAttribute('role') && el.tagName !== 'INPUT' ? el.getAttribute('aria-checked') === 'true' : el.checked; }
  function locked(el) { return el.disabled || el.getAttribute('aria-disabled') === 'true'; }
  function optional(el) { var t = labelOf(el); return NOT_NECESSARY.test(t) || !NECESSARY.test(t); }

  // Every kind but the necessary ones unticked, then "Confirm selected". False: not a cookie
  // choice, or a box would not untick (no consent is given then).
  function saveNecessary(btn) {
    if (!onTop(btn)) return false;
    var c = null;
    for (var n = btn.parentElement, i = 0; n && n !== document.body && i < 10; n = n.parentElement, i++) {
      c = n.querySelectorAll(TOGGLES);
      if (c.length) break;
    }
    if (!c || !c.length) return false;
    var kinds = false;
    for (var k = 0; k < c.length; k++) if (KINDS.test(labelOf(c[k]))) kinds = true;
    if (!kinds) return false;
    for (var j = 0; j < c.length; j++) if (isOn(c[j]) && !locked(c[j]) && optional(c[j])) try { c[j].click(); } catch (e) {}
    for (var m = 0; m < c.length; m++) if (isOn(c[m]) && !locked(c[m]) && optional(c[m])) return false;
    click(btn);
    return true;
  }

  function scan() {
    if (done || !document.body) return;
    var sels = MODE === 'all' ? SELECTORS : REJECT_SELECTORS;
    var words = MODE === 'all' ? WORDS : REJECT_WORDS;
    for (var i = 0; i < sels.length; i++) {
      var el = document.querySelector(sels[i]);
      if (el && shown(el)) { click(el); return; }
    }
    // (Links that run script count too: <a href="javascript:void(0)">.)
    var cands = document.querySelectorAll('button, [role="button"], a[href="#"], a:not([href]), a[href^="javascript:" i], input[type="button"], input[type="submit"]');
    var bannerButton = null, saveButton = null, reject = null;
    for (var j = 0; j < cands.length && j < 400; j++) {
      var b = cands[j];
      var text = clean(b.value || b.textContent || b.getAttribute('aria-label'));
      if (text.length > 60) continue;
      if (words.test(text)) {
        if (!inContext(b)) continue;
        // A "Reject" button always wins (one on screen before one hidden in a settings layer).
        if (shown(b)) { click(b); return; }
        if (!reject && !tried.has(b)) reject = b;
        continue;
      }
      if (!bannerButton && WORDS.test(text) && inContext(b) && shown(b)) bannerButton = b;
      if (MODE === 'necessary' && !saveButton && SAVE_WORDS.test(text) && inContext(b) && shown(b)) saveButton = b;
    }
    // A hidden one is tried once: if the banner stays, the next look goes on without it.
    if (reject) { tried.add(reject); try { reject.click(); } catch (e) {} return; }
    // No "Reject" button: only the necessary kinds ticked, then "Confirm selected". Only from the
    // second look: a banner that shows its "Reject" button a moment later still gets it.
    if (saveButton && ++saveTries >= 2 && saveNecessary(saveButton)) return;
    // Only necessary, but the banner has just "Accept": its × (no consent given).
    if (MODE === 'necessary' && bannerButton && ++closeTries >= 2) {
      var box = bannerButton.closest('[role="dialog"],dialog,[aria-modal="true"],aside,div');
      for (var k = 0; box && k < 4; k++, box = box.parentElement && box.parentElement.closest('div,aside,[role="dialog"]')) {
        var x = box.querySelector(CLOSE_SELECTORS);
        if (x && shown(x)) { click(x); return; }
      }
    }
  }

  var timer = 0;
  function later() {
    if (done || timer) return;
    // Banners come early: after 5 s a busy page is looked at once a second (less work).
    timer = setTimeout(function () { timer = 0; scan(); }, Date.now() - started < 5000 ? 250 : 1000);
  }

  function start() {
    scan();
    if (done) return;
    var obs = new MutationObserver(function () {
      if (done || Date.now() - started > 20000) { obs.disconnect(); return; }
      later();
    });
    obs.observe(document.documentElement, { childList: true, subtree: true });
    setTimeout(scan, 1500);
    setTimeout(scan, 4000);
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
  else start();
})();
