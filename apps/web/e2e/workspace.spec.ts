import { AxeBuilder } from "@axe-core/playwright";
import { expect, type Page, test } from "@playwright/test";

async function login(page: Page, email: string) {
	const password = process.env.DEMO_PASSWORD;
	if (!password)
		throw new Error("DEMO_PASSWORD is required for local Keycloak");
	expect((await page.request.get("/v1/session")).status()).toBe(401);
	await page.goto("/");
	const signIn = page.getByRole("link", { name: "Sign in" });
	await expect(signIn).toBeVisible();
	expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
	await signIn.focus();
	await page.keyboard.press("Enter");
	await page.locator('input[name="username"]').fill(email);
	await page.locator('input[name="password"]').fill(password);
	await page.locator('input[name="password"]').press("Enter");
	await expect(
		page.getByRole("navigation", { name: "Workspaces" }),
	).toBeVisible();
	expect((await page.request.get("/v1/session")).status()).toBe(200);
}
test("separate OIDC sessions create, invite, join and revoke", async ({
	page,
	browser,
	baseURL,
}) => {
	const context = await browser.newContext({
		baseURL,
		viewport: { width: 390, height: 844 },
	});
	const invitee = await context.newPage();
	try {
		const email = "bob@example.test";
		const name = `Studio ${crypto.randomUUID().slice(0, 8)}`;
		await login(page, "alice@example.test");
		const noCsrf = await page.request.post("/v1/workspaces", {
			data: { name },
			headers: { "Idempotency-Key": crypto.randomUUID() },
		});
		expect(noCsrf.status()).toBe(403);
		expect(await noCsrf.json()).toMatchObject({
			code: "FORBIDDEN",
			request_id: expect.any(String),
		});
		await page.getByRole("button", { name: "New workspace" }).click();
		await page.getByLabel("Workspace name").fill(name);
		await page
			.getByRole("dialog")
			.getByRole("button", { name: "Create workspace" })
			.click();
		await expect(page.getByRole("heading", { name })).toBeVisible();
		const id = await page.locator("code").innerText();
		await page.getByLabel("Email address").fill(email);
		await page.getByRole("button", { name: "Invite member" }).click();
		await expect(page.getByText("Invited", { exact: true })).toBeVisible();
		await page.screenshot({ path: "reports/team.png", fullPage: true });
		expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
		await login(invitee, email);
		await expect(invitee.getByRole("button", { name })).toHaveCount(0);
		await invitee.getByRole("button", { name: "Join workspace" }).click();
		await invitee.getByLabel("Workspace ID", { exact: true }).fill(id);
		await invitee
			.getByRole("dialog")
			.getByRole("button", { name: "Join workspace" })
			.click();
		await expect(invitee.getByRole("heading", { name })).toBeVisible();
		await expect(
			invitee.getByRole("button", { name: "Invite member" }),
		).toHaveCount(0);
		await invitee.screenshot({ path: "reports/mobile.png", fullPage: true });
		expect(
			await invitee.evaluate(
				() => document.documentElement.scrollWidth <= innerWidth,
			),
		).toBe(true);
		const path = `/v1/workspaces/${id}/members`;
		expect((await invitee.request.get(path)).status()).toBe(403);
		expect((await invitee.request.get(`${path}?q=bob`)).status()).toBe(403);
		await page.reload();
		// Reload resets the cursor. A shared development database may span many pages.
		const navigation = page.getByRole("navigation", { name: "Workspaces" });
		const workspace = navigation.getByRole("button", { name, exact: true });
		const next = navigation.getByRole("button", { name: "Next workspaces" });
		await page.getByRole("complementary").hover();
		while (!(await workspace.count()) && (await next.count())) {
			const response = page.waitForResponse((res) =>
				res.url().includes("/v1/session?after="),
			);
			await next.click();
			expect((await response).ok()).toBe(true);
			await expect(navigation).toBeVisible();
			await page.getByRole("complementary").hover();
		}
		await workspace.click();
		const revoke = page.getByRole("button", {
			name: `Revoke access for ${email}`,
		});
		await expect(revoke.locator("..").getByText("Active")).toBeVisible();
		page.once("dialog", (dialog) => dialog.accept());
		await revoke.click();
		await expect(revoke).toHaveCount(0);
		await invitee.reload();
		await expect(invitee.getByRole("navigation")).toBeVisible();
		await expect(invitee.getByRole("button", { name })).toHaveCount(0);
		expect((await invitee.request.get(path)).status()).toBe(404);
		expect((await invitee.request.get(`${path}?q=bob`)).status()).toBe(404);
		await invitee.getByRole("button", { name: "Sign out of CRM" }).click();
		await expect(invitee.getByRole("link", { name: "Sign in" })).toBeVisible();
		expect((await invitee.request.get("/v1/session")).status()).toBe(401);
	} finally {
		await context.close();
	}
});

test("manual lead intake keeps provenance and flags duplicates without merging", async ({
	page,
	browser,
	baseURL,
}) => {
	await login(page, "alice@example.test");
	await page.getByRole("button", { name: "New workspace" }).click();
	const workspace = `Lead studio ${crypto.randomUUID().slice(0, 8)}`;
	await page.getByLabel("Workspace name").fill(workspace);
	await page
		.getByRole("dialog")
		.getByRole("button", { name: "Create workspace" })
		.click();
	await expect(page.getByRole("heading", { name: workspace })).toBeVisible();
	const tenant = await page.locator("code").innerText();
	await page.getByRole("button", { name: "Leads", exact: true }).click();
	await expect(page.getByText("No leads on this page.")).toBeVisible();
	const email = "Lead@Example.TEST";
	for (const name of ["Jamie Example", "Jamie Duplicate"]) {
		await page.getByRole("button", { name: "New lead" }).click();
		await page.getByLabel("Lead name").fill(name);
		await page.getByLabel("Lead email").fill(email);
		await page.getByLabel("Source", { exact: true }).selectOption("REFERRAL");
		await page.getByLabel("Channel", { exact: true }).selectOption("EMAIL");
		await page.getByLabel("Permission basis").selectOption("DO_NOT_CONTACT");
		await page
			.getByLabel("Source details")
			.fill("Introduced at a synthetic event");
		await page.getByRole("button", { name: "Save lead" }).click();
		await expect(
			page.getByRole("list", { name: "Lead records" }).getByText(name),
		).toBeVisible();
	}
	await expect(
		page.getByText("Possible duplicate", { exact: true }),
	).toHaveCount(2);
	await expect(page.getByText("Unverified", { exact: true })).toHaveCount(2);
	await expect(page.getByText("Do not contact", { exact: true })).toHaveCount(
		2,
	);
	await page
		.getByRole("button", { name: "Review duplicates for Jamie Duplicate" })
		.click();
	await expect(
		page.getByRole("list", { name: "Possible matches" }),
	).toContainText("Jamie Example");
	await expect(
		page.getByRole("list", { name: "Possible matches" }),
	).toContainText("Matching email");
	await page.getByText("Source details", { exact: true }).first().click();
	await expect(
		page.getByText("Introduced at a synthetic event").first(),
	).toBeVisible();
	const violations = (await new AxeBuilder({ page }).analyze()).violations;
	expect(violations).toEqual([]);
	await page
		.getByRole("button", {
			name: "Keep this lead; keep Jamie Example as the survivor",
		})
		.click();
	await expect(
		page.getByText("Confirm lead merge", { exact: true }),
	).toBeVisible();
	await page.getByRole("button", { name: "Cancel merge" }).click();
	await expect(
		page
			.getByRole("list", { name: "Lead records" })
			.getByText("Jamie Duplicate", { exact: true }),
	).toBeVisible();
	await page
		.getByRole("button", {
			name: "Keep this lead; keep Jamie Example as the survivor",
		})
		.click();
	await page
		.getByRole("button", { name: "Confirm merge", exact: true })
		.click();
	await expect(
		page.getByText("Lead merged. The selected survivor is active."),
	).toBeVisible();
	const active = page.getByRole("list", { name: "Lead records" });
	await expect(
		active.getByText("Jamie Duplicate", { exact: true }),
	).toHaveCount(0);
	await expect(
		active.getByText("Jamie Example", { exact: true }),
	).toBeVisible();
	const otherContext = await browser.newContext({ baseURL });
	try {
		const other = await otherContext.newPage();
		await login(other, "bob@example.test");
		expect(
			(await other.request.get(`/v1/workspaces/${tenant}/leads`)).status(),
		).toBe(404);
	} finally {
		await otherContext.close();
	}
});

test("workspace admin manages a sales team and grants, revokes and transfers account access", async ({
	page,
	browser,
	baseURL,
}) => {
	const context = await browser.newContext({
		baseURL,
		viewport: { width: 390, height: 844 },
	});
	try {
		const rep = await context.newPage();
		const email = "bob@example.test";
		const name = `Access ${crypto.randomUUID().slice(0, 8)}`;
		await login(page, "alice@example.test");
		await page.getByRole("button", { name: "New workspace" }).click();
		await page.getByLabel("Workspace name").fill(name);
		await page
			.getByRole("dialog")
			.getByRole("button", { name: "Create workspace" })
			.click();
		await expect(page.getByRole("heading", { name })).toBeVisible();
		const tenant = await page.locator("code").innerText();
		await page.getByLabel("Email address").fill(email);
		await page.getByRole("button", { name: "Invite member" }).click();
		await expect(page.getByText("Invited", { exact: true })).toBeVisible();
		await login(rep, email);
		await rep.getByRole("button", { name: "Join workspace" }).click();
		await rep.getByLabel("Workspace ID", { exact: true }).fill(tenant);
		await rep
			.getByRole("dialog")
			.getByRole("button", { name: "Join workspace" })
			.click();
		await expect(rep.getByRole("heading", { name })).toBeVisible();
		await expect(rep.getByRole("button", { name: "Manage teams" })).toHaveCount(
			0,
		);
		await page.getByRole("button", { name: "Manage teams" }).click();
		await page.getByRole("button", { name: "New team" }).click();
		await page.getByLabel("Team name").fill("North");
		await page.getByRole("checkbox", { name: /bob@example\.test/ }).check();
		await page.getByRole("button", { name: "Save team" }).click();
		await page.getByRole("button", { name: "Edit team North" }).click();
		await expect(
			page.getByRole("checkbox", { name: /bob@example\.test/ }),
		).toBeChecked();
		await page.getByLabel("Team name").fill("North region");
		await page.getByRole("button", { name: "Save team" }).click();
		await expect(
			page.getByRole("button", { name: "Edit team North region" }),
		).toBeVisible();
		await page.getByRole("button", { name: "Accounts", exact: true }).click();
		await page.getByRole("button", { name: "New account" }).click();
		await page.getByLabel("Account name").fill("North agency");
		await page.getByRole("button", { name: "Save account" }).click();
		const manage = page.getByRole("button", {
			name: "Manage access for North agency",
		});
		const editors = page.getByRole("checkbox", { name: /bob@example\.test/ });
		const save = page.getByRole("button", { name: "Save access" });
		const path = `/v1/workspaces/${tenant}/accounts`;
		await expect(manage).toBeVisible();
		await expect((await rep.request.get(path)).json()).resolves.toEqual([]);
		await manage.click();
		await editors.check();
		await save.click();
		await expect(save).toHaveCount(0);
		await rep.getByRole("button", { name: "Accounts", exact: true }).click();
		await expect(rep.getByText("North agency", { exact: true })).toBeVisible();
		await expect(
			rep.getByRole("button", { name: /Manage access/ }),
		).toHaveCount(0);
		await manage.click();
		await expect(editors).toBeChecked();
		await editors.uncheck();
		await save.click();
		await expect(save).toHaveCount(0);
		await expect((await rep.request.get(path)).json()).resolves.toEqual([]);
		await manage.click();
		await page.getByLabel("Record owner").selectOption({ label: email });
		await save.click();
		await expect(save).toHaveCount(0);
		await expect((await rep.request.get(path)).json()).resolves.toMatchObject([
			{ name: "North agency" },
		]);
	} finally {
		await context.close();
	}
});

test("the sidebar expands on hover without moving the form and stays open only when pinned", async ({
	page,
}) => {
	await login(page, "alice@example.test");
	const rail = page.getByRole("complementary");
	const email = page.getByLabel("Email address");
	await email.fill("draft@example.test");
	await expect(rail).toHaveCSS("width", "74px");
	const start = await email.boundingBox();
	await rail.hover();
	await expect(rail).toHaveCSS("width", "260px");
	await expect(rail.getByText("Workspaces", { exact: true })).toBeVisible();
	expect(await email.boundingBox()).toEqual(start);
	await page.mouse.move(220, 150);
	await expect(rail).toHaveCSS("width", "260px");
	await email.hover();
	await expect(rail).toHaveCSS("width", "74px");
	await expect(rail.getByText("Workspaces", { exact: true })).toBeHidden();
	await rail.hover();
	await page.getByRole("button", { name: "Pin sidebar" }).click();
	await email.hover();
	await expect(rail).toHaveCSS("width", "260px");
	await page.getByRole("button", { name: "Collapse sidebar" }).click();
	await expect(rail).toHaveCSS("width", "74px");
	await expect(email).toHaveValue("draft@example.test");
	await page.reload();
	await page.setViewportSize({ width: 1098, height: 510 });
	await expect(rail).toHaveCSS("width", "74px");
	const glass = rail.locator(".sidebar-glass");
	await expect(glass).toHaveCSS("scrollbar-width", "none");
	await expect(
		rail.getByRole("button", { name: "Sign out of CRM" }),
	).toBeInViewport({ ratio: 1 });
	expect(await glass.evaluate((node) => node.clientWidth)).toBe(64);
});

test("public shell keeps private APIs and server configuration inaccessible", async ({
	request,
}) => {
	const shell = await request.get("/");
	expect(shell.status()).toBe(200);
	const session = await request.get("/v1/session");
	expect(session.status()).toBe(401);
	expect(session.headers()["cache-control"]).toContain("no-store");
	if (process.env.CRM_PACKAGED === "true") {
		expect(session.headers()["x-crm-google-login"]).toBeUndefined();
		const disabled = await request.get(
			"/oauth2/authorization/keycloak?provider=google",
			{ maxRedirects: 0 },
		);
		expect(disabled.status()).toBe(302);
		expect(
			new URL(disabled.headers().location ?? "").searchParams.has(
				"kc_idp_hint",
			),
		).toBe(false);
		expect((await request.get("/application.properties")).ok()).toBe(false);
		expect(shell.headers()["content-security-policy"]).toContain(
			"frame-ancestors 'none'",
		);
		expect(shell.headers()["referrer-policy"]).toBe("no-referrer");
		expect(shell.headers()["cache-control"]).toContain("no-store");
		expect((await request.post("/index.html")).status()).toBe(403);
	}
});

test("mobile workspace switcher keeps the work area clear until opened", async ({
	page,
}) => {
	await page.setViewportSize({ width: 390, height: 844 });
	await login(page, "alice@example.test");
	const toggle = page.getByRole("button", {
		name: "Switch workspace",
		exact: true,
	});
	const list = page.locator("#workspace-list");
	await expect(list).toBeHidden();
	await toggle.click();
	await expect(list).toBeVisible();
	await list.getByRole("button").first().click();
	await expect(list).toBeHidden();
	await expect(toggle).toHaveAttribute("aria-expanded", "false");
	await expect(
		page.getByRole("button", { name: "Deals", exact: true }),
	).toBeInViewport();
});

test("account menu opens, dismisses, navigates and signs out", async ({
	page,
}) => {
	await login(page, "alice@example.test");
	await page.getByRole("button", { name: "Leads", exact: true }).click();
	await page.mouse.move(600, 300);
	const avatar = page.getByRole("button", { name: "Account menu" });
	const panel = page.getByRole("region", { name: "Your account" });
	await avatar.click();
	await expect(panel).toContainText("alice@example.test");
	await page.keyboard.press("Escape");
	await expect(panel).toBeHidden();
	await avatar.press("Enter");
	await panel.getByRole("button", { name: "Workspace settings" }).click();
	await expect(panel).toBeHidden();
	await expect(
		page.getByRole("heading", { name: "Workspace settings" }),
	).toBeVisible();
	await page.setViewportSize({ width: 390, height: 844 });
	await avatar.click();
	await expect(panel).toBeInViewport({ ratio: 1 });
	const triggerBottom = await avatar.evaluate(
		(el) => el.getBoundingClientRect().bottom,
	);
	await expect
		.poll(() => panel.evaluate((el) => el.getBoundingClientRect().top))
		.toBeGreaterThan(triggerBottom);
	await page.mouse.click(8, 500);
	await expect(panel).toBeHidden();
	await avatar.click();
	await panel.getByRole("button", { name: "Sign out", exact: true }).click();
	await expect(
		page.getByRole("link", { name: "Sign in", exact: true }),
	).toBeVisible();
	expect((await page.request.get("/v1/session")).status()).toBe(401);
});
