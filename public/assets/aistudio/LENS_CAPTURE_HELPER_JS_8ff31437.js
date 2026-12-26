(function(){
  if (window.__LENS_CAPTURE_TARGET__) return;
  window.__LENS_CAPTURE_TARGET__ = function(imgSrcOpt, touchCssX, touchCssY) {
    function isVis(el) {
      if (!el || !el.isConnected) return false;
      if (el.closest && el.closest('#meta-auto-float-box')) return false;
      var r = el.getBoundingClientRect();
      return r.width >= 24 && r.height >= 16;
    }
    var target = null;
    if (imgSrcOpt) {
      var imgs = document.querySelectorAll('img');
      for (var i = 0; i < imgs.length; i++) {
        if (!isVis(imgs[i])) continue;
        if (imgs[i].currentSrc === imgSrcOpt || imgs[i].src === imgSrcOpt) { target = imgs[i]; break; }
      }
    }
    if (!target && typeof touchCssX === 'number' && typeof touchCssY === 'number' && document.elementsFromPoint) {
      var hits = document.elementsFromPoint(touchCssX, touchCssY);
      for (var j = 0; j < hits.length; j++) {
        var tag = (hits[j].tagName || '').toUpperCase();
        if ((tag === 'IMG' || tag === 'CANVAS') && isVis(hits[j])) { target = hits[j]; break; }
      }
    }
    if (!target) {
      var candidates = Array.from(document.querySelectorAll('img, canvas')).filter(isVis);
      var bestScore = -1;
      for (var k = 0; k < candidates.length; k++) {
        var el = candidates[k];
        var r = el.getBoundingClientRect();
        var src = (el.currentSrc || el.src || '').toLowerCase();
        var alt = (el.alt || el.getAttribute('aria-label') || '').toLowerCase();
        var score = 0;
        if (src.indexOf('captcha') !== -1 || src.indexOf('tfbimage') !== -1 || alt.indexOf('captcha') !== -1 || alt.indexOf('code') !== -1) score += 100;
        if (r.width >= 100 && r.width <= 420 && r.height >= 35 && r.height <= 220) score += 40;
        if (el.tagName.toUpperCase() === 'IMG' && el.complete && el.naturalWidth > 40) score += 20;
        if (el.tagName.toUpperCase() === 'CANVAS' && el.width > 40) score += 15;
        if (score > bestScore) { bestScore = score; target = el; }
      }
    }
    if (!target) return { ok: false };

    var rect = target.getBoundingClientRect();
    var vv = window.visualViewport;
    var vpWidth = (vv && vv.width) ? vv.width : (window.innerWidth || document.documentElement.clientWidth || 360);
    var vpOffsetLeft = (vv && vv.offsetLeft) ? vv.offsetLeft : 0;
    var vpOffsetTop = (vv && vv.offsetTop) ? vv.offsetTop : 0;

    // 1) Try direct offscreen white-background <canvas> export first
    try {
      var natW = (target.tagName.toUpperCase() === 'IMG') ? (target.naturalWidth || Math.round(rect.width)) : (target.width || Math.round(rect.width));
      var natH = (target.tagName.toUpperCase() === 'IMG') ? (target.naturalHeight || Math.round(rect.height)) : (target.height || Math.round(rect.height));
      if (natW > 10 && natH > 10) {
        var off = document.createElement('canvas');
        off.width = natW;
        off.height = natH;
        var ctx = off.getContext('2d');
        ctx.fillStyle = '#ffffff';
        ctx.fillRect(0, 0, natW, natH);
        ctx.drawImage(target, 0, 0, natW, natH);
        var dataUrl = off.toDataURL('image/jpeg', 0.96);
        if (dataUrl && dataUrl.indexOf('data:image/jpeg;base64,') === 0 && dataUrl.length > 200) {
          return { ok: true, mode: 'dataUrl', dataUrl: dataUrl };
        }
      }
    } catch (corsErr) {
      // Tainted canvas -> fall through to PixelCopy rect mode
    }

    return {
      ok: true,
      mode: 'rect',
      left: rect.left,
      top: rect.top,
      right: rect.right,
      bottom: rect.bottom,
      vpWidth: vpWidth,
      vpOffsetLeft: vpOffsetLeft,
      vpOffsetTop: vpOffsetTop
    };
  };
})();