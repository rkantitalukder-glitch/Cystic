(function(){
  if (window.__LENS_CAPTCHA_WATCHER_INIT__) return;
  window.__LENS_CAPTCHA_WATCHER_INIT__ = true;

  var lastKey = '';
  var wasCaptcha = false;

  function isCaptchaPageNow() {
    var txt = ((document.body && document.body.innerText) || '').toLowerCase().replace(/[\u2018\u2019\u02BC]/g, "'");
    var hasCue = txt.indexOf("confirm that you're human") !== -1 ||
                 txt.indexOf("confirm you're human") !== -1 ||
                 txt.indexOf('confirm that you are human') !== -1 ||
                 txt.indexOf('confirm you are human') !== -1 ||
                 txt.indexOf("can't read this text") !== -1 ||
                 txt.indexOf('hear this code') !== -1 ||
                 txt.indexOf('get a new code') !== -1 ||
                 txt.indexOf('enter the characters') !== -1;
    if (hasCue) return true;
    return (location.pathname || '').toLowerCase().indexOf('/checkpoint') !== -1 &&
           Boolean(document.querySelector('input[placeholder*="code" i], input[aria-label*="code" i]'));
  }

  function findLoadedCaptchaMedia() {
    var els = document.querySelectorAll('img, canvas');
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      if (el.closest && el.closest('#meta-auto-float-box')) continue;
      var r = el.getBoundingClientRect();
      if (r.width < 60 || r.height < 24) continue;
      if (el.tagName.toUpperCase() === 'IMG') {
        if (!el.complete || el.naturalWidth < 30) {
          el.addEventListener('load', scan, { once: true });
          continue;
        }
        var src = el.currentSrc || el.src || '';
        return location.pathname + '|' + src.slice(0, 140) + '|' + el.naturalWidth + 'x' + el.naturalHeight;
      } else {
        if (el.width >= 40 && el.height >= 20) {
          return location.pathname + '|canvas|' + el.width + 'x' + el.height;
        }
      }
    }
    return '';
  }

  function scan() {
    if (!window.LensBridge) return;
    if (!isCaptchaPageNow()) {
      if (wasCaptcha) {
        wasCaptcha = false;
        lastKey = '';
        try { window.LensBridge.onCaptchaPageLeft(); } catch (e) {}
      }
      return;
    }
    var key = findLoadedCaptchaMedia();
    if (key) {
      wasCaptcha = true;
      if (key !== lastKey) {
        lastKey = key;
        try { window.LensBridge.onCaptchaImageDetected(key); } catch (e) {}
      }
    }
  }

  var obs = new MutationObserver(function(){ scan(); });
  try { obs.observe(document.documentElement || document, { childList: true, subtree: true, attributes: true }); } catch (e) {}
  setInterval(scan, 700);
  scan();
})();