// Checks a deployed CRM from outside with two synthetic accounts. It creates one workspace and one lead per run.
// STAGING_URL, STAGING_ISSUER, and for OWNER and MEMBER: _EMAIL, _PASSWORD and _TOTP (the authenticator key, base32).
// The owner must be an approved workspace creator and the member must not be.
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { createHmac } from "node:crypto";
import { createRequire } from "node:module";

const { chromium } = createRequire(new URL("../apps/web/package.json", import.meta.url))("playwright");
const need = (name) => {
	const value = process.env[name];
	if (!value) throw new Error(`Missing ${name}`);
	return value;
};
const origin = new URL(need("STAGING_URL")).origin;
const issuer = need("STAGING_ISSUER");
assert(origin.startsWith("https://"), "Staging must use HTTPS");
const rehearsal = process.env.STAGING_REHEARSAL === "yes" && new URL(origin).hostname.endsWith(".test");
const browser = await chromium.launch(rehearsal ? { args: ["--host-resolver-rules=MAP *.test 127.0.0.1"] } : {});
const options = { baseURL: origin, ignoreHTTPSErrors: rehearsal };
const step = (name) => console.log(`ok ${name}`);

function totp(key, now = Date.now()) {
	const bits = [...key.replace(/[\s=]/g, "").toUpperCase()]
		.map((c) => "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c).toString(2).padStart(5, "0")).join("");
	const secret = Buffer.from(bits.match(/.{8}/g).map((b) => Number.parseInt(b, 2)));
	const counter = Buffer.alloc(8);
	counter.writeBigUInt64BE(BigInt(Math.floor(now / 30000)));
	const hash = createHmac("sha1", secret).update(counter).digest();
	const at = hash[19] & 15;
	return String((hash.readUInt32BE(at) & 0x7fffffff) % 1e6).padStart(6, "0");
}

async function signIn(who) {
	const context = await browser.newContext(options);
	const page = await context.newPage();
	await page.goto("/");
	await page.getByRole("link", { name: "Sign in" }).click();
	await page.waitForURL((url) => url.href.startsWith(issuer));
	await page.locator('input[name="username"]').fill(need(`${who}_EMAIL`));
	await page.locator('input[name="password"]').fill(need(`${who}_PASSWORD`));
	await page.locator('input[name="password"]').press("Enter");
	await page.locator('input[name="otp"]').waitFor({ timeout: 15000 });
	assert(page.url().startsWith(issuer), "The password alone opened the CRM");
	await page.locator('input[name="otp"]').fill(totp(need(`${who}_TOTP`)));
	await page.locator('input[name="otp"]').press("Enter");
	await page.waitForURL(`${origin}/`, { timeout: 15000 });
	const session = await (await context.request.get("/v1/session")).json();
	assert.equal(session.email, need(`${who}_EMAIL`).toLowerCase());
	const send = (method, path, data) => context.request.fetch(path, {
		method, data, headers: { "X-CSRF-TOKEN": session.csrf, "Idempotency-Key": crypto.randomUUID() },
	});
	return { context, page, session, send, get: (path) => context.request.get(path) };
}

try {
	const visitor = await browser.newContext(options);
	const shell = await visitor.request.get("/");
	assert.equal(shell.status(), 200);
	assert.match(shell.headers()["strict-transport-security"] ?? "", /max-age=\d{7,}/);
	assert.match(shell.headers()["content-security-policy"], /frame-ancestors 'none'/);
	assert.equal((await visitor.request.get("/v1/session")).status(), 401);
	for (const path of ["/actuator/health", "/actuator/prometheus", "/actuator/env"])
		assert.equal((await visitor.request.get(path)).status(), 404, `${path} is reachable`);
	step("signed-out visitors see only the shell");
	const start = await visitor.request.get("/oauth2/authorization/keycloak", { maxRedirects: 0 });
	const target = new URL(start.headers().location);
	assert(target.href.startsWith(`${issuer}/`));
	assert.equal(target.searchParams.get("redirect_uri"), `${origin}/login/oauth2/code/keycloak`);
	assert.match(start.headers()["set-cookie"], /; Secure; HttpOnly; SameSite=Lax/i);
	target.searchParams.set("redirect_uri", `${origin}/elsewhere`);
	assert.equal((await visitor.request.get(target.href)).status(), 400, "Keycloak accepts another redirect address");
	step("sign-in uses the exact redirect address and a protected cookie");

	const owner = await signIn("OWNER");
	const member = await signIn("MEMBER");
	step("both accounts sign in with a one-time code");
	assert.deepEqual(owner.session.features, { ai: false, voice: false, gmail: false });
	assert.equal(owner.session.canCreateWorkspaces, true);
	assert.equal(member.session.canCreateWorkspaces, false);
	assert.equal((await member.send("POST", "/v1/workspaces", { name: "Not allowed" })).status(), 403);
	const created = await owner.send("POST", "/v1/workspaces", { name: `Smoke ${new Date().toISOString().slice(0, 16)}` });
	assert.equal(created.status(), 200);
	const root = `/v1/workspaces/${(await created.json()).id}`;
	step("only an approved account creates a workspace");
	const lead = { name: "Smoke check", source: "OTHER", channel: "OTHER", provenance: "Synthetic staging check", permissionBasis: "UNKNOWN" };
	const made = await owner.send("POST", `${root}/leads`, lead);
	assert.equal(made.status(), 201);
	const record = (await made.json()).id;
	for (const path of [`${root}/leads`, `${root}/leads/${record}`, `${root}/members`])
		assert.equal((await member.get(path)).status(), 404, "Another account can see this workspace");
	step("a workspace is invisible to other accounts");
	const invited = await owner.send("POST", `${root}/members`, { email: need("MEMBER_EMAIL"), role: "REP" });
	assert.equal(invited.status(), 200);
	const joined = await member.send("POST", `${root}/accept`, {});
	assert.equal(joined.status(), 200);
	const membership = (await joined.json()).id;
	assert.equal((await member.get(`${root}/members`)).status(), 403);
	assert.equal((await member.get(`${root}/leads/${record}`)).status(), 404, "A representative sees the owner's lead");
	assert.equal((await member.send("POST", `${root}/leads`, lead)).status(), 201);
	step("a representative is limited to their own records");
	for (const token of [undefined, "forged"]) {
		const headers = { "Idempotency-Key": crypto.randomUUID(), ...(token && { "X-CSRF-TOKEN": token }) };
		assert.equal((await owner.context.request.post(`${root}/leads`, { data: lead, headers })).status(), 403);
	}
	step("changes without a valid CSRF token are refused");
	const agent = await owner.send("POST", `${root}/agents/${record}`, { mode: "ENQUIRY", version: 1, delayMinutes: 0 });
	assert.equal(agent.status(), 503);
	step("AI drafting is refused while it is off");
	assert.equal((await owner.send("DELETE", `${root}/members/${membership}`)).status(), 204);
	assert.equal((await member.get(`${root}/leads`)).status(), 404);
	step("revoked access stops at once");
	const cookies = await member.context.cookies(origin);
	assert.equal((await member.send("POST", "/logout")).status(), 204);
	assert.equal((await member.get("/v1/session")).status(), 401);
	const replay = await browser.newContext(options);
	await replay.addCookies(cookies);
	assert.equal((await replay.request.get("/v1/session")).status(), 401, "A signed-out cookie still works");
	await replay.addCookies(cookies.map((cookie) => ({ ...cookie, value: "0".repeat(32) })));
	assert.equal((await replay.request.get("/v1/session")).status(), 401);
	step("signed-out and forged sessions are refused");
	if (process.env.CHECK_IDLE_EXPIRY === "yes") {
		await owner.page.close();
		await new Promise((resolve) => setTimeout(resolve, 16.5 * 60000));
		assert.equal((await owner.get("/v1/session")).status(), 401);
		step("an idle session expires");
	} else console.log("skipped: 15-minute idle expiry. Set CHECK_IDLE_EXPIRY=yes to wait for it");
	if (rehearsal && process.env.DRILL) {
		const drill = (action) => execFileSync("bash", [process.env.DRILL, action], { stdio: "inherit" });
		drill("identity-down");
		assert.equal((await owner.get(`${root}/leads`)).status(), 200);
		assert.equal((await owner.send("POST", `${root}/leads`, lead)).status(), 201);
		step("signed-in people keep working while Keycloak is down");
		drill("identity-up");
		drill("database-down");
		const failed = await owner.get(`${root}/leads`);
		assert(failed.status() >= 500);
		assert.doesNotMatch(await failed.text(), /sql|jdbc|postgres|exception/i, "An error reveals internals");
		step("a database outage gives a plain error");
		drill("database-up");
		assert.equal((await owner.get(`${root}/leads`)).status(), 200);
		step("the CRM recovers without a restart when the database returns");
		drill("restart");
		assert.equal((await owner.get("/v1/session")).status(), 401);
		step("a restart signs everyone out");
	}
	console.log("STAGING_SMOKE_PASSED");
} finally {
	await browser.close();
}
