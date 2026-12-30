import { useQuery } from "@tanstack/react-query";
import {
	ClipboardCheck,
	FileText,
	Headphones,
	ListChecks,
	Mail,
	ScanLine,
} from "lucide-react";
import { useState } from "react";
import { type Mode, plan, replies, type Work } from "./agentRules";
import { api, type Deal, type Lead, type Session, type Workspace } from "./api";
import { usePipelinePages } from "./Conversion";
import { RecordFields, useScope } from "./Fields";
import { Gmail } from "./Gmail";
import { OptOutForm } from "./Outreach";
import { Playback } from "./Playback";
import { RecordError, RecordPager, useRecordPages } from "./RecordControls";
import { RunPanel } from "./RunPanel";

const modes = [
	[
		"Enquiry",
		ScanLine,
		"Find missing details and prepare discovery questions.",
	],
	[
		"Email",
		Mail,
		"Review due follow-ups, verify the address and approve an email for delivery.",
	],
	[
		"Voice",
		Headphones,
		"Rehearse due phone follow-ups using sample client responses. Approve a script to host an audio call.",
	],
	[
		"Proposal",
		FileText,
		"Draft a scope for each open deal. Confirm pricing separately from client budgets.",
	],
	[
		"Project manager",
		ListChecks,
		"Review upcoming deadlines and overdue milestones on won projects.",
	],
	[
		"Handover",
		ClipboardCheck,
		"Prepare acceptance and transfer checklists from testing onwards.",
	],
] as const;
export function Agents({
	workspace,
	session,
}: {
	workspace: Workspace;
	session: Session;
}) {
	const [mode, set] = useState<Mode>("Enquiry");
	const [history, showHistory] = useState(false);
	const [record, choose] = useState("");
	const activity = useQuery({
		queryKey: ["agent-activity", workspace.id, session.email],
		queryFn: ({ signal }) => api.agentActivity(workspace.id, signal),
		gcTime: 0,
		refetchInterval: history ? 15000 : false,
	});
	const leads = ["Enquiry", "Email", "Voice"].includes(mode);
	return (
		<section aria-label="Studio agents">
			<div className="settings-heading">
				<div className="title-line">
					<h2>Agents</h2>
					<span className="role-label">Local AI</span>
				</div>
				<button
					type="button"
					aria-expanded={history}
					onClick={() => {
						choose("");
						showHistory(!history);
						if (!history) activity.refetch();
					}}
				>
					Run history
				</button>
			</div>
			{history && (
				<section className="panel agent-desk" aria-label="Recent runs">
					<h3>My recent runs</h3>
					<p className="studio-note">
						Up to 30 runs in this workspace. Scheduled and running jobs appear
						first.
					</p>
					<RecordError error={activity.error} />
					{activity.isPending && <p role="status">Loading runs…</p>}
					{activity.isSuccess && !activity.data.length && <p>No runs yet.</p>}
					{activity.isSuccess &&
						activity.data.map((row) => {
							const agent = modes.find(
								([name]) =>
									(name === "Project manager"
										? "PROJECT"
										: name.toUpperCase()) === row.mode,
							)?.[0];
							if (!agent) return null;
							const isLead = ["Enquiry", "Email", "Voice"].includes(agent);
							return (
								<div key={row.id}>
									<div className="agent-skip">
										<button
											type="button"
											aria-expanded={record === row.id}
											onClick={() => choose(record === row.id ? "" : row.id)}
										>
											{row.title}
										</button>
										<span>
											{agent} · {row.status.toLowerCase()} ·{" "}
											{new Date(row.dueAt).toLocaleString()}
										</span>
									</div>
									{record === row.id && (
										<RecordFields
											workspace={workspace}
											session={session}
											kind={isLead ? "leads" : "deals"}
										>
											<RunPanel
												id={row.record}
												mode={agent}
												version={row.version}
												focus={row.id}
											/>
										</RecordFields>
									)}
								</div>
							);
						})}
				</section>
			)}
			<p className="studio-note">
				Choose a record to generate a private draft. Approvals save your edits
				unless you choose to approve and send an email.
			</p>
			<div className="agent-modes">
				{modes.map(([name, Icon]) => (
					<button
						type="button"
						key={name}
						aria-pressed={name === mode}
						onClick={() => set(name)}
					>
						<Icon size={18} aria-hidden="true" />
						{name}
					</button>
				))}
			</div>
			<div className="agent-desk panel">
				<h3>{mode}</h3>
				{mode === "Email" && (
					<Gmail workspace={workspace.id} session={session} />
				)}
				<p className="studio-note">
					{modes.find((item) => item[0] === mode)?.[2]}
				</p>
				<RecordFields
					workspace={workspace}
					session={session}
					kind={leads ? "leads" : "deals"}
					key={leads ? "leads" : "deals"}
				>
					{leads ? (
						<Queue key={mode} mode={mode} />
					) : (
						<PipelineQueue mode={mode} />
					)}
				</RecordFields>
			</div>
		</section>
	);
}

function PipelineQueue({ mode }: { mode: Mode }) {
	const { workspace, session } = useScope();
	const query = usePipelinePages(workspace.id, session);
	const [id, set] = useState("");
	const pipelines = query.data?.pages.flat() ?? [];
	const pipeline = pipelines.find((p) => p.id === id) ?? pipelines[0];
	if (query.isError) return <RecordError error={query.error} />;
	if (!pipeline)
		return (
			<p>
				{query.isPending
					? "Loading pipelines…"
					: "Create a pipeline to review deals."}
			</p>
		);
	return (
		<>
			<label>
				Pipeline
				<select value={pipeline.id} onChange={(e) => set(e.target.value)}>
					{pipelines.map((p) => (
						<option value={p.id} key={p.id}>
							{p.name}
						</option>
					))}
				</select>
			</label>
			{query.hasNextPage && (
				<button type="button" onClick={() => query.fetchNextPage()}>
					More pipelines
				</button>
			)}
			<Queue
				key={`${mode}-${pipeline.id}`}
				mode={mode}
				pipeline={pipeline.id}
			/>
		</>
	);
}

function Queue({ mode, pipeline }: { mode: Mode; pipeline?: string }) {
	const { workspace, session, definitions, kind } = useScope();
	const pages = useRecordPages();
	const query = useQuery({
		queryKey: [
			"agent-review",
			workspace.id,
			session.email,
			mode,
			pipeline,
			pages.filters,
			definitions.map((d) => [d.id, d.version]),
		],
		gcTime: 0,
		refetchInterval: 60000,
		queryFn: async ({ signal }) => {
			const records: (Lead | Deal)[] = pipeline
				? await api.deals(workspace.id, pages.filters, pipeline, "", signal)
				: await api.leads(workspace.id, pages.filters, signal);
			const now = new Date();
			const today = new Date(now.getTime() - now.getTimezoneOffset() * 60000)
				.toISOString()
				.slice(0, 10);
			const items = await Promise.all(
				records.map(async (record) => {
					if (
						"title" in record &&
						record.outcome !== (mode === "Proposal" ? "OPEN" : "WON")
					)
						return null;
					if ("email" in record && (record.converted || record.merged))
						return null;
					const title = "title" in record ? record.title : record.name;
					if ("email" in record && (mode === "Email" || mode === "Voice")) {
						const key = mode === "Email" ? "email" : "phone";
						const value = record[key].trim().toLowerCase();
						if (
							value &&
							records.some(
								(other) =>
									"email" in other &&
									other.id !== record.id &&
									other[key].trim().toLowerCase() === value,
							)
						)
							return {
								id: record.id,
								version: record.version,
								title,
								status: "Shared contact on this page",
								body: undefined,
							};
					}
					const values = definitions.length
						? await api.fieldValues(workspace.id, kind, record.id, signal)
						: [];
					const facts = Object.fromEntries(
						definitions.map((d) => [
							d.name,
							values.find((v) => v.fieldId === d.id && v.version === d.version)
								?.value ?? "",
						]),
					);
					return {
						id: record.id,
						version: record.version,
						title,
						...plan(mode, record, facts, today),
					};
				}),
			);
			return {
				records,
				items: items
					.filter((item) => item !== null)
					.sort((a, b) => Number(!!b.body) - Number(!!a.body)),
			};
		},
	});
	if (query.isError)
		return (
			<>
				<RecordError error={query.error} />
				<button type="button" onClick={() => query.refetch()}>
					Try again
				</button>
			</>
		);
	if (query.isPending) return <p role="status">Checking {kind}…</p>;
	const { items, records } = query.data;
	return (
		<>
			<div className="agent-skip">
				<span>
					{items.filter((i) => i.body).length} for review · {records.length}{" "}
					{kind} checked on this page
				</span>
				<button
					type="button"
					disabled={query.isFetching}
					onClick={() => query.refetch()}
				>
					Run again
				</button>
			</div>
			{!definitions.some((f) => f.name === "Project type") && (
				<p className="studio-note">
					Enable Studio fields under Leads → Manage custom fields to include
					project details and dates.
				</p>
			)}
			{!items.length && <p>No matching {kind} on this page.</p>}
			{items.map((item) => (
				<Result
					recordId={item.id}
					version={item.version}
					key={item.id}
					title={item.title}
					work={item}
					mode={mode}
				/>
			))}
			<RecordPager pages={pages} rows={records} noun={kind} />
		</>
	);
}

function Result({
	recordId,
	version,
	title,
	work,
	mode,
}: {
	recordId: string;
	version: number;
	title: string;
	work: Work;
	mode: Mode;
}) {
	const [expanded, setExpanded] = useState(false);
	const [reply, setReply] = useState<keyof typeof replies>();
	const [message, setMessage] = useState("");
	if (!work.body)
		return (
			<div className="agent-skip">
				{title}
				<span>{work.status}</span>
			</div>
		);
	const text = work.body + (reply ? `\n\n${reply}\n${replies[reply]}` : "");
	return (
		<details
			className="agent-result"
			onToggle={(e) => setExpanded(e.currentTarget.open)}
		>
			<summary>
				{title}
				<span>{work.status}</span>
			</summary>
			<div className="agent-body">{text}</div>
			{mode === "Voice" && (
				<>
					<label>
						Client response
						<select
							value={reply ?? ""}
							onChange={(e) => {
								setReply(e.target.value as keyof typeof replies);
								setMessage("");
							}}
						>
							<option value="" disabled>
								Choose a response
							</option>
							{Object.keys(replies).map((key) => (
								<option key={key}>{key}</option>
							))}
						</select>
					</label>
					<Playback key={text} script={reply ? replies[reply] : work.body} />
					{reply === "Stop calls" && (
						<>
							<p>
								End the call and record the opt-out before any further outreach.
							</p>
							<OptOutForm kind="leads" record={recordId} channel="LIVE_CALL" />
						</>
					)}
				</>
			)}
			<button
				type="button"
				onClick={async () => {
					try {
						await navigator.clipboard.writeText(text);
						setMessage("Copied");
					} catch {
						setMessage("Select the text to copy manually.");
					}
				}}
			>
				Copy draft
			</button>{" "}
			<span role="status">{message}</span>
			{expanded && <RunPanel id={recordId} version={version} mode={mode} />}
		</details>
	);
}
