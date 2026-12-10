// A small key-value store in IndexedDB. It can hold a CryptoKey that scripts
// can use but not read.
let opened: Promise<IDBDatabase> | undefined;

function open(): Promise<IDBDatabase> {
  opened ??= new Promise((resolve, reject) => {
    const request = indexedDB.open("gzook", 1);
    request.onupgradeneeded = () => request.result.createObjectStore("values");
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
  return opened;
}

async function run<T>(mode: IDBTransactionMode, action: (store: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  const tx = (await open()).transaction("values", mode);
  const request = action(tx.objectStore("values"));
  return new Promise((resolve, reject) => {
    tx.oncomplete = () => resolve(request.result);
    tx.onerror = tx.onabort = () => reject(tx.error);
  });
}

export const load = <T>(key: string) => run<T | undefined>("readonly", (s) => s.get(key));
export const save = (key: string, value: unknown) => run("readwrite", (s) => s.put(value, key));
export const clear = () => run("readwrite", (s) => s.clear());
