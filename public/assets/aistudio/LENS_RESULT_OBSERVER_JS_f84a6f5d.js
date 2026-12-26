(function(){
  if (window.__LENS_RESULT_OBSERVER_INIT__) {
    if (typeof window.__LENS_SCAN_NOW__ === 'function') window.__LENS_SCAN_NOW__();
    return;
  }
  window.__LENS_RESULT_OBSERVER_INIT__ = true;
  var injectedAt = Date.now();

  var STOP_WORDS = new Set([
    'google','search','lens','images','image','translate','copy','copied','listen','share',
    'about','results','result','feedback','privacy','terms','sign','signin','menu','filter',
    'visual','matches','match','exact','products','homework','overview','captcha','code',
    'text','select','selected','shopping','videos','news','more','tools','settings','help',
    'login','meta','facebook','human','confirm','continue','enter','audio','reload','close',
    'english','bengali','detect','language','source','website','visit','download','upload',
    'accept','reject','agree','cookie','cookies','before','https','http','gmail','chrome',
    'looks','like','appears','could','would','should','distorted','heavily','crossed',
    'digit','digits','last','first','middle','though','maybe','check','again','image',
    'looks','letter','letters','number','numbers','reads','seems','shows','might','clear'
  ]);

  var lastReported = '';
  var pendingCode = '';
  var pendingHits = 0;
  var consentClickedAt = 0;

  function toAsciiDigits(str) {
    var bn = '০১২৩৪৫৬৭৮৯';
    return String(str || '').replace(/[০-৯]/g, function(ch){ return String(bn.indexOf(ch)); });
  }

  function isValidCaptchaToken(tok, allowAllCaps) {
    if (!tok) return false;
    var clean = toAsciiDigits(tok).trim().replace(/[^A-Za-z0-9]/g, '');
    if (clean.length < 4 || clean.length > 8) return false;
    if (STOP_WORDS.has(clean.toLowerCase())) return false;
    // Skip obvious 4-digit calendar years
    if (/^(19\d{2}|20[1-3]\d)$/.test(clean)) return false;
    if (/^\d{4,8}$/.test(clean)) return true;
    var hasDigit = /\d/.test(clean);
    var hasAlpha = /[A-Za-z]/.test(clean);
    if (hasDigit && hasAlpha) return true;
    if (allowAllCaps && /^[A-Z]{4,8}$/.test(clean)) return true;
    return false;
  }

  function tryAutoAcceptGoogleConsent() {
    var now = Date.now();
    if (now - consentClickedAt < 2500) return false;
    var btns = document.querySelectorAll('button, [role="button"], input[type="submit"]');
    for (var i = 0; i < btns.length; i++) {
      var b = btns[i];
      if (!b || b.disabled) continue;
      var t = (b.innerText || b.value || '').replace(/\s+/g, ' ').trim().toLowerCase();
      if (
        t === 'accept all' || t === 'i agree' || t === 'agree' ||
        t === 'alle akzeptieren' || t === 'tout accepter' || t === 'aceptar todo' ||
        t === 'accetta tutto' || t === 'alles accepteren' || t === 'সব স্বীকার করুন'
      ) {
        var r = b.getBoundingClientRect();
        if (r.width > 0 && r.height > 0) {
          consentClickedAt = now;
          try { b.click(); } catch (e) {}
          return true;
        }
      }
    }
    return false;
  }

  function emitNow(raw) {
    if (!raw || !window.LensResultBridge) return;
    var clean = toAsciiDigits(raw).trim().replace(/[^A-Za-z0-9]/g, '');
    if (clean.length < 4 || clean.length > 10) return;
    if (STOP_WORDS.has(clean.toLowerCase())) return;
    if (clean === lastReported) return;
    lastReported = clean;
    try { window.LensResultBridge.onCodeDetected(clean); } catch (e) {}
  }

  function observeCandidate(raw, highConfidence) {
    var clean = toAsciiDigits(raw || '').trim().replace(/[^A-Za-z0-9]/g, '');
    if (clean.length < 4 || clean.length > 10) return;
    if (STOP_WORDS.has(clean.toLowerCase())) return;
    if (clean === lastReported) return;
    if (clean === pendingCode) {
      pendingHits++;
    } else {
      pendingCode = clean;
      pendingHits = 1;
    }
    var ready = document.readyState === 'complete' || (Date.now() - injectedAt >= 1800);
    if ((highConfidence && pendingHits >= 2 && ready) || (pendingHits >= 3 && ready)) {
      emitNow(clean);
    }
  }

  // 1) Hook navigator.clipboard.writeText (instant when user/Lens copies)
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
      var origWrite = navigator.clipboard.writeText.bind(navigator.clipboard);
      navigator.clipboard.writeText = function(txt) {
        emitNow(txt);
        return origWrite(txt);
      };
    }
  } catch (e) {}

  function findCandidateFromFullText() {
    var bodyText = toAsciiDigits((document.body && document.body.innerText) || '');
    if (!bodyText || bodyText.length < 4) return '';

    // Strategy A1: Direct AI Overview English & Bengali phrasing (NO 60-char cap!)
    var strongPatterns = [
      /(?:captcha|code|text|characters|digits|number|image)[^.\n]{0,55}?(?:looks like|appears to be|seems to be|reads as|reads|likely|probably|says|shows|is)\s*[:\-]?\s*["'`*]*([A-Za-z0-9]{4,8})["'`*]*/ig,
      /(?:looks like|appears to be|seems to be|reads as|is likely|is probably)\s*[:\-]?\s*["'`*]*([A-Za-z0-9]{4,8})["'`*]*/ig,
      /\bif\s+["'`*]*([A-Za-z0-9]{4,8})["'`*]*\s+(?:doesn['\u2019]t|does not|won['\u2019]t|fails)/ig,
      /(?:সম্ভবত|মনে হচ্ছে|কোডটি|ক্যাপচাটি|লেখাটি|দেখা যাচ্ছে|হলো|হতে পারে)\s*[:\-]?\s*["'`*]*([A-Za-z0-9]{4,8})["'`*]*/ig,
      /([A-Za-z0-9]{5,8})\s*(?:চেষ্টা|লিখে|বসিয়ে)/ig
    ];
    for (var p = 0; p < strongPatterns.length; p++) {
      var rx = strongPatterns[p];
      var m;
      while ((m = rx.exec(bodyText)) !== null) {
        if (isValidCaptchaToken(m[1], false)) {
          return toAsciiDigits(m[1]).replace(/[^A-Za-z0-9]/g, '');
        }
      }
    }
    return '';
  }

  function findCandidateFromBoldNodes() {
    var selectors = [
      '[aria-label*="AI Overview"] strong',
      '[aria-label*="AI Overview"] b',
      '[data-attrid] strong',
      '[data-attrid] b',
      '[data-hveid] strong',
      '[data-hveid] b',
      '#rso strong', '#rso b',
      '#main strong', '#main b',
      'strong', 'b', 'code', 'mark'
    ];
    var bestMixed = '';
    var bestDigits = '';
    var bestCaps = '';
    for (var s = 0; s < selectors.length; s++) {
      var nodes = document.querySelectorAll(selectors[s]);
      for (var i = 0; i < nodes.length; i++) {
        var t = toAsciiDigits((nodes[i].innerText || '').trim());
        if (!t || t.length > 40) continue;
        var toks = t.split(/[\s,.;:।!?"'()\[\]]+/);
        for (var j = 0; j < toks.length; j++) {
          var tok = toks[j].replace(/[^A-Za-z0-9]/g, '');
          if (!isValidCaptchaToken(tok, true)) continue;
          if (/^\d{5,8}$/.test(tok) && !bestDigits) { bestDigits = tok; break; }
          if (/\d/.test(tok) && /[A-Za-z]/.test(tok) && !bestMixed) { bestMixed = tok; }
          if (/^[A-Z]{4,8}$/.test(tok) && !bestCaps) { bestCaps = tok; }
        }
        if (bestDigits) return bestDigits;
      }
    }
    return bestDigits || bestMixed || bestCaps || '';
  }

  function findAnyStandalone6DigitInOverview() {
    var txt = toAsciiDigits((document.body && document.body.innerText) || '');
    var idx = txt.toLowerCase().indexOf('ai overview');
    if (idx === -1) idx = txt.indexOf('AI উত্তর');
    if (idx !== -1) {
      var slice = txt.slice(idx, idx + 400);
      var m = slice.match(/(?<!\d)(\d{5,8})(?!\d)/);
      if (m && isValidCaptchaToken(m[1], false)) return m[1];
    }
    return '';
  }

  function scanResults() {
    try {
      if (tryAutoAcceptGoogleConsent()) return;

      // Priority 1: Phrasing match inside full AI Overview text (catches "looks like 251736, though...")
      var c1 = findCandidateFromFullText();
      if (c1) { observeCandidate(c1, true); return; }

      // Priority 2: Bold/code tokens anywhere on page (strong/b/code/mark)
      var c2 = findCandidateFromBoldNodes();
      if (c2) { observeCandidate(c2, true); return; }

      // Priority 3: Standalone 5-8 digit code inside AI Overview slice
      var c3 = findAnyStandalone6DigitInOverview();
      if (c3) { observeCandidate(c3, false); return; }
    } catch (e) {}
  }

  window.__LENS_SCAN_NOW__ = scanResults;
  var obs = new MutationObserver(function(){ scanResults(); });
  try { obs.observe(document.documentElement || document, { childList: true, subtree: true, characterData: true }); } catch (e) {}
  setInterval(scanResults, 450);
  scanResults();
})();