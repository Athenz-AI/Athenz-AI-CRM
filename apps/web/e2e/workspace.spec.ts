import { AxeBuilder } from "@axe-core/playwright";
import { expect, type Page, test } from "@playwright/test";

async function login(page: Page, email: string) {
	const password = process.env.DEMO_PASSWORD;
	if (!password)
		throw new Error("DEMO_PASSWORD is required for local Keycloak");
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
		await page.getByRole("button", { name }).click();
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
