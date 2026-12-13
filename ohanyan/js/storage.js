/**
 * On-device storage. The children's credentials and cached API responses live
 * in IndexedDB, AES-GCM encrypted with a non-extractable Web Crypto key that
 * is itself kept in IndexedDB: page scripts can use the key but never read it
 * out. Preferences and the read-notification list are plain localStorage.
 *
 * The parent and student apps share one origin, so each keeps its own
 * database (APP.db) and prefixes its localStorage keys (APP.prefix); both
 * come from the app's config.js.
 */

const DB_NAME = self.APP.db;
const prefKey = (name) => `${self.APP.prefix}${name}`;
const KV = 'kv';
const CACHE = 'cache';

let dbPromise = null;

function db() {
  dbPromise ??= new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, 1);
    req.onupgradeneeded = () => {
      req.result.createObjectStore(KV);
      req.result.createObjectStore(CACHE);
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
  return dbPromise;
}

async function run(store, mode, fn) {
  const database = await db();
  return new Promise((resolve, reject) => {
    const tx = database.transaction(store, mode);
    const req = fn(tx.objectStore(store));
    tx.oncomplete = () => resolve(req?.result);
    tx.onerror = () => reject(tx.error);
    tx.onabort = () => reject(tx.error);
  });
}

const idbGet = (store, key) => run(store, 'readonly', (s) => s.get(key));
const idbPut = (store, key, value) => run(store, 'readwrite', (s) => s.put(value, key));

// --- Encryption ---

let keyPromise = null;

function key() {
  keyPromise ??= (async () => {
    const stored = await idbGet(KV, 'key');
    if (stored) return stored;
    const created = await crypto.subtle.generateKey({ name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']);
    await idbPut(KV, 'key', created);
    return created;
  })();
  return keyPromise;
}

/** Bytes of iv (12) followed by the ciphertext. */
async function encrypt(plain) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const sealed = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await key(), new TextEncoder().encode(plain));
  const out = new Uint8Array(12 + sealed.byteLength);
  out.set(iv);
  out.set(new Uint8Array(sealed), 12);
  return out;
}

async function decrypt(bytes) {
  const plain = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: bytes.subarray(0, 12) }, await key(), bytes.subarray(12));
  return new TextDecoder().decode(plain);
}

/** Reads an encrypted JSON value; one that cannot be read or decrypted counts as missing. */
async function readSealed(store, k) {
  try {
    const bytes = await idbGet(store, k);
    return bytes ? JSON.parse(await decrypt(bytes)) : null;
  } catch {
    return null;
  }
}

async function writeSealed(store, k, value) {
  await idbPut(store, k, await encrypt(JSON.stringify(value)));
}

// --- Children ---

/**
 * The parent's children: [{id, fullName, userName, password, token}]. The
 * portal credentials are kept so the app can sign in again on its own when the
 * stored token expires.
 */
export const children = {
  list: [],
  listeners: new Set(),
  queue: Promise.resolve(),

  async load() {
    this.list = (await readSealed(KV, 'children')) ?? [];
  },

  /** Applies [transform] to the list and saves it; updates run one at a time. */
  update(transform) {
    const next = this.queue.then(async () => {
      const list = transform(this.list);
      await writeSealed(KV, 'children', list);
      this.list = list;
      this.listeners.forEach((fn) => fn(list));
    });
    this.queue = next.catch(() => {});
    return next;
  },

  find(id) {
    return this.list.find((c) => c.id === id) ?? null;
  },

  subscribe(fn) {
    this.listeners.add(fn);
    return () => this.listeners.delete(fn);
  },
};

// --- Response cache ---

/** Last successful API responses, per child and key, as {data, savedAt} (epoch millis). */
export const cache = {
  read(childId, k) {
    return readSealed(CACHE, `${childId}/${k}`);
  },

  write(childId, k, data) {
    return writeSealed(CACHE, `${childId}/${k}`, { savedAt: Date.now(), data });
  },

  clear(childId) {
    return run(CACHE, 'readwrite', (s) => s.delete(IDBKeyRange.bound(`${childId}/`, `${childId}/￿`)));
  },
};

// --- Preferences ---

function pref(name, fallback, allowed) {
  const value = localStorage.getItem(prefKey(name));
  return value !== null && (!allowed || allowed.includes(value)) ? value : fallback;
}

/**
 * Theme ("system" by default, "light", "dark" or "solarized"), and the child
 * whose screen the app opens on (null for the children list).
 */
export const settings = {
  get theme() { return pref('theme', 'system', ['system', 'light', 'dark', 'solarized']); },
  set theme(v) { localStorage.setItem(prefKey('theme'), v); },
  get startChild() { return pref('startChild', null); },
  set startChild(v) {
    if (v === null) localStorage.removeItem(prefKey('startChild'));
    else localStorage.setItem(prefKey('startChild'), v);
  },
};

const READ_LIMIT = 500;

/**
 * Which notifications have been opened on this device, by key. A bare
 * content key also counts, for every child's copy of that notice. The portal's
 * own read flag belongs to the child's account, so it is not used.
 */
export const notificationReads = {
  set: new Set(JSON.parse(localStorage.getItem(prefKey('read')) ?? '[]')),

  /** False until the first list of notifications has been seen. */
  get seeded() {
    return localStorage.getItem(prefKey('read')) !== null;
  },

  has(n) {
    return this.set.has(n.key) || this.set.has(n.contentKey);
  },

  markRead(keys) {
    if (keys.length === 0 && this.seeded) return;
    const next = new Set(this.set);
    keys.forEach((k) => next.add(k));
    // Oldest keys go first: they belong to notifications long gone from the portal.
    const kept = [...next].slice(-READ_LIMIT);
    localStorage.setItem(prefKey('read'), JSON.stringify(kept));
    this.set = new Set(kept);
  },

  /** Forgets every read mark, so the next list seeds them afresh. */
  clear() {
    localStorage.removeItem(prefKey('read'));
    this.set = new Set();
  },
};

/** Asks the browser not to evict the app's data under storage pressure. */
export function requestPersistence() {
  navigator.storage?.persist?.().catch(() => {});
}
