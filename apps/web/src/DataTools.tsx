import {
	useInfiniteQuery,
	useMutation,
	useQuery,
	useQueryClient,
} from "@tanstack/react-query";
import { useEffect, useId, useRef, useState } from "react";
import {
	api,
	type Field,
	type ImportJob,
	type SalesKind,
	type Session,
	type Workspace,
} from "./api";
import { useScope } from "./Fields";
import { RecordError } from "./RecordControls";

type Scope = { workspace: Workspace; session: Session };

/** Offers a file to the browser as a download. */
export function save(file: Blob, name: string) {
	const link = document.createElement("a");
	link.href = URL.createObjectURL(file);
	link.download = name;
	link.click();
	URL.revokeObjectURL(link.href);
}

export function ExportButton({
	kind,
	state,
}: {
	kind: SalesKind;
	state: string;
}) {
	const { workspace, session } = useScope();
	const download = useMutation({
		mutationFn: () =>
			api.exportRecords(workspace.id, kind, state, session.csrf),
		onSuccess: (file) => save(file, `athenz-${kind}.csv`),
	});
	if (!["OWNER", "ADMIN", "MANAGER"].includes(workspace.role)) return null;
	return (
		<>
			<button
				type="button"
				className="secondary"
				disabled={download.isPending}
				onClick={() => download.mutate()}
			>
				{download.isPending ? "Exporting…" : "Export CSV"}
			</button>
			<RecordError error={download.error} />
		</>
	);
}

const profile: [string, string, RegExp][] = [
	["name", "Lead name", /^(full |lead |contact )?name$/i],
	["company", "Company", /company|organi[sz]ation|business/i],
	["email", "Email", /e-?mail/i],
	["phone", "Phone", /phone|mobile|tel/i],
	["domain", "Company domain", /domain|website/i],
	["provenance", "Source note", /source|provenance|note/i],
];
const statuses: Record<ImportJob["status"], string> = {
	UPLOADED: "Match the columns",
	CHECKED: "Checked. Nothing imported yet",
	QUEUED: "Waiting to start",
	RUNNING: "Importing",
	DONE: "Finished",
	FAILED: "Stopped",
	CANCELLED: "Cancelled",
};
const active = (job?: ImportJob) =>
	job?.status === "QUEUED" || job?.status === "RUNNING";

export function LeadImport({ onImported }: { onImported: () => unknown }) {
	const { workspace, session, definitions } = useScope();
	const client = useQueryClient();
	const [selected, select] = useState<string>();
	const retry = useRef<{ file: File; key: string } | null>(null);
	const key = ["imports", workspace.id, session.email];
	const jobs = useQuery({
		queryKey: key,
		queryFn: ({ signal }) => api.imports(workspace.id, signal),
		refetchInterval: (query) => (query.state.data?.some(active) ? 1500 : false),
	});
	const job = jobs.data?.find((item) => item.id === selected);
	const running = active(job);
	const wasRunning = useRef(false);
	useEffect(() => {
		if (wasRunning.current && !running) onImported();
		wasRunning.current = running;
	}, [running, onImported]);
	const refresh = () => client.invalidateQueries({ queryKey: key });
	const upload = useMutation({
		mutationFn: (file: File) => {
			if (retry.current?.file !== file)
				retry.current = { file, key: crypto.randomUUID() };
			return api.uploadImport(
				workspace.id,
				file,
				retry.current.key,
				session.csrf,
			);
		},
		onSuccess: async (created) => {
			await refresh();
			select(created.id);
		},
	});
	const act = useMutation({
		mutationFn: ({
			action,
			body,
		}: {
			action: "check" | "start" | "cancel" | "retry";
			body: object;
		}) =>
			api.importAction(
				workspace.id,
				selected ?? "",
				action,
				body,
				session.csrf,
			),
		onSettled: refresh,
	});
	return (
		<section className="panel" aria-label="Import leads">
			<h3>Import leads from CSV</h3>
			<label>
				CSV file, UTF-8, up to 10,000 rows
				<input
					type="file"
					accept=".csv,text/csv"
					disabled={upload.isPending}
					onChange={(event) => {
						const file = event.target.files?.[0];
						if (file) upload.mutate(file);
						event.target.value = "";
					}}
				/>
			</label>
			<RecordError error={upload.error ?? jobs.error} />
			{!!jobs.data?.length && (
				<label>
					Your imports
					<select
						value={selected ?? ""}
						onChange={(event) => {
							act.reset();
							select(event.target.value || undefined);
						}}
					>
						<option value="">Choose an import</option>
						{jobs.data.map((item) => (
							<option key={item.id} value={item.id}>
								{item.fileName} · {statuses[item.status]}
							</option>
						))}
					</select>
				</label>
			)}
			{job && (
				<div>
					<p role="status">
						{job.fileName} · {statuses[job.status]} · {job.imported} of{" "}
						{job.total} imported
						{job.rejected > 0 && ` · ${job.rejected} rejected`}
					</p>
					{running && (
						<progress
							aria-label="Import progress"
							max={job.total}
							value={job.imported + job.rejected}
						/>
					)}
					{job.failure === "LIMIT_REACHED" && (
						<p role="alert">
							This workspace reached its record limit. Ask your provider to
							raise it, then continue the import.
						</p>
					)}
					{job.failure === "ACCESS_LOST" && (
						<p role="alert">
							Your access changed while this import was running.
						</p>
					)}
					{(job.status === "UPLOADED" || job.status === "CHECKED") && (
						<MappingForm
							key={job.id}
							job={job}
							definitions={definitions}
							busy={act.isPending}
							onCheck={(body) => act.mutate({ action: "check", body })}
						/>
					)}
					{job.status === "CHECKED" && (
						<form
							className="lead-form"
							aria-label="Start import"
							onSubmit={(event) => {
								event.preventDefault();
								act.mutate({
									action: "start",
									body: {
										version: job.version,
										skipDuplicates: !new FormData(event.currentTarget).has(
											"duplicates",
										),
									},
								});
							}}
						>
							<dl className="record-details">
								{[
									["Ready", job.valid],
									["Need fixing", job.invalid],
									["Possible duplicates", job.duplicates],
									["Opted out, will stay blocked", job.optedOut],
								].map(([label, value]) => (
									<div key={label}>
										<dt>{label}</dt>
										<dd>{value}</dd>
									</div>
								))}
							</dl>
							{job.duplicates > 0 && (
								<label className="record-checkbox">
									<input type="checkbox" name="duplicates" /> Import possible
									duplicates too
								</label>
							)}
							<button
								type="submit"
								className="primary"
								disabled={act.isPending || job.valid + job.duplicates === 0}
							>
								Start import
							</button>
						</form>
					)}
					<div className="record-actions">
						{["UPLOADED", "CHECKED", "QUEUED", "RUNNING"].includes(
							job.status,
						) && (
							<button
								type="button"
								disabled={act.isPending}
								onClick={() => act.mutate({ action: "cancel", body: {} })}
							>
								Cancel import
							</button>
						)}
						{["FAILED", "CANCELLED"].includes(job.status) && job.valid > 0 && (
							<button
								type="button"
								disabled={act.isPending}
								onClick={() => act.mutate({ action: "retry", body: {} })}
							>
								Continue import
							</button>
						)}
					</div>
					<RecordError error={act.error} />
					{job.status !== "UPLOADED" &&
						(
							[
								["INVALID", "Rows that need fixing", job.invalid],
								["DUPLICATE", "Possible duplicates", job.duplicates],
								["REJECTED", "Rows rejected during import", job.rejected],
							] as const
						).map(
							([state, label, total]) =>
								total > 0 && (
									<ImportRows
										key={state}
										workspace={workspace}
										session={session}
										job={job}
										state={state}
										label={label}
									/>
								),
						)}
				</div>
			)}
		</section>
	);
}

function MappingForm({
	job,
	definitions,
	busy,
	onCheck,
}: {
	job: ImportJob;
	definitions: Field[];
	busy: boolean;
	onCheck: (body: object) => void;
}) {
	const heading = useId();
	const fields: [string, string, RegExp | string][] = [
		...profile,
		...definitions.map((field): [string, string, string] => [
			field.id,
			field.name,
			field.name,
		]),
	];
	return (
		<form
			className="lead-form"
			aria-labelledby={heading}
			onSubmit={(event) => {
				event.preventDefault();
				const form = new FormData(event.currentTarget);
				const columns = Object.fromEntries(
					fields
						.map(([id]) => [id, String(form.get(`column:${id}`) ?? "")])
						.filter(([, column]) => column !== "")
						.map(([id, column]) => [id, Number(column)]),
				);
				onCheck({
					version: job.version,
					columns,
					source: form.get("source"),
					channel: form.get("channel"),
					permissionBasis: form.get("permissionBasis"),
					provenance: String(form.get("provenance")).trim(),
				});
			}}
		>
			<h4 id={heading}>Match the columns</h4>
			<fieldset disabled={busy}>
				{fields.map(([id, label, hint]) => {
					const guess = job.headers.findIndex((header) =>
						typeof hint === "string"
							? header.toLowerCase() === hint.toLowerCase()
							: hint.test(header),
					);
					return (
						<label key={id}>
							{label} column
							<select
								name={`column:${id}`}
								required={id === "name"}
								defaultValue={guess < 0 ? "" : guess}
							>
								<option value="">
									{id === "name" ? "Choose a column" : "Not in this file"}
								</option>
								{job.headers.map((header, index) => (
									// Header names can repeat, so the position identifies them.
									// biome-ignore lint/suspicious/noArrayIndexKey: columns never reorder
									<option key={index} value={index}>
										{header}
									</option>
								))}
							</select>
						</label>
					);
				})}
				<label>
					Lead source for all rows
					<select name="source" defaultValue="OTHER">
						<option value="REFERRAL">Referral</option>
						<option value="WEBSITE">Website</option>
						<option value="EVENT">Event</option>
						<option value="OUTBOUND">Outbound</option>
						<option value="OTHER">Other</option>
					</select>
				</label>
				<label>
					Contact channel for all rows
					<select name="channel" defaultValue="OTHER">
						<option value="EMAIL">Email</option>
						<option value="PHONE">Phone</option>
						<option value="WEB">Web</option>
						<option value="IN_PERSON">In person</option>
						<option value="OTHER">Other</option>
					</select>
				</label>
				<label>
					Permission for all rows
					<select name="permissionBasis" defaultValue="UNKNOWN">
						<option value="UNKNOWN">Unknown</option>
						<option value="CONSENT_RECORDED">Consent recorded</option>
						<option value="OTHER_BASIS_RECORDED">Other basis recorded</option>
						<option value="DO_NOT_CONTACT">Do not contact</option>
					</select>
				</label>
				<label className="lead-provenance">
					Where this list came from
					<input name="provenance" required maxLength={300} />
				</label>
				<button type="submit" className="primary">
					{busy ? "Checking…" : "Check file"}
				</button>
			</fieldset>
		</form>
	);
}

function ImportRows({
	workspace,
	session,
	job,
	state,
	label,
}: Scope & { job: ImportJob; state: string; label: string }) {
	const [open, setOpen] = useState(false);
	const rows = useInfiniteQuery({
		queryKey: [
			"imports",
			workspace.id,
			session.email,
			job.id,
			state,
			job.version,
		],
		enabled: open,
		initialPageParam: undefined as string | undefined,
		queryFn: ({ pageParam, signal }) =>
			api.importRows(workspace.id, job.id, state, pageParam, signal),
		getNextPageParam: (page) => page.next,
	});
	return (
		<details onToggle={(event) => setOpen(event.currentTarget.open)}>
			<summary>{label}</summary>
			<RecordError error={rows.error} />
			<ul className="invitation-list">
				{rows.data?.pages.flat().map((row) => (
					<li key={row.rowNumber}>
						Row {row.rowNumber} · {row.message}
						{row.cells.length > 0 &&
							` · ${row.cells.filter(Boolean).slice(0, 3).join(", ")}`}
					</li>
				))}
			</ul>
			{rows.hasNextPage && (
				<button type="button" onClick={() => rows.fetchNextPage()}>
					More rows
				</button>
			)}
		</details>
	);
}

const areas = {
	"": "All activity",
	members: "Members",
	leads: "Leads",
	contacts: "Contacts",
	accounts: "Accounts",
	deals: "Deals",
	tasks: "Tasks",
	access: "Ownership and sharing",
	settings: "Settings",
	outreach: "Opt-outs",
	data: "Imports and exports",
};

export function AuditLog({ workspace, session }: Scope) {
	const [open, setOpen] = useState(false);
	const [area, setArea] = useState("");
	const rows = useInfiniteQuery({
		queryKey: ["audit", workspace.id, session.email, area],
		enabled: open,
		gcTime: 0,
		initialPageParam: undefined as string | undefined,
		queryFn: ({ pageParam, signal }) =>
			api.audit(workspace.id, area, pageParam, signal),
		getNextPageParam: (page) => page.next,
	});
	return (
		<details
			className="panel"
			onToggle={(event) => setOpen(event.currentTarget.open)}
		>
			<summary>Audit log</summary>
			<p>Who changed what and when. Changed values are not shown.</p>
			<label>
				Audit area
				<select value={area} onChange={(event) => setArea(event.target.value)}>
					{Object.entries(areas).map(([value, label]) => (
						<option key={value} value={value}>
							{label}
						</option>
					))}
				</select>
			</label>
			<RecordError error={rows.error} />
			{open && rows.isPending && <p role="status">Loading audit log…</p>}
			<ol className="invitation-list" aria-label="Audit events">
				{rows.data?.pages.flat().map((event) => (
					<li key={event.id}>
						<div>
							<strong>
								{event.operation.replaceAll(/[._]/g, " ")} ·{" "}
								{event.resourceId.slice(0, 8)}
							</strong>
							<p>
								{new Date(event.at).toLocaleString()} · {event.person}
								{event.detail && ` · ${event.detail}`}
								{event.changedFields.length > 0 &&
									` · ${event.changedFields.join(", ")}`}
							</p>
						</div>
					</li>
				))}
			</ol>
			{rows.hasNextPage && (
				<button type="button" onClick={() => rows.fetchNextPage()}>
					Older events
				</button>
			)}
		</details>
	);
}
