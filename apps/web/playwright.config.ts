import { defineConfig } from "@playwright/test";

const baseURL = process.env.PLAYWRIGHT_BASE_URL ?? "http://localhost:5173";
export default defineConfig({
	testDir: "e2e",
	use: {
		baseURL,
	},
	timeout: 60000,
	reporter: [["list"], ["junit", { outputFile: "reports/playwright.xml" }]],
	webServer: {
		command: "npm run dev",
		url: baseURL,
		reuseExistingServer: !process.env.CI,
	},
});
