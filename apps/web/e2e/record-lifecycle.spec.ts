import { AxeBuilder } from "@axe-core/playwright";
import { expect, type Page, test } from "@playwright/test";

async function openWorkspace(page: Page) {
	const password = process.env.DEMO_PASSWORD;
	if (!password)
		throw new Error("DEMO_PASSWORD is required for local Keycloak");
	await page.goto("/");
	await page.getByRole("link", { name: "Sign in" }).click();
	await page.locator('input[name="username"]').fill("alice@example.test");
	await page.locator('input[name="password"]').fill(password);
	await page.locator('input[name="password"]').press("Enter");
	await page.getByRole("button", { name: "New workspace" }).click();
	const workspace = `Lifecycle studio ${crypto.randomUUID().slice(0, 8)}`;
	await page.getByLabel("Workspace name").fill(workspace);
	await page
		.getByRole("dialog")
		.getByRole("button", { name: "Create workspace" })
		.click();
	await expect(page.getByRole("heading", { name: workspace })).toBeVisible();
}
test("account, contact and lead edits and archives are reflected in their scoped lists", async ({
	page,
}) => {
	await page.setViewportSize({ width: 390, height: 844 });
	await openWorkspace(page);

	await page.getByRole("button", { name: "Accounts", exact: true }).click();
	await page.getByRole("button", { name: "New account" }).click();
	await page.getByLabel("Account name").fill("Northstar Digital");
	await page.getByLabel("Company domain").fill("northstar.example.test");
	await page.getByLabel("Industry").fill("Digital services");
	await page.getByLabel("Leave unassigned").check();
	await page.getByRole("button", { name: "Save account" }).click();
	const account = page
		.getByRole("list", { name: "Accounts records" })
		.getByRole("listitem");
	await expect(
		account.getByText("Northstar Digital", { exact: true }),
	).toBeVisible();
	await page.getByLabel("Ownership").selectOption("UNASSIGNED");
	await expect(account.getByText("Unassigned", { exact: true })).toBeVisible();
	await account
		.getByRole("button", { name: "Edit account Northstar Digital" })
		.click();
	await account.getByLabel("Location").fill("Bengaluru");
	await account.getByRole("button", { name: "Save changes" }).click();
	await expect(page.getByText("Account updated.")).toBeVisible();
	await account.getByText("Account details", { exact: true }).click();
	await expect(account.getByText("Bengaluru", { exact: true })).toBeVisible();
	expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

	await page.getByRole("button", { name: "Contacts", exact: true }).click();
	await page.getByRole("button", { name: "New contact" }).click();
	await page.getByLabel("Contact name").fill("Sam Example");
	await page.getByLabel("Contact email").fill("sam@example.test");
	await page.getByLabel("Source details").fill("Synthetic industry referral");
	await page
		.getByLabel("Linked account")
		.selectOption({ label: "Northstar Digital" });
	await page.getByRole("button", { name: "Save contact" }).click();
	const contact = page
		.getByRole("list", { name: "Contacts records" })
		.getByRole("listitem");
	await contact.getByText("Contact details", { exact: true }).click();
	await expect(
		contact.getByText("Northstar Digital", { exact: true }),
	).toBeVisible();
	await contact
		.getByRole("button", { name: "Edit contact Sam Example" })
		.click();
	await contact.getByLabel("Contact name").fill("Samira Example");
	await contact.getByRole("button", { name: "Save changes" }).click();
	await expect(
		contact.getByText("Samira Example", { exact: true }).first(),
	).toBeVisible();
	page.once("dialog", (dialog) => dialog.dismiss());
	await contact
		.getByRole("button", { name: "Archive contact Samira Example" })
		.click();
	await expect(contact).toBeVisible();
	page.once("dialog", (dialog) => dialog.accept());
	await contact
		.getByRole("button", { name: "Archive contact Samira Example" })
		.click();
	await expect(contact).toHaveCount(0);
	await page.getByLabel("Record state").selectOption("ARCHIVED");
	await expect(contact.getByText("Archived", { exact: true })).toBeVisible();
	await expect(
		contact.getByRole("button", { name: /Edit contact/ }),
	).toHaveCount(0);

	await page.getByRole("button", { name: "Accounts", exact: true }).click();
	page.once("dialog", (dialog) => dialog.accept());
	await account
		.getByRole("button", { name: "Archive account Northstar Digital" })
		.click();
	await expect(account).toHaveCount(0);
	await page.getByLabel("Record state").selectOption("ARCHIVED");
	await expect(account.getByText("Archived", { exact: true })).toBeVisible();

	await page.getByRole("button", { name: "Leads", exact: true }).click();
	await page.getByRole("button", { name: "New lead" }).click();
	await page.getByLabel("Lead name").fill("Jordan Original");
	await page.getByLabel("Source", { exact: true }).selectOption("REFERRAL");
	await page.getByLabel("Channel").selectOption("EMAIL");
	await page.getByLabel("Source details").fill("Synthetic referral");
	await page.getByLabel("Leave unassigned").check();
	await page.getByRole("button", { name: "Save lead" }).click();
	const lead = page
		.getByRole("list", { name: "Lead records" })
		.getByRole("listitem");
	await lead.getByRole("button", { name: "Edit lead Jordan Original" }).click();
	await lead.getByLabel("Lead name").fill("Jordan Updated");
	await lead.getByRole("button", { name: "Save changes" }).click();
	await expect(lead.getByText("Jordan Updated", { exact: true })).toBeVisible();
	page.once("dialog", (dialog) => dialog.accept());
	await lead
		.getByRole("button", { name: "Archive lead Jordan Updated" })
		.click();
	await expect(lead).toHaveCount(0);
	await page.getByLabel("Record state").selectOption("ARCHIVED");
	await page.getByLabel("Ownership").selectOption("UNASSIGNED");
	await expect(lead.getByText("Jordan Updated", { exact: true })).toBeVisible();
	await expect(lead.getByText("Archived", { exact: true })).toBeVisible();
	await expect(
		lead.getByRole("button", { name: /Review duplicates/ }),
	).toHaveCount(0);
	expect(
		await page.evaluate(
			() => document.documentElement.scrollWidth <= innerWidth,
		),
	).toBe(true);
});

test("custom choices are required, configurable and preserved through account edits", async ({
	page,
}) => {
	await openWorkspace(page);
	await page.getByRole("button", { name: "Accounts", exact: true }).click();
	await expect(page.getByRole("complementary")).toHaveCSS("width", "74px");
	await page.getByRole("button", { name: "Manage custom fields" }).click();
	await page.getByRole("button", { name: "New field" }).click();
	await page.getByLabel("Field name").fill("Engagement");
	await page.getByLabel("Field type").selectOption("CHOICE");
	await page.getByLabel(/Options \(one/).fill("Project\nRetainer");
	await page.getByLabel(/Required for new/).check();
	await page.getByRole("button", { name: "Save field" }).click();
	await page.getByRole("button", { name: "Edit field Engagement" }).click();
	await page.getByLabel("Field name").fill("Engagement type");
	await page.getByRole("button", { name: "Save field" }).click();
	await expect(
		page.getByRole("button", { name: "Edit field Engagement type" }),
	).toBeVisible();
	await page.getByRole("button", { name: "New account" }).click();
	await page.getByLabel("Account name").fill("Synthetic agency");
	const choice = page.getByRole("combobox", {
		name: "Engagement type",
		exact: true,
	});
	await page.getByRole("button", { name: "Save account" }).click();
	await expect(choice).toBeFocused();
	await choice.selectOption("Project");
	await page.getByRole("button", { name: "Save account" }).click();
	const card = page
		.getByRole("list", { name: "Accounts records" })
		.getByRole("listitem");
	await card.getByText("Custom fields", { exact: true }).click();
	await expect(card.getByText("Project", { exact: true })).toBeVisible();
	await card
		.getByRole("button", { name: "Edit account Synthetic agency" })
		.click();
	await expect(choice).toHaveValue("Project");
	await choice.selectOption("Retainer");
	await card.getByRole("button", { name: "Save changes" }).click();
	await expect(
		card.locator("dd").filter({ hasText: "Retainer" }),
	).toBeVisible();
});

test("pipeline configuration preserves order, probabilities and fixed outcomes", async ({
	page,
}) => {
	await page.setViewportSize({ width: 390, height: 844 });
	await openWorkspace(page);
	await page.getByRole("button", { name: "Pipelines", exact: true }).click();
	await expect(page.getByRole("article", { name: /Agency/i })).toBeVisible();
	await page.getByRole("button", { name: "New pipeline" }).click();
	await page.getByLabel("Pipeline name").fill("Renewals");
	await page.getByLabel("Stage 1 name").fill("Budget");
	await page.getByRole("button", { name: "Add open stage" }).click();
	await page.getByLabel("Stage 2 name").fill("Budget");
	const save = page.getByRole("button", { name: "Save pipeline" });
	await save.click();
	await expect(page.getByRole("alert")).toContainText("unique name");
	await page.getByLabel("Stage 2 name").fill("Review");
	await page.getByLabel("Probability (%) for stage 2").fill("65");
	await expect(
		page.getByLabel("Probability (%) for stage 3"),
	).not.toBeEditable();
	await save.click();
	const card = page.getByRole("article", { name: "Renewals", exact: true });
	await expect(card.getByRole("listitem").nth(1)).toContainText("65%");
	await card.getByRole("button", { name: "Edit pipeline Renewals" }).click();
	await page.getByRole("button", { name: "Move stage 2 up" }).click();
	await expect(page.getByLabel("Stage 1 name")).toHaveValue("Review");
	await page.getByLabel("Stage 1 name").fill("Account review");
	await page.getByRole("button", { name: "Add open stage" }).click();
	await page.getByLabel("Stage 3 name").fill("Approval");
	expect(
		await page.evaluate(
			() => document.documentElement.scrollWidth <= innerWidth,
		),
	).toBe(true);
	await save.click();
	const stages = card.getByRole("listitem");
	await expect(stages).toHaveCount(5);
	await expect(stages.first()).toContainText("Account review");
	await expect(stages.first()).toContainText("65%");
	await expect(stages.nth(1)).toContainText("Budget");
	await expect(stages.nth(2)).toContainText("Approval");
	await expect(stages.nth(3)).toContainText("100%WON");
	await expect(stages.nth(4)).toContainText("0%LOST");
});

test("qualification and conversion create linked customers and expose the deal receipt", async ({
	page,
}) => {
	await openWorkspace(page);
	await page.getByRole("button", { name: "Accounts", exact: true }).click();
	await page.getByRole("button", { name: "Manage custom fields" }).click();
	await page.getByRole("button", { name: "New field" }).click();
	await page.getByLabel("Field name").fill("Customer segment");
	await page.getByLabel(/Required for new/).check();
	await page.getByRole("button", { name: "Save field" }).click();
	await expect(
		page.getByRole("button", { name: "Edit field Customer segment" }),
	).toBeVisible();
	await page.getByRole("button", { name: "Leads", exact: true }).click();
	await page.getByRole("button", { name: "New lead" }).click();
	await page.getByLabel("Lead name").fill("Erin Example");
	await page
		.getByRole("textbox", { name: "Company", exact: true })
		.fill("Solar agency");
	await page.getByLabel("Lead email").fill("erin@example.test");
	await page.getByLabel("Source", { exact: true }).selectOption("REFERRAL");
	await page.getByLabel("Channel", { exact: true }).selectOption("EMAIL");
	await page.getByLabel("Source details").fill("Synthetic referral");
	await page.getByRole("button", { name: "Save lead" }).click();
	await page
		.getByRole("button", { name: "Qualification and conversion" })
		.click();
	await page.getByRole("button", { name: "Qualify lead" }).click();
	const form = page.getByRole("form", { name: "Convert qualified lead" });
	await form.getByLabel("Deal title").fill("Website renewal");
	await form
		.getByRole("combobox", { name: "Pipeline", exact: true })
		.selectOption({ label: "Agency" });
	await form.getByLabel("Customer segment").fill("Services");
	await form.getByRole("button", { name: "Convert lead" }).click();
	const receipt = page.getByRole("region", { name: "Conversion results" });
	await expect(receipt.locator("dd")).toHaveCount(3);
	const ids = await receipt.locator("dd").allTextContents();
	expect(new Set(ids).size).toBe(3);
	for (const id of ids) expect(id).toMatch(/^[a-f0-9-]{36}$/i);
	await expect(
		page.getByRole("button", { name: /Review duplicates/ }),
	).toHaveCount(0);
	await page.getByRole("button", { name: "Accounts", exact: true }).click();
	await expect(page.getByText("Solar agency", { exact: true })).toBeVisible();
	await page.getByText("Custom fields", { exact: true }).click();
	await expect(page.getByText("Services", { exact: true })).toBeVisible();
	await page.getByRole("button", { name: "Contacts", exact: true }).click();
	await expect(page.getByText("Erin Example", { exact: true })).toBeVisible();
	// Keyboard activation also works while the sidebar is temporarily expanded.
	await page.getByText("Contact details", { exact: true }).press("Enter");
	await expect(page.getByText("Solar agency", { exact: true })).toBeVisible();
	await page.getByRole("button", { name: "Leads", exact: true }).click();
	await page.getByRole("button", { name: "Conversion details" }).press("Enter");
	await expect(receipt.locator("dd")).toHaveText(ids);
});

test("deals move by keyboard, retain closing history across reopening and archive", async ({
	page,
}) => {
	await openWorkspace(page);
	const press = (name: string) =>
		page.getByRole("button", { name, exact: true }).press("Enter");
	await press("Accounts");
	await press("New account");
	await page.getByLabel("Account name").fill("Mercury Studio");
	await page.getByLabel("Company domain").fill("mercury.example.test");
	await press("Save account");
	await expect(page.getByText("Mercury Studio", { exact: true })).toBeVisible();
	await press("Contacts");
	await press("New contact");
	await page.getByLabel("Contact name").fill("Jules Example");
	await page.getByLabel("Contact email").fill("jules@example.test");
	await page.getByLabel("Source details").fill("Synthetic referral");
	await page
		.getByLabel("Linked account")
		.selectOption({ label: "Mercury Studio" });
	await press("Save contact");
	await expect(page.getByText("Jules Example", { exact: true })).toBeVisible();
	await press("Deals");
	await press("New deal");
	const create = page.getByRole("form", { name: "New deal" });
	await create.getByLabel("Deal title").fill("Consulting");
	await create
		.locator('select[name="accountId"]')
		.selectOption({ label: "Mercury Studio · mercury.example.test" });
	await create
		.locator('select[name="contactId"]')
		.selectOption({ label: "Jules Example · jules@example.test" });
	await press("Save deal");
	await press("Open deal Consulting");
	await press("Edit deal");
	await page.getByLabel("Deal title").fill("Consulting renewal");
	await press("Save changes");
	await expect(page.getByRole("table", { name: "Deals" })).toContainText(
		"Consulting renewal",
	);
	await press("Kanban");
	const open = () => press("Open deal Consulting renewal");
	const target = page.getByLabel("Move to stage");
	const history = page.getByRole("list", { name: "Stage history" });
	await open();
	await target.selectOption({ label: "Lost · LOST" });
	await press("Move deal");
	await expect(page.getByLabel("Lost reason")).toHaveJSProperty(
		"required",
		true,
	);
	await page.getByLabel("Lost reason").fill("Budget paused");
	await press("Move deal");
	await expect(
		page.getByRole("region", { name: "Lost", exact: true }),
	).toContainText("Consulting renewal");
	await open();
	await expect(history).toContainText("Budget paused");
	await target.selectOption({ label: "Negotiation · OPEN" });
	await press("Move deal");
	await expect(
		page.getByRole("region", { name: "Negotiation", exact: true }),
	).toContainText("Consulting renewal");
	await open();
	await target.selectOption({ label: "Won · WON" });
	await page.setViewportSize({ width: 390, height: 844 });
	await page.getByLabel("Amount").fill("499.95");
	await page.getByLabel("Currency (ISO code)").fill("USD");
	await press("Move deal");
	await expect(page.getByLabel("Close date")).toHaveJSProperty(
		"required",
		true,
	);
	await page.getByLabel("Close date").fill("2026-10-31");
	expect(
		await page.evaluate(
			() => document.documentElement.scrollWidth <= innerWidth,
		),
	).toBe(true);
	await press("Move deal");
	await expect(
		page.getByRole("region", { name: "Won", exact: true }),
	).toContainText("USD 499.95");
	await press("Table");
	await page.getByLabel("Filter by stage").selectOption({ label: "Won" });
	await open();
	await expect(history).toContainText("Negotiation → Won");
	await expect(history).toContainText("Budget paused");
	await expect(history).toContainText("2026-10-31");
	page.once("dialog", (dialog) => dialog.accept());
	await press("Archive deal Consulting renewal");
	await expect(page.getByText("Deal archived.", { exact: true })).toBeVisible();
	await page.getByLabel("Record state").selectOption("ARCHIVED");
	await open();
	await expect(history).toContainText("USD 499.95");
	await expect(target).toHaveCount(0);
});
