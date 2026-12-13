import type { Error as ErrorBody, Joined, Methods, Request, Rules } from "./contract";
import * as db from "./db";

export interface Identity extends Joined {
  key: CryptoKey;
}

type Code = ErrorBody["error"]["code"] | "offline";

export class RpcError extends Error {
  constructor(readonly code: Code, message: string, readonly rules: Rules[] = [], readonly request?: Request) {
    super(message);
  }
}

const base64 = (data: ArrayBuffer) => btoa(String.fromCharCode(...new Uint8Array(data)));

/** What a device signs to log in. */
export const loginText = (url: string, device: string, challenge: string) =>
  ["gzook-login-v1", url, device, challenge].join("\n");

let identity: Identity | undefined;
let token: string | undefined;
let loggingIn: Promise<string> | undefined;

async function post<M extends keyof Methods>(method: M, params: Methods[M]["params"], auth?: string): Promise<Methods[M]["result"]> {
  let response: Response;
  let body;
  try {
    response = await fetch(`/rpc/${method}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", ...(auth ? { Authorization: `Bearer ${auth}` } : {}) },
      body: JSON.stringify(params),
      signal: AbortSignal.timeout(20_000),
    });
    body = await response.json();
  } catch {
    throw new RpcError("offline", "The server can't be reached. Check the connection and try again.");
  }
  if (response.ok) return body;
  const { code = "internal", message = "Something went wrong on the server", rules, request } = (body as Partial<ErrorBody>).error ?? {};
  throw new RpcError(code, message, rules, request);
}

async function login(who: Identity): Promise<string> {
  const { challenge } = await post("auth.challenge", { device_id: who.device_id });
  const text = new TextEncoder().encode(loginText(location.origin, who.device_id, challenge));
  const signature = base64(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, who.key, text));
  return (await post("auth.login", { device_id: who.device_id, challenge, signature })).token;
}

/** A valid session token. Calls at the same time share one login. */
export function session(fresh = false): Promise<string> {
  if (fresh) token = undefined;
  if (token) return Promise.resolve(token);
  if (!identity) return Promise.reject(new RpcError("unauthenticated", "Log in first"));
  loggingIn ??= login(identity).then((t) => (token = t)).finally(() => (loggingIn = undefined));
  return loggingIn;
}

/** Calls a method that anyone may call, without logging in. */
export function callPublic<M extends keyof Methods>(method: M, params: Methods[M]["params"]): Promise<Methods[M]["result"]> {
  return post(method, params);
}

export async function call<M extends keyof Methods>(method: M, params: Methods[M]["params"]): Promise<Methods[M]["result"]> {
  const used = await session();
  try {
    return await post(method, params, used);
  } catch (e) {
    if (!(e instanceof RpcError) || e.code !== "unauthenticated") throw e;
    return post(method, params, await session(token === used));
  }
}

type Joining = "family.create" | "enrollment.use" | "recovery.use";

/** Makes a key for this device and registers it. */
export async function join<M extends Joining>(method: M, params: Omit<Methods[M]["params"], "public_key">): Promise<Identity> {
  const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, false, ["sign", "verify"]);
  const public_key = base64(await crypto.subtle.exportKey("spki", pair.publicKey));
  const joined = await post(method, { ...params, public_key } as Methods[M]["params"]) as Joined & { recovery_code?: string };
  identity = { family_id: joined.family_id, member_id: joined.member_id, device_id: joined.device_id, key: pair.privateKey };
  if (joined.recovery_code) await db.save("recovery_code", joined.recovery_code);
  await db.save("identity", identity);
  return identity;
}

export async function loadIdentity(): Promise<Identity | undefined> {
  identity = await db.load<Identity>("identity");
  return identity;
}

export async function forget(): Promise<void> {
  identity = token = undefined;
  await db.clear();
}
