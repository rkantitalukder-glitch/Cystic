/**
 * Meta Auto Pro — In-Page DOM Automation Helpers
 * Direct port of the user's extension helpers.js DOM runners (React-safe input setters,
 * deep shadow-DOM queries, DOB pickers, OTP fills, selfie DataTransfer upload,
 * 2FA secret extraction, country picker, checkpoint recovery, email deletion).
 */
(() => {
  if (window.__MetaAutoDom && window.__MetaAutoDom.__version === 1) {
    return true;
  }

  let cachedHasShadow = null;
  let cachedShadowCheckedAt = 0;

  function pageHasShadowRoots() {
    const now = Date.now();
    if (cachedHasShadow !== null && now - cachedShadowCheckedAt < 3500) {
      return cachedHasShadow;
    }
    cachedShadowCheckedAt = now;
    const all = document.querySelectorAll("*");
    let found = false;
    for (let i = 0; i < all.length; i++) {
      if (all[i] && all[i].shadowRoot) {
        found = true;
        break;
      }
    }
    cachedHasShadow = found;
    return found;
  }

  function queryDeep(sel) {
    let base = [];
    try {
      base = Array.from(document.querySelectorAll(sel));
    } catch {
      return [];
    }
    if (!pageHasShadowRoots()) {
      return base;
    }
    const out = base;
    const visitShadow = (root) => {
      if (!root || typeof root.querySelectorAll !== "function") return;
      try {
        out.push(...Array.from(root.querySelectorAll(sel)));
      } catch {
        return;
      }
      const all = root.querySelectorAll("*");
      for (let i = 0; i < all.length; i++) {
        if (all[i] && all[i].shadowRoot) visitShadow(all[i].shadowRoot);
      }
    };
    const allRoot = document.querySelectorAll("*");
    for (let i = 0; i < allRoot.length; i++) {
      if (allRoot[i] && allRoot[i].shadowRoot) visitShadow(allRoot[i].shadowRoot);
    }
    return out;
  }

  function getEffectiveRect(node) {
    const rect = node.getBoundingClientRect();
    if (rect && rect.width >= 2 && rect.height >= 2) return rect;
    const style = window.getComputedStyle(node);
    if (style.display === "contents" && node.children) {
      for (const child of Array.from(node.children)) {
        const cRect = getEffectiveRect(child);
        if (cRect && cRect.width >= 2 && cRect.height >= 2) return cRect;
      }
    }
    return rect;
  }

  function isVisible(node) {
    if (!node) return false;
    if (node.closest && node.closest('[aria-hidden="true"], [inert]')) return false;
    let checkedByNative = false;
    const selfStyle = window.getComputedStyle(node);
    if (selfStyle.display !== "contents" && typeof node.checkVisibility === "function") {
      try {
        if (!node.checkVisibility({ checkVisibilityCSS: true, opacityProperty: true, visibilityProperty: true })) {
          return false;
        }
        checkedByNative = true;
      } catch {}
    }
    if (!checkedByNative) {
      let cur = node;
      while (cur && cur.nodeType === 1) {
        const style = window.getComputedStyle(cur);
        if (
          style.display === "none" ||
          style.visibility === "hidden" ||
          style.visibility === "collapse" ||
          style.opacity === "0"
        ) {
          return false;
        }
        if (
          cur !== node &&
          (style.overflow === "hidden" ||
            style.overflow === "clip" ||
            style.overflowX === "hidden" ||
            style.overflowY === "hidden")
        ) {
          const pr = cur.getBoundingClientRect();
          if (pr && (pr.width < 2 || pr.height < 2)) return false;
        }
        cur = cur.parentElement;
      }
    }
    const rect = getEffectiveRect(node);
    if (!rect || rect.width < 2 || rect.height < 2) return false;
    const vw = window.innerWidth || 1280;
    if (rect.right <= 2 || rect.left >= vw - 2) return false;
    return true;
  }

  function isEnabled(node) {
    return (
      !node.disabled &&
      node.getAttribute("aria-disabled") !== "true" &&
      window.getComputedStyle(node).pointerEvents !== "none"
    );
  }

  function getLabel(node) {
    return (
      node.innerText ||
      node.textContent ||
      node.value ||
      node.getAttribute("aria-label") ||
      ""
    )
      .replace(/\s+/g, " ")
      .trim()
      .toLowerCase();
  }

  function resetTracker(node) {
    try {
      if (node._valueTracker && typeof node._valueTracker.setValue === "function") {
        node._valueTracker.setValue("__reset__");
      }
    } catch {}
  }

  function dispatchReactValue(el, val, useExec = false) {
    if (typeof el.scrollIntoView === "function") {
      try { el.scrollIntoView({ block: "center", behavior: "instant" }); } catch {}
    }
    try { el.focus(); } catch {}
    try { if (typeof el.click === "function") el.click(); } catch {}

    const proto =
      el instanceof window.HTMLTextAreaElement
        ? window.HTMLTextAreaElement.prototype
        : window.HTMLInputElement.prototype;
    const valueSetter = Object.getOwnPropertyDescriptor(proto, "value")?.set;

    if (el.value) {
      resetTracker(el);
      if (valueSetter) valueSetter.call(el, "");
      else el.value = "";
      el.dispatchEvent(new Event("input", { bubbles: true }));
    }

    let execWorked = false;
    if (useExec && typeof document.execCommand === "function") {
      try {
        el.focus();
        if (typeof el.select === "function") el.select();
        document.execCommand("selectAll", false, null);
        document.execCommand("insertText", false, val);
        execWorked = String(el.value || "").trim() === String(val).trim();
      } catch {}
    }

    if (!execWorked) {
      resetTracker(el);
      if (valueSetter) valueSetter.call(el, val);
      else el.value = val;
      try {
        if (typeof InputEvent === "function") {
          el.dispatchEvent(new InputEvent("beforeinput", {
            bubbles: true, cancelable: true, composed: true, inputType: "insertText", data: val,
          }));
          el.dispatchEvent(new InputEvent("input", {
            bubbles: true, cancelable: true, composed: true, inputType: "insertText", data: val,
          }));
        } else {
          el.dispatchEvent(new Event("input", { bubbles: true }));
        }
      } catch {
        el.dispatchEvent(new Event("input", { bubbles: true }));
      }
    }
    el.dispatchEvent(new Event("change", { bubbles: true }));
    try { el.dispatchEvent(new KeyboardEvent("keyup", { bubbles: true, key: String(val).slice(-1) || "0" })); } catch {}
  }

  function dispatchFullClick(clickable) {
    if (!clickable) return;
    if (typeof clickable.scrollIntoView === "function") {
      try { clickable.scrollIntoView({ block: "center", inline: "center", behavior: "instant" }); } catch {}
    }
    try { if (typeof clickable.focus === "function") clickable.focus(); } catch {}
    const rect = getEffectiveRect(clickable);
    const cx = rect.left + rect.width / 2;
    const cy = rect.top + rect.height / 2;
    const baseInit = {
      bubbles: true, cancelable: true, composed: true, view: window,
      clientX: cx, clientY: cy, button: 0, detail: 1, which: 1,
    };
    try {
      clickable.dispatchEvent(new PointerEvent("pointerover", { ...baseInit, pointerId: 1, pointerType: "mouse", isPrimary: true }));
    } catch {}
    clickable.dispatchEvent(new MouseEvent("mouseover", baseInit));
    try {
      clickable.dispatchEvent(new PointerEvent("pointerdown", { ...baseInit, buttons: 1, pointerId: 1, pointerType: "mouse", isPrimary: true }));
    } catch {}
    clickable.dispatchEvent(new MouseEvent("mousedown", { ...baseInit, buttons: 1 }));
    try {
      clickable.dispatchEvent(new PointerEvent("pointerup", { ...baseInit, buttons: 0, pointerId: 1, pointerType: "mouse", isPrimary: true }));
    } catch {}
    clickable.dispatchEvent(new MouseEvent("mouseup", { ...baseInit, buttons: 0 }));
    clickable.click();
  }

  const NETWORK_ERROR_PHRASES = [
    "this site can't be reached", "this page isn't working", "there is no internet connection",
    "no internet", "err_internet_disconnected", "err_name_not_resolved", "err_connection_timed_out",
    "err_connection_reset", "err_connection_refused", "err_connection_aborted", "err_connection_closed",
    "err_network_changed", "err_timed_out", "err_ssl_protocol_error", "dns_probe_finished",
    "took too long to respond", "server ip address could not be found", "the connection was reset",
    "http error 502", "http error 503", "http error 504", "502 bad gateway",
    "503 service unavailable", "504 gateway timeout", "unable to connect",
    "check your internet connection", "check your connection",
  ];

  const api = {
    __version: 1,

    inspectHealth() {
      const readyState = String(document.readyState || "");
      const isOffline = typeof navigator !== "undefined" && navigator.onLine === false;
      const rawText = (document.body && document.body.innerText) || "";
      const bodyLower = rawText.replace(/\s+/g, " ").trim().toLowerCase();
      const matchedPhrase = bodyLower.length <= 2400
        ? NETWORK_ERROR_PHRASES.find((p) => bodyLower.includes(p)) || ""
        : "";
      const hasInteractive = Boolean(document.querySelector("input, button, a, select, textarea, iframe, [role='button']"));
      const isBlankShell = readyState === "complete" && bodyLower.length === 0 && !hasInteractive;
      return {
        url: window.location.href || "",
        readyState,
        isOffline,
        isDomLoading: readyState !== "complete",
        isNetworkError: Boolean(matchedPhrase) || (isOffline && isBlankShell),
        errorReason: matchedPhrase || (isOffline && isBlankShell ? "navigator offline" : ""),
        isBlankShell,
      };
    },

    findFirstTarget(targetList) {
      const rawBody = (document.body && document.body.innerText) || "";
      if (rawBody.trim().length === 0) {
        const docHtml = (document.documentElement && document.documentElement.innerHTML) || "";
        if (docHtml.indexOf("__rd_verify_") !== -1 || docHtml.indexOf("executeChallenge") !== -1) {
          return "__META_CHALLENGE__";
        }
      }
      const accessDeniedBody = rawBody.replace(/\s+/g, " ").toLowerCase();
      if (
        accessDeniedBody.includes("you are not allowed to access this page at this time") ||
        (accessDeniedBody.includes("access denied") &&
          queryDeep("h1, h2, h3, h4, span, div, p").some((n) => isVisible(n) && getLabel(n) === "access denied"))
      ) {
        return "__META_ACCESS_DENIED__";
      }

      const interactiveTags = 'a, button, [role="button"], [role="link"], input[type="button"], input[type="submit"], [tabindex="0"]';
      let interactiveNodes = null;
      let textNodes = null;

      for (const target of targetList) {
        if (!target) continue;
        try {
          const allBySelector = queryDeep(target);
          if (allBySelector.some(isVisible)) return target;
        } catch {}

        const rawTarget = String(target).trim();
        const needle = rawTarget.replace(/\s+/g, " ").toLowerCase();
        if (!needle) continue;

        if (!interactiveNodes) interactiveNodes = queryDeep(interactiveTags).filter(isVisible);
        if (interactiveNodes.some((n) => getLabel(n) === needle)) return target;
        if (interactiveNodes.some((n) => getLabel(n).includes(needle))) return target;
      }

      // Compute expensive full-document text node scan ONLY if interactive/selector checks missed
      for (const target of targetList) {
        if (!target) continue;
        const needle = String(target).trim().replace(/\s+/g, " ").toLowerCase();
        if (!needle) continue;
        if (!textNodes) textNodes = queryDeep("h1, h2, h3, h4, p, span, label, div").filter(isVisible);
        if (textNodes.some((n) => getLabel(n) === needle)) return target;
        if (textNodes.some((n) => getLabel(n).includes(needle))) return target;
      }
      return null;
    },

    scrollSearch(stepIndex) {
      const direction = stepIndex % 2 === 0 ? 1 : -1;
      const stepPx = 340 * direction;
      const scrollables = Array.from(document.querySelectorAll('[role="dialog"], [role="main"], main, section, div'))
        .filter((el) => {
          if (el.scrollHeight <= el.clientHeight + 24) return false;
          const st = window.getComputedStyle(el);
          return /auto|scroll|overlay/i.test(st.overflowY || st.overflow || "");
        });
      for (const sc of scrollables) {
        const prev = sc.scrollTop;
        sc.scrollTop = Math.max(0, prev + stepPx);
        if (sc.scrollTop !== prev) sc.dispatchEvent(new Event("scroll", { bubbles: true }));
      }
      const maxScroll = Math.max(0, (document.documentElement?.scrollHeight || 0) - (window.innerHeight || 800));
      if (maxScroll > 16) {
        const nextY = stepIndex % 4 === 0 ? 0 : Math.min(maxScroll, Math.max(0, (window.scrollY || 0) + stepPx));
        window.scrollTo({ top: nextY, behavior: "instant" });
      }
      return true;
    },

    clickTarget(targetList) {
      const interactiveTagQuery =
        'a, button, [role="button"], [role="link"], [role="radio"], [role="option"], [role="menuitem"], [aria-haspopup], input[type="button"], input[type="submit"], [tabindex="0"]';

      const isInViewport = (node) => {
        const r = getEffectiveRect(node);
        return r.bottom > 0 && r.right > 0 && r.top < (window.innerHeight || 9999) && r.left < (window.innerWidth || 9999);
      };

      const pickBest = (candidates, exactTextNeedle = null) => {
        if (!candidates || candidates.length === 0) return null;
        return candidates
          .map((node) => {
            let score = 0;
            if (exactTextNeedle && getLabel(node) === exactTextNeedle) score += 100;
            if (isInViewport(node)) score += 50;
            const tag = (node.tagName || "").toUpperCase();
            if (tag === "BUTTON" || tag === "A" || node.getAttribute("role") === "button" || node.getAttribute("role") === "link") score += 20;
            return { node, score };
          })
          .sort((a, b) => b.score - a.score)[0].node;
      };

      const closestClickable = (node) => {
        if (!node) return node;
        const direct = node.closest && node.closest(interactiveTagQuery);
        if (direct) return direct;
        let cur = node;
        for (let depth = 0; depth < 4 && cur && cur.nodeType === 1; depth++) {
          try { if (window.getComputedStyle(cur).cursor === "pointer") return cur; } catch {}
          cur = cur.parentElement;
        }
        return node;
      };

      let el = null;
      const interactiveCandidates = queryDeep(interactiveTagQuery).filter((n) => isVisible(n) && isEnabled(n));

      for (const target of targetList) {
        if (!target) continue;
        try {
          const matchedBySel = queryDeep(target).filter((n) => isVisible(n) && isEnabled(n));
          const bestSel = pickBest(matchedBySel, null);
          if (bestSel) { el = bestSel; break; }
        } catch {}

        const rawText = String(target).trim();
        const needle = rawText.replace(/\s+/g, " ").toLowerCase();
        if (!needle) continue;

        const exactInt = interactiveCandidates.filter((n) => getLabel(n) === needle);
        if (exactInt.length > 0) { el = pickBest(exactInt, needle); break; }

        const partialInt = interactiveCandidates.filter((n) => getLabel(n).includes(needle));
        if (partialInt.length > 0) { el = pickBest(partialInt, needle); break; }

        const fallbackCandidates = queryDeep("span, div, label, p").filter((n) => {
          if (!isVisible(n)) return false;
          const parentBtn = n.closest && n.closest(interactiveTagQuery);
          return !parentBtn || isEnabled(parentBtn);
        });
        const exactFb = fallbackCandidates.filter((n) => getLabel(n) === needle);
        const partialFb = fallbackCandidates.filter((n) => getLabel(n).includes(needle));
        const pool = exactFb.length > 0 ? exactFb : partialFb;
        if (pool.length > 0) {
          el = closestClickable(pool[pool.length - 1]);
          break;
        }
      }

      if (!el) return { ok: false, error: "Visible clickable element not found: " + targetList.join(" | ") };

      const clickable = closestClickable(el);
      const anchorEl = clickable.tagName === "A" ? clickable : (clickable.closest && clickable.closest("a"));
      if (anchorEl && anchorEl.getAttribute("target") === "_blank") {
        try { anchorEl.setAttribute("target", "_self"); } catch {}
      }
      dispatchFullClick(clickable);
      return {
        ok: true,
        tag: clickable.tagName,
        text: (clickable.innerText || clickable.textContent || "").trim().slice(0, 60),
        href: (anchorEl && (anchorEl.href || anchorEl.getAttribute("href"))) || clickable.href || clickable.getAttribute("href") || "",
      };
    },

    readInputValues(selector) {
      return queryDeep(selector)
        .filter((n) => isVisible(n) && !n.disabled)
        .map((n) => String(n.value ?? ""));
    },

    fillInput(selector, value, useExec = false) {
      const candidates = queryDeep(selector);
      const el =
        candidates.find((n) => isVisible(n) && !n.disabled && !n.readOnly) ||
        candidates.find((n) => isVisible(n) && !n.disabled) ||
        candidates.find((n) => !n.disabled) ||
        candidates[0];
      if (!el) return { ok: false, error: "Element not found: " + selector };
      dispatchReactValue(el, String(value ?? ""), useExec);
      return { ok: true, value: String(el.value ?? "") };
    },

    fillContactEmail(email, hints) {
      const loweredHints = (hints || ["Mobile number or email", "email"]).map((h) => String(h).toLowerCase());
      const labelCandidates = queryDeep("label, span, p, div").filter((el) => {
        if (!isVisible(el)) return false;
        const t = (el.innerText || el.textContent || "").replace(/\s+/g, " ").trim().toLowerCase();
        return t.length > 0 && t.length <= 80 && loweredHints.some((h) => t.includes(h));
      });
      if (labelCandidates[0]) {
        try { labelCandidates[0].scrollIntoView({ block: "center", behavior: "instant" }); labelCandidates[0].click(); } catch {}
      }

      const candidates = queryDeep('input:not([type="hidden"]):not([type="password"]):not([type="checkbox"]):not([type="radio"]):not([type="submit"]), textarea, [role="textbox"]')
        .filter((n) => !n.disabled && !n.readOnly && isVisible(n));
      candidates.sort((a, b) => {
        const score = (n) => {
          let s = 0;
          const attrs = [n.placeholder, n.getAttribute("aria-label"), n.name, n.id, n.getAttribute("autocomplete"), n.type].filter(Boolean).join(" ").toLowerCase();
          if (attrs.includes("mobile number or email")) s += 100;
          if (attrs.includes("email")) s += 60;
          if (attrs.includes("mobile") || attrs.includes("contact")) s += 40;
          if (attrs.includes("code") || attrs.includes("otp")) s -= 200;
          if (n.closest && n.closest("form")) s += 25;
          return s;
        };
        return score(b) - score(a);
      });
      const el = candidates[0];
      if (!el) return { ok: false, error: "No contact email input found" };
      dispatchReactValue(el, email, true);
      return { ok: true, value: String(el.value || "") };
    },

    fillPassword(password) {
      const inputs = queryDeep("input");
      const getInputMeta = (i) => {
        const parts = [i.placeholder, i.getAttribute("aria-label"), i.name, i.id, i.getAttribute("autocomplete")];
        if (i.labels) for (const lbl of Array.from(i.labels)) parts.push(lbl.innerText || lbl.textContent || "");
        let box = i.parentElement;
        for (let d = 0; d < 2 && box; d++) {
          const txt = (box.innerText || box.textContent || "").trim();
          if (txt && txt.length < 60) parts.push(txt);
          box = box.parentElement;
        }
        return parts.filter(Boolean).join(" ").toLowerCase();
      };
      const pwdEl = inputs.find((i) => {
        if (i.disabled || i.readOnly || !isVisible(i)) return false;
        const r = i.getBoundingClientRect();
        if (r.width <= 16 || r.height <= 8) return false;
        const t = (i.type || "").toLowerCase();
        return t === "password" || getInputMeta(i).includes("password");
      });
      if (!pwdEl) return { found: false, filled: false, length: 0 };
      dispatchReactValue(pwdEl, password, false);
      return { found: true, filled: String(pwdEl.value || "") === password && password.length >= 6, length: String(pwdEl.value || "").length };
    },

    checkDobContinueConditions() {
      const maxAllowedWidth = Math.max(640, (window.innerWidth || 1280) * 0.96);
      let detectedYear = null;
      const yearCandidates = queryDeep('select, input:not([type="hidden"]):not([type="password"]), [role="combobox"], [role="button"], [aria-haspopup="listbox"], [aria-haspopup="menu"], button, [tabindex="0"]')
        .filter((c) => {
          if (!isVisible(c)) return false;
          if (c.getAttribute("role") !== "combobox" && c.querySelector('[role="combobox"], [aria-haspopup="listbox"], select')) return false;
          const r = c.getBoundingClientRect();
          if (c.tagName !== "SELECT" && (r.height > 96 || r.height < 20 || r.width < 45 || r.width > maxAllowedWidth)) return false;
          return true;
        });

      for (const c of yearCandidates) {
        const txt = ((c.value || "") + " " + (c.innerText || c.textContent || "") + " " + (c.getAttribute("aria-label") || "")).replace(/\s+/g, " ").trim().toLowerCase();
        if (/continue|already have|save login|terms|privacy|cookie|meta platforms|©/.test(txt)) continue;
        const m = txt.match(/\b(19\d\d|20\d\d)\b/);
        if (m) { detectedYear = Number(m[1]); break; }
      }
      const yearOk = Number.isFinite(detectedYear) && detectedYear >= 1940 && detectedYear <= 2006;

      const pwdEl = queryDeep("input").find((i) => isVisible(i) && (((i.type || "").toLowerCase() === "password") || (i.placeholder || i.getAttribute("aria-label") || "").toLowerCase().includes("password")));
      const hasPwdInput = Boolean(pwdEl);
      const pwdLength = pwdEl ? String(pwdEl.value || "").length : 0;
      const pwdOk = hasPwdInput && pwdLength >= 6;

      const btns = queryDeep('button, [role="button"], input[type="submit"]').filter(isVisible);
      const contBtn = btns.find((b) => {
        const lbl = getLabel(b);
        return lbl === "continue" || lbl === "next" || (b.getAttribute("type") || "").toLowerCase() === "submit";
      });
      const continueEnabled = Boolean(contBtn && isEnabled(contBtn));

      return { yearOk, detectedYear, hasPwdInput, pwdLength, pwdOk, hasContinueBtn: Boolean(contBtn), continueEnabled, allReady: yearOk && pwdOk && continueEnabled };
    },

    dobPrep(role, candidates) {
      const MONTH_NAMES = ["january","february","march","april","may","june","july","august","september","october","november","december"];
      const maxAllowedWidth = Math.max(640, (window.innerWidth || 1280) * 0.96);
      const rawCombos = queryDeep('select, input:not([type="hidden"]):not([type="password"]), [role="combobox"], [role="button"], [aria-haspopup="listbox"], [aria-haspopup="menu"], button, [tabindex="0"]').filter(isVisible);
      const isDedicated = (n) => n.tagName === "SELECT" || n.tagName === "INPUT" || n.getAttribute("role") === "combobox" || n.hasAttribute("aria-haspopup");

      const parsed = [];
      for (const c of rawCombos) {
        if (c.disabled) continue;
        if (c.getAttribute("role") !== "combobox" && c.querySelector('[role="combobox"], [aria-haspopup="listbox"], [aria-haspopup="menu"], select')) continue;
        const r = getEffectiveRect(c);
        if (c.tagName !== "SELECT" && (r.height > 96 || r.height < 20 || r.width < 45 || r.width > maxAllowedWidth)) continue;
        const t = [c.innerText || c.textContent || "", c.getAttribute("aria-label") || "", c.getAttribute("placeholder") || "", c.name || "", c.id || "", c.getAttribute("autocomplete") || "", c.value || ""].join(" ").replace(/\s+/g, " ").trim().toLowerCase();
        if (!t || /continue|already have|save login|log in|sign in|sign up|terms|privacy|cookie|meta platforms|©|email|password/.test(t)) continue;

        let detectedRole = "";
        if (/\byear\b|\byyyy\b|bday-year/.test(t) || (/\b(19\d\d|20\d\d)\b/.test(t) && t.length < 40)) detectedRole = "year";
        else if (/\bmonth\b|\bmm\b|bday-month/.test(t) || MONTH_NAMES.some((mn) => t.includes(mn) || new RegExp("\\b" + mn.slice(0, 3) + "\\b").test(t))) detectedRole = "month";
        else if (/\bday\b|\bdd\b|bday-day/.test(t) || (/\b([12]?\d|3[01])\b/.test(t) && (isDedicated(c) || c.getAttribute("role") === "button"))) detectedRole = "day";

        parsed.push({ el: c, role: detectedRole, text: t, rect: r, priority: isDedicated(c) ? 2 : 1 });
      }

      let entry = parsed.filter((p) => p.role === role).sort((a, b) => b.priority - a.priority)[0] || null;
      if (!entry) {
        const selects = parsed.filter((p) => isDedicated(p.el));
        if (selects.length >= 3) entry = role === "month" ? selects[0] : role === "day" ? selects[1] : selects[2];
      }
      if (!entry) return { ok: false, missing: true };

      const targetEl = entry.el;
      const currentText = String(targetEl.value || targetEl.innerText || targetEl.textContent || "").replace(/\s+/g, " ").trim();
      const lowerText = currentText.toLowerCase();
      if (role === "year") {
        const ym = currentText.match(/\b(19\d\d|20\d\d)\b/);
        const py = ym ? Number(ym[1]) : NaN;
        if (Number.isFinite(py) && py >= 1940 && py <= 2006) return { ok: true, done: true, valueText: currentText, extractedYear: py };
      } else if (role === "month") {
        if (lowerText && !lowerText.includes("month") && (MONTH_NAMES.some((mn) => lowerText.includes(mn) || new RegExp("\\b" + mn.slice(0, 3) + "\\b").test(lowerText)) || /^(1[0-2]|0?[1-9])$/.test(lowerText))) {
          return { ok: true, done: true, valueText: currentText };
        }
      } else if (role === "day") {
        if (lowerText && !lowerText.includes("day") && /\b([12]?\d|3[01])\b/.test(lowerText) && !/\b(19\d\d|20\d\d)\b/.test(lowerText)) {
          return { ok: true, done: true, valueText: currentText };
        }
      }

      if (targetEl.tagName === "SELECT") {
        const lowerCands = candidates.map((c) => String(c).trim().toLowerCase());
        const match = Array.from(targetEl.options || []).find((opt) => {
          const v = String(opt.value || "").trim().toLowerCase();
          const tx = String(opt.textContent || "").trim().toLowerCase();
          return lowerCands.some((c) => v === c || tx === c || tx.startsWith(c));
        });
        if (!match) return { ok: false, error: "Select option not found for " + role };
        const setter = Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value")?.set;
        if (setter) setter.call(targetEl, match.value);
        else targetEl.value = match.value;
        targetEl.dispatchEvent(new Event("input", { bubbles: true }));
        targetEl.dispatchEvent(new Event("change", { bubbles: true }));
        const ym = String(targetEl.value || "").match(/\b(19\d\d|20\d\d)\b/);
        return { ok: true, done: true, valueText: String(targetEl.value || ""), extractedYear: ym ? Number(ym[1]) : undefined };
      }

      if (targetEl.tagName === "INPUT" && targetEl.getAttribute("role") !== "combobox") {
        dispatchReactValue(targetEl, String(candidates[0]), false);
        const ym = String(targetEl.value || "").match(/\b(19\d\d|20\d\d)\b/);
        return { ok: true, done: true, valueText: String(targetEl.value || ""), extractedYear: ym ? Number(ym[1]) : undefined };
      }

      dispatchFullClick(targetEl);
      return { ok: true, done: false };
    },

    dobPickOption(role, candidates, dir) {
      const lowerCands = candidates.map((c) => String(c).trim().toLowerCase());
      const els = queryDeep('[role="option"], [role="menuitem"], [role="menuitemradio"], [role="radio"], [role="button"], li, button, a, span, div')
        .filter((el) => {
          const r = (el.getAttribute("role") || "").toLowerCase();
          if (el.hasAttribute("aria-haspopup") || r === "combobox") return false;
          if (el.closest && el.closest("[aria-haspopup]") && !el.closest('[role="listbox"], [role="menu"]')) return false;
          let cur = el;
          while (cur && cur.nodeType === 1) {
            const st = window.getComputedStyle(cur);
            if (st.display === "none" || st.visibility === "hidden") return false;
            cur = cur.parentElement;
          }
          return true;
        });

      const matches = els.filter((node) => {
        const txt = (node.innerText || node.textContent || "").replace(/\s+/g, " ").trim().toLowerCase();
        const dv = (node.getAttribute("data-value") || "").trim().toLowerCase();
        const al = (node.getAttribute("aria-label") || "").trim().toLowerCase();
        return lowerCands.some((c) => txt === c || dv === c || al === c);
      });
      const exact = matches.find((n) => ["OPTION","LI","BUTTON","A"].includes(n.tagName) || ["option","menuitem","menuitemradio","radio","button"].includes(n.getAttribute("role") || "")) || matches[matches.length - 1];
      if (exact) {
        const clickable = exact.closest('[role="option"], [role="menuitem"], [role="menuitemradio"], [role="radio"], [role="button"], li, button, a, [tabindex]') || exact;
        if (!clickable.hasAttribute("aria-haspopup") && clickable.getAttribute("role") !== "combobox") {
          dispatchFullClick(clickable);
          return { status: "clicked" };
        }
      }

      const sample = els.find((n) => {
        if (!isVisible(n)) return false;
        const t = (n.innerText || n.textContent || "").trim();
        if (role === "year") return /^(19\d\d|20[0-2]\d)$/.test(t);
        if (role === "day") return /^([12]?\d|3[01])$/.test(t);
        return /^(january|february|march|april|may|june|july|august|september|october|november|december)/i.test(t);
      });
      if (sample) {
        let sc = sample.parentElement;
        while (sc && sc !== document.body && sc !== document.documentElement) {
          if (sc.scrollHeight > sc.clientHeight + 16) {
            const prev = sc.scrollTop;
            const delta = Math.max(200, Math.round(sc.clientHeight * 0.65)) * (dir >= 0 ? 1 : -1);
            sc.scrollTop = Math.max(0, prev + delta);
            if (sc.scrollTop !== prev) {
              sc.dispatchEvent(new Event("scroll", { bubbles: true }));
              return { status: "scrolled", moved: true };
            }
          }
          sc = sc.parentElement;
        }
        return { status: "scrolled", moved: false };
      }
      return { status: "waiting" };
    },

    fillOtpCode(code) {
      const otp = String(code || "").trim();
      const allInputs = queryDeep('input:not([type="hidden"]):not([type="password"]):not([type="checkbox"]):not([type="radio"])')
        .filter((el) => isVisible(el) && !el.disabled && !el.readOnly);
      const singleChar = allInputs.filter((el) => el.maxLength === 1 || el.getAttribute("maxlength") === "1");
      if (singleChar.length >= otp.length) {
        for (let i = 0; i < singleChar.length; i++) dispatchReactValue(singleChar[i], "", false);
        for (let i = 0; i < otp.length; i++) dispatchReactValue(singleChar[i], otp[i], false);
        return { ok: true, mode: "multi" };
      }
      if (allInputs.length >= otp.length && allInputs.length <= 8) {
        for (let i = 0; i < otp.length; i++) dispatchReactValue(allInputs[i], otp[i], false);
        return { ok: true, mode: "multi-fallback" };
      }
      const single = allInputs.find((el) => {
        const meta = [el.name, el.id, el.placeholder, el.getAttribute("aria-label"), el.getAttribute("autocomplete"), el.getAttribute("inputmode")].filter(Boolean).join(" ").toLowerCase();
        return /code|otp|one-time-code|numeric/.test(meta);
      }) || allInputs[0];
      if (!single) return { ok: false, error: "Verification code input not found" };
      dispatchReactValue(single, otp, false);
      return { ok: true, mode: "single" };
    },

    fillDetailsNameAndReadUsername(targetName) {
      const getMeta = (inp) => {
        const parts = [inp.name, inp.id, inp.placeholder, inp.getAttribute("aria-label"), inp.getAttribute("autocomplete")];
        if (inp.labels) for (const lbl of Array.from(inp.labels)) parts.push(lbl.innerText || lbl.textContent || "");
        let box = inp.parentElement;
        for (let d = 0; d < 3 && box; d++) {
          const txt = (box.innerText || box.textContent || "").trim();
          if (txt && txt.length < 80) { parts.push(txt); break; }
          box = box.parentElement;
        }
        return parts.filter(Boolean).join(" ").replace(/\s+/g, " ").toLowerCase();
      };
      const visibleInputs = queryDeep('input:not([type="hidden"]):not([type="password"]):not([type="checkbox"]):not([type="radio"]):not([type="submit"])')
        .filter(isVisible)
        .sort((a, b) => a.getBoundingClientRect().top - b.getBoundingClientRect().top);

      let usernameInput = visibleInputs.find((inp) => getMeta(inp).includes("username")) || null;
      if (!usernameInput && visibleInputs.length >= 2 && (visibleInputs[0].value || "").trim()) usernameInput = visibleInputs[0];
      const detectedUsername = usernameInput ? String(usernameInput.value || "").trim() : "";

      let nameInput = visibleInputs.find((inp) => {
        if (inp === usernameInput || inp.disabled || inp.readOnly) return false;
        const m = getMeta(inp);
        return m.includes("name (optional)") || m.includes("full name") || inp.getAttribute("autocomplete") === "name" || (m.includes("name") && !m.includes("username"));
      }) || null;

      if (!nameInput && usernameInput) {
        const uTop = usernameInput.getBoundingClientRect().top;
        nameInput = visibleInputs.find((inp) => inp !== usernameInput && !inp.disabled && !inp.readOnly && inp.getBoundingClientRect().top >= uTop - 4) || null;
      }
      if (!nameInput && !usernameInput && visibleInputs.length > 0) {
        nameInput = visibleInputs.find((inp) => !inp.disabled && !inp.readOnly && !(inp.value || "").trim()) || null;
      }
      if (!nameInput) return { ok: true, hasNameField: false, username: detectedUsername, filledName: "" };
      dispatchReactValue(nameInput, targetName, false);
      return { ok: true, hasNameField: true, username: detectedUsername, filledName: String(nameInput.value || "") };
    },

    getMuseVerificationState() {
      const url = window.location.href || "";
      const urlLower = url.toLowerCase();
      const rawText = (document.body && document.body.innerText) || "";
      const bodyLower = rawText.replace(/\s+/g, " ").toLowerCase();

      const visibleEmailInputs = queryDeep('input[type="email"], input[name="email"], input[aria-label*="mobile number or email" i], input[placeholder*="mobile number or email" i], input[aria-label*="email" i], input[placeholder*="email" i]').filter((i) => isVisible(i) && !i.disabled && !i.readOnly);
      const visiblePasswordInputs = queryDeep('input[type="password"]').filter((i) => isVisible(i) && !i.disabled && !i.readOnly);
      const onPasswordLogin = visiblePasswordInputs.length > 0 && (bodyLower.includes("enter your password") || bodyLower.includes("forgotten password") || (bodyLower.includes("log in") && bodyLower.includes("password")));

      const hasAnother = /use another account|use another profile|use a different account|use a different profile/.test(bodyLower);
      const hasExplicitSignUp = /sign up with your meta account|profiles? will have access to muse/.test(bodyLower);
      const onWelcomeMuse = !urlLower.includes("accountscenter.meta.com") && visibleEmailInputs.length === 0 && visiblePasswordInputs.length === 0 && (hasAnother || hasExplicitSignUp || ((bodyLower.includes("welcome to muse") || bodyLower.includes("choose an account")) && /[a-z0-9][*•]{2,}@/i.test(rawText)));

      const isMetaAiHost = /^https?:\/\/(www\.)?meta\.ai(\/|$|\?|#)/i.test(urlLower);
      const interactiveBtns = queryDeep('button, a, [role="button"], [role="link"], input[type="submit"]').filter(isVisible);
      const hasMetaLoginBtn = interactiveBtns.some((n) => ["log in","login","sign in","sign up"].includes(getLabel(n)));
      const hasAskMetaInput = queryDeep('textarea[placeholder*="Ask Meta AI" i], input[placeholder*="Ask Meta AI" i], [contenteditable="true"][aria-label*="Ask Meta AI" i], [role="textbox"][aria-label*="Ask Meta AI" i]').some(isVisible);
      const hasMetaHomeText =
        bodyLower.includes("what can i do for you?") ||
        bodyLower.includes("where should we start?") ||
        bodyLower.includes("connect your apps to meta ai");

      const selfiePhrases = ["upload a selfie","take a selfie","selfie upload","video selfie","upload a photo of yourself","upload your photo","upload photo","take a photo","verify your identity","add a photo of yourself"];
      const hasFileInput = queryDeep('input[type="file"]').length > 0;
      const onSelfieUpload = selfiePhrases.some((p) => bodyLower.includes(p)) || (hasFileInput && /selfie|photo|confirm/.test(bodyLower));

      const captchaIframes = queryDeep('iframe[src*="captcha" i], iframe[src*="arkose" i], iframe[src*="turnstile" i], iframe[src*="recaptcha" i], iframe[src*="hcaptcha" i], [title*="reCAPTCHA" i], [title*="captcha" i]');
      const hasUsableCaptchaIframe = captchaIframes.some((n) => { if (!isVisible(n)) return false; const r = n.getBoundingClientRect(); return r.width >= 60 && r.height >= 40; });
      const captchaContainers = queryDeep('[id*="captcha" i], [class*="captcha" i], [data-testid*="captcha" i], [aria-label*="reCAPTCHA" i]');
      const hasUsableCaptchaContainer = captchaContainers.some((n) => { if (!isVisible(n)) return false; const r = n.getBoundingClientRect(); return r.width >= 90 && r.height >= 45; });
      const bodyApos = bodyLower.replace(/[\u2018\u2019\u02BC]/g, "'");
      const onCardVerification = /confirm that it's you with a card|confirm it's you with a card|add a credit or debit card|i've added my card|verify your identity with a card/.test(bodyApos);
      const hasCaptchaText = /i'm not a robot|recaptcha|solve the puzzle|complete security check|select all images|can't read this text|hear this code|get a new code|enter the characters|enter the code shown/.test(bodyApos);
      const hasCaptchaActive = !onSelfieUpload && !onCardVerification && (hasUsableCaptchaIframe || hasUsableCaptchaContainer || hasCaptchaText);

      const humanPhrases = ["human verification","confirm that you're human","confirm that you are human","confirm you're human","verify you are human","verify you're human","are you human","complete security check","solve the puzzle","captcha","recaptcha","i'm not a robot","real person"];
      const onHumanVerification = !onSelfieUpload && !onCardVerification && (urlLower.includes("/checkpoints/") || humanPhrases.some((p) => bodyLower.includes(p)) || hasCaptchaActive);

      const errorPhrases = ["that code is incorrect or has expired","code is incorrect or has expired","code is incorrect","incorrect code","invalid code","wrong code","code has expired","code expired","that code didn't work","something went wrong"];
      const matchedError = errorPhrases.find((p) => bodyLower.includes(p)) || "";

      const otpInputs = queryDeep('input:not([type="hidden"]):not([type="password"]):not([type="checkbox"]):not([type="radio"]):not([type="file"])').filter(isVisible);
      const enabledOtpInputs = otpInputs.filter((n) => !n.disabled && !n.readOnly);
      const otpValues = otpInputs.map((n) => String(n.value ?? ""));

      const isNodeEnabled = (btn) => {
        const st = window.getComputedStyle(btn);
        const op = parseFloat(st.opacity);
        return !btn.disabled && btn.getAttribute("aria-disabled") !== "true" && st.pointerEvents !== "none" && (Number.isNaN(op) || op >= 0.65);
      };
      const hasConfirmBtn = interactiveBtns.some((n) => isNodeEnabled(n) && getLabel(n).includes("confirm"));
      const hasEnabledContinueBtn = interactiveBtns.some((n) => isNodeEnabled(n) && getLabel(n).includes("continue"));
      const hasDisabledContinueBtn = interactiveBtns.some((n) => !isNodeEnabled(n) && (getLabel(n).includes("continue") || getLabel(n) === "confirm"));
      const hasEnabledSubmitBtn = interactiveBtns.some((n) => isNodeEnabled(n) && (((n.getAttribute("type") || "").toLowerCase() === "submit") || /confirm|verify|continue|next|log in/.test(getLabel(n))));
      const onEnterPasswordInstead = /enter password instead|use password instead|log in with password/.test(bodyLower);
      const onMetaQuest = !onSelfieUpload && !onHumanVerification && !onWelcomeMuse && !onPasswordLogin && (urlLower.includes("meta.com/quest") || urlLower.includes("horizon.meta.com") || bodyLower.includes("meta quest"));

      const hasSpinner = queryDeep('[role="progressbar"], [role="status"], [aria-busy="true"], [data-visualcompletion="loading-state"], .spinner, .loading').some(isVisible);
      const isLoading = document.readyState !== "complete" || hasSpinner || otpInputs.some((n) => n.disabled) || /verifying|confirming|uploading|submitting|please wait/.test(bodyLower);

      const onMetaHome = isMetaAiHost && !hasMetaLoginBtn && !onSelfieUpload && !onHumanVerification && !onPasswordLogin && (hasAskMetaInput || hasMetaHomeText);

      return {
        url, onMetaHome, onWelcomeMuse, onEnterPasswordInstead, onPasswordLogin, onMetaQuest,
        onHumanVerification, onSelfieUpload, onCardVerification, hasCaptchaActive,
        hasBrokenOrEmptyEmbed: onHumanVerification && !hasCaptchaActive && !hasConfirmBtn && !hasEnabledContinueBtn && hasDisabledContinueBtn,
        hasError: Boolean(matchedError), errorText: matchedError, isLoading,
        hasEnabledOtpInputs: enabledOtpInputs.length > 0, otpValues,
        hasEnabledSubmitBtn, hasConfirmBtn, hasEnabledContinueBtn, hasDisabledContinueBtn,
      };
    },

    clickWelcomeMuseProfile() {
      const buttons = queryDeep('button, a, [role="button"], [role="link"], input[type="submit"], [tabindex="0"]').filter(isVisible);
      const anotherBtn = buttons.find((b) => /use another profile|use another account|use a different/.test(getLabel(b)));
      const anotherTop = anotherBtn ? anotherBtn.getBoundingClientRect().top : 99999;
      const candidates = buttons.filter((b) => {
        if (b === anotherBtn || !isEnabled(b)) return false;
        const l = getLabel(b);
        if (!l || l.length > 110 || /welcome to muse|log in with your meta|sign up with your meta|learn more|settings|privacy|terms|help|log out/.test(l)) return false;
        return b.getBoundingClientRect().top < anotherTop;
      });
      const pick = candidates.find((b) => /^sign up\b/.test(getLabel(b))) || candidates.find((b) => /@|\*.*@|continue as/i.test(getLabel(b))) || candidates[0];
      if (!pick) return { ok: false };
      dispatchFullClick(pick);
      return { ok: true, label: getLabel(pick) };
    },

    clickCheckpointMenu() {
      const vw = window.innerWidth || 390;
      const candidates = queryDeep('button, [role="button"], a, [tabindex="0"], [aria-haspopup]').filter((el) => {
        if (!isVisible(el) || !isEnabled(el)) return false;
        const txt = getLabel(el);
        return !["continue","confirm","verify","next","back","log out","logout"].includes(txt);
      });
      const scored = candidates.map((el) => {
        const r = el.getBoundingClientRect();
        const meta = [el.getAttribute("aria-label") || "", el.getAttribute("title") || "", el.getAttribute("data-testid") || "", el.innerText || ""].join(" ").toLowerCase();
        let score = 0;
        if (/menu|more|options|settings|navigation|drawer/.test(meta)) score += 120;
        if (el.hasAttribute("aria-haspopup") || el.hasAttribute("aria-expanded")) score += 60;
        if (el.querySelector("svg")) score += 45;
        if (r.top >= 0 && r.top <= 170 && r.right >= vw * 0.6 && r.width <= 96 && r.height <= 96) score += 90;
        return { el, score };
      }).filter((x) => x.score >= 80).sort((a, b) => b.score - a.score);
      if (!scored.length) return false;
      dispatchFullClick(scored[0].el);
      return true;
    },

    uploadSelfieBase64(b64, mime, fileName) {
      try {
        const raw = atob(b64);
        const arr = new Uint8Array(raw.length);
        for (let i = 0; i < raw.length; i++) arr[i] = raw.charCodeAt(i);
        const file = new File([arr], fileName || "selfie.jpg", { type: mime || "image/jpeg", lastModified: Date.now() });
        const dt = new DataTransfer();
        dt.items.add(file);

        const fileInputs = queryDeep('input[type="file"]');
        if (fileInputs.length > 0) {
          const inp = fileInputs.find((i) => !i.disabled) || fileInputs[0];
          inp.files = dt.files;
          inp.dispatchEvent(new Event("input", { bubbles: true, composed: true }));
          inp.dispatchEvent(new Event("change", { bubbles: true, composed: true }));
          return { ok: true, mode: "file-input", count: inp.files ? inp.files.length : 0 };
        }
        const dropZone = queryDeep('[role="button"], form, main, div').find((el) => /drag|drop|upload/.test((el.innerText || "").toLowerCase()));
        if (dropZone) {
          dropZone.dispatchEvent(new DragEvent("dragenter", { bubbles: true, dataTransfer: dt }));
          dropZone.dispatchEvent(new DragEvent("dragover", { bubbles: true, dataTransfer: dt }));
          dropZone.dispatchEvent(new DragEvent("drop", { bubbles: true, dataTransfer: dt }));
          return { ok: true, mode: "dropzone", count: 1 };
        }
        return { ok: false, error: "No file upload input or dropzone found" };
      } catch (e) {
        return { ok: false, error: String(e && e.message || e) };
      }
    },

    get2faLandingState() {
      const bodyLower = ((document.body && document.body.innerText) || "").replace(/\s+/g, " ").toLowerCase();
      const hasSmsOption = /text message \(sms\) or whatsapp|sms or whatsapp|text message \(sms\)|text message or whatsapp|use sms/.test(bodyLower);
      const hasAuthAppOption = /authentication app|authenticator app/.test(bodyLower);
      const btns = queryDeep('button, [role="button"], a, input[type="submit"], [tabindex="0"]').filter((el) => isVisible(el) && isEnabled(el));
      const hasLabel = (list) => btns.some((el) => list.some((n) => getLabel(el).includes(n)));
      return {
        url: window.location.href || "",
        hasSmsOption, hasAuthAppOption,
        hasGetStartedBtn: hasLabel(["get started", "set up two-factor authentication"]),
        hasContinueBtn: hasLabel(["continue", "next"]),
        hasAddMethodBtn: hasLabel(["add another method", "add method"]),
        onPasswordPrompt: queryDeep('input[type="password"]').some(isVisible),
        onAccountPicker: !hasSmsOption && /choose an account|select an account|two-factor authentication|two factor authentication/.test(bodyLower),
        isLoading: document.readyState !== "complete" || queryDeep('[role="progressbar"], [aria-busy="true"]').some(isVisible),
      };
    },

    clickAccountsCenterAccountCard(displayName, username) {
      const dNeedle = String(displayName || "").toLowerCase();
      const uNeedle = String(username || "").toLowerCase();
      const mainRoot = document.querySelector('[role="dialog"], [role="main"], main') || document.body;
      const navLabels = new Set(["accounts","personal details","password and security","your information and permissions","ad preferences","payments","meta pay","connected experiences","logging in with accounts","accounts center","back","close","learn more","cancel","get started","privacy policy","terms","two-factor authentication","two factor authentication"]);
      const candidates = Array.from(mainRoot.querySelectorAll('a, button, [role="button"], [role="link"], [tabindex="0"]'))
        .filter((el) => {
          if (!isVisible(el) || !isEnabled(el) || /^H[1-6]$/.test(el.tagName)) return false;
          if (el.closest && el.closest('nav, [role="navigation"]')) return false;
          const r = el.getBoundingClientRect();
          if (r.height > 200 || r.height < 28 || r.width < 80) return false;
          const l = getLabel(el);
          return l && l.length <= 140 && !navLabels.has(l);
        })
        .map((el) => {
          const l = getLabel(el);
          let score = 0;
          if (dNeedle && l.includes(dNeedle)) score += 120;
          if (uNeedle && uNeedle !== "prefilled_user" && l.includes(uNeedle)) score += 110;
          if (/\bmeta\b/.test(l)) score += 70;
          if (/instagram|facebook/.test(l)) score += 45;
          if (el.querySelector("svg, img")) score += 35;
          if (el.getAttribute("href")?.includes("two_factor")) score += 65;
          return { el, score, label: l };
        })
        .sort((a, b) => b.score - a.score);
      if (!candidates[0] || candidates[0].score < 40) return { ok: false };
      dispatchFullClick(candidates[0].el);
      return { ok: true, label: candidates[0].label };
    },

    get2faSetupScreenState() {
      const raw = ((document.body && document.body.innerText) || "").replace(/\u00a0/g, " ");
      const lower = raw.replace(/\s+/g, " ").toLowerCase();
      const onInstructions = /instructions for setup|scan this barcode|copy the key|copy and enter 6-digit code/.test(lower);
      const hasSpinner = queryDeep('[role="progressbar"], [aria-busy="true"], .spinner, .loading').some(isVisible);
      const hasCopyKey = queryDeep('button, [role="button"], a, [tabindex="0"], span, div').some((b) => isVisible(b) && (getLabel(b) === "copy key" || getLabel(b) === "copy code"));
      const hasKeyText = /(?:^|[^A-Z2-7])(?:[A-Z2-7]{4}[\s\-]+){3,15}[A-Z2-7]{2,4}(?=$|[^A-Z2-7])/.test(raw) || /\b[A-Z2-7]{16,64}\b/.test(raw);
      return {
        onInstructionsScreen: onInstructions,
        isKeyLoading: (hasSpinner || /\bloading\.{0,3}\b/.test(lower)) && !hasCopyKey && !hasKeyText,
        hasCopyKeyBtn: hasCopyKey || hasKeyText,
        hasError: /unable to render key|something went wrong|couldn't load/.test(lower),
      };
    },

    extract2faSecretKey() {
      const norm = (s) => String(s || "").toUpperCase().replace(/[\s\-_]/g, "").replace(/=+$/, "").replace(/[^A-Z2-7]/g, "");
      const extract = (raw) => {
        const text = String(raw || "").replace(/\u00a0/g, " ");
        const otp = text.match(/otpauth:\/\/[^?\s]+\?[^\s"'<>]*secret=([A-Z2-7]{12,64})/i);
        if (otp && otp[1]) return norm(otp[1]);
        const spaced = text.match(/(?:^|[^A-Z2-7])((?:[A-Z2-7]{4}[\s\-]+){3,15}[A-Z2-7]{2,4})(?=$|[^A-Z2-7])/g);
        if (spaced) {
          const cands = spaced.map(norm).filter((c) => c.length >= 16 && c.length <= 64);
          return cands.find((c) => /[2-7]/.test(c)) || cands[0] || "";
        }
        const cont = text.match(/\b[A-Z2-7]{16,64}\b/g);
        if (cont) {
          const cands = cont.map(norm).filter((c) => c.length >= 16 && c.length <= 64);
          return cands.find((c) => /[2-7]/.test(c)) || cands[0] || "";
        }
        return "";
      };

      const priority = queryDeep('code, pre, input, textarea, [data-testid*="key" i], [aria-label*="key" i], strong, b, span, div');
      for (const n of priority) {
        const v = n.value || n.getAttribute("data-key") || n.innerText || n.textContent || "";
        if (!v || v.length > 220) continue;
        const k = extract(v);
        if (k) return { ok: true, key: k, source: "dom-node" };
      }
      const fromBody = extract((document.body && document.body.innerText) || "");
      if (fromBody) return { ok: true, key: fromBody, source: "body-text" };
      for (const el of queryDeep("img, svg, a")) {
        const attr = el.getAttribute("src") || el.getAttribute("href") || "";
        const k = extract(decodeURIComponent(attr));
        if (k) return { ok: true, key: k, source: "uri-attr" };
      }
      return { ok: false, key: "" };
    },

    getContactPhoneSubmitState(initialUrl) {
      const curUrl = window.location.href || "";
      const curLower = curUrl.toLowerCase();
      const initLower = String(initialUrl || "").toLowerCase();
      const urlChanged = Boolean(initLower && curLower && curLower !== initLower);
      const bodyLower = ((document.body && document.body.innerText) || "").replace(/\s+/g, " ").toLowerCase();
      const telInputs = queryDeep('input[type="tel"], input[name*="phone" i], input[name*="mobile" i], input[autocomplete="tel"], input[inputmode="tel"], input[inputmode="numeric"]').filter(isVisible);
      const hasTelInput = telInputs.length > 0;
      const otpInputs = queryDeep('input[autocomplete="one-time-code"], input[name*="code" i]').filter(isVisible);
      const onConfirmScreen = !hasTelInput && (/enter confirmation code|confirmation code|confirm your mobile|we sent a code|phone number added|mobile number added/.test(bodyLower) || otpInputs.length > 0);
      // Do NOT match generic "meta account" on Accounts Center Home; require contact_points page signals!
      const returnedToContactInfo = !hasTelInput &&
        (curLower.includes("contact_points") || /add new contact info|manage your contact info/.test(bodyLower)) &&
        /contact info|add new contact info|manage your contact info|mobile number added|phone number added/.test(bodyLower);
      const onAccountsCenterHome = !hasTelInput &&
        /manage your settings across your profiles|meta security checkup|recommended actions|more from meta|ai glasses/.test(bodyLower);
      const err = ["enter a valid","invalid phone","invalid mobile","invalid number","already in use","try again","unable to","something went wrong"].find((p) => bodyLower.includes(p)) || "";
      const hasEnabledNextBtn = queryDeep('button, [role="button"], input[type="submit"]').filter(isVisible).some((b) => isEnabled(b) && /next|continue|save/.test(getLabel(b)));
      return {
        url: curUrl,
        urlChanged,
        hasTelInput, onConfirmScreen, returnedToContactInfo, onAccountsCenterHome,
        movedOff: onConfirmScreen || (!hasTelInput && returnedToContactInfo),
        hasEnabledNextBtn,
        hasError: Boolean(hasTelInput && err), errorText: err,
        isLoading: document.readyState !== "complete" || queryDeep('[role="progressbar"], [aria-busy="true"]').some(isVisible),
      };
    },

    hasPhoneOnPage(digits) {
      const target = String(digits || "").replace(/\D+/g, "");
      if (target.length < 7) return false;
      const tail = target.slice(-8);
      const raw = (document.body && document.body.innerText) || "";
      const bodyDigits = raw.replace(/\D+/g, "");
      return bodyDigits.includes(target) || (tail.length >= 8 && bodyDigits.includes(tail));
    },

    selectFirstUncheckedAccountCheckbox() {
      const boxes = queryDeep('[role="checkbox"], input[type="checkbox"]').filter(isVisible);
      for (const b of boxes) {
        const isChecked = b.checked === true || b.getAttribute("aria-checked") === "true";
        if (!isChecked) {
          dispatchFullClick(b);
          return true;
        }
      }
      return false;
    },

    fillInputNearLabel(labelText, selector, val, useExec = false) {
      const needle = String(labelText || "").replace(/\s+/g, " ").trim().toLowerCase();
      const labels = queryDeep("label, h1, h2, h3, h4, p, span, div").filter((n) => isVisible(n) && getLabel(n).includes(needle));
      const inputs = queryDeep(selector).filter((el) => isVisible(el) && !el.disabled && !el.readOnly);
      if (!inputs.length) return { ok: false, error: "Input not found near label: " + labelText };
      let best = inputs[0];
      if (labels.length > 0) {
        const lr = labels[0].getBoundingClientRect();
        inputs.sort((a, b) => Math.abs(a.getBoundingClientRect().top - lr.bottom) - Math.abs(b.getBoundingClientRect().top - lr.bottom));
        best = inputs[0];
      }
      dispatchReactValue(best, val, useExec);
      return { ok: true, value: String(best.value || "") };
    },

    detectRateLimitOrBlock() {
      const url = (window.location.href || "").toLowerCase();
      const bodyLower = ((document.body && document.body.innerText) || "").replace(/\s+/g, " ").toLowerCase();
      const bodyApos = bodyLower.replace(/[\u2018\u2019\u02BC]/g, "'");
      if (/confirm that it's you with a card|confirm it's you with a card|add a credit or debit card|i've added my card|verify your identity with a card/.test(bodyApos)) {
        return { limited: false, accessDenied: false, cardVerification: true, reason: "confirm_with_card" };
      }
      if (/join the waiting list for muse|join waitlist|isn't available in your country/.test(bodyLower)) {
        return { limited: false, accessDenied: false, cardVerification: false, reason: "" };
      }
      const denied = ["you are not allowed to access this page at this time","not allowed to access this page","access denied"].find((p) => bodyLower.includes(p));
      if (denied) return { limited: true, accessDenied: true, cardVerification: false, reason: denied };
      const limit = [
        "too many requests",
        "requested emails too many times",
        "error updating email",
        "having trouble updating your email",
        "temporarily blocked",
        "temporarily restricted",
        "we limit how often",
        "rate limit",
        "http 429",
        "error 429",
        "please wait a few minutes",
        "unusual activity detected",
        "suspicious activity",
        "action blocked",
        "try again later",
      ].find((p) => bodyLower.includes(p));
      if (limit) return { limited: true, accessDenied: false, cardVerification: false, reason: limit };
      if (url.includes("rate_limit")) return { limited: true, accessDenied: false, cardVerification: false, reason: "rate_limit" };
      return { limited: false, accessDenied: false, cardVerification: false, reason: "" };
    },

    clickExactOkDialogButton() {
      const btnSel = 'button, [role="button"], input[type="button"], input[type="submit"], a[role="button"]';
      const dialogs = queryDeep('[role="dialog"], [aria-modal="true"]').filter(isVisible);
      // Prefer innermost/topmost visible dialog first
      for (let i = dialogs.length - 1; i >= 0; i--) {
        let localBtns = [];
        try {
          localBtns = Array.from(dialogs[i].querySelectorAll(btnSel));
        } catch {}
        const btns = localBtns.filter((b) => isVisible(b) && isEnabled(b) && getLabel(b) === "ok");
        if (btns.length > 0) {
          dispatchFullClick(btns[btns.length - 1]);
          return { ok: true, inDialog: true };
        }
      }
      const allBtns = queryDeep(btnSel).filter((b) => isVisible(b) && isEnabled(b) && getLabel(b) === "ok");
      if (allBtns.length > 0) {
        dispatchFullClick(allBtns[allBtns.length - 1]);
        return { ok: true, inDialog: false };
      }
      return { ok: false };
    },

    selectPhoneCountry(cfg) {
      const helper = this.__buildCountryMatcher(cfg);
      const { code, dial, name, aliases, dialDigits, isSharedDial, matchesExact, matchesLoose, matchesDialOnly } = helper;

      // 1. Native <select> element
      for (const sel of queryDeep("select").filter((s) => isVisible(s) && !s.disabled)) {
        const opts = Array.from(sel.options || []);
        if (!opts.some((o) => /\+\d{1,4}|united states|canada|bangladesh|japan|united kingdom|india/i.test((o.textContent || "") + " " + (o.value || "")))) continue;
        const m =
          opts.find((o) => matchesExact((o.textContent || "") + " " + (o.value || ""))) ||
          opts.find((o) => matchesLoose((o.textContent || "") + " " + (o.value || ""))) ||
          (!isSharedDial ? opts.find((o) => matchesDialOnly((o.textContent || "") + " " + (o.value || ""))) : null);
        if (m) {
          const setter = Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value")?.set;
          if (setter) setter.call(sel, m.value); else sel.value = m.value;
          sel.dispatchEvent(new Event("input", { bubbles: true }));
          sel.dispatchEvent(new Event("change", { bubbles: true }));
          const verifiedText = String(m.textContent || m.value || "").trim();
          return { hasPicker: true, selected: true, verified: true, current: verifiedText, mode: "native" };
        }
      }

      // 2. Inspect currently displayed country picker label/button near phone input or Change button
      const currentInfo = this.__readCurrentPhoneCountry();
      if (currentInfo.hasPicker && currentInfo.label) {
        if (matchesExact(currentInfo.label) || matchesLoose(currentInfo.label) || (!isSharedDial && matchesDialOnly(currentInfo.label))) {
          return { hasPicker: true, selected: true, verified: true, alreadySelected: true, current: currentInfo.label, mode: currentInfo.mode };
        }
      }

      // 3. Explicit "Change" / "Change country" button (Meta Accounts Center)
      const changeBtns = queryDeep('button, a, [role="button"], [role="link"], span, div').filter((el) => {
        if (!isVisible(el) || !isEnabled(el)) return false;
        const l = getLabel(el);
        return l === "change" || l === "change country" || l === "change country code" || l === "edit country";
      });
      if (changeBtns.length > 0) {
        const btn = changeBtns.find((el) => el.tagName === "BUTTON" || el.tagName === "A" || el.getAttribute("role") === "button") || changeBtns[0];
        dispatchFullClick(btn);
        return { hasPicker: true, selected: false, openedPicker: true, current: currentInfo.label || "", mode: "custom-change", dial, code, name };
      }

      // 4. Direct combobox / button / dropdown picker used on 2FA & Contact Points screens
      const pickerBtns = this.__findCountryPickerButtons();
      if (pickerBtns.length > 0) {
        const bestPicker = pickerBtns.find((el) => /\(?\+\d{1,4}\)?/.test(getLabel(el))) || pickerBtns[0];
        const curLbl = getLabel(bestPicker);
        if (matchesExact(curLbl) || matchesLoose(curLbl) || (!isSharedDial && matchesDialOnly(curLbl))) {
          return { hasPicker: true, selected: true, verified: true, alreadySelected: true, current: curLbl, mode: "custom-combobox" };
        }
        dispatchFullClick(bestPicker);
        return { hasPicker: true, selected: false, openedPicker: true, current: curLbl, mode: "custom-combobox", dial, code, name };
      }

      // 5. Fallback: if a visible row shows "<Country> (+XXX)" without a separate button tag, click it directly
      const rowNodes = queryDeep('[role="button"], [tabindex="0"], button, a, label, span, div').filter((el) => {
        if (!isVisible(el) || !isEnabled(el)) return false;
        const t = getLabel(el);
        return t.length >= 4 && t.length <= 46 && /\(?\+\d{1,4}\)?/.test(t) && !/enter|phone|mobile|confirm|code|sms|whatsapp/.test(t);
      });
      if (rowNodes.length > 0) {
        const row = rowNodes[rowNodes.length - 1];
        const rowLbl = getLabel(row);
        if (matchesExact(rowLbl) || matchesLoose(rowLbl) || (!isSharedDial && matchesDialOnly(rowLbl))) {
          return { hasPicker: true, selected: true, verified: true, alreadySelected: true, current: rowLbl, mode: "custom-row" };
        }
        dispatchFullClick(row.closest('button, a, [role="button"], [tabindex="0"]') || row);
        return { hasPicker: true, selected: false, openedPicker: true, current: rowLbl, mode: "custom-row", dial, code, name };
      }

      return { hasPicker: false, selected: false, verified: false, dialDigits, aliasesCount: aliases.length };
    },

    verifyPhoneCountrySelected(cfg) {
      const { matchesExact, matchesLoose, matchesDialOnly, isSharedDial } = this.__buildCountryMatcher(cfg);
      for (const sel of queryDeep("select").filter((s) => isVisible(s) && !s.disabled)) {
        const selectedOpt = sel.options && sel.options[sel.selectedIndex];
        if (selectedOpt) {
          const txt = ((selectedOpt.textContent || "") + " " + (selectedOpt.value || "")).trim();
          if (matchesExact(txt) || matchesLoose(txt) || (!isSharedDial && matchesDialOnly(txt))) {
            return { matched: true, hasPicker: true, current: txt, mode: "native" };
          }
        }
      }
      const cur = this.__readCurrentPhoneCountry();
      if (cur.label) {
        const ok = matchesExact(cur.label) || matchesLoose(cur.label) || (!isSharedDial && matchesDialOnly(cur.label));
        return { matched: ok, hasPicker: true, current: cur.label, mode: cur.mode };
      }
      return { matched: false, hasPicker: cur.hasPicker, current: "", mode: cur.mode || "" };
    },

    __findActiveCountryDialog() {
      const dialogs = queryDeep('[role="dialog"], [role="listbox"], [aria-modal="true"]').filter(isVisible);
      if (dialogs.length > 0) {
        let best = null;
        let bestScore = -1;
        for (let i = 0; i < dialogs.length; i++) {
          const d = dialogs[i];
          const txt = ((d.innerText || d.textContent || "")).toLowerCase();
          let s = i * 5; // prefer later (topmost/innermost) portal dialogs
          if (txt.includes("select your country") || txt.includes("choose your country") || txt.includes("select country")) s += 200;
          const dialMatches = txt.match(/\(\+\d{1,4}\)/g);
          if (dialMatches && dialMatches.length >= 2) s += 150 + Math.min(50, dialMatches.length * 5);
          if (txt.includes("save") && txt.includes("(+")) s += 40;
          if (d.querySelector && d.querySelector('input[type="radio"], [role="radio"]')) s += 30;
          if (s > bestScore) { bestScore = s; best = d; }
        }
        if (best) return best;
      }
      return document.body;
    },

    __findCountryModalScrollable(dialog) {
      if (!dialog) return null;
      const all = Array.from(dialog.querySelectorAll("div, ul, section, main, [role='list'], [role='listbox'], [role='radiogroup']"));
      if (dialog !== document.body && dialog !== document.documentElement) all.unshift(dialog);
      let best = null;
      let bestGap = 16;
      for (const el of all) {
        const gap = (el.scrollHeight || 0) - (el.clientHeight || 0);
        if (gap <= 16) continue;
        const st = window.getComputedStyle(el);
        const ov = (st.overflowY || st.overflow || "").toLowerCase();
        const isScrollableStyle = /auto|scroll|overlay/.test(ov);
        const score = isScrollableStyle ? gap + 5000 : gap;
        if (score > bestGap) {
          bestGap = score;
          best = el;
        }
      }
      // Fallback: walk up from any visible radio / "(+XX)" row
      if (!best) {
        const sample = Array.from(dialog.querySelectorAll('label, [role="radio"], [role="option"], input[type="radio"], span, div'))
          .find((el) => /\(\+\d{1,4}\)/.test(getLabel(el)));
        let cur = sample ? sample.parentElement : null;
        while (cur && cur !== document.documentElement) {
          if ((cur.scrollHeight || 0) > (cur.clientHeight || 0) + 16) {
            best = cur;
            break;
          }
          cur = cur.parentElement;
        }
      }
      return best;
    },

    clickCountryModalSave() {
      const dialog = this.__findActiveCountryDialog();
      const saveBtns = Array.from(dialog.querySelectorAll('button, [role="button"], input[type="submit"]'))
        .filter((b) => isVisible(b) && isEnabled(b) && /^(save|done|confirm|select|ok)$/.test(getLabel(b)));
      if (saveBtns.length > 0) {
        dispatchFullClick(saveBtns[saveBtns.length - 1]);
        return { clicked: true, label: getLabel(saveBtns[saveBtns.length - 1]), dialogStillOpen: dialog !== document.body };
      }
      return { clicked: false, dialogStillOpen: dialog !== document.body && ((dialog.innerText || "").toLowerCase().includes("select your country")) };
    },

    pickCountryInModal(cfg) {
      const { searchTerm, aliases, matchesExact, matchesLoose, matchesDialOnly, isSharedDial } = this.__buildCountryMatcher(cfg);
      const dialog = this.__findActiveCountryDialog();
      const allowWrapToTop = Boolean(cfg && cfg.allowWrapToTop);

      const searchInp = Array.from(dialog.querySelectorAll('input[type="search"], input[type="text"], input[placeholder*="search" i], input[aria-label*="search" i], input[role="combobox"]'))
        .find((el) => isVisible(el) && !el.disabled && !el.readOnly);

      const isRenderedInDialog = (el) => {
        if (!el) return false;
        let cur = el;
        while (cur && cur !== dialog && cur.nodeType === 1) {
          const st = window.getComputedStyle(cur);
          if (st.display === "none" || st.visibility === "hidden" || st.visibility === "collapse") return false;
          cur = cur.parentElement;
        }
        return true;
      };

      const rawRows = Array.from(dialog.querySelectorAll('label, [role="radio"], [role="option"], [role="button"], button, li, div[tabindex="0"], div, span'))
        .filter((el) => {
          if (!isRenderedInDialog(el) || el.disabled) return false;
          const l = getLabel(el);
          if (!l || l.length < 4 || l.length > 68) return false;
          if (/^(save|done|confirm|select|ok|cancel|close|back|next|continue|select your country|choose your country)$/.test(l)) return false;
          return true;
        });

      const scored = [];
      for (const el of rawRows) {
        const l = getLabel(el);
        let score = 0;
        if (matchesExact(l)) score = 120;
        else if (matchesLoose(l)) score = 75;
        else if (!isSharedDial && matchesDialOnly(l)) score = 45;
        if (score === 0) continue;
        if (/\(?\+\d{1,4}\)?/.test(l)) score += 20;
        const tag = (el.tagName || "").toUpperCase();
        const role = (el.getAttribute("role") || "").toLowerCase();
        if (role === "radio" || role === "option" || tag === "LABEL" || tag === "LI") score += 18;
        if (el.querySelector && el.querySelector('input[type="radio"], [role="radio"]')) score += 15;
        score -= Math.min(25, Math.floor(l.length / 5));
        scored.push({ el, score, label: l });
      }
      scored.sort((a, b) => b.score - a.score);
      const hit = scored[0] || null;

      if (hit) {
        const row = hit.el.closest('label, [role="radio"], [role="option"], li, [role="button"], button, div[tabindex="0"]') || hit.el;
        try { row.scrollIntoView({ block: "center", behavior: "instant" }); } catch {}
        // Prefer clicking inner radio input when present so React reliably fires onChange
        const radioInput = (row.matches && row.matches('input[type="radio"]')) ? row
          : (row.querySelector ? row.querySelector('input[type="radio"], [role="radio"]') : null);
        dispatchFullClick(row);
        if (radioInput && radioInput !== row && radioInput.checked !== true && radioInput.getAttribute("aria-checked") !== "true") {
          dispatchFullClick(radioInput);
        }
        const hasSaveBtn = Array.from(dialog.querySelectorAll('button, [role="button"], input[type="submit"]'))
          .some((b) => isVisible(b) && /^(save|done|confirm|select|ok)$/.test(getLabel(b)));
        return { ok: true, selected: true, clickedRow: true, label: hit.label, hasSaveBtn };
      }

      if (searchInp) {
        const curVal = String(searchInp.value || "").trim().toLowerCase();
        const terms = [searchTerm, ...aliases].map((t) => String(t || "").trim()).filter(Boolean);
        const targetTerm = terms.find((t) => t.toLowerCase() === curVal) ? null : (terms[0] || "");
        if (targetTerm && curVal !== targetTerm.toLowerCase()) {
          dispatchReactValue(searchInp, targetTerm, false);
          return { ok: false, typedSearch: true, term: targetTerm };
        }
      }

      // No search box (Meta Accounts Center "Select your country" modal): scroll the modal list down
      const scroller = this.__findCountryModalScrollable(dialog);
      if (scroller) {
        const prevTop = scroller.scrollTop || 0;
        const maxTop = Math.max(0, (scroller.scrollHeight || 0) - (scroller.clientHeight || 0));
        const step = Math.max(240, Math.round((scroller.clientHeight || 360) * 0.72));
        if (prevTop < maxTop - 4) {
          const nextTop = Math.min(maxTop, prevTop + step);
          scroller.scrollTop = nextTop;
          try { scroller.dispatchEvent(new Event("scroll", { bubbles: true })); } catch {}
          return {
            ok: false,
            scrolled: true,
            moved: scroller.scrollTop !== prevTop,
            scrollTop: scroller.scrollTop,
            maxTop,
            atBottom: scroller.scrollTop >= maxTop - 4,
            rowCount: rawRows.length,
          };
        }
        if (allowWrapToTop && prevTop > 0) {
          scroller.scrollTop = 0;
          try { scroller.dispatchEvent(new Event("scroll", { bubbles: true })); } catch {}
          return { ok: false, scrolled: true, wrappedToTop: true, scrollTop: 0, maxTop };
        }
        return { ok: false, scrolled: false, atBottom: true, scrollTop: prevTop, maxTop, rowCount: rawRows.length };
      }

      return { ok: false, selected: false, rowCount: rawRows.length, hasScroller: false };
    },

    __normalizeCountryText(raw) {
      let s = String(raw || "");
      try { s = s.normalize("NFD").replace(/[\u0300-\u036f]/g, ""); } catch {}
      return s
        .replace(/[\u2018\u2019\u02BC]/g, "'")
        .replace(/[^a-z0-9+\s'()-]/gi, " ")
        .replace(/\s+/g, " ")
        .trim()
        .toLowerCase();
    },

    __buildCountryMatcher(cfg) {
      const code = String((cfg && cfg.code) || "").trim().toUpperCase();
      const name = this.__normalizeCountryText((cfg && cfg.name) || "");
      const dial = String((cfg && cfg.dialCode) || "").trim();
      const dialDigits = dial.replace(/\D+/g, "");
      const searchTerm = String((cfg && cfg.searchTerm) || (cfg && cfg.name) || "").trim();

      const SHARED_DIALS = new Set(["1", "7", "44", "61", "212", "262", "358", "590", "599", "672"]);
      const isSharedDial = SHARED_DIALS.has(dialDigits);

      const ALIAS_MAP = {
        US: ["united states", "united states of america", "usa"],
        CA: ["canada"],
        GB: ["united kingdom", "uk", "great britain", "england"],
        BD: ["bangladesh"],
        JP: ["japan"],
        KR: ["south korea", "korea, republic of", "republic of korea"],
        KP: ["north korea", "democratic people's republic of korea"],
        RU: ["russia", "russian federation"],
        AE: ["united arab emirates", "uae"],
        TR: ["turkey", "turkiye"],
        CZ: ["czech republic", "czechia"],
        CI: ["cote d'ivoire", "ivory coast"],
        CD: ["congo (drc)", "democratic republic of the congo", "dr congo", "drc"],
        CG: ["congo", "republic of the congo"],
        CV: ["cape verde", "cabo verde"],
        TL: ["timor-leste", "east timor"],
        MK: ["north macedonia", "macedonia"],
        SZ: ["eswatini", "swaziland"],
        VN: ["vietnam", "viet nam"],
        MM: ["myanmar", "burma"],
        PS: ["palestine", "palestinian territory", "state of palestine"],
        LA: ["laos", "lao"],
        BN: ["brunei", "brunei darussalam"],
        SY: ["syria", "syrian arab republic"],
        IR: ["iran", "islamic republic of iran"],
        VE: ["venezuela", "bolivarian republic of venezuela"],
        BO: ["bolivia", "plurinational state of bolivia"],
        TZ: ["tanzania", "united republic of tanzania"],
        MD: ["moldova", "republic of moldova"],
        FM: ["micronesia", "federated states of micronesia"],
        HK: ["hong kong", "hong kong sar"],
        MO: ["macau", "macao"],
        TW: ["taiwan"],
        NL: ["netherlands", "holland"],
      };

      const EXCLUDE_RULES = {
        US: ["minor outlying", "virgin islands", "american samoa"],
        GB: ["virgin islands", "british indian ocean"],
        DM: ["dominican"],
        NE: ["nigeria"],
        GN: ["guinea-bissau", "equatorial guinea", "papua new guinea"],
        CG: ["democratic republic", "drc", "(drc)"],
        SD: ["south sudan"],
        WS: ["american samoa"],
        IN: ["indonesia", "british indian ocean"],
        KR: ["north korea", "democratic people"],
        KP: ["south korea", "republic of korea"],
      };

      const aliases = Array.from(new Set([name, ...(ALIAS_MAP[code] || [])].map((a) => this.__normalizeCountryText(a)).filter(Boolean)));
      const excludes = EXCLUDE_RULES[code] || [];
      const dialRegex = dialDigits ? new RegExp("(?:^|[^0-9])\\+?" + dialDigits + "(?:$|[^0-9])") : null;
      const hasDial = (t) => Boolean(dialDigits && t.includes("+" + dialDigits) && dialRegex && dialRegex.test(t));
      const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
      const wordMatch = (t, phrase) => new RegExp("(?:^|[^a-z0-9])" + esc(phrase) + "(?:$|[^a-z0-9])").test(t);
      const isExcluded = (t) => {
        if (code === "CD" && t.includes("republic of the congo") && !t.includes("democratic")) return true;
        return excludes.some((ex) => t.includes(ex));
      };

      const matchesExact = (raw) => {
        const t = this.__normalizeCountryText(raw);
        if (!t || isExcluded(t)) return false;
        const nameHit = aliases.some((a) => wordMatch(t, a));
        if (nameHit && hasDial(t)) return true;
        if (nameHit && t.length <= 42 && !/\+\d{1,4}/.test(t)) return true;
        if (code && hasDial(t) && wordMatch(t, code.toLowerCase())) return true;
        return false;
      };

      const matchesLoose = (raw) => {
        const t = this.__normalizeCountryText(raw);
        if (!t || isExcluded(t)) return false;
        // Never treat a row with a DIFFERENT explicit dial code as matching
        const explicitDial = t.match(/\+\d{1,4}/);
        if (explicitDial && dialDigits && explicitDial[0] !== "+" + dialDigits) return false;
        return aliases.some((a) => wordMatch(t, a));
      };

      const matchesDialOnly = (raw) => {
        if (!dialDigits || isSharedDial) return false;
        const t = this.__normalizeCountryText(raw);
        if (!t || isExcluded(t)) return false;
        return hasDial(t);
      };

      return { code, name, dial, dialDigits, searchTerm, aliases, isSharedDial, matchesExact, matchesLoose, matchesDialOnly };
    },

    __findCountryPickerButtons() {
      return queryDeep('[role="combobox"], button, [role="button"], [aria-haspopup="listbox"], [aria-haspopup="dialog"]').filter((el) => {
        if (!isVisible(el) || !isEnabled(el)) return false;
        const l = getLabel(el);
        const aria = (el.getAttribute("aria-label") || "").toLowerCase();
        if (!l && !aria) return false;
        if (l.length > 56) return false;
        if (/^(next|continue|back|close|cancel|save|done|change|confirm|submit|delete|remove)$/.test(l)) return false;
        return /\(?\+\d{1,4}\)?/.test(l) ||
          /country code|country\/region|select country|change country|dial code|calling code/.test(aria);
      });
    },

    __readCurrentPhoneCountry() {
      // Check combobox/picker buttons first (highest accuracy)
      const pickers = this.__findCountryPickerButtons();
      if (pickers.length > 0) {
        const best = pickers.find((el) => /\(?\+\d{1,4}\)?/.test(getLabel(el))) || pickers[0];
        const lbl = (best.innerText || best.textContent || best.getAttribute("aria-label") || "").replace(/\s+/g, " ").trim();
        if (lbl) return { hasPicker: true, label: lbl, mode: "custom-combobox" };
      }

      // Check label immediately adjacent to a "Change" button
      const changeBtns = queryDeep('button, a, [role="button"], [role="link"], span, div').filter((el) => {
        if (!isVisible(el)) return false;
        const l = getLabel(el);
        return l === "change" || l === "change country" || l === "change country code";
      });
      if (changeBtns.length > 0) {
        let cur = changeBtns[0].parentElement;
        for (let d = 0; d < 3 && cur; d++) {
          const txt = (cur.innerText || cur.textContent || "").replace(/\s+/g, " ").trim();
          const m = txt.match(/([A-Za-z][A-Za-z\s'().-]{1,42}\s*\(?\+\d{1,4}\)?)/);
          if (m && m[1]) {
            const clean = m[1].replace(/\bchange\b/i, "").trim();
            return { hasPicker: true, label: clean, mode: "custom-change" };
          }
          cur = cur.parentElement;
        }
      }

      // Fallback: inspect visible short text line with "(+XXX)" anywhere in form/main
      const scope = document.querySelector('[role="dialog"], [role="main"], main, form') || document.body;
      const bodyText = ((scope && scope.innerText) || "").replace(/\s+/g, " ");
      const lineMatch = bodyText.match(/([A-Za-z][A-Za-z\s'().-]{1,40}\s*\(\+\d{1,4}\))/);
      if (lineMatch && lineMatch[1]) {
        return { hasPicker: true, label: lineMatch[1].trim(), mode: "custom" };
      }
      return { hasPicker: false, label: "", mode: "" };
    },

    clickDeleteEmailConfirm(allowPre) {
      const bodyLower = ((document.body && document.body.innerText) || "").replace(/\s+/g, " ").toLowerCase();
      const hasDialogText = /delete email address\?|delete email\?|no longer be able to use this email/.test(bodyLower);
      const btns = queryDeep('button, a, [role="button"], [role="link"], input[type="submit"], [tabindex="0"]').filter((n) => isVisible(n) && isEnabled(n));
      const inModal = hasDialogText || btns.some((n) => getLabel(n) === "cancel");
      const scored = [];
      for (const n of btns) {
        if (/^H[1-6]$/.test(n.tagName)) continue;
        const l = getLabel(n);
        if (!l || l.length > 35 || l === "cancel" || l === "back" || l === "close") continue;
        let s = 0;
        if (l === "delete") s = 500;
        else if (l === "confirm" || l === "yes, delete") s = 420;
        else if (l === "remove") s = 380;
        else if (l === "continue") s = 340;
        else if (!inModal && allowPre && ["delete email address","delete email","remove email","remove"].includes(l)) s = 260;
        else continue;
        if (n.closest && n.closest('[role="dialog"], [aria-modal="true"]')) s += 200;
        scored.push({ n, s, l });
      }
      if (!scored.length) return { clicked: false, inDeleteConfirmModal: inModal };
      scored.sort((a, b) => b.s - a.s);
      dispatchFullClick(scored[0].n);
      return { clicked: true, label: scored[0].l, inDeleteConfirmModal: inModal };
    },

    clearPageStorage() {
      try { localStorage.clear(); } catch {}
      try { sessionStorage.clear(); } catch {}
      try {
        document.cookie.split(";").forEach((c) => {
          const name = c.split("=")[0].trim();
          if (!name) return;
          document.cookie = name + "=;expires=Thu, 01 Jan 1970 00:00:00 GMT;path=/";
        });
      } catch {}
      try { if (typeof caches !== "undefined") caches.keys().then((ks) => ks.forEach((k) => caches.delete(k))); } catch {}
      try { if (typeof indexedDB !== "undefined" && indexedDB.databases) indexedDB.databases().then((dbs) => dbs.forEach((d) => d.name && indexedDB.deleteDatabase(d.name))); } catch {}
      try { if (navigator.serviceWorker && navigator.serviceWorker.getRegistrations) navigator.serviceWorker.getRegistrations().then((rs) => rs.forEach((r) => r.unregister())); } catch {}
      return true;
    },
  };

  window.__MetaAutoDom = api;
  return true;
})();
