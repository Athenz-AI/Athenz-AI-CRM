import { AxeBuilder } from "@axe-core/playwright";
import { expect, test } from "@playwright/test";

test("an opt-out covers later records with the same address until an owner lifts it", async ({
	page,
}) => {
	const password = process.env.DEMO_PASSWORD;
	if (!password)
		throw new Error("DEMO_PASSWORD is required for local Keycloak");
	await page.setViewportSize({ width: 390, height: 844 });
	await page.goto("/");
	await page.getByRole("link", { name: "Sign in" }).click();
	await page.locator('input[name="username"]').fill("alice@example.test");
	await page.locator('input[name="password"]').fill(password);
	await page.locator('input[name="password"]').press("Enter");
	const click = (name: string) =>
		page.getByRole("button", { name, exact: true }).click();
	await click("New workspace");
	const workspace = `Opt-out studio ${crypto.randomUUID().slice(0, 8)}`;
	await page.getByLabel("Workspace name").fill(workspace);
	await page
		.getByRole("dialog")
		.getByRole("button", { name: "Create workspace" })
		.click();
	await expect(page.getByRole("heading", { name: workspace })).toBeVisible();
	await click("Leads");

	const leads = page.getByRole("list", { name: "Lead records" });
	const card = (name: string) =>
		leads
			.locator(":scope > li")
			.filter({ has: page.getByText(name, { exact: true }) });
	async function add(name: string, email: string) {
		await click("New lead");
		await page.getByLabel("Lead name").fill(name);
		await page.getByLabel("Lead email").fill(email);
		await page.getByLabel("Source", { exact: true }).selectOption("WEBSITE");
		await page.getByLabel("Channel", { exact: true }).selectOption("EMAIL");
		await page.getByLabel("Permission basis").selectOption("CONSENT_RECORDED");
		await page.getByLabel("Source details").fill("Synthetic website request");
		await click("Save lead");
		await expect(card(name)).toBeVisible();
	}

	await add("Rowan", "rowan@example.test");
	await click("Record opt-out for Rowan");
	const form = page.getByRole("form", { name: "Record opt-out for Rowan" });
	await form.getByLabel("How they told us").selectOption("PHONE");
	await form.getByLabel("What they asked for").fill("No more messages");
	expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
	expect(
		await page.evaluate(
			() => document.documentElement.scrollWidth <= window.innerWidth,
		),
	).toBe(true);
	await form.getByRole("button", { name: "Save opt-out" }).click();
	await expect(page.getByText(/Opt-out saved/)).toBeVisible();
	await expect(card("Rowan").getByText("Opted out")).toBeVisible();

	await add("Robin", "ROWAN@example.test");
	await expect(card("Robin").getByText("Opted out")).toBeVisible();

	await click("Change permission for Rowan");
	const permission = page.getByRole("form", {
		name: "Change permission for Rowan",
	});
	await expect(permission.getByText(/does not lift/)).toBeVisible();
	await permission
		.getByLabel("New permission basis")
		.selectOption("OTHER_BASIS_RECORDED");
	await permission.getByLabel("Evidence").fill("Contract dated 1 March");
	await permission.getByRole("button", { name: "Save permission" }).click();
	await expect(card("Rowan").getByText("Opted out")).toBeVisible();

	await click("Review opt-out for Rowan");
	const restore = page.getByRole("form", { name: "Opt-out for Rowan" });
	await expect(restore.getByText(/No more messages/)).toBeVisible();
	await restore
		.getByLabel("Why the opt-out is being lifted")
		.fill("Client asked for a quote");
	await restore.getByLabel("New consent evidence").fill("Signed form, 2 March");
	expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
	await restore.getByRole("button", { name: "Lift opt-out" }).click();
	await expect(page.getByText(/Opt-out lifted/)).toBeVisible();
	await expect(leads.getByText("Opted out")).toHaveCount(0);
});
