(function () {
  var MAX_FIT_RATIO = 1.4;

  var style = document.getElementById('csf-tablet-window-style');
  if (!style) {
    style = document.createElement('style');
    style.id = 'csf-tablet-window-style';
    style.textContent = ''
      + 'html, body { height: 100% !important; overflow: hidden !important; overscroll-behavior: none !important; }'
      + 'html::-webkit-scrollbar, body::-webkit-scrollbar { display: none !important; width: 0 !important; }'
      + 'body { margin: 0 !important; }'
      + 'html[data-csf-mode="pane"] .app-shell { height: 100vh !important; min-height: 0 !important; overflow: hidden !important; box-sizing: border-box !important; }'
      + 'html[data-csf-mode="pane"] .app-shell > * { height: 100% !important; min-height: 0 !important; overflow: hidden !important; }'
      + 'html[data-csf-mode="pane"] .app-shell .shell-content { display: flex !important; flex-direction: column !important; height: 100% !important; min-height: 0 !important; overflow: hidden !important; }'
      + 'html[data-csf-mode="pane"] .app-shell main { flex: 1 1 auto !important; height: 100% !important; min-height: 0 !important;'
      + '  overflow-y: auto !important; overscroll-behavior: contain !important; -webkit-overflow-scrolling: touch !important; }'
      + 'html[data-csf-mode="pane"] .app-shell main::-webkit-scrollbar { width: 6px; }'
      + 'html[data-csf-mode="pane"] .app-shell main::-webkit-scrollbar-thumb { background: rgba(0,0,0,0.18); border-radius: 3px; }';
    (document.head || document.documentElement).appendChild(style);
  }

  function fit() {
    if (!document.body) return;
    var doc = document.documentElement;
    var vh = window.innerHeight, vw = window.innerWidth;
    doc.setAttribute('data-csf-mode', 'pane');
    document.body.style.zoom = '1';
    var main = document.querySelector('.app-shell main');
    var paneH = main ? main.clientHeight : vh;
    var contentH = main ? main.scrollHeight : Math.max(doc.scrollHeight, document.body.scrollHeight);

    if (contentH <= paneH * MAX_FIT_RATIO) {
      // Compact page: scale the entire window to fit exactly one screen, no scrolling at all.
      doc.setAttribute('data-csf-mode', 'fit');
      document.body.style.zoom = '1';
      var fullH = Math.max(doc.scrollHeight, document.body.scrollHeight);
      var fullW = Math.max(doc.scrollWidth, document.body.scrollWidth);
      var scale = Math.min(1, vh / fullH, vw / fullW);
      scale = Math.max(0.7, scale);
      document.body.style.zoom = String(scale);
      doc.setAttribute('data-csf-fit', 'fit:' + scale.toFixed(3));
    } else {
      doc.setAttribute('data-csf-mode', 'pane');
      doc.setAttribute('data-csf-fit', 'pane:1.000');
    }
  }

  if (window.__csfWindowFit3) return;
  window.__csfWindowFit3 = true;
  fit();
  var raf = 0;
  function schedule() {
    if (raf) return;
    raf = requestAnimationFrame(function () { raf = 0; fit(); });
  }
  window.addEventListener('resize', schedule);
  window.addEventListener('orientationchange', function () { setTimeout(schedule, 250); });
  window.addEventListener('load', schedule);
  if (window.MutationObserver) {
    new MutationObserver(schedule).observe(document.documentElement, {
      childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'style']
    });
  }
  setInterval(fit, 1500);
})();
