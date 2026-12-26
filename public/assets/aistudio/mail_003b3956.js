// ============================================================
//  PRIYO MAIL — priyo.email API (mail.js)
//  Old TempMail Plus API removed & replaced by Priyo Mail.
//  Ported from Priyo.txt (Python Livewire client) to JS.
//
//  Public interface unchanged (used by background.js):
//    generateRandomEmail()              -> { email, token, hiddenEmail }
//    waitForCode(email, token, ms, opt) -> 6-digit code | null
//    getInboxMailIds(email, token)      -> [messageId, ...]
//    fetchMailDetail(mailId, token, email) -> mail object | null
//    generateRandomGmail()              -> random gmail (local only)
// ============================================================

const PRIYO_BASE_URL = "https://priyo.email";

const DEFAULT_POLL_INTERVAL_MS = 750;
const DEFAULT_TIMEOUT_MS = 120000;
const DEFAULT_FETCH_TIMEOUT_MS = 8000;
const MAX_RETRIES = 2;
const SIX_DIGIT_CODE_REGEX = /\b\d{6}\b/;

const usedEmailsInSession = new Set();
let emailNonce = 0;

// Priyo Mail session state (cookie-bound mailbox on priyo.email)
const priyoSession = {
  csrf: "",
  snapshots: { random: "", change: "", inbox: "" },
  mailboxEmail: "",
  homepageEmail: "",
};

const GMAIL_PREFIXES = [
  "alex", "ryan", "liam", "noah", "emma", "maya", "aria", "owen",
  "caleb", "lucas", "nora", "clara", "ethan", "mason", "logan", "elena",
  "daniel", "nathan", "grace", "hannah", "user", "metauser", "devon", "kieran",
];

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function interruptibleMailSleep(ms, shouldAbort) {
  const endAt = Date.now() + Math.max(0, Number(ms) || 0);
  while (Date.now() < endAt) {
    if (typeof shouldAbort === "function" && shouldAbort()) {
      return false;
    }
    if (typeof globalThis.__isAutomationAborted === "function" && globalThis.__isAutomationAborted()) {
      return false;
    }
    const rem = endAt - Date.now();
    await sleep(Math.min(90, rem));
  }
  return true;
}

function secureRandomIndex(max) {
  if (typeof crypto !== "undefined" && typeof crypto.getRandomValues === "function") {
    const arr = new Uint32Array(1);
    crypto.getRandomValues(arr);
    return arr[0] % max;
  }
  return Math.floor(Math.random() * max);
}

function generateRandomGmail() {
  emailNonce = (emailNonce + 1) % 1679616;
  const prefix = GMAIL_PREFIXES[secureRandomIndex(GMAIL_PREFIXES.length)];
  const suffixChars = "abcdefghijklmnopqrstuvwxyz";
  const c1 = suffixChars[secureRandomIndex(suffixChars.length)];
  const c2 = suffixChars[secureRandomIndex(suffixChars.length)];
  const digits = String(1000 + secureRandomIndex(9000));
  const noncePart = emailNonce.toString(36).slice(-2);
  let candidate = `${prefix}${c1}${c2}${digits}${noncePart}@gmail.com`;
  let guard = 0;
  while (usedEmailsInSession.has(candidate.toLowerCase()) && guard < 10) {
    const extra = String(100 + secureRandomIndex(900));
    candidate = `${prefix}${c1}${extra}${digits}@gmail.com`;
    guard++;
  }
  usedEmailsInSession.add(candidate.toLowerCase());
  return candidate;
}

function createRandomUsername(length = 10) {
  const letters = "abcdefghijklmnopqrstuvwxyz";
  const digits = "0123456789";
  const all = letters + digits;
  emailNonce = (emailNonce + 1) % 1679616;
  const timeStampPart = Date.now().toString(36).slice(-4);
  const noncePart = emailNonce.toString(36).padStart(2, "0");
  let result = "meta" + letters.charAt(secureRandomIndex(letters.length)) + timeStampPart + noncePart;
  for (let i = 0; i < length; i++) {
    result += all.charAt(secureRandomIndex(all.length));
  }
  return result;
}

function parseRetryAfterMs(response) {
  try {
    const raw =
      response && response.headers && typeof response.headers.get === "function"
        ? response.headers.get("Retry-After")
        : null;
    if (!raw) return 0;
    const sec = Number(raw);
    if (Number.isFinite(sec) && sec > 0) {
      return Math.min(sec * 1000, 15000);
    }
    const targetMs = Date.parse(raw);
    if (Number.isFinite(targetMs)) {
      return Math.min(Math.max(0, targetMs - Date.now()), 15000);
    }
  } catch {}
  return 0;
}

async function fetchWithRetry(url, options = {}, maxRetries = MAX_RETRIES) {
  let lastError = null;
  const timeoutMs = Number.isFinite(options.timeoutMs)
    ? options.timeoutMs
    : DEFAULT_FETCH_TIMEOUT_MS;
  const shouldAbort = options.shouldAbort;

  for (let attempt = 0; attempt <= maxRetries; attempt++) {
    if (typeof shouldAbort === "function" && shouldAbort()) {
      throw new Error("Aborted");
    }

    const controller = typeof AbortController === "function" ? new AbortController() : null;
    let timerId = null;
    try {
      const fetchOpts = {
        ...options,
        cache: "no-store",
        credentials: options.credentials || "omit",
      };
      delete fetchOpts.timeoutMs;
      delete fetchOpts.shouldAbort;
      if (controller && !fetchOpts.signal) {
        fetchOpts.signal = controller.signal;
      }

      const fetchPromise = fetch(url, fetchOpts);
      const response = await Promise.race([
        fetchPromise,
        new Promise((_, reject) => {
          timerId = setTimeout(() => {
            try {
              if (controller) controller.abort();
            } catch {}
            reject(new Error(`Request timed out after ${timeoutMs}ms for ${url}`));
          }, timeoutMs);
        }),
      ]);

      if (
        response.status === 429 ||
        response.status === 502 ||
        response.status === 503 ||
        response.status === 529
      ) {
        const retryAfter = parseRetryAfterMs(response);
        const err = new Error(
          `HTTP ${response.status} ${response.statusText || "Rate Limited"} (rate limit) for ${url}`
        );
        err.isRateLimit = response.status === 429;
        err.retryAfterMs = retryAfter;
        throw err;
      }

      if (!response.ok) {
        throw new Error(`HTTP ${response.status} ${response.statusText} for ${url}`);
      }

      return response;
    } catch (error) {
      lastError = error;
      if (attempt < maxRetries) {
        const jitter = secureRandomIndex(300);
        const backoff =
          error && error.isRateLimit
            ? Math.max(error.retryAfterMs || 0, 1200 * Math.pow(2, attempt) + jitter)
            : 400 * (attempt + 1) + jitter;
        const ok = await interruptibleMailSleep(backoff, shouldAbort);
        if (!ok) {
          throw new Error("Aborted");
        }
      }
    } finally {
      if (timerId !== null) {
        clearTimeout(timerId);
      }
    }
  }

  throw lastError || new Error(`Request failed after ${maxRetries + 1} attempts`);
}

async function saveTempMailSession(session) {
  try {
    if (typeof chrome !== "undefined" && chrome.storage && chrome.storage.local) {
      await chrome.storage.local.set({ tempMailSession: session });
    }
  } catch {}
}

function stripHtml(html) {
  if (!html || typeof html !== "string") return "";
  return html
    .replace(/<style[\s\S]*?<\/style>/gi, " ")
    .replace(/<script[\s\S]*?<\/script>/gi, " ")
    .replace(/<[^>]*>/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function isMuseSpecificMail(mail) {
  const combined = [
    mail.from,
    mail.from_mail,
    mail.from_name,
    mail.sender,
    mail.subject,
    mail.text,
    stripHtml(mail.html),
    mail.body,
  ]
    .filter(Boolean)
    .join(" ")
    .toLowerCase();

  return (
    combined.includes("muse ai") ||
    combined.includes("muse.ai") ||
    /\bmuse\b/.test(combined)
  );
}

function isTargetServiceMail(mail) {
  const combined = [
    mail.from,
    mail.from_mail,
    mail.from_name,
    mail.sender,
    mail.subject,
    mail.text,
    stripHtml(mail.html),
    mail.body,
  ]
    .filter(Boolean)
    .join(" ")
    .toLowerCase();

  return (
    combined.includes("meta ai") ||
    combined.includes("meta.ai") ||
    combined.includes("muse ai") ||
    combined.includes("muse.ai") ||
    combined.includes("facebook") ||
    combined.includes("facebookmail") ||
    combined.includes("accountscenter") ||
    combined.includes("verification") ||
    combined.includes("code") ||
    /\bmeta\b/.test(combined) ||
    /\bmuse\b/.test(combined)
  );
}

function decodeBasicEntities(str) {
  return str
    .replace(/&nbsp;/gi, " ")
    .replace(/&#(\d+);/g, (_, dec) => String.fromCharCode(Number(dec)))
    .replace(/&amp;/gi, "&");
}

function extractSixDigitCode(mail) {
  const candidates = [mail.subject, mail.text, mail.body, stripHtml(mail.html)];

  for (const rawField of candidates) {
    if (typeof rawField !== "string" || !rawField) continue;
    const field = decodeBasicEntities(rawField);

    const contextual = field.match(
      /(?:code(?:\s+is)?|otp|verification|confirm(?:ation)?|fb[-:\s]|pin)[:\s#-]*(\d{6})\b/i
    );
    if (contextual && contextual[1]) {
      return contextual[1];
    }

    const strippedColors = field.replace(/#[0-9a-f]{6}\b/gi, " ");
    const match = strippedColors.match(SIX_DIGIT_CODE_REGEX);
    if (match) {
      return match[0];
    }
  }

  return null;
}

async function getRecentEmailsSet() {
  const combined = new Set(usedEmailsInSession);
  try {
    if (typeof chrome !== "undefined" && chrome.storage && chrome.storage.local) {
      const data = await chrome.storage.local.get(["recentGeneratedEmails"]);
      if (Array.isArray(data.recentGeneratedEmails)) {
        for (const item of data.recentGeneratedEmails) {
          if (item) combined.add(String(item).toLowerCase());
        }
      }
    }
  } catch {}
  return combined;
}

async function rememberGeneratedEmail(email) {
  const normalized = String(email || "").toLowerCase();
  if (!normalized) return;
  usedEmailsInSession.add(normalized);
  try {
    if (typeof chrome !== "undefined" && chrome.storage && chrome.storage.local) {
      const data = await chrome.storage.local.get(["recentGeneratedEmails"]);
      const list = Array.isArray(data.recentGeneratedEmails) ? data.recentGeneratedEmails : [];
      if (!list.includes(normalized)) {
        list.push(normalized);
      }
      const trimmed = list.slice(-200);
      await chrome.storage.local.set({ recentGeneratedEmails: trimmed });
    }
  } catch {}
}

// ============================================================
//  PRIYO MAIL — Livewire client (port of Priyo.txt)
// ============================================================

function priyoDecodeSnapshotAttr(raw) {
  return String(raw || "").replace(/&quot;/g, '"').replace(/&amp;/g, "&");
}

// GET homepage: refresh CSRF token + Livewire component snapshots.
async function priyoLoadHomepage() {
  try {
    const res = await fetchWithRetry(
      PRIYO_BASE_URL + "/",
      {
        method: "GET",
        headers: {
          "Accept-Language": "en-US,en;q=0.9",
        },
        credentials: "include",
        timeoutMs: DEFAULT_FETCH_TIMEOUT_MS,
      },
      1
    );
    const html = await res.text();

    const csrfMatch = html.match(/csrf=["']([^"']+)["']/);
    if (csrfMatch) {
      priyoSession.csrf = csrfMatch[1];
    }

    priyoSession.snapshots = { random: "", change: "", inbox: "" };

    const snapshotRe = /wire:snapshot=["']([^"']+)["']/g;
    let match;
    while ((match = snapshotRe.exec(html)) !== null) {
      const decoded = priyoDecodeSnapshotAttr(match[1]);
      let parsed = null;
      try {
        parsed = JSON.parse(decoded);
      } catch {
        continue;
      }
      const name = (parsed && parsed.memo && parsed.memo.name) || "";

      if (name.indexOf("random-account") !== -1) {
        priyoSession.snapshots.random = decoded;
      } else if (name.indexOf("change-account") !== -1) {
        priyoSession.snapshots.change = decoded;
      } else if (name.indexOf("inbox-message") !== -1) {
        priyoSession.snapshots.inbox = decoded;
        const email = parsed && parsed.data && parsed.data.email;
        priyoSession.homepageEmail = email ? String(email) : "";
        if (email) {
          priyoSession.mailboxEmail = String(email);
        }
      }
    }
    return true;
  } catch {
    return false;
  }
}

// POST to /livewire/update (Livewire JSON wire protocol).
async function priyoLivewirePost(payload) {
  try {
    const res = await fetchWithRetry(
      PRIYO_BASE_URL + "/livewire/update",
      {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-livewire": "1",
        },
        credentials: "include",
        body: JSON.stringify(payload),
        timeoutMs: DEFAULT_FETCH_TIMEOUT_MS,
      },
      1
    );
    const text = await res.text();
    try {
      return JSON.parse(text);
    } catch {
      return {};
    }
  } catch {
    return {};
  }
}

// Create a new random mailbox (calls "random" on random-account component).
async function priyoCreateRandomEmail() {
  const loaded = await priyoLoadHomepage();
  if (!loaded) {
    throw new Error("Priyo Mail homepage load failed");
  }
  if (!priyoSession.snapshots.random) {
    throw new Error("Priyo Mail random-account snapshot not found");
  }

  const data = await priyoLivewirePost({
    _token: priyoSession.csrf,
    components: [
      {
        snapshot: priyoSession.snapshots.random,
        updates: {},
        calls: [{ method: "random", params: [], metadata: {} }],
      },
    ],
  });

  // Fast path: response snapshot already carries the new email
  try {
    if (data && Array.isArray(data.components) && data.components[0] && data.components[0].snapshot) {
      const parsed = JSON.parse(data.components[0].snapshot);
      const email = parsed && parsed.data && parsed.data.email;
      if (email) {
        priyoSession.mailboxEmail = String(email);
      }
    }
  } catch {}

  // Re-load homepage to bind inbox snapshot to the new mailbox
  await priyoLoadHomepage();
  return priyoSession.mailboxEmail || "";
}

// Rebind the session mailbox to a specific address (changeEmailAddress).
async function priyoSetCustomEmail(fullEmail) {
  const at = String(fullEmail || "").indexOf("@");
  if (at <= 0) return "";
  const username = String(fullEmail).slice(0, at).trim();
  const domain = String(fullEmail).slice(at + 1).trim();
  const wanted = username + "@" + domain;

  const loaded = await priyoLoadHomepage();
  if (!loaded || !priyoSession.snapshots.change) {
    return "";
  }

  const data = await priyoLivewirePost({
    _token: priyoSession.csrf,
    components: [
      {
        snapshot: priyoSession.snapshots.change,
        updates: { username, domain },
        calls: [{ method: "changeEmailAddress", params: [], metadata: {} }],
      },
    ],
  });
  const postOk = Boolean(data && Array.isArray(data.components) && data.components.length);

  await priyoLoadHomepage();

  // Homepage already reflects the new mailbox
  if (
    priyoSession.homepageEmail &&
    priyoSession.homepageEmail.toLowerCase() === wanted.toLowerCase()
  ) {
    priyoSession.mailboxEmail = wanted;
    return priyoSession.mailboxEmail;
  }
  // Homepage explicitly shows a different (still old) mailbox -> change did not stick
  if (
    priyoSession.homepageEmail &&
    priyoSession.homepageEmail.toLowerCase() !== wanted.toLowerCase()
  ) {
    return "";
  }
  // Homepage not showing any email yet -> trust a successful change POST
  // (same fallback as Priyo.txt: `return self.email or full_email`)
  if (postOk) {
    priyoSession.mailboxEmail = wanted;
    return priyoSession.mailboxEmail;
  }
  return "";
}

// Make sure the cookie-bound mailbox matches the wanted email.
async function priyoEnsureMailbox(email) {
  const target = String(email || "").trim();
  if (!target) return false;

  if (
    priyoSession.mailboxEmail &&
    priyoSession.mailboxEmail.toLowerCase() === target.toLowerCase() &&
    priyoSession.snapshots.inbox
  ) {
    return true;
  }

  await priyoLoadHomepage();
  if (
    priyoSession.mailboxEmail &&
    priyoSession.mailboxEmail.toLowerCase() === target.toLowerCase()
  ) {
    return true;
  }

  const rebound = await priyoSetCustomEmail(target);
  return String(rebound || "").toLowerCase() === target.toLowerCase();
}

// Fetch inbox messages of the currently bound mailbox (normalized objects).
async function priyoFetchMessages() {
  if (!priyoSession.snapshots.inbox) {
    await priyoLoadHomepage();
  }
  if (!priyoSession.snapshots.inbox) {
    return [];
  }

  const data = await priyoLivewirePost({
    _token: priyoSession.csrf,
    components: [
      {
        snapshot: priyoSession.snapshots.inbox,
        updates: {},
        calls: [{ method: "__dispatch", params: ["fetchMessages", {}], metadata: {} }],
      },
    ],
  });

  if (data && Array.isArray(data.components) && data.components[0] && data.components[0].snapshot) {
    priyoSession.snapshots.inbox = data.components[0].snapshot;
  }

  const messages = [];
  try {
    const parsed = JSON.parse(priyoSession.snapshots.inbox);
    const raw = (parsed && parsed.data && parsed.data.messages) || [];

    if (raw && Array.isArray(raw)) {
      const items = Array.isArray(raw[0]) ? raw[0] : raw;

      for (const item of items) {
        let obj = null;
        if (Array.isArray(item) && item.length && typeof item[0] === "object" && item[0] !== null) {
          obj = item[0];
        } else if (item && typeof item === "object" && !Array.isArray(item)) {
          obj = item;
        }

        if (obj && obj.id !== undefined && obj.id !== null) {
          const subject = String(obj.subject || "");
          const senderName = String(obj.sender_name || "");
          const senderEmail = String(obj.sender_email || "");
          const body = String(obj.content || obj.body || "");
          messages.push({
            id: String(obj.id),
            subject,
            from: senderName + (senderName ? " " : "") + "<" + senderEmail + ">",
            from_name: senderName,
            from_mail: senderEmail,
            sender: senderEmail,
            text: stripHtml(body),
            body,
            html: body,
          });
        }
      }
    }
  } catch {}

  return messages;
}

// ============================================================
//  PUBLIC MAIL INTERFACE (same contract as before)
// ============================================================

async function generateRandomEmail() {
  let lastError = null;
  for (let attempt = 0; attempt < 2; attempt++) {
    try {
      const email = await priyoCreateRandomEmail();
      if (!email) {
        throw new Error("Priyo Mail did not return an email address");
      }
      await rememberGeneratedEmail(email);
      await saveTempMailSession({
        email,
        token: "",
        hiddenEmail: "",
        createdAt: Date.now(),
      });
      return { email, token: "", hiddenEmail: "" };
    } catch (error) {
      lastError = error;
      const ok = await interruptibleMailSleep(900, null);
      if (!ok) break;
    }
  }
  throw lastError || new Error("Failed to create Priyo Mail inbox");
}

async function getInboxMailIds(email, token = "") {
  if (!email) return [];
  try {
    if (!(await priyoEnsureMailbox(email))) {
      return [];
    }
    const messages = await priyoFetchMessages();
    return messages.map((msg) => msg.id);
  } catch {
    return [];
  }
}

async function fetchMailDetail(mailId, token, email = "", shouldAbort = null) {
  if (!email) return null;
  try {
    if (!(await priyoEnsureMailbox(email))) {
      return null;
    }
    const messages = await priyoFetchMessages();
    const wanted = String(mailId);
    return messages.find((msg) => msg.id === wanted) || null;
  } catch {
    return null;
  }
}

async function waitForCode(
  email,
  token = "",
  timeoutMs = DEFAULT_TIMEOUT_MS,
  options = {}
) {
  const startedAt = Date.now();
  const deadline = startedAt + timeoutMs;
  const shouldAbort = options && options.shouldAbort;
  const preferMuse = Boolean(options && options.preferMuse);
  const museGraceMs = Number.isFinite(options && options.museGraceMs)
    ? options.museGraceMs
    : 5500;
  const museGraceUntil = startedAt + museGraceMs;
  const excludeSet = new Set(
    Array.isArray(options && options.excludeIds)
      ? options.excludeIds.map((id) => String(id))
      : []
  );
  const excludeCodeSet = new Set(
    Array.isArray(options && options.excludeCodes)
      ? options.excludeCodes.map((c) => String(c || "").trim()).filter(Boolean)
      : []
  );
  const checkedNoCodeIds = new Set();
  let mailboxReady = false;

  while (Date.now() < deadline) {
    if (
      (typeof shouldAbort === "function" && shouldAbort()) ||
      (typeof globalThis.__isAutomationAborted === "function" &&
        globalThis.__isAutomationAborted())
    ) {
      return null;
    }

    try {
      if (!mailboxReady) {
        mailboxReady = await priyoEnsureMailbox(email);
      }

      const mailList = mailboxReady ? await priyoFetchMessages() : [];
      const freshItems = mailList.filter((item) => {
        const idStr = String(item.id);
        return !excludeSet.has(idStr) && !checkedNoCodeIds.has(idStr);
      });

      // Pass 1: If waiting for Muse OTP, always prefer a Muse-specific email first
      if (preferMuse) {
        for (const mailDetail of freshItems) {
          if (isMuseSpecificMail(mailDetail)) {
            const code = extractSixDigitCode(mailDetail);
            if (code && !excludeCodeSet.has(code)) {
              return code;
            }
          }
        }
      }

      // If preferMuse is enabled and we're still within the initial grace window,
      // wait briefly before falling back to generic Meta emails so Meta's Step 1 OTP
      // does not preempt Muse's incoming Step 2 OTP.
      const allowGenericFallback = !preferMuse || Date.now() >= museGraceUntil;

      if (allowGenericFallback) {
        for (const mailDetail of freshItems) {
          if (isTargetServiceMail(mailDetail)) {
            const code = extractSixDigitCode(mailDetail);
            if (code && !excludeCodeSet.has(code)) {
              return code;
            }
          }
        }

        for (const mailDetail of freshItems) {
          const fallbackCode = extractSixDigitCode(mailDetail);
          if (fallbackCode && !excludeCodeSet.has(fallbackCode)) {
            return fallbackCode;
          }
          if (!fallbackCode) {
            checkedNoCodeIds.add(String(mailDetail.id));
          }
        }
      }
    } catch (err) {
      if (err && err.message === "Aborted") {
        return null;
      }
    }

    const remainingMs = deadline - Date.now();
    if (remainingMs <= 0) {
      break;
    }
    const jitteredInterval = DEFAULT_POLL_INTERVAL_MS + secureRandomIndex(250);
    const ok = await interruptibleMailSleep(
      Math.min(jitteredInterval, remainingMs),
      shouldAbort
    );
    if (!ok) {
      return null;
    }
  }

  return null;
}

if (typeof globalThis !== "undefined") {
  globalThis.generateRandomGmail = generateRandomGmail;
  globalThis.PriyoMail = {
    generateRandomGmail,
    generateRandomEmail,
    waitForCode,
    fetchMailDetail,
    getInboxMailIds,
    fetchWithRetry,
  };
}

if (typeof module !== "undefined" && module.exports) {
  module.exports = {
    generateRandomGmail,
    generateRandomEmail,
    waitForCode,
    fetchMailDetail,
    getInboxMailIds,
    fetchWithRetry,
  };
}
