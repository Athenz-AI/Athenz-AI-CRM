import { defineConfig } from "vitest/config";
export default defineConfig({
	server: {
		port: 5174,
		strictPort: true,
		host: "127.0.0.1",
		proxy: {
			"^/(v1|oauth2|login|logout)(/|$|\\?)": {
				target: "http://127.0.0.1:8081",
				changeOrigin: false,
			},
		},
		headers: {
			"X-Content-Type-Options": "nosniff",
			"Referrer-Policy": "same-origin",
			"X-Frame-Options": "DENY",
		},
	},
	test: {
		include: ["src/**/*.test.tsx"],
		environment: "jsdom",
		reporters: ["default", "junit"],
		outputFile: { junit: "reports/vitest.xml" },
	},
});
