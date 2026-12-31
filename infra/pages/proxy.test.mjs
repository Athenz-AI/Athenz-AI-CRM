import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { test } from "node:test";

const source = await readFile(new URL("./_worker.js", import.meta.url), "utf8");
const worker = (await import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`)).default;
const host = "https://athenzcrm.pages.dev";
const render = "https://crm-staging.onrender.com";
const token = "a".repeat(64);
const env = {
	CRM_RENDER_ORIGIN: render,
	CRM_EDGE_TOKEN: token,
	ASSETS: { fetch: async () => new Response("static") },
};

test("preserves the OAuth redirect and cookies while replacing the origin token", async (t) => {
	t.mock.method(globalThis, "fetch", async (target, request) => {
		assert.equal(target.href, `${render}/v1/gmail/callback?code=synthetic&state=example`);
		assert.equal(request.redirect, "manual");
		assert.equal(request.headers.get("X-CRM-Edge-Token"), token);
		assert.equal(request.headers.get("Cookie"), "JSESSIONID=synthetic");
		assert.equal(request.headers.has("Forwarded"), false);
		return new Response(null, {
			status: 303,
			headers: [
				["Location", "/?gmail=connected"],
				["Set-Cookie", "JSESSIONID=synthetic; Path=/; Secure; HttpOnly; SameSite=Lax"],
			],
		});
	});
	const response = await worker.fetch(new Request(`${host}/v1/gmail/callback?code=synthetic&state=example`, {
		headers: { Cookie: "JSESSIONID=synthetic", Forwarded: "host=spoof.example", "X-CRM-Edge-Token": "spoof" },
	}), env);
	assert.equal(response.status, 303);
	assert.equal(response.headers.get("Location"), "/?gmail=connected");
	assert.match(response.headers.get("Set-Cookie"), /Secure; HttpOnly/);
	assert.equal(response.headers.get("Cache-Control"), "private, no-store");
});

test("fails closed when staging configuration is missing or points outside Render", async () => {
	const req = new Request(`${host}/v1/session`);
	assert.equal((await worker.fetch(req, { ...env, CRM_EDGE_TOKEN: "" })).status, 503);
	assert.equal((await worker.fetch(req, { ...env, CRM_RENDER_ORIGIN: "https://crm.onrender.com.example" })).status, 503);
	assert.equal(await (await worker.fetch(new Request(`${host}/assets/site.js`), env)).text(), "static");
});

test("returns an uncached 502 when Render is unreachable", async (t) => {
	t.mock.method(globalThis, "fetch", async () => { throw new Error("unreachable"); });
	const response = await worker.fetch(new Request(`${host}/v1/session`), env);
	assert.equal(response.status, 502);
	assert.equal(response.headers.get("Cache-Control"), "no-store");
});

test("forwards the Gmail connect POST and its CSRF token without rewriting the body", async (t) => {
	const payload = '{"draft":"Synthetic staging message"}';
	t.mock.method(globalThis, "fetch", async (target, request) => {
		assert.equal(target.pathname, "/v1/workspaces/synthetic/gmail/connect");
		assert.equal(request.method, "POST");
		assert.equal(request.headers.get("X-CSRF-TOKEN"), "synthetic-csrf");
		assert.equal(await new Response(request.body).text(), payload);
		return Response.json({ status: "ok" });
	});
	const response = await worker.fetch(new Request(`${host}/v1/workspaces/synthetic/gmail/connect`, {
		method: "POST",
		headers: { "X-CSRF-TOKEN": "synthetic-csrf", "Content-Type": "application/json" },
		body: payload,
	}), env);
	assert.equal(response.status, 200);
});
