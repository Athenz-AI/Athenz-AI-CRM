import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { AccessControl } from "./Access";
import { App, allowed } from "./App";

const zone = {
	timeZone: "Asia/Kolkata",
	retentionMonths: null,
	closesAt: null,
	version: 1,
};
const workspaces = [
	{ id: crypto.randomUUID(), name: "North", role: "OWNER", ...zone },
	{ id: crypto.randomUUID(), name: "West", role: "REP", ...zone },
];
const session = {
	email: "owner@example.test",
	csrf: "synthetic",
	workspaces,
	features: { ai: true, voice: true, gmail: true },
	canCreateWorkspaces: true,
};
const base = () => Promise.resolve(Response.json(session));
function mount() {
	const client = new QueryClient({
		defaultOptions: { queries: { retry: false } },
	});
	render(
		<QueryClientProvider client={client}>
			<App />
		</QueryClientProvider>,
	);
}
afterEach(() => {
	cleanup();
	vi.unstubAllGlobals();
});

it("waits for current editors and membership before submitting an access version", async () => {
	const workspace = crypto.randomUUID();
	const record = { id: crypto.randomUUID(), name: "Example account" };
	const client = new QueryClient({
		defaultOptions: { queries: { retry: false } },
	});
	const member = {
		id: crypto.randomUUID(),
		email: "rep@example.test",
		role: "REP",
		status: "ACTIVE",
	};
	const old = {
		...member,
		email: "removed@example.test",
		id: crypto.randomUUID(),
	};
	const updated = { ownerId: member.id, memberIds: [member.id], version: 3 };
	client.setQueryData(["sales-members", workspace, session.email], [old]);
	client.setQueryData(
		["record-access", workspace, session.email, "accounts", record.id],
		{ ownerId: old.id, memberIds: [old.id], version: 2 },
	);
	let resolveAccess: (value: Response) => void = () => {};
	const incoming = new Promise<Response>((resolve) => {
		resolveAccess = resolve;
	});
	const save = vi.fn();
	vi.stubGlobal("fetch", async (path: string, init: RequestInit) => {
		if (path.endsWith("/members")) return Response.json([member]);
		if (init.method !== "PUT") return incoming;
		save(JSON.parse(String(init.body)));
		return Response.json({ ...updated, version: 4 });
	});
	const user = userEvent.setup();
	render(
		<QueryClientProvider client={client}>
			<AccessControl
				workspace={workspace}
				record={record}
				kind="accounts"
				session={{ ...session, workspaces: [] }}
				onChanged={async () => {}}
			/>
		</QueryClientProvider>,
	);
	await user.click(screen.getByRole("button", { name: /Manage access/ }));
	expect(screen.queryByRole("button", { name: "Save access" })).toBeNull();
	expect(screen.queryByText(/removed@example/)).toBeNull();
	resolveAccess(Response.json(updated));
	await user.click(await screen.findByRole("button", { name: "Save access" }));
	expect(save).toHaveBeenCalledWith(updated);
});

it("renders a sign-in link on 401", async () => {
	vi.stubGlobal("fetch", async () => new Response(null, { status: 401 }));
	mount();
	expect(screen.getByText(/Loading/)).toBeTruthy();
	expect((await screen.findByRole("link")).getAttribute("href")).toBe(
		"/oauth2/authorization/keycloak",
	);
});
it("rejects invalid roles without exposing malformed data", async () => {
	vi.stubGlobal("fetch", async () =>
		Response.json({
			...session,
			workspaces: [{ ...workspaces[0], role: "OPERATOR" }],
		}),
	);
	mount();
	expect(await screen.findByRole("alert")).toBeTruthy();
	expect(screen.queryByText("North")).toBeNull();
});
it("hides workspace creation from accounts that are not approved", async () => {
	vi.stubGlobal("fetch", async () =>
		Response.json({ ...session, workspaces: [], canCreateWorkspaces: false }),
	);
	mount();
	expect(
		await screen.findByText(/Ask an administrator to invite you/),
	).toBeTruthy();
	expect(screen.queryByRole("button", { name: /workspace$/ })).toBeTruthy();
	expect(screen.queryByRole("button", { name: /(New|Create) workspace/ })).toBe(
		null,
	);
});
it("offers a workspace action for a new account", async () => {
	vi.stubGlobal("fetch", async () =>
		Response.json({ ...session, workspaces: [] }),
	);
	mount();
	expect(
		await screen.findByRole("button", { name: "Create workspace" }),
	).toBeTruthy();
});
it("does not display previous tenant members after switching by keyboard", async () => {
	const fetch = vi
		.fn()
		.mockImplementationOnce(base)
		.mockResolvedValueOnce(
			Response.json([
				{
					id: crypto.randomUUID(),
					role: "ADMIN",
					email: "admin@example.test",
					status: "ACTIVE",
				},
			]),
		);
	vi.stubGlobal("fetch", fetch);
	const user = userEvent.setup();
	mount();
	await screen.findByText("admin@example.test");
	screen.getByRole("button", { name: "West" }).focus();
	await user.keyboard("{Enter}");
	expect(screen.queryByText("admin@example.test")).toBeNull();
	expect(screen.queryByRole("button", { name: "Invite member" })).toBeNull();
	expect(fetch).toHaveBeenCalledTimes(2);
});
it("limits admin grants, never invites owners and hides management for other roles", () => {
	expect(allowed("OWNER")).toEqual([
		"REP",
		"MANAGER",
		"DELIVERY",
		"READ_ONLY",
		"ADMIN",
	]);
	expect(allowed("ADMIN")).toEqual(["REP", "MANAGER", "DELIVERY", "READ_ONLY"]);
	for (const role of ["READ_ONLY", "REP", "DELIVERY", "MANAGER"] as const)
		expect(allowed(role)).toEqual([]);
});
it("validates email and submits an authenticated invitation for the selected tenant", async () => {
	const fetch = vi
		.fn()
		.mockImplementationOnce(base)
		.mockResolvedValueOnce(Response.json([]))
		.mockResolvedValueOnce(Response.json({ id: crypto.randomUUID() }))
		.mockResolvedValueOnce(Response.json([]));
	vi.stubGlobal("fetch", fetch);
	const user = userEvent.setup();
	mount();
	const submit = await screen.findByRole("button", { name: "Invite member" });
	await user.click(submit);
	expect(fetch).toHaveBeenCalledTimes(2);
	await user.type(screen.getByLabelText("Email address"), "rep@example.test");
	await user.click(submit);
	expect(await screen.findByText(/Invitation created/)).toBeTruthy();
	expect(fetch).toHaveBeenNthCalledWith(
		3,
		`/v1/workspaces/${workspaces[0]?.id}/members`,
		expect.objectContaining({
			method: "POST",
			headers: expect.objectContaining({
				"X-CSRF-TOKEN": "synthetic",
				"Idempotency-Key": expect.stringMatching(/^[\da-f-]{36}$/),
			}),
			body: JSON.stringify({ email: "rep@example.test", role: "REP" }),
		}),
	);
});
it("retries an uncertain invitation with the original idempotency key", async () => {
	const fetch = vi
		.fn()
		.mockImplementationOnce(base)
		.mockResolvedValueOnce(Response.json([]))
		.mockRejectedValueOnce(new TypeError("Network failure"))
		.mockResolvedValueOnce(Response.json({ id: crypto.randomUUID() }))
		.mockResolvedValueOnce(Response.json([]));
	vi.stubGlobal("fetch", fetch);
	const user = userEvent.setup();
	mount();
	const submit = await screen.findByRole("button", { name: "Invite member" });
	await user.type(screen.getByLabelText("Email address"), "rep@example.test");
	await user.click(submit);
	await screen.findByRole("alert");
	await user.click(submit);
	await screen.findByText(/Invitation created/);
	expect(fetch.mock.calls[2]?.[1].headers["Idempotency-Key"]).toBe(
		fetch.mock.calls[3]?.[1].headers["Idempotency-Key"],
	);
});
it("uses the last authorized workspace ID and returns to the previous page by keyboard", async () => {
	const first = Array.from({ length: 100 }, (_, i) => ({
		id: crypto.randomUUID(),
		name: `Studio ${i}`,
		role: "REP",
		...zone,
	}));
	const next = {
		id: crypto.randomUUID(),
		name: "Last studio",
		role: "REP",
		...zone,
	};
	const fetch = vi.fn(async (path: string) =>
		Response.json({
			...session,
			workspaces: path === "/v1/session" ? first : [next],
		}),
	);
	vi.stubGlobal("fetch", fetch);
	const user = userEvent.setup();
	mount();
	(await screen.findByLabelText("Next workspaces")).focus();
	await user.keyboard("{Enter}");
	await screen.findByRole("heading", { name: next.name });
	expect(fetch.mock.calls[1]?.[0]).toBe(
		`/v1/session?after=${first.at(-1)?.id}`,
	);
	expect(document.activeElement).toBe(
		screen.getByLabelText("Previous workspaces"),
	);
	await user.keyboard("{Enter}");
	expect(await screen.findByText("Studio 99")).toBeTruthy();
	expect(fetch.mock.calls[2]?.[0]).toBe("/v1/session");
});
it("finds expired invitations on the next page, revokes them and navigates back from the empty page", async () => {
	const first = Array.from({ length: 100 }, (_, i) => ({
		id: crypto.randomUUID(),
		email: `member${i}@example.test`,
		role: "REP",
		status: "ACTIVE",
	}));
	const expired = {
		id: crypto.randomUUID(),
		role: "REP",
		email: "expired@example.test",
		status: "EXPIRED",
	};
	const path = `/v1/workspaces/${workspaces[0]?.id}/members`;
	const fetch = vi
		.fn()
		.mockImplementationOnce(base)
		.mockResolvedValueOnce(Response.json(first))
		.mockResolvedValueOnce(Response.json([expired]))
		.mockResolvedValueOnce(new Response(null, { status: 204 }))
		.mockResolvedValueOnce(Response.json([]))
		.mockResolvedValueOnce(Response.json(first));
	vi.stubGlobal("fetch", fetch);
	vi.stubGlobal("confirm", () => true);
	const user = userEvent.setup();
	mount();
	await user.click(await screen.findByLabelText("Next members"));
	await screen.findByText("Expired");
	expect(fetch.mock.calls[2]?.[0]).toBe(`${path}?after=${first.at(-1)?.id}`);
	await user.click(
		screen.getByLabelText("Revoke access for expired@example.test"),
	);
	await screen.findByText("No more members.");
	expect(fetch).toHaveBeenCalledWith(
		`${path}/${expired.id}`,
		expect.objectContaining({ method: "DELETE" }),
	);
	await user.click(screen.getByLabelText("Previous members"));
	await screen.findByText("member99@example.test");
	expect(fetch.mock.calls[5]?.[0]).toBe(path);
});
it("focuses a joined workspace using the requested workspace ID, not the new membership ID", async () => {
	const joined = {
		id: crypto.randomUUID(),
		name: "Joined",
		role: "REP",
		...zone,
	};
	const fetch = vi
		.fn()
		.mockResolvedValueOnce(Response.json({ ...session, workspaces: [] }))
		.mockResolvedValueOnce(Response.json({ id: crypto.randomUUID() }))
		.mockResolvedValueOnce(Response.json({ ...session, workspaces: [joined] }));
	vi.stubGlobal("fetch", fetch);
	const user = userEvent.setup();
	mount();
	const join = await screen.findByRole("button", { name: "Join workspace" });
	// jsdom omits dialog methods. Playwright exercises the native implementation.
	const dialog = screen.getByRole("dialog", {
		hidden: true,
	}) as HTMLDialogElement;
	dialog.showModal = () => {
		dialog.open = true;
	};
	dialog.close = () => {
		dialog.open = false;
	};
	await user.click(join);
	await user.type(screen.getByLabelText("Workspace ID"), joined.id);
	await user.keyboard("{Enter}");
	await screen.findByRole("heading", { name: "Joined" });
	expect(fetch.mock.calls[2]?.[0]).toBe(`/v1/session?focus=${joined.id}`);
});

it("keeps a draft in the selected workspace when the sidebar changes width", async () => {
	vi.stubGlobal("localStorage", {
		getItem: () => "expanded",
		setItem: vi.fn(),
	});
	const fetch = vi
		.fn()
		.mockImplementationOnce(base)
		.mockResolvedValueOnce(Response.json([]));
	vi.stubGlobal("fetch", fetch);
	const user = userEvent.setup();
	mount();
	const email = await screen.findByLabelText("Email address");
	await user.type(email, "draft@example.test");
	const collapse = screen.getByRole("button", { name: "Collapse sidebar" });
	collapse.focus();
	await user.keyboard("{Enter}");
	const expand = screen.getByRole("button", { name: "Expand sidebar" });
	expect(expand.getAttribute("aria-expanded")).toBe("false");
	await user.click(expand);
	expect(screen.getByLabelText("Email address")).toHaveProperty(
		"value",
		"draft@example.test",
	);
	expect(
		screen.getByRole("button", { name: "North" }).getAttribute("aria-current"),
	).toBe("true");
	expect(fetch).toHaveBeenCalledTimes(2);
});

it("searches and sorts the loaded page without changing the server order or crossing workspaces", async () => {
	const user = userEvent.setup();
	const records = ["Zed", "Amy"].map((name, index) => ({
		id: crypto.randomUUID(),
		name,
		domain: `${name.toLowerCase()}.example`,
		industry: "Design",
		location: "Berlin",
		serviceFit: "",
		version: 1,
		ownerId: null,
		createdAt: `2026-01-0${index + 1}T00:00:00Z`,
		archivedAt: null,
	}));
	const fetch = vi
		.fn()
		.mockImplementationOnce(base)
		.mockResolvedValueOnce(Response.json([]))
		.mockResolvedValueOnce(Response.json([]))
		.mockResolvedValueOnce(Response.json(records));
	vi.stubGlobal("fetch", fetch);
	mount();
	await user.click(await screen.findByRole("button", { name: "Accounts" }));
	await screen.findByText("Zed");
	const list = screen.getByRole("list", { name: "Accounts records" });
	const sort = screen.getByLabelText("Sort this page");
	await user.selectOptions(sort, "name");
	expect(list.firstElementChild?.textContent).toContain("Amy");
	await user.selectOptions(sort, "");
	expect(list.firstElementChild?.textContent).toContain("Zed");
	const field = screen.getByLabelText("Search records on this page");
	await user.type(field, "AMY.EXAMPLE");
	expect(screen.queryByText("Zed")).toBeNull();
	await user.type(field, "x");
	await user.click(screen.getByRole("button", { name: "Clear filters" }));
	expect(screen.getByText("Zed")).toBeTruthy();
	expect(fetch.mock.calls[2]?.[0]).toBe(
		`/v1/workspaces/${workspaces[0]?.id}/fields/accounts`,
	);
	expect(fetch).toHaveBeenCalledTimes(4);
	await user.click(screen.getByRole("button", { name: "West" }));
	expect(screen.queryByText("Zed")).toBeNull();
});

it("offers a fixed Google broker link only when the server enables it", async () => {
	vi.stubGlobal(
		"fetch",
		async () =>
			new Response(null, {
				status: 401,
				headers: { "X-CRM-Google-Login": "enabled" },
			}),
	);
	mount();
	const link = await screen.findByRole("link", {
		name: "Continue with Google",
	});
	expect(link.getAttribute("href")).toBe(
		"/oauth2/authorization/keycloak?provider=google",
	);
	expect(
		screen.getByRole("link", { name: "Sign in" }).getAttribute("href"),
	).toBe("/oauth2/authorization/keycloak");
});

it("offers fresh sign-in instead of retrying a forbidden session", async () => {
	vi.stubGlobal(
		"fetch",
		async () =>
			new Response(null, {
				status: 403,
				headers: { "X-CRM-Google-Login": "enabled" },
			}),
	);
	mount();
	expect((await screen.findByRole("alert")).textContent).toContain(
		"verified work email",
	);
	expect(
		screen
			.getByRole("link", { name: "Continue with Google" })
			.getAttribute("href"),
	).toBe("/oauth2/authorization/keycloak?provider=google");
	expect(screen.queryByText("Connection interrupted")).toBeNull();
	expect(screen.queryByText("Try again")).toBeNull();
});
