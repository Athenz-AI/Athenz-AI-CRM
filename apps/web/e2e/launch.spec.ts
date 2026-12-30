import { AxeBuilder } from "@axe-core/playwright";
import { expect, type Page, test } from "@playwright/test";

async function open(page: Page, name: string) {
	const password = process.env.DEMO_PASSWORD;
	if (!password)
		throw new Error("DEMO_PASSWORD is required for local Keycloak");
	await page.goto("/");
	await page.getByRole("link", { name: "Sign in" }).click();
	await page.locator('input[name="username"]').fill("alice@example.test");
	await page.locator('input[name="password"]').fill(password);
	await page.locator('input[name="password"]').press("Enter");
	await click(page, "New workspace");
	await page.getByLabel("Workspace name").fill(name);
	await page
		.getByRole("dialog")
		.getByRole("button", { name: "Create workspace" })
		.click();
	await expect(page.getByRole("heading", { name })).toBeVisible();
}
const click = (page: Page, name: string) =>
	page.getByRole("button", { name, exact: true }).click();
async function addLead(page: Page, name: string, email: string) {
	await click(page, "Leads");
	await click(page, "New lead");
	await page.getByLabel("Lead name").fill(name);
	await page.getByLabel("Lead email").fill(email);
	await page.getByLabel("Source", { exact: true }).selectOption("EVENT");
	await page.getByLabel("Channel", { exact: true }).selectOption("OTHER");
	await page.getByLabel("Source details").fill("Synthetic event");
	await click(page, "Save lead");
	await expect(page.getByText(name, { exact: true }).first()).toBeVisible();
}

test("an owner is guided at first, then exports, sets retention, erases and closes", async ({
	page,
}) => {
	const name = `Launch studio ${crypto.randomUUID().slice(0, 8)}`;
	await open(page, name);
	await click(page, "Home");
	const guide = page.getByRole("region", { name: "Getting started" });
	await guide.getByRole("button", { name: "Add your first leads" }).click();
	await addLead(page, "Noor Khan", "noor@example.test");
	await click(page, "Home");
	await expect(guide.getByText("Done")).toBeVisible();
	await expect(
		page.getByRole("region", { name: "Lead sources" }).getByRole("row", {
			name: "Event 1 0",
		}),
	).toBeVisible();

	await click(page, "Leads");
	await click(page, "Erase person Noor Khan");
	const erase = page.getByRole("form", { name: "Erase Noor Khan" });
	await erase.getByLabel("Type ERASE to confirm").fill("erase");
	await erase.getByRole("button", { name: "Erase permanently" }).click();
	await expect(page.getByText("Noor Khan", { exact: true })).toBeVisible();
	await erase.getByLabel("Type ERASE to confirm").fill("ERASE");
	await erase.getByRole("button", { name: "Erase permanently" }).click();
	await expect(page.getByText("Person erased.")).toBeVisible();
	await page.getByLabel("Record state").selectOption("ARCHIVED");
	await expect(page.getByText("Erased person", { exact: true })).toBeVisible();
	await expect(page.getByText(/noor/i)).toHaveCount(0);

	await click(page, "Settings");
	await page.getByText("Data and privacy", { exact: true }).click();
	await expect(page.getByText("1 of 50,000")).toBeVisible();
	const download = page.waitForEvent("download");
	await click(page, "Download all data");
	expect((await download).suggestedFilename()).toBe("athenz-workspace.zip");
	await page
		.getByLabel("Erase archived people automatically")
		.selectOption("24");
	await click(page, "Save retention");
	await expect(
		page.getByRole("button", { name: "Save retention" }),
	).toBeDisabled();
	await expect(
		page.getByLabel("Erase archived people automatically"),
	).toHaveValue("24");
	await click(page, "Close workspace");
	await page.getByLabel("Type the workspace name to confirm").fill(name);
	await click(page, "Close in 30 days");
	await expect(page.getByText(/This workspace closes on/)).toBeVisible();
	await click(page, "Keep this workspace");
	await expect(page.getByText(/This workspace closes on/)).toHaveCount(0);
});

test("every screen meets automated WCAG 2.1 AA checks and reflows at 320 pixels", async ({
	page,
}) => {
	test.setTimeout(120000);
	await open(page, `Access studio ${crypto.randomUUID().slice(0, 8)}`);
	await addLead(page, "Noor Khan", "noor@example.test");
	for (const width of [1280, 320]) {
		await page.setViewportSize({ width, height: 800 });
		for (const view of [
			"Home",
			"Tasks",
			"Leads",
			"Accounts",
			"Contacts",
			"Deals",
			"Pipelines",
			"Agents",
			"Settings",
		]) {
			await page
				.getByRole("group", { name: "Workspace sections" })
				.getByRole("button", { name: view, exact: true })
				.click();
			await expect(page.getByText(/^Loading/)).toHaveCount(0);
			if (view === "Leads") await page.getByText("Activity and tasks").click();
			if (view === "Settings") {
				await page.getByText("Data and privacy", { exact: true }).click();
				await page.getByText("Audit log", { exact: true }).click();
				await expect(
					page.getByRole("list", { name: "Audit events" }).first(),
				).toBeVisible();
			}
			// Measure settled colours, not a transition.
			await page.evaluate(() =>
				Promise.all(
					document
						.getAnimations()
						.filter((a) => a.effect?.getTiming().iterations !== Infinity)
						.map((a) => a.finished.catch(() => undefined)),
				),
			);
			const { violations } = await new AxeBuilder({ page })
				.withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
				.analyze();
			expect(
				violations.map((v) => [
					view,
					width,
					v.id,
					v.nodes.map((node) => node.target.join(" ")),
				]),
			).toEqual([]);
			expect(
				await page.evaluate(
					() => document.documentElement.scrollWidth - window.innerWidth,
				),
				`${view} scrolls sideways at ${width}px`,
			).toBeLessThanOrEqual(0);
		}
	}
});

test("a task can be found, added and completed with the keyboard alone", async ({
	page,
}) => {
	await open(page, `Keyboard studio ${crypto.randomUUID().slice(0, 8)}`);
	const focused = () =>
		page.evaluate(() => {
			const node = document.activeElement as HTMLElement;
			const style = getComputedStyle(node);
			return {
				name:
					node.getAttribute("aria-label") ??
					(node as HTMLInputElement).labels?.[0]?.textContent ??
					node.textContent,
				outlined:
					style.outlineStyle !== "none" &&
					Number.parseFloat(style.outlineWidth) > 0,
				visible: node.getBoundingClientRect().width > 0,
			};
		});
	// Move with Tab only, the way a keyboard user would, and require a visible focus ring at every stop.
	async function reach(name: string) {
		for (let step = 0; step < 80; step++) {
			await page.keyboard.press("Tab");
			const current = await focused();
			if (current.name?.trim().startsWith(name)) {
				expect(current).toMatchObject({ outlined: true, visible: true });
				return;
			}
		}
		throw new Error(`Tab never reached ${name}`);
	}
	await page.evaluate(() => (document.activeElement as HTMLElement).blur());
	await reach("Tasks");
	await page.keyboard.press("Enter");
	await expect(page.getByRole("heading", { name: "Tasks" })).toBeVisible();
	await reach("Add task");
	await page.keyboard.press("Enter");
	// The new form receives focus, so typing starts at once.
	await expect(page.getByLabel("Task", { exact: true })).toBeFocused();
	await page.keyboard.type("Call the venue");
	await reach("Save task");
	await page.keyboard.press("Enter");
	await expect(page.getByText("Call the venue", { exact: true })).toBeVisible();
	await reach("Complete Call the venue");
	await page.keyboard.press("Enter");
	await expect(page.getByText("No tasks match these filters.")).toBeVisible();
	await expect(page.getByRole("button", { name: "Add task" })).toBeFocused();

	await reach("Search records");
	await page.keyboard.press("Enter");
	const dialog = page.getByRole("dialog", { name: "Record search" });
	await expect(dialog).toBeVisible();
	await page.keyboard.press("Escape");
	await expect(dialog).toBeHidden();
	expect((await focused()).name).toContain("Search records");
});
