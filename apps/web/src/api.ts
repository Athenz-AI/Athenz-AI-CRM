import { z } from "zod";

const role = z.enum([
	"OWNER",
	"ADMIN",
	"MANAGER",
	"REP",
	"DELIVERY",
	"READ_ONLY",
]);
const entry = z.object({ id: z.uuid() });
const workspace = entry.extend({ name: z.string(), role });
const members = z.array(
	entry.extend({
		email: z.string(),
		role,
		status: z.enum(["ACTIVE", "INVITED", "EXPIRED"]),
	}),
);
const session = z.object({
	email: z.string(),
	csrf: z.string().min(1),
	workspaces: z.array(workspace),
});
const problem = z.object({
	request_id: z.uuid(),
	code: z.string(),
	message: z.string(),
});
export type Role = z.infer<typeof role>;
export type Workspace = z.infer<typeof workspace>;
export type Session = z.infer<typeof session>;
export type Member = z.infer<typeof members>[number];

export class ApiError extends Error {
	constructor(
		readonly status: number,
		request?: string,
	) {
		const messages: Record<number, string> = {
			400: "Check the details and try again.",
			401: "Your session expired. Sign in again.",
			403: "Access denied. Refresh to check your permissions.",
			404: "No matching workspace or invitation available.",
			409: "This request conflicts with an existing record. Refresh to check.",
			429: "Too many requests. Please try again later.",
		};
		super(
			(messages[status] ??
				"Request failed. Refresh to check the current state.") +
				(request ? ` Reference ${request}` : ""),
		);
	}
}

async function request<T>(
	path: string,
	schema: z.ZodType<T>,
	init: RequestInit = {},
): Promise<T> {
	const response = await fetch(path, {
		credentials: "same-origin",
		cache: "no-store",
		redirect: "error",
		...init,
	});
	if (!response.ok) {
		const issue = problem.safeParse(await response.json().catch(() => null));
		throw new ApiError(response.status, issue.data?.request_id);
	}
	const result = schema.safeParse(
		response.status === 204 ? undefined : await response.json(),
	);
	if (!result.success) throw new ApiError(502);
	return result.data;
}
type Action =
	| { path: string; body: object; key: string }
	| { path: string; method: "DELETE" | "POST" };
export type Cursor = { after: string } | { focus: string } | undefined;
function query(cursor: Cursor) {
	return cursor ? `?${new URLSearchParams(cursor)}` : "";
}
export const api = {
	session: (signal: AbortSignal, cursor: Cursor) =>
		request(`/v1/session${query(cursor)}`, session, { signal }),
	members: (id: string, signal: AbortSignal, cursor: Cursor) =>
		request(`/v1/workspaces/${id}/members${query(cursor)}`, members, {
			signal,
		}),
	mutate: (csrf: string, action: Action) => {
		const headers = { "X-CSRF-TOKEN": csrf };
		if ("body" in action)
			return request(action.path, entry, {
				method: "POST",
				headers: {
					...headers,
					"Content-Type": "application/json",
					"Idempotency-Key": action.key,
				},
				body: JSON.stringify(action.body),
			});
		return request(action.path, z.undefined(), {
			method: action.method,
			headers,
		});
	},
};

export const wireSchemas = {
	Session: session,
	Workspace: workspace,
	Member: members.element,
	Created: entry,
	Error: problem,
};
