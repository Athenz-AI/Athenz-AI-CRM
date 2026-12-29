import { defineConfig } from "@playwright/test";

const baseURL = process.env.PLAYWRIGHT_BASE_URL ?? "http://localhost:5174";
export default defineConfig({
	testDir: "e2e",
	use: {
		launchOptions:
			process.env.CRM_CALL_TEST === "yes"
				? {
						args: [
							"--use-fake-device-for-media-stream",
							"--use-fake-ui-for-media-stream",
						],
					}
				: {},
		baseURL,
	},
	timeout: 60000,
	reporter: [["list"], ["junit", { outputFile: "reports/playwright.xml" }]],
	webServer:
		process.env.CRM_PACKAGED === "true"
			? undefined
			: {
					command: "npm run dev",
					url: baseURL,
					reuseExistingServer: !process.env.CI,
				},
});
