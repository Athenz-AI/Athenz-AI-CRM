import "@fontsource-variable/inter";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./App";
import { Waves } from "./Waves";
import "./styles.css";
import "./workspace.css";

const client = new QueryClient({
	defaultOptions: {
		queries: { retry: false, gcTime: 0 },
		mutations: { retry: false, gcTime: 0 },
	},
});
const root = document.getElementById("root");
if (!root) throw Error("Missing application root");
createRoot(root).render(
	<StrictMode>
		<Waves />
		<QueryClientProvider client={client}>
			<App />
		</QueryClientProvider>
	</StrictMode>,
);
