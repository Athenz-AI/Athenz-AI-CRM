import { expect, type Page, test } from "@playwright/test";

async function login(page: Page) {
	const password = process.env.DEMO_PASSWORD;
	if (!password)
		throw new Error("DEMO_PASSWORD is required for local Keycloak");
	await page.goto("/");
	await page.getByRole("link", { name: "Sign in" }).click();
	await page.locator('input[name="username"]').fill("alice@example.test");
	await page.locator('input[name="password"]').fill(password);
	await page.locator('input[name="password"]').press("Enter");
	await expect(
		page.getByRole("navigation", { name: "Workspaces" }),
	).toBeVisible();
}

test("lead cards and expanded duplicate review fit six viewport widths", async ({
	page,
}) => {
	await login(page);
	const workspaceButton = page
		.getByRole("navigation", { name: "Workspaces" })
		.getByRole("button")
		.first();
	await workspaceButton.click();
	await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
	await page.getByRole("button", { name: "Leads", exact: true }).click();

	const runId = crypto.randomUUID().slice(0, 6);
	const longName = `${runId} Alexandria ${"VeryLongLeadName".repeat(6)}`;
	const secondName = `Second ${longName}`.slice(0, 120);
	const longCompany = `${runId} Northstar ${"InternationalGroup".repeat(7)}`;
	const longEmail = `${runId}${"longaddress".repeat(4)}@example.test`;
	for (const name of [longName, secondName]) {
		await page.getByRole("button", { name: "New lead" }).click();
		await page.getByLabel("Lead name").fill(name);
		await page
			.getByRole("textbox", { name: "Company", exact: true })
			.fill(longCompany);
		await page.getByLabel("Lead email").fill(longEmail);
		await page.getByLabel("Source", { exact: true }).selectOption("REFERRAL");
		await page.getByLabel("Channel", { exact: true }).selectOption("EMAIL");
		await page.getByLabel("Permission basis").selectOption("UNKNOWN");
		await page
			.getByLabel("Source details")
			.fill("Synthetic layout regression record");
		await page.getByRole("button", { name: "Save lead" }).click();
		await expect(
			page.getByRole("list", { name: "Lead records" }).getByText(name),
		).toBeVisible();
	}

	const review = page.getByRole("button", {
		name: `Review duplicates for ${secondName}`,
	});
	await review.click();
	const candidateList = page.getByRole("list", { name: "Possible matches" });
	await expect(candidateList).toBeVisible();
	const phase = process.env.LAYOUT_PHASE ?? "after";
	const leadCard = page
		.getByRole("list", { name: "Lead records" })
		.locator("li")
		.filter({ has: review });
	const duplicatePanel = leadCard.locator(".duplicate-panel");
	const candidateAction = page.getByRole("button", {
		name: `Keep ${longName}`,
	});
	await expect(candidateAction).toBeVisible();

	for (const width of [1920, 1440, 1280, 1024, 768, 390]) {
		await page.setViewportSize({ width, height: 1100 });
		let geometry: Record<string, number | undefined> = {};
		if (phase === "after") {
			await expect(duplicatePanel).toBeVisible();
			geometry = await page.evaluate(() => {
				const card = document
					.querySelector(".lead-card")
					?.getBoundingClientRect();
				const panel = document
					.querySelector(".duplicate-panel")
					?.getBoundingClientRect();
				const action = document
					.querySelector(".candidate-action")
					?.getBoundingClientRect();
				return {
					document: document.documentElement.scrollWidth,
					cardLeft: card?.left,
					cardRight: card?.right,
					panelLeft: panel?.left,
					panelRight: panel?.right,
					actionRight: action?.right,
				};
			});
		}
		await page.screenshot({
			path: `reports/lead-layout-${phase}-${width}.png`,
			fullPage: true,
		});
		if (phase === "after") {
			expect(
				geometry.document,
				`horizontal page overflow at ${width}px`,
			).toBeLessThanOrEqual(width);
			expect(
				geometry.panelLeft,
				`duplicate panel escaped left edge at ${width}px`,
			).toBeGreaterThanOrEqual(geometry.cardLeft ?? 0);
			expect(
				geometry.panelRight,
				`duplicate panel escaped right edge at ${width}px`,
			).toBeLessThanOrEqual(geometry.cardRight ?? width);
			expect(
				geometry.actionRight,
				`candidate action escaped at ${width}px`,
			).toBeLessThanOrEqual(geometry.cardRight ?? width);
		}
	}

	if (phase === "after") {
		await review.focus();
		await page.keyboard.press("Tab");
		expect(
			await candidateAction.evaluate(
				(button) => button === document.activeElement,
			),
		).toBe(true);
		expect(
			await candidateAction.evaluate((button) => {
				const styles = getComputedStyle(button);
				return `${styles.whiteSpace}:${styles.outlineStyle}:${styles.outlineWidth}`;
			}),
		).toBe("nowrap:solid:3px");
		await expect(candidateAction.locator(".button-truncate")).toHaveAttribute(
			"title",
			longName,
		);
		await expect(candidateAction).toHaveAttribute(
			"aria-label",
			`Keep ${longName}`,
		);
	}
});
