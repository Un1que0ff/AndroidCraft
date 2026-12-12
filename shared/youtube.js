// AndroidCraft - YouTube ad skipper. Runs on youtube.com when the ad blocker
// is on for it (a backstop for ads the filter lists miss):
//  * a video ad is muted, jumped to its end and its "Skip" button clicked -
//    with a real (trusted) mouse click from AndroidCraft, because YouTube ignores
//    clicks made by scripts on that button;
//  * ad slots in the feed, search, next to videos and over the player are hidden;
//  * Shorts are hidden, if you chose that.
// Settings -> Privacy -> Ad blocker -> YouTube. AndroidCraft puts window.__bcYT
// ({skip, shorts}) in front of this file.
// Edit, then reload the page.
(function () {
  if (window.__suppaYT) return;
  window.__suppaYT = true;
  if (!/(^|\.)youtube\.com$/.test(location.hostname) || window.top !== window) return;
  const OPT = Object.assign({ skip: true, shorts: false }, window.__bcYT || {});

  // Ad slots (hidden with CSS, so YouTube's own layout stays intact).
  const HIDE = [
    '#masthead-ad', '#player-ads', '#panels > ytd-engagement-panel-section-list-renderer[target-id="engagement-panel-ads"]',
    'ytd-ad-slot-renderer', 'ytd-in-feed-ad-layout-renderer', 'ytd-banner-promo-renderer',
    'ytd-promoted-sparkles-web-renderer', 'ytd-promoted-video-renderer', 'ytd-display-ad-renderer',
    'ytd-companion-slot-renderer', 'ytd-action-companion-ad-renderer', 'ytd-player-legacy-desktop-watch-ads-renderer',
    'ytd-statement-banner-renderer', 'ytd-search-pyv-renderer', 'ytm-promoted-sparkles-web-renderer',
    'ytd-rich-item-renderer:has(> #content > ytd-ad-slot-renderer)',
    'ytd-rich-section-renderer:has(ytd-statement-banner-renderer)',
    '.ytp-ad-overlay-container', '.ytp-ad-overlay-slot', '.ytp-featured-product', '.ytd-merch-shelf-renderer',
  ];
  // Settings -> Ad blocker -> Hide YouTube Shorts.
  const SHORTS = [
    'ytd-reel-shelf-renderer', 'ytd-rich-shelf-renderer[is-shorts]', 'ytd-rich-section-renderer:has(ytd-rich-shelf-renderer[is-shorts])',
    'ytd-guide-entry-renderer:has(a[href="/shorts/"])', 'ytd-guide-entry-renderer:has(a[title="Shorts"])',
    'ytd-mini-guide-entry-renderer:has(a[href="/shorts/"])', 'ytd-mini-guide-entry-renderer[aria-label="Shorts"]',
    'ytd-video-renderer:has(a[href^="/shorts/"])', 'ytd-grid-video-renderer:has(a[href^="/shorts/"])',
    'ytd-rich-item-renderer:has(a[href^="/shorts/"])', 'ytm-reel-shelf-renderer', 'ytm-shorts-lockup-view-model',
    'grid-shelf-view-model:has(ytm-shorts-lockup-view-model)',
  ];
  const addCss = () => {
    const root = document.head || document.documentElement;
    if (!root) return false;
    const s = document.createElement('style');
    s.id = 'suppa-yt';
    s.textContent = HIDE.concat(OPT.shorts ? SHORTS : []).map((x) => x + '{display:none!important}').join('\n');
    root.appendChild(s);
    return true;
  };
  if (!addCss()) document.addEventListener('readystatechange', addCss, { once: true });

  // Video ads.
  const SKIP = '.ytp-skip-ad-button, .ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-ad-skip-button-slot button, '
    + 'button[id^="skip-button"], .ytp-skip-ad button, [class*="skip-ad-button"], [class*="ad-skip-button"], .videoAdUiSkipButton';
  // The Skip button, once it can be pressed (it is there but hidden during the countdown).
  function skipButton(player) {
    for (const b of player.querySelectorAll(SKIP)) {
      const r = b.getBoundingClientRect();
      const cs = getComputedStyle(b);
      if (r.width > 4 && r.height > 4 && cs.visibility !== 'hidden' && cs.display !== 'none' && +cs.opacity > 0.1 && !b.disabled) return b;
    }
    return null;
  }
  function pressSkip(player) {
    const b = skipButton(player);
    if (!b) return;
    try { b.click(); } catch (e) {}
    const r = b.getBoundingClientRect();
    // AndroidCraft taps the middle of the button like a finger (YouTube ignores script clicks),
    // in the page's pixels (pinch zoom and screen density included).
    if (!window.suppaPage) return;
    const x = r.left + r.width / 2, y = r.top + r.height / 2;
    const vv = window.visualViewport || { offsetLeft: 0, offsetTop: 0, scale: 1 };
    const k = vv.scale * (window.devicePixelRatio || 1);
    try { window.suppaPage.postMessage(JSON.stringify({ t: 'yt_skip', x: (x - vv.offsetLeft) * k, y: (y - vv.offsetTop) * k })); } catch (e) {}
  }
  let saved = null;   // the viewer's own sound and speed, put back after the ad
  let watched = null; // the player being watched for ads
  function check() {
    const player = document.querySelector('#movie_player, .html5-video-player');
    if (!player) return;
    if (player !== watched) {
      // Only the player's class changes matter (YouTube marks ads with "ad-showing").
      watched = player;
      new MutationObserver(check).observe(player, { attributes: true, attributeFilter: ['class'] });
    }
    const video = player.querySelector('video');
    const ad = player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting');
    if (ad && video) {
      if (saved === null) saved = { muted: video.muted, rate: video.playbackRate > 4 ? 1 : video.playbackRate };
      video.muted = true;
      if (isFinite(video.duration) && video.duration > 0 && video.currentTime < video.duration - 0.1) {
        try { video.currentTime = video.duration; } catch (e) {}
      }
      try { video.playbackRate = 16; } catch (e) {}
      if (video.paused) video.play().catch(() => {});
      pressSkip(player);
    } else if (!ad && saved !== null) {
      if (video) {
        video.muted = saved.muted;
        video.playbackRate = saved.rate;
      }
      saved = null;
    }
  }
  // The player appears later and is replaced on some page changes: look every 0.5 s.
  // (Settings -> Ad blocker -> "Skip YouTube ads" off: only the ad slots are hidden.)
  if (OPT.skip) {
    setInterval(check, 400);
    check();
  }
})();
