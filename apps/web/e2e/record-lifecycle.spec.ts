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
	await create.getByLabel("Deal details").fill("Restaurant website");
	await create.getByLabel("Client requirements").fill("Online reservations");
	await create.getByLabel("Delivery team").fill("Product Studio");
	await press("Save deal");
	await press("Open deal Consulting");
	await expect(
		page.getByText("Online reservations", { exact: true }),
	).toBeVisible();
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

async function checkDraft(page: Page, mode: string) {
	const panel = page.getByRole("region", { name: "AI drafts" });
	const generate = panel.getByRole("button", { name: "Generate AI draft" });
	await expect(generate).toBeVisible();
	if (mode === "Enquiry") {
		await panel.getByLabel("Generate when").selectOption("60");
		await panel.getByRole("button", { name: "Schedule draft" }).click();
		await panel.getByRole("button", { name: "Cancel run" }).click();
		await expect(panel.getByText(/Cancelled ·/)).toBeVisible();
		await panel.getByLabel("Generate when").selectOption("0");
	}
	if (
		process.env.CRM_LOCAL_AI_TEST !== "yes" ||
		(mode === "Voice" && process.env.CRM_SKIP_VOICE_TEST === "yes")
	)
		return;
	test.setTimeout(600000);
	await generate.click();
	await expect(
		panel.getByText(/Ready for review ·|Generation failed ·/).first(),
	).toBeVisible({ timeout: 160000 });
	const input = panel.getByLabel("Edit AI draft");
	await expect(input).toBeVisible();
	expect((await input.inputValue()).length).toBeGreaterThan(20);
	if (mode === "Voice") {
		const download = page.waitForEvent("download", { timeout: 15000 });
		await panel.getByRole("button", { name: "Download voice WAV" }).click();
		const { readFile } = await import("node:fs/promises");
		const bytes = await readFile(await (await download).path());
		expect(bytes.subarray(0, 4).toString()).toBe("RIFF");
		expect(bytes.length).toBeGreaterThan(10000);
		if (process.env.CRM_NEURAL_TEST === "yes") {
			expect(bytes.readUInt32LE(24)).toBe(22050);
		}

		if (process.env.CRM_CALL_TEST === "yes") {
			await panel.getByRole("button", { name: "Approve draft" }).click();
			await page.getByRole("button", { name: "Start microphone test" }).click();
			await expect(
				page.getByRole("heading", { name: "Microphone test" }),
			).toBeVisible();
			await expect(page.getByLabel("Private call link")).toHaveCount(0);
			await page.getByRole("button", { name: "End test" }).click();
			const phone = process.env.CRM_PHONE_TEST === "yes";
			if (phone)
				await page.evaluate(() => {
					navigator.mediaDevices.getUserMedia = async () => {
						throw new Error("No desktop microphone");
					};
				});
			await page
				.getByRole("button", {
					name: phone ? "Test with my phone" : "Create call link",
				})
				.click();
			const url = page.getByLabel("Private call link");
			await expect(url).toBeVisible({ timeout: 20000 });
			const guest = await page.context().browser()?.newPage();
			if (!guest) throw Error("No browser");
			try {
				await guest.goto(await url.inputValue());
				await guest.evaluate(() => {
					const audio = new AudioContext();
					const dest = audio.createMediaStreamDestination();
					navigator.mediaDevices.getUserMedia = async () => {
						await audio.resume();
						return dest.stream;
					};
					window.addEventListener("synthetic-speech", async (event) => {
						const source = audio.createBufferSource();
						source.buffer = await audio.decodeAudioData(
							Uint8Array.from(
								atob((event as CustomEvent<string>).detail),
								(c) => c.charCodeAt(0),
							).buffer,
						);
						source.connect(dest);
						source.start();
					});
				});
				const opt = guest.getByRole("checkbox");
				if (await opt.count()) await opt.check();
				await guest.getByRole("button", { name: "Request to join" }).click();
				await page
					.getByRole("button", {
						name: phone ? "Admit my phone and start AI" : "Admit guest",
					})
					.click({ timeout: 20000 });
				await expect(guest.getByText("In the call")).toBeVisible({
					timeout: 20000,
				});
				if (!phone) {
					await page.getByRole("button", { name: "Mute", exact: true }).click();
					await page
						.getByRole("button", { name: "Play approved script to guest" })
						.click();
					await expect(
						page.getByRole("button", { name: "Stop script" }),
					).toBeVisible();
					await expect
						.poll(() =>
							guest
								.locator("audio")
								.evaluate((a) => (a as HTMLAudioElement).currentTime),
						)
						.toBeGreaterThan(1);
					await page.getByRole("button", { name: "Stop script" }).click();
					const start = page.getByRole("button", {
						name: "Start live assistant",
					});
					await expect(start).toBeDisabled();
					await page.getByLabel(/My guest agreed/).check();
					await start.click();
				}
				await expect(
					page.getByText("Listening…", { exact: true }),
				).toBeVisible();
				const meter = await guest.evaluateHandle(async () => {
					const ctx = new AudioContext();
					await ctx.resume();
					const node = ctx.createAnalyser();
					ctx
						.createMediaStreamSource(
							(document.querySelector("audio") as HTMLAudioElement)
								.srcObject as MediaStream,
						)
						.connect(node);
					const activity: number[] = [];
					const data = new Float32Array(node.fftSize);
					window.setInterval(() => {
						node.getFloatTimeDomainData(data);
						if (data.some((sample) => Math.abs(sample) > 0.001))
							activity.push(performance.now());
					}, 20);
					return { node, activity };
				});
				const { execFileSync } = await import("node:child_process");
				const say = async (text: string, volume = 1) => {
					const wav = execFileSync("ffmpeg", [
						"-v",
						"error",
						"-f",
						"lavfi",
						"-i",
						`flite=text=${text}:voice=slt`,
						"-af",
						`volume=${volume}`,
						"-ar",
						"16000",
						"-f",
						"wav",
						"-",
					]);
					await guest.evaluate(
						(b) =>
							window.dispatchEvent(
								new CustomEvent("synthetic-speech", { detail: b }),
							),
						wav.toString("base64"),
					);
				};
				let attempts = 0;
				let sentAt = 0;
				if (phone)
					await page.route("**/conversation", async (route) => {
						if (++attempts === 1)
							await route.fulfill({ status: 429, body: "" });
						else {
							sentAt = Date.now();
							await route.continue();
						}
					});
				await say(
					"Can you build a website for my restaurant",
					phone ? 0.09 : 1,
				);
				await expect(
					page.getByText(
						phone ? /You · .*website.*restaurant/i : /Guest · .*website/i,
					),
				).toBeVisible({
					timeout: 60000,
				});
				await expect(
					page.getByText(
						phone ? /Speaking · mic resumes/ : /Speaking · the guest/,
					),
				).toBeVisible();
				await expect
					.poll(
						() =>
							meter.evaluate(({ node: n }) => {
								const b = new Float32Array(n.fftSize);
								n.getFloatTimeDomainData(b);
								return b.some((x) => Math.abs(x) > 0.001);
							}),
						{ timeout: 10000 },
					)
					.toBe(true);
				if (phone) {
					expect(attempts).toBe(2);
					test.info().annotations.push({
						type: "reply-ms",
						description: String(Date.now() - sentAt),
					});
				}
				if (phone) {
					await expect(
						page.getByText("Listening…", { exact: true }),
					).toBeVisible({ timeout: 12000 });
					const { duration, longestGap } = await meter.evaluate(
						({ activity }) => ({
							duration: (activity.at(-1) ?? 0) - (activity[0] ?? 0),
							longestGap: activity
								.slice(1)
								.reduce(
									(largest, now, i) =>
										Math.max(largest, now - (activity[i] ?? now)),
									0,
								),
						}),
					);
					expect(duration).toBeGreaterThan(500);
					expect(longestGap).toBeLessThan(850);
					test.info().annotations.push({
						type: "guest-longest-gap-ms",
						description: String(Math.round(longestGap)),
					});
				}
				await say("Please stop talking");
				if (!phone) {
					await expect(page.getByText(/Assistant paused/)).toBeVisible({
						timeout: 20000,
					});
					await page.getByRole("button", { name: "End call" }).click();
				}
				await expect(guest.getByText("Call ended")).toBeVisible({
					timeout: 20000,
				});
			} finally {
				await guest.close();
			}
			return;
		}
		await panel.getByRole("button", { name: "Reject" }).click();
		await expect(panel.getByText(/Rejected ·/)).toBeVisible();
	} else {
		await input.fill(`${await input.inputValue()} — reviewed`);
		await panel.getByRole("button", { name: "Approve draft" }).click();
		await expect(panel.getByText(/Approved ·/)).toBeVisible();
		await expect(panel.getByText(/— reviewed/)).toBeVisible();
		if (mode === "Email") {
			const download = page.waitForEvent("download");
			await panel
				.getByRole("button", { name: "Download unsent email" })
				.click();
			const { readFile } = await import("node:fs/promises");
			const eml = await readFile(await (await download).path(), "utf8");
			expect(eml).toContain("X-Unsent: 1");
			expect(eml).not.toMatch(/^To:/im);
		}
	}
}
test("Studio project carries the brief into delivery only after winning", async ({
	page,
}) => {
	await openWorkspace(page);
	const click = (name: string) =>
		page.getByRole("button", { name, exact: true }).click();
	await click("Leads");
	await click("Manage custom fields");
	await page.getByText("ATHENZ Studio project fields").click();
	await click("Set up Studio fields");
	await expect(page.getByText("Studio fields ready.")).toBeVisible();
	await click("Set up Studio fields");
	await expect(
		page.getByText("Studio fields already configured."),
	).toBeVisible();
	await click("Manage custom fields");
	await click("New lead");
	await page.getByLabel("Lead name").fill("Avery Example");
	await page.getByLabel("Company", { exact: true }).fill("Example Labs");
	await page.getByLabel("Lead email").fill("avery@example.test");
	await page.getByLabel("Source", { exact: true }).selectOption("REFERRAL");
	await page.getByLabel("Channel", { exact: true }).selectOption("EMAIL");
	await page.getByLabel("Source details").fill("Test referral");
	await page.getByLabel("Project type").selectOption("IoT");
	await page.getByLabel("Project brief").fill("Build a sensor dashboard");
	await page.getByLabel("Target launch").fill("2027-05-01");
	await click("Save lead");
	await click("Qualification and conversion");
	await click("Qualify lead");
	const form = page.getByRole("form", { name: "Convert qualified lead" });
	await expect(form.getByLabel("Project type")).toHaveValue("IoT");
	await expect(form.getByLabel("Project brief")).toHaveValue(
		"Build a sensor dashboard",
	);
	await expect(form.getByLabel("Target launch")).toHaveValue("2027-05-01");
	await form.getByLabel("Deal title").fill("Sensor pilot");
	await form
		.getByRole("combobox", { name: "Pipeline", exact: true })
		.selectOption({ label: "Agency" });
	await form.getByLabel("Delivery phase").selectOption("Discovery");
	await form.getByLabel("Next milestone").fill("Prototype review");
	await click("Convert lead");
	await expect(
		page.getByRole("region", { name: "Conversion results" }),
	).toBeVisible();
	await click("Agents");
	await click("Proposal");
	await page.locator("summary").filter({ hasText: "Sensor pilot" }).click();
	await expect(page.getByText(/bench prototype/)).toBeVisible();
	await checkDraft(page, "Proposal");
	// The optional full-model pass polls three runs in addition to the entire
	// lifecycle. Respect the server’s 120 requests per session per minute.
	if (process.env.CRM_LOCAL_AI_TEST === "yes") {
		await new Promise((resolve) =>
			setTimeout(resolve, 61000 - (Date.now() % 60000)),
		);
	}
	await click("Project manager");
	await expect(page.getByText("No matching deals on this page.")).toBeVisible();
	await click("Deals");
	await click("Projects");
	await expect(
		page.getByText("No won projects match this page."),
	).toBeVisible();
	await click("Table");
	await click("Open deal Sensor pilot");
	await page.getByLabel("Move to stage").selectOption({ label: "Won · WON" });
	await page.getByLabel("Amount").fill("5000");
	await page.getByLabel("Currency (ISO code)").fill("USD");
	await page.getByLabel("Close date").fill("2026-10-31");
	await click("Move deal");
	await expect(page.getByRole("table", { name: "Deals" })).toContainText("WON");
	await click("Projects");
	await expect(page.getByRole("article")).toContainText("Prototype review");
	await expect(page.getByRole("article")).toContainText("IoT");
	await page.setViewportSize({ width: 390, height: 844 });
	expect(
		await page.evaluate(
			() => document.documentElement.scrollWidth <= innerWidth,
		),
	).toBe(true);
	await click("Open project Sensor pilot");
	await click("Edit deal");
	await page.getByLabel("Delivery phase").selectOption("Testing");
	await click("Save changes");
	await expect(page.getByRole("article")).toContainText("Testing");
	await click("Agents");
	await click("Project manager");
	await page.locator("summary").filter({ hasText: "Sensor pilot" }).click();
	await expect(page.getByText(/Prototype review/)).toBeVisible();
	await checkDraft(page, "Project");
	await click("Handover");
	await page.locator("summary").filter({ hasText: "Sensor pilot" }).click();
	await expect(page.getByText(/firmware versions/)).toBeVisible();
	await checkDraft(page, "Handover");
	expect(
		await page.evaluate(
			() => document.documentElement.scrollWidth <= innerWidth,
		),
	).toBe(true);
});

test("Email follow-ups preview due Studio enquiries and suppress do-not-contact leads", async ({
	page,
}) => {
	await openWorkspace(page);
	const click = (name: string) =>
		page.getByRole("button", { name, exact: true }).click();
	await click("Leads");
	await page.getByText("Email follow-ups", { exact: false }).first().click();
	await expect(page.getByText(/Ask a workspace owner/)).toBeVisible();
	await click("Manage custom fields");
	await page.getByText("ATHENZ Studio project fields").click();
	await click("Set up Studio fields");
	await expect(page.getByText("Studio fields ready.")).toBeVisible();
	await click("Manage custom fields");
	for (const [name, permission] of [
		["Taylor", "CONSENT_RECORDED"],
		["Morgan", "DO_NOT_CONTACT"],
	] as const) {
		await click("New lead");
		await page.getByLabel("Lead name").fill(name);
		await page.getByLabel("Lead email").fill(`${name}@example.test`);
		await page.getByLabel("Source", { exact: true }).selectOption("WEBSITE");
		await page.getByLabel("Channel", { exact: true }).selectOption("PHONE");
		await page
			.getByLabel("Phone with country code")
			.fill(name === "Taylor" ? "+12025550117" : "+12025550119");
		await page.getByLabel("Permission basis").selectOption(permission);
		await page.getByLabel("Source details").fill("Synthetic website request");
		await page.getByLabel("Next follow-up").fill("2024-01-01");
		await page.getByLabel("Project type").selectOption("Website");
		await click("Save lead");
		await expect(page.getByText(name, { exact: true }).first()).toBeVisible();
	}
	await expect(page.getByText("1 due for review · 1 skipped")).toBeVisible();
	await expect(page.getByText("Morgan · Review email")).toHaveCount(0);
	await page.getByText("Taylor · Review email").click();
	await expect(page.getByText(/Which pages matter/)).toBeVisible();
	await expect(page.getByText(/Sending blocked/)).toBeVisible();
	await click("Agents");
	const review = page.locator("summary").filter({ hasText: "Taylor" });
	await review.click();
	await checkDraft(page, "Enquiry");
	await expect(page.getByText(/Taylor[\s\S]*conversion goals/)).toBeVisible();
	await click("Email");
	await review.click();
	await checkDraft(page, "Email");
	await expect(page.getByText(/Which pages matter/)).toBeVisible();
	await click("Voice");
	await review.click();
	await checkDraft(page, "Voice");
	await expect(
		page.locator("summary").filter({ hasText: "Morgan" }),
	).toHaveCount(0);
	await page.getByLabel("Client response").selectOption("Stop calls");
	await expect(page.getByText(/record the opt-out/)).toBeVisible();
	await click("Run history");
	const runs = page.getByRole("region", { name: "Recent runs" });
	await expect(runs.getByText(/Enquiry · cancelled/)).toBeVisible();
	await runs.getByRole("button", { name: "Taylor" }).first().click();
	await expect(runs.getByRole("region", { name: "AI drafts" })).toBeVisible();
});
