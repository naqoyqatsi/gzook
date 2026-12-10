import { webcrypto } from "node:crypto";
import { readFileSync } from "node:fs";
import { expect, test } from "vitest";
import type { Push } from "./contract";
import { pushContent } from "./messages";
import { loginText } from "./rpc";

const contract = JSON.parse(readFileSync("../contract/api.json", "utf8"));

test("the login text matches the contract", async () => {
  const e = contract.login_example;
  expect(loginText(e.server_url, e.device_id, e.challenge)).toBe(e.signed_text);
  const key = await webcrypto.subtle.importKey("spki", Buffer.from(e.public_key, "base64"), { name: "ECDSA", namedCurve: "P-256" }, false, ["verify"]);
  expect(await webcrypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, key, Buffer.from(e.signature, "base64"), Buffer.from(e.signed_text))).toBe(true);
});

test("every push has a title and a text", () => {
  for (const { example } of Object.values<{ example: Push }>(contract.pushes)) {
    const { title, body, page } = pushContent(example);
    expect(title).toBeTruthy();
    expect(body).not.toMatch(/undefined|null/);
    expect(page).toMatch(/^#\//);
  }
});
