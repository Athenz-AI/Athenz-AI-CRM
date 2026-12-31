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
const stage = entry.extend({
	name: z.string(),
	probability: z.int().min(0).max(100),
	outcome: z.enum(["OPEN", "WON", "LOST"]),
});
const pipeline = entry.extend({
	name: z.string(),
	version: z.int().positive(),
	stages: z.array(stage).min(3).max(30),
});
export type Pipeline = z.infer<typeof pipeline>;
export type StageDraft = Omit<z.infer<typeof stage>, "id"> & { id?: string };
export type PipelineDraft = { name: string; stages: StageDraft[] };
const field = entry.extend({
	name: z.string(),
	type: z.enum(["TEXT", "NUMBER", "DATE", "BOOLEAN", "CHOICE"]),
	required: z.boolean(),
	options: z.array(z.string()),
	version: z.int().positive(),
});
const fieldValue = z.object({
	fieldId: z.uuid(),
	version: z.int().positive(),
	value: z.string(),
});
export type Field = z.infer<typeof field>;
export type FieldValue = z.infer<typeof fieldValue>;
const team = entry.extend({
	name: z.string(),
	version: z.int().positive(),
	memberIds: z.array(z.uuid()),
});
const access = z.object({
	ownerId: z.uuid().nullable(),
	version: z.int().positive(),
	memberIds: z.array(z.uuid()),
});
const workspace = entry.extend({
	name: z.string(),
	role,
	timeZone: z.string(),
	retentionMonths: z.int().nullable(),
	closesAt: z.iso.datetime({ offset: true }).nullable(),
	version: z.int().positive(),
});
const features = z.object({
	ai: z.boolean(),
	voice: z.boolean(),
	gmail: z.boolean(),
});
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
	features,
	canCreateWorkspaces: z.boolean(),
});
const problem = z.object({
	request_id: z.uuid(),
	code: z.string(),
	message: z.string(),
});
const leadError = problem.extend({ field: z.string() });
const recordMeta = entry.extend({
	name: z.string(),
	version: z.int(),
	ownerId: z.uuid().nullable(),
	createdAt: z.iso.datetime({ offset: true }),
	archivedAt: z.iso.datetime({ offset: true }).nullable(),
});
const closing = z.object({
	outcome: stage.shape.outcome,
	amount: z.string().nullable(),
	currency: z.string().nullable(),
	closeDate: z.string().nullable(),
	lostReason: z.string().nullable(),
});
const deal = recordMeta.omit({ name: true }).extend({
	details: z.string().nullable(),
	requirements: z.string().nullable(),
	deliveryTeam: z.string().nullable(),
	title: z.string(),
	accountId: z.uuid().nullable(),
	contactId: z.uuid().nullable(),
	pipelineId: z.uuid(),
	stageId: z.uuid(),
	stageName: z.string(),
	...closing.shape,
});
const dealHistory = closing.extend({
	version: z.int().positive(),
	fromStageId: z.uuid().nullable(),
	fromStageName: z.string().min(1).nullable(),
	toStageId: z.uuid(),
	toStageName: z.string(),
	createdAt: recordMeta.shape.createdAt,
});
export type Deal = z.infer<typeof deal>;
export type DealMove = {
	version: number;
	stageId: string;
	amount?: string;
	currency?: string;
	closeDate?: string;
	lostReason?: string;
};
export type DealDraft = {
	title: string;
	accountId?: string;
	contactId?: string;
	details?: string;
	requirements?: string;
	deliveryTeam?: string;
	pipelineId: string;
	customFields?: FieldValue[];
	unassigned?: boolean;
};
const lead = recordMeta.extend({
	company: z.string(),
	email: z.string(),
	phone: z.string(),
	domain: z.string(),
	source: z.enum(["REFERRAL", "WEBSITE", "EVENT", "OUTBOUND", "OTHER"]),
	channel: z.enum(["EMAIL", "PHONE", "WEB", "IN_PERSON", "OTHER"]),
	provenance: z.string(),
	permissionBasis: z.enum([
		"UNKNOWN",
		"CONSENT_RECORDED",
		"OTHER_BASIS_RECORDED",
		"DO_NOT_CONTACT",
	]),
	verification: z.enum(["UNVERIFIED"]),
	merged: z.boolean(),
	converted: z.boolean(),
	possibleDuplicate: z.boolean(),
	optedOut: z.boolean(),
});
const account = recordMeta.extend({
	domain: z.string(),
	industry: z.string(),
	location: z.string(),
	serviceFit: z.string(),
});
const contact = recordMeta.extend({
	email: z.string(),
	phone: z.string(),
	accountId: z.uuid().nullable(),
	provenance: z.string(),
	optedOut: z.boolean(),
});
const leadMerged = z.object({ sourceId: z.uuid(), survivorId: z.uuid() });
const conversion = z.object({
	leadId: z.uuid(),
	version: z.int().positive(),
	status: z.enum(["NEW", "QUALIFIED", "CONVERTED"]),
	accountId: z.uuid().nullable(),
	contactId: z.uuid().nullable(),
	dealId: z.uuid().nullable(),
});
export type ConversionView = z.infer<typeof conversion>;
export type ConversionDraft = {
	version: number;
	pipelineId: string;
	dealTitle: string;
	accountId?: string;
	contactId?: string;
	accountCustomFields?: FieldValue[];
	contactCustomFields?: FieldValue[];
	dealCustomFields?: FieldValue[];
};
const duplicateCandidate = entry.extend({
	name: z.string(),
	company: z.string(),
	reason: z.enum([
		"SAME_EMAIL",
		"SAME_PHONE",
		"SAME_DOMAIN",
		"SAME_COMPANY",
		"SIMILAR_COMPANY",
	]),
});
export type LeadInput = Omit<
	z.infer<typeof lead>,
	| Exclude<keyof z.infer<typeof recordMeta>, "name">
	| "verification"
	| "possibleDuplicate"
	| "merged"
	| "converted"
	| "optedOut"
> & { unassigned?: boolean; customFields?: FieldValue[] };
export type Lead = z.infer<typeof lead>;
export type Account = z.infer<typeof account>;
export type Contact = z.infer<typeof contact>;
export type CustomerKind = "accounts" | "contacts";
export type Profile = Pick<
	Lead,
	"name" | "company" | "email" | "phone" | "domain"
> & { customFields?: FieldValue[] };
export type RecordFilters = {
	state: "ACTIVE" | "ARCHIVED" | "ALL";
	ownership: "ALL" | "UNASSIGNED";
	after?: string;
};
export const recordPageSize = 25;
export type Role = z.infer<typeof role>;
export type Workspace = z.infer<typeof workspace>;
export type Session = z.infer<typeof session>;
export type Member = z.infer<typeof members>[number];
export type TeamView = z.infer<typeof team>;
export type RecordAccess = z.infer<typeof access>;
export type AccessKind = CustomerKind | "leads" | "deals";

export class ApiError extends Error {
	constructor(
		readonly status: number,
		request?: string,
		readonly detail?: { field: string; message: string },
		readonly googleLogin = false,
	) {
		const messages: Record<number, string> = {
			400: "Check the details and try again.",
			401: "Your session expired. Sign in again.",
			403: "Access denied. Refresh to check your permissions.",
			404: "No matching record is available.",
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
	return (await respond(path, schema, init)).data;
}
async function listed<T>(
	path: string,
	schema: z.ZodType<T[]>,
	signal: AbortSignal,
): Promise<Paged<T>> {
	const { data, response } = await respond(path, schema, { signal });
	const next = response.headers.get("X-Next-Cursor") ?? undefined;
	return Object.assign(data, { next });
}
async function send(path: string, init: RequestInit) {
	const response = await fetch(path, {
		credentials: "same-origin",
		cache: "no-store",
		redirect: "error",
		...init,
	});
	if (!response.ok) {
		const payload: unknown = await response.json().catch(() => null);
		const issue = problem.safeParse(payload);
		const validation = leadError.safeParse(payload);
		throw new ApiError(
			response.status,
			issue.data?.request_id,
			validation.data &&
				["INVALID_LEAD", "INVALID_CUSTOMER", "INVALID_FIELD"].includes(
					validation.data.code,
				)
				? validation.data
				: issue.data?.code === "LIMIT_REACHED"
					? { field: "", message: issue.data.message }
					: undefined,
			(response.status === 401 || response.status === 403) &&
				response.headers.get("X-CRM-Google-Login") === "enabled",
		);
	}
	return response;
}
async function respond<T>(
	path: string,
	schema: z.ZodType<T>,
	init: RequestInit,
) {
	const response = await send(path, init);
	const result = schema.safeParse(
		response.status === 204 ? undefined : await response.json(),
	);
	if (!result.success) throw new ApiError(502);
	return { data: result.data, response };
}
type Action =
	| { path: string; body: object; key: string }
	| { path: string; method: "DELETE" | "POST" };
export type Cursor = { after: string } | { focus: string } | undefined;
function query(cursor: Cursor) {
	return cursor ? `?${new URLSearchParams(cursor)}` : "";
}
function keyed(csrf: string, key: string) {
	return {
		"X-CSRF-TOKEN": csrf,
		"Content-Type": "application/json",
		"Idempotency-Key": key,
	};
}
function recordQuery({ state, ownership, after }: RecordFilters) {
	const params = new URLSearchParams({
		state,
		ownership,
		limit: String(recordPageSize),
	});
	if (after) params.set("after", after);
	return `?${params}`;
}
function updateRecord<T>(
	path: string,
	schema: z.ZodType<T>,
	method: "PATCH" | "PUT" | "POST",
	body: object,
	csrf: string,
) {
	return request(path, schema, {
		method,
		headers: { "X-CSRF-TOKEN": csrf, "Content-Type": "application/json" },
		body: JSON.stringify(body),
	});
}
const agentRun = entry.extend({
	status: z.enum([
		"QUEUED",
		"RUNNING",
		"REVIEW",
		"APPROVED",
		"REJECTED",
		"CANCELLED",
		"FAILED",
	]),
	draft: z.string(),
	revision: z.string(),
	version: z.int(),
	dueAt: z.iso.datetime({ offset: true }),
	createdAt: z.iso.datetime({ offset: true }),
	model: z.string(),
	tokens: z.int(),
	failure: z.enum([
		"",
		"MODEL_UNAVAILABLE",
		"INVALID_OUTPUT",
		"RECORD_CHANGED",
		"ACCESS_LOST",
		"TIMED_OUT",
	]),
});
const agentActivity = entry.extend({
	record: z.uuid(),
	title: z.string(),
	mode: z.string(),
	status: z.string(),
	dueAt: z.iso.datetime({ offset: true }),
	version: z.int(),
});
const voiceAnswer = z.object({
	heard: z.string(),
	reply: z.string(),
	wav: z.string(),
	handoff: z.boolean(),
	optOut: z.boolean(),
});
const outreachStatus = z.object({
	optedOut: z.boolean(),
	cancelledRuns: z.int(),
	inFlight: z.int(),
});
const outreachEvent = entry.extend({
	operation: z.enum(["OPTED_OUT", "RESTORED"]),
	channel: z.string(),
	reason: z.string(),
	evidence: z.string(),
	actor: z.string(),
	createdAt: z.iso.datetime({ offset: true }),
});
export type OutreachKind = "leads" | "contacts";
const salesKind = z.enum(["leads", "accounts", "contacts", "deals"]);
export type SalesKind = z.infer<typeof salesKind>;
const timestamp = z.iso.datetime({ offset: true });
const contactCandidate = entry.extend({
	kind: z.enum(["contacts", "leads"]),
	name: z.string(),
	detail: z.string(),
	reason: z.enum(["SAME_EMAIL", "SAME_PHONE", "SAME_COMPANY", "SIMILAR_NAME"]),
});
const activity = entry.extend({
	kind: salesKind,
	recordId: z.uuid(),
	type: z.enum(["NOTE", "CALL", "MEETING"]),
	subject: z.string(),
	body: z.string(),
	occurredAt: timestamp,
	actor: z.string(),
	createdAt: timestamp,
});
const task = entry.extend({
	title: z.string(),
	details: z.string(),
	type: z.enum(["CALL", "EMAIL", "MEETING", "TODO"]),
	priority: z.enum(["LOW", "NORMAL", "HIGH"]),
	dueDate: z.iso.date(),
	status: z.enum(["OPEN", "DONE", "CANCELLED"]),
	overdue: z.boolean(),
	assigneeId: z.uuid(),
	assignee: z.string(),
	kind: salesKind.nullable(),
	recordId: z.uuid().nullable(),
	recordTitle: z.string().nullable(),
	createdAt: timestamp,
	completedAt: timestamp.nullable(),
	version: z.int().positive(),
});
export type Task = z.infer<typeof task>;
export type TaskInput = Pick<
	Task,
	"title" | "details" | "type" | "priority" | "dueDate" | "assigneeId"
>;
export type TaskFilters = {
	status: Task["status"] | "ALL";
	due: "ALL" | "OVERDUE" | "TODAY" | "UPCOMING";
	owner: "MINE" | "ALL";
	kind?: SalesKind;
	record?: string;
	after?: string;
};
const assignee = entry.extend({ email: z.string() });
const taskCounts = z.object({
	overdue: z.int(),
	today: z.int(),
	upcoming: z.int(),
});
const searchHit = entry.extend({
	title: z.string(),
	detail: z.string(),
	archived: z.boolean(),
});
const searchGroup = z.object({
	kind: salesKind,
	total: z.int(),
	hits: z.array(searchHit),
});
const importJob = entry.extend({
	fileName: z.string(),
	headers: z.array(z.string()),
	status: z.enum([
		"UPLOADED",
		"CHECKED",
		"QUEUED",
		"RUNNING",
		"DONE",
		"FAILED",
		"CANCELLED",
	]),
	total: z.int(),
	valid: z.int(),
	invalid: z.int(),
	duplicates: z.int(),
	optedOut: z.int(),
	imported: z.int(),
	rejected: z.int(),
	failure: z.enum(["", "ACCESS_LOST", "TIMED_OUT", "LIMIT_REACHED"]),
	createdAt: timestamp,
	finishedAt: timestamp.nullable(),
	version: z.int().positive(),
});
export type ImportJob = z.infer<typeof importJob>;
const importRow = z.object({
	rowNumber: z.int().positive(),
	state: z.string(),
	field: z.string(),
	message: z.string(),
	cells: z.array(z.string()),
});
const auditEvent = entry.extend({
	at: timestamp,
	operation: z.string(),
	kind: z.string(),
	resourceId: z.uuid(),
	person: z.string(),
	changedFields: z.array(z.string()),
	detail: z.string(),
	requestId: z.uuid().nullable(),
});
const workspaceUse = z.object({
	records: z.int(),
	recordLimit: z.int(),
	members: z.int(),
	memberLimit: z.int(),
});
const stageTotal = z.object({
	pipeline: z.string(),
	stage: z.string(),
	deals: z.int(),
});
const revenue = z.object({
	currency: z.string(),
	amount: z.string(),
	deals: z.int(),
});
const sourceTotal = z.object({
	source: z.string(),
	leads: z.int(),
	converted: z.int(),
});
const staleDeal = entry.extend({
	title: z.string(),
	stage: z.string(),
	lastActivity: z.iso.date(),
});
const dashboard = z.object({
	from: z.iso.date(),
	to: z.iso.date(),
	open: z.array(stageTotal),
	won: z.array(revenue),
	wonDeals: z.int(),
	lostDeals: z.int(),
	sources: z.array(sourceTotal),
	overdueTasks: z.int(),
	staleDeals: z.int(),
	stale: z.array(staleDeal),
});
/** One page of a list. `next` is the signed position of the following page. */
export type Paged<T> = T[] & { next?: string };
const agentAudio = z.object({ wav: z.string() });
export type AgentRun = z.infer<typeof agentRun>;
const mailbox = z.object({
	available: z.boolean(),
	connected: z.boolean(),
	sender: z.string(),
});
const mailLink = z.object({ url: z.string() });
const delivery = z.object({ state: z.string(), recipient: z.string() });
export const api = {
	mailbox: (workspace: string, signal: AbortSignal) =>
		request(`/v1/workspaces/${workspace}/gmail`, mailbox, { signal }),
	connectMailbox: (workspace: string, csrf: string) =>
		request(`/v1/workspaces/${workspace}/gmail/connect`, mailLink, {
			method: "POST",
			headers: { "X-CSRF-TOKEN": csrf },
		}),
	disconnectMailbox: (workspace: string, csrf: string) =>
		request(`/v1/workspaces/${workspace}/gmail`, z.undefined(), {
			method: "DELETE",
			headers: { "X-CSRF-TOKEN": csrf },
		}),
	delivery: (workspace: string, id: string, run: string, signal: AbortSignal) =>
		request(`/v1/workspaces/${workspace}/agents/${id}/${run}/email`, delivery, {
			signal,
		}),
	approveFollowUp: (
		workspace: string,
		id: string,
		run: string,
		body: { draft: string; recipient: string; evidence: string },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${workspace}/agents/${id}/${run}/email`,
			delivery,
			"POST",
			body,
			csrf,
		),

	agentActivity: (workspace: string, signal: AbortSignal) =>
		request(
			`/v1/workspaces/${workspace}/agents`,
			z.array(agentActivity).max(30),
			{ signal },
		),
	agentHistory: (
		workspace: string,
		id: string,
		mode: string,
		signal: AbortSignal,
	) =>
		request(
			`/v1/workspaces/${workspace}/agents/${id}?mode=${mode}`,
			z.array(agentRun).max(20),
			{ signal },
		),
	converse: (
		workspace: string,
		id: string,
		run: string,
		body: { pcm: string; context: string; consent: boolean },
		csrf: string,
		signal: AbortSignal,
	) =>
		request(
			`/v1/workspaces/${workspace}/agents/${id}/${run}/conversation`,
			voiceAnswer,
			{
				method: "POST",
				body: JSON.stringify(body),
				headers: { "Content-Type": "application/json", "X-CSRF-TOKEN": csrf },
				signal,
			},
		),
	renderVoice: (workspace: string, id: string, run: string, csrf: string) =>
		request(
			`/v1/workspaces/${workspace}/agents/${id}/${run}/voice`,
			agentAudio,
			{ method: "POST", headers: { "X-CSRF-TOKEN": csrf } },
		),
	startAgent: (
		workspace: string,
		id: string,
		body: { mode: string; version: number; delayMinutes: number },
		key: string,
		csrf: string,
	) =>
		request(`/v1/workspaces/${workspace}/agents/${id}`, agentRun, {
			method: "POST",
			body: JSON.stringify(body),
			headers: {
				"Idempotency-Key": key,
				"X-CSRF-TOKEN": csrf,
				"Content-Type": "application/json",
			},
		}),
	reviewAgent: (
		workspace: string,
		id: string,
		run: string,
		body: { mode: string; decision: string; draft: string },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${workspace}/agents/${id}/${run}`,
			agentRun,
			"POST",
			body,
			csrf,
		),

	deals: (
		workspace: string,
		filters: RecordFilters,
		pipelineId: string,
		stageId: string,
		signal: AbortSignal,
	) => {
		const params = new URLSearchParams(recordQuery(filters));
		params.set("pipelineId", pipelineId);
		if (stageId) params.set("stageId", stageId);
		return listed(
			`/v1/workspaces/${workspace}/deals?${params}`,
			z.array(deal).max(recordPageSize),
			signal,
		);
	},
	deal: (workspace: string, id: string, signal: AbortSignal) =>
		request(`/v1/workspaces/${workspace}/deals/${id}`, deal, { signal }),
	dealHistory: (
		workspace: string,
		id: string,
		after: number | undefined,
		signal: AbortSignal,
	) =>
		request(
			`/v1/workspaces/${workspace}/deals/${id}/history${after ? `?after=${after}` : ""}`,
			z.array(dealHistory).max(100),
			{ signal },
		),
	createDeal: (
		workspace: string,
		draft: DealDraft,
		key: string,
		csrf: string,
	) =>
		request(`/v1/workspaces/${workspace}/deals`, deal, {
			method: "POST",
			headers: {
				"X-CSRF-TOKEN": csrf,
				"Content-Type": "application/json",
				"Idempotency-Key": key,
			},
			body: JSON.stringify(draft),
		}),
	editDeal: (
		workspace: string,
		id: string,
		body: { version: number; title: string; customFields?: FieldValue[] },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${workspace}/deals/${id}`,
			deal,
			"PUT",
			body,
			csrf,
		),
	moveDeal: (workspace: string, id: string, body: DealMove, csrf: string) =>
		updateRecord(
			`/v1/workspaces/${workspace}/deals/${id}`,
			deal,
			"PATCH",
			body,
			csrf,
		),
	archiveDeal: (workspace: string, id: string, version: number, csrf: string) =>
		updateRecord(
			`/v1/workspaces/${workspace}/deals/${id}/archive`,
			deal,
			"POST",
			{ version },
			csrf,
		),

	conversion: (workspace: string, lead: string, signal: AbortSignal) =>
		request(
			`/v1/workspaces/${workspace}/leads/${lead}/conversion`,
			conversion,
			{ signal },
		),
	qualify: (workspace: string, lead: string, version: number, csrf: string) =>
		updateRecord(
			`/v1/workspaces/${workspace}/leads/${lead}/qualification`,
			conversion,
			"POST",
			{ version },
			csrf,
		),
	convert: (
		workspace: string,
		lead: string,
		draft: ConversionDraft,
		key: string,
		csrf: string,
	) =>
		request(
			`/v1/workspaces/${workspace}/leads/${lead}/conversion`,
			conversion,
			{
				method: "POST",
				headers: {
					"X-CSRF-TOKEN": csrf,
					"Content-Type": "application/json",
					"Idempotency-Key": key,
				},
				body: JSON.stringify(draft),
			},
		),
	pipelines: (workspace: string, signal: AbortSignal, cursor: Cursor) =>
		request(
			`/v1/workspaces/${workspace}/pipelines${query(cursor)}`,
			z.array(pipeline).max(100),
			{ signal },
		),
	createPipeline: (
		workspace: string,
		draft: PipelineDraft,
		key: string,
		csrf: string,
	) =>
		request(`/v1/workspaces/${workspace}/pipelines`, pipeline, {
			method: "POST",
			headers: {
				"X-CSRF-TOKEN": csrf,
				"Content-Type": "application/json",
				"Idempotency-Key": key,
			},
			body: JSON.stringify(draft),
		}),
	editPipeline: (
		workspace: string,
		id: string,
		body: PipelineDraft & { version: number },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${workspace}/pipelines/${id}`,
			pipeline,
			"PUT",
			body,
			csrf,
		),
	fields: (workspace: string, kind: AccessKind, signal: AbortSignal) =>
		request(`/v1/workspaces/${workspace}/fields/${kind}`, z.array(field), {
			signal,
		}),
	fieldValues: (
		workspace: string,
		kind: AccessKind,
		record: string,
		signal: AbortSignal,
	) =>
		request(
			`/v1/workspaces/${workspace}/fields/${kind}/records/${record}`,
			z.array(fieldValue),
			{ signal },
		),
	createField: (
		workspace: string,
		kind: AccessKind,
		draft: Omit<Field, "id" | "version">,
		key: string,
		csrf: string,
	) =>
		request(`/v1/workspaces/${workspace}/fields/${kind}`, field, {
			method: "POST",
			headers: {
				"X-CSRF-TOKEN": csrf,
				"Content-Type": "application/json",
				"Idempotency-Key": key,
			},
			body: JSON.stringify(draft),
		}),
	editField: (
		workspace: string,
		kind: AccessKind,
		id: string,
		body: Omit<Field, "id">,
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${workspace}/fields/${kind}/${id}`,
			field,
			"PUT",
			body,
			csrf,
		),
	teams: (workspace: string, signal: AbortSignal, cursor: Cursor) =>
		request(
			`/v1/workspaces/${workspace}/teams${query(cursor)}`,
			z.array(team).max(100),
			{ signal },
		),
	createTeam: (
		workspace: string,
		body: Pick<TeamView, "name" | "memberIds">,
		key: string,
		csrf: string,
	) =>
		request(`/v1/workspaces/${workspace}/teams`, team, {
			method: "POST",
			headers: {
				"X-CSRF-TOKEN": csrf,
				"Content-Type": "application/json",
				"Idempotency-Key": key,
			},
			body: JSON.stringify(body),
		}),
	editTeam: (
		workspace: string,
		id: string,
		body: Omit<TeamView, "id">,
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${workspace}/teams/${id}`,
			team,
			"PUT",
			body,
			csrf,
		),
	access: (
		workspace: string,
		kind: AccessKind,
		id: string,
		signal: AbortSignal,
	) =>
		request(`/v1/workspaces/${workspace}/access/${kind}/${id}`, access, {
			signal,
		}),
	saveAccess: (
		workspace: string,
		kind: AccessKind,
		id: string,
		body: RecordAccess,
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${workspace}/access/${kind}/${id}`,
			access,
			"PUT",
			body,
			csrf,
		),
	mergeLead: (
		workspace: string,
		source: string,
		survivor: string,
		key: string,
		csrf: string,
	) =>
		request(`/v1/workspaces/${workspace}/leads/${source}/merge`, leadMerged, {
			method: "POST",
			headers: {
				"X-CSRF-TOKEN": csrf,
				"Idempotency-Key": key,
				"Content-Type": "application/json",
			},
			body: JSON.stringify({ survivorId: survivor, confirmation: "MERGE" }),
		}),

	leadCandidates: (workspace: string, lead: string, signal: AbortSignal) =>
		request(
			`/v1/workspaces/${workspace}/leads/${lead}/candidates`,
			z.array(duplicateCandidate).max(10),
			{ signal },
		),

	leads: (id: string, filters: RecordFilters, signal: AbortSignal) =>
		listed(
			`/v1/workspaces/${id}/leads${recordQuery(filters)}`,
			z.array(lead).max(recordPageSize),
			signal,
		),
	editLead: (
		id: string,
		record: string,
		profile: Profile,
		version: number,
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/leads/${record}`,
			lead,
			"PATCH",
			{ ...profile, version },
			csrf,
		),
	configureWorkspace: (
		id: string,
		body: { version: number; timeZone: string },
		csrf: string,
	) => updateRecord(`/v1/workspaces/${id}`, workspace, "PATCH", body, csrf),
	lead: (id: string, record: string, signal: AbortSignal) =>
		request(`/v1/workspaces/${id}/leads/${record}`, lead, { signal }),
	dashboard: (id: string, days: number, signal: AbortSignal) =>
		request(`/v1/workspaces/${id}/dashboard?days=${days}`, dashboard, {
			signal,
		}),
	workspaceUse: (id: string, signal: AbortSignal) =>
		request(`/v1/workspaces/${id}/usage`, workspaceUse, { signal }),
	erasePerson: (id: string, kind: OutreachKind, record: string, csrf: string) =>
		updateRecord(
			`/v1/workspaces/${id}/erasures/${kind}/${record}`,
			z.undefined(),
			"POST",
			{ confirmation: "ERASE" },
			csrf,
		),
	setRetention: (
		id: string,
		body: { version: number; months: number | null },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/retention`,
			workspace,
			"PUT",
			body,
			csrf,
		),
	closeWorkspace: (
		id: string,
		body: { version: number; confirmation: string },
		csrf: string,
	) =>
		updateRecord(`/v1/workspaces/${id}/closure`, workspace, "POST", body, csrf),
	cancelClosure: (id: string, version: number, csrf: string) =>
		updateRecord(
			`/v1/workspaces/${id}/closure/cancel`,
			workspace,
			"POST",
			{ version },
			csrf,
		),
	exportWorkspace: async (id: string, csrf: string) =>
		(
			await send(`/v1/workspaces/${id}/archive`, {
				method: "POST",
				headers: { "X-CSRF-TOKEN": csrf },
			})
		).blob(),
	contactCandidates: (id: string, record: string, signal: AbortSignal) =>
		request(
			`/v1/workspaces/${id}/contacts/${record}/candidates`,
			z.array(contactCandidate).max(10),
			{ signal },
		),
	timeline: (
		id: string,
		kind: SalesKind,
		record: string,
		after: string | undefined,
		signal: AbortSignal,
	) =>
		listed(
			`/v1/workspaces/${id}/activities/${kind}/${record}${after ? `?after=${after}` : ""}`,
			z.array(activity),
			signal,
		),
	addActivity: (
		id: string,
		kind: SalesKind,
		record: string,
		body: object,
		key: string,
		csrf: string,
	) =>
		request(`/v1/workspaces/${id}/activities/${kind}/${record}`, activity, {
			method: "POST",
			headers: keyed(csrf, key),
			body: JSON.stringify(body),
		}),
	tasks: (id: string, filters: TaskFilters, signal: AbortSignal) =>
		listed(
			`/v1/workspaces/${id}/tasks?${new URLSearchParams(
				Object.entries(filters).filter(
					(pair): pair is [string, string] => !!pair[1],
				),
			)}`,
			z.array(task),
			signal,
		),
	taskCounts: (id: string, owner: TaskFilters["owner"], signal: AbortSignal) =>
		request(`/v1/workspaces/${id}/task-counts?owner=${owner}`, taskCounts, {
			signal,
		}),
	assignees: (id: string, signal: AbortSignal) =>
		request(`/v1/workspaces/${id}/assignees`, z.array(assignee).max(200), {
			signal,
		}),
	createTask: (id: string, body: object, key: string, csrf: string) =>
		request(`/v1/workspaces/${id}/tasks`, task, {
			method: "POST",
			headers: keyed(csrf, key),
			body: JSON.stringify(body),
		}),
	editTask: (
		id: string,
		record: string,
		body: TaskInput & { version: number },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/tasks/${record}`,
			task.optional(),
			"PUT",
			body,
			csrf,
		),
	moveTask: (
		id: string,
		record: string,
		body: { version: number; status: Task["status"] },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/tasks/${record}`,
			task,
			"PATCH",
			body,
			csrf,
		),
	search: (
		id: string,
		body: { text: string; kind?: SalesKind },
		csrf: string,
		signal: AbortSignal,
	) =>
		request(`/v1/workspaces/${id}/search`, z.array(searchGroup).max(4), {
			method: "POST",
			headers: { "X-CSRF-TOKEN": csrf, "Content-Type": "application/json" },
			body: JSON.stringify(body),
			signal,
		}),
	imports: (id: string, signal: AbortSignal) =>
		request(`/v1/workspaces/${id}/imports`, z.array(importJob).max(20), {
			signal,
		}),
	uploadImport: (id: string, file: File, key: string, csrf: string) =>
		request(`/v1/workspaces/${id}/imports`, importJob, {
			method: "POST",
			headers: {
				...keyed(csrf, key),
				"Content-Type": "text/csv",
				"X-File-Name": encodeURIComponent(file.name),
			},
			body: file,
		}),
	importAction: (
		id: string,
		job: string,
		action: "check" | "start" | "cancel" | "retry",
		body: object,
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/imports/${job}/${action}`,
			importJob,
			"POST",
			body,
			csrf,
		),
	importRows: (
		id: string,
		job: string,
		state: string,
		after: string | undefined,
		signal: AbortSignal,
	) =>
		listed(
			`/v1/workspaces/${id}/imports/${job}/rows?state=${state}${after ? `&after=${after}` : ""}`,
			z.array(importRow),
			signal,
		),
	exportRecords: async (
		id: string,
		kind: SalesKind,
		state: string,
		csrf: string,
	) =>
		(
			await send(`/v1/workspaces/${id}/exports/${kind}`, {
				method: "POST",
				headers: { "X-CSRF-TOKEN": csrf, "Content-Type": "application/json" },
				body: JSON.stringify({ state }),
			})
		).blob(),
	audit: (
		id: string,
		area: string,
		after: string | undefined,
		signal: AbortSignal,
	) =>
		listed(
			`/v1/workspaces/${id}/audit?${new URLSearchParams({
				...(area && { area }),
				...(after && { after }),
			})}`,
			z.array(auditEvent),
			signal,
		),
	changePermission: (
		id: string,
		record: string,
		body: { version: number; permissionBasis: string; evidence: string },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/leads/${record}/permission`,
			lead,
			"PATCH",
			body,
			csrf,
		),
	outreachHistory: (
		id: string,
		kind: OutreachKind,
		record: string,
		signal: AbortSignal,
	) =>
		request(
			`/v1/workspaces/${id}/outreach/${kind}/${record}`,
			z.array(outreachEvent).max(100),
			{ signal },
		),
	optOut: (
		id: string,
		kind: OutreachKind,
		record: string,
		body: { channel: string; reason: string },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/outreach/${kind}/${record}/opt-out`,
			outreachStatus,
			"POST",
			body,
			csrf,
		),
	restoreOutreach: (
		id: string,
		kind: OutreachKind,
		record: string,
		body: { reason: string; evidence: string },
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/outreach/${kind}/${record}/restore`,
			outreachStatus,
			"POST",
			body,
			csrf,
		),
	archiveLead: (id: string, record: string, version: number, csrf: string) =>
		updateRecord(
			`/v1/workspaces/${id}/leads/${record}/archive`,
			lead,
			"POST",
			{ version },
			csrf,
		),
	accounts: (id: string, filters: RecordFilters, signal: AbortSignal) =>
		listed(
			`/v1/workspaces/${id}/accounts${recordQuery(filters)}`,
			z.array(account).max(recordPageSize),
			signal,
		),
	contacts: (id: string, filters: RecordFilters, signal: AbortSignal) =>
		listed(
			`/v1/workspaces/${id}/contacts${recordQuery(filters)}`,
			z.array(contact).max(recordPageSize),
			signal,
		),
	customer: (
		id: string,
		kind: CustomerKind,
		record: string,
		signal: AbortSignal,
	) =>
		request(
			`/v1/workspaces/${id}/${kind}/${record}`,
			z.union([account, contact]),
			{ signal },
		),
	editCustomer: (
		id: string,
		kind: CustomerKind,
		record: string,
		body: object,
		version: number,
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/${kind}/${record}`,
			z.union([account, contact]),
			"PUT",
			{ ...body, version },
			csrf,
		),
	archiveCustomer: (
		id: string,
		kind: CustomerKind,
		record: string,
		version: number,
		csrf: string,
	) =>
		updateRecord(
			`/v1/workspaces/${id}/${kind}/${record}/archive`,
			z.union([account, contact]),
			"POST",
			{ version },
			csrf,
		),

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
	MailStatus: mailbox,
	MailLink: mailLink,
	Delivery: delivery,
	AgentActivity: agentActivity,
	AgentRun: agentRun,
	AgentAudio: agentAudio,
	VoiceAnswer: voiceAnswer,
	OutreachStatus: outreachStatus,
	ContactCandidate: contactCandidate,
	Dashboard: dashboard,
	StageTotal: stageTotal,
	Revenue: revenue,
	SourceTotal: sourceTotal,
	StaleDeal: staleDeal,
	WorkspaceUse: workspaceUse,
	ActivityView: activity,
	TaskView: task,
	Assignee: assignee,
	TaskCounts: taskCounts,
	SearchHit: searchHit,
	SearchGroup: searchGroup,
	ImportView: importJob,
	ImportRow: importRow,
	AuditEvent: auditEvent,
	OutreachEvent: outreachEvent,
	DealView: deal,
	DealHistory: dealHistory,
	ConversionView: conversion,
	PipelineView: pipeline,
	StageView: stage,
	FieldView: field,
	FieldValue: fieldValue,
	TeamView: team,
	RecordAccess: access,
	Session: session,
	Workspace: workspace,
	Features: features,
	Member: members.element,
	Created: entry,
	Error: problem,
	LeadView: lead,
	LeadCreated: entry,
	LeadError: leadError,
	DuplicateCandidate: duplicateCandidate,
	LeadMerged: leadMerged,
	AccountView: account,
	ContactView: contact,
	CustomerCreated: entry,
	CustomerError: leadError,
};
