import { AxeBuilder } from "@axe-core/playwright";
import { expect, type Page, test } from "@playwright/test";

const click = (page: Page, name: string) =>
	page.getByRole("button", { name, exact: true }).click();

test("an imported lead is qualified, converted, moved, followed up and completed", async ({
	page,
}) => {
	const password = process.env.DEMO_PASSWORD;
	if (!password)
		throw new Error("DEMO_PASSWORD is required for local Keycloak");
	test.setTimeout(120000);
	// Audit settled colors without sampling opacity mid-transition.
	await page.emulateMedia({ reducedMotion: "reduce" });
	const accessible = async () =>
		expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
	await page.goto("/");
	await page.getByRole("link", { name: "Sign in" }).click();
	await page.locator('input[name="username"]').fill("alice@example.test");
	await page.locator('input[name="password"]').fill(password);
	await page.locator('input[name="password"]').press("Enter");
	await click(page, "New workspace");
	const workspace = `Journey studio ${crypto.randomUUID().slice(0, 8)}`;
	await page.getByLabel("Workspace name").fill(workspace);
	await page
		.getByRole("dialog")
		.getByRole("button", { name: "Create workspace" })
		.click();
	await expect(page.getByRole("heading", { name: workspace })).toBeVisible();

	// Import, with one row to fix and one repeated person.
	await click(page, "Leads");
	await click(page, "Import CSV");
	await page.getByLabel(/CSV file/).setInputFiles({
		name: "expo.csv",
		mimeType: "text/csv",
		buffer: Buffer.from(
			"Name,Company,Email\nMira Shah,Harbour Studio,mira@example.test\nBroken,Studio,not-an-email\nMira Again,Harbour Studio,MIRA@example.test\n",
		),
	});
	await expect(page.getByLabel("Email column")).toHaveValue("2");
	await page.getByLabel("Lead source for all rows").selectOption("EVENT");
	await page.getByLabel("Where this list came from").fill("Synthetic expo");
	await accessible();
	await click(page, "Check file");
	await expect(page.getByText(/Nothing imported yet/).last()).toBeVisible();
	await page.getByText("Rows that need fixing").click();
	await expect(page.getByText(/Row 2 · Enter a valid email/)).toBeVisible();
	await expect(page.getByText("No leads on this page.")).toBeVisible();
	await click(page, "Start import");
	await expect(page.getByText(/Finished · 1 of 3 imported/)).toBeVisible({
		timeout: 20000,
	});
	await click(page, "Close import");
	const card = page
		.getByRole("list", { name: "Lead records" })
		.locator(":scope > li");
	await expect(card).toHaveCount(1);
	await expect(card.getByText("Mira Shah", { exact: true })).toBeVisible();

	// Log a call, then qualify and convert.
	await card.getByText("Activity and tasks").click();
	await click(page, "Log activity");
	await page.getByLabel("Activity type").selectOption("CALL");
	await page.getByLabel("Summary").fill("Intro call");
	await page.getByLabel("Notes").fill("Wants online booking");
	await click(page, "Save activity");
	await expect(page.getByText("Call · Intro call")).toBeVisible();
	await accessible();
	await click(page, "Qualification and conversion");
	await click(page, "Qualify lead");
	const convert = page.getByRole("form", { name: "Convert qualified lead" });
	await convert.getByLabel("Deal title").fill("Harbour booking site");
	await convert
		.getByRole("combobox", { name: "Pipeline", exact: true })
		.selectOption({ label: "Agency" });
	await convert.getByRole("button", { name: "Convert lead" }).click();
	await expect(
		page.getByRole("region", { name: "Conversion results" }).locator("dd"),
	).toHaveCount(3);

	// The deal shows the lead's history, moves a stage and gets a follow-up that is already due.
	await click(page, "Deals");
	const openDeal = () => click(page, "Open deal Harbour booking site");
	await openDeal();
	await page
		.getByLabel("Move to stage")
		.selectOption({ label: "Contacted · OPEN" });
	await click(page, "Move deal");
	await expect(page.getByText("Deal moved.")).toBeVisible();
	await openDeal();
	await expect(page.getByRole("list", { name: "Stage history" })).toContainText(
		"Contacted",
	);
	await page.getByText("Activity and tasks").click();
	await expect(page.getByText("Call · Intro call")).toBeVisible();
	await click(page, "Add task");
	await page.getByLabel("Task", { exact: true }).fill("Send booking outline");
	await page.getByLabel("Due date").fill("2026-01-05");
	await page.getByLabel("Priority").selectOption("HIGH");
	await click(page, "Save task");
	await expect(page.getByText("Send booking outline")).toBeVisible();

	await page.setViewportSize({ width: 390, height: 844 });
	await page
		.getByRole("button", { name: "Tasks", exact: true })
		.first()
		.click();
	await expect(page.getByText(/1 overdue/)).toBeVisible();
	await expect(page.getByText("Overdue", { exact: true })).toBeVisible();
	await expect(page.getByText("Deal · Harbour booking site")).toBeVisible();
	await accessible();
	expect(
		await page.evaluate(
			() => document.documentElement.scrollWidth <= window.innerWidth,
		),
	).toBe(true);
	await click(page, "Complete Send booking outline");
	await expect(page.getByText("No tasks match these filters.")).toBeVisible();
	await page.getByLabel("Status").selectOption("DONE");
	await expect(page.getByText("Send booking outline")).toBeVisible();

	// Search finds the converted contact, and the audit log shows the work without its contents.
	await page.setViewportSize({ width: 1280, height: 800 });
	await click(page, "Search records");
	const dialog = page.getByRole("dialog", { name: "Record search" });
	await dialog.getByRole("searchbox").fill("mira");
	await dialog
		.getByRole("region", { name: "Contact results" })
		.getByRole("button", { name: "Mira Shah" })
		.click();
	await expect(dialog.getByText("Call · Intro call")).toBeVisible();
	await accessible();
	await click(page, "Close record search");
	await click(page, "Settings");
	await page.getByText("Audit log").click();
	const events = page.getByRole("list", { name: "Audit events" });
	await expect(events.getByText(/task completed/)).toBeVisible();
	await expect(events.getByText(/lead converted/)).toBeVisible();
	await expect(events.getByText(/Mira|booking outline/)).toHaveCount(0);

	await click(page, "Contacts");
	const download = page.waitForEvent("download");
	await click(page, "Export CSV");
	expect((await download).suggestedFilename()).toBe("athenz-contacts.csv");
	await page.getByText("Review duplicates").click();
	await expect(page.getByText("No visible matches.")).toBeVisible();
});
