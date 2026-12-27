import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useRef, useState } from "react";
import {
	ApiError,
	api,
	type LeadInput,
	type Session,
	type Workspace,
} from "./api";

const sources = {
	REFERRAL: "Referral",
	WEBSITE: "Website",
	EVENT: "Event",
	OUTBOUND: "Outbound",
	OTHER: "Other",
};
const channels = {
	EMAIL: "Email",
	PHONE: "Phone",
	WEB: "Web",
	IN_PERSON: "In person",
	OTHER: "Other",
};
const permissions = {
	UNKNOWN: "Unknown",
	CONSENT_RECORDED: "Consent recorded",
	OTHER_BASIS_RECORDED: "Other basis recorded",
	DO_NOT_CONTACT: "Do not contact",
};

function Options({
	label,
	name,
	choices,
	initial,
}: {
	label: string;
	name: string;
	choices: Record<string, string>;
	initial?: string;
}) {
	const id = useId();
	return (
		<div className="lead-option">
			<label htmlFor={id}>{label}</label>
			<select id={id} name={name} required defaultValue={initial ?? ""}>
				{!initial && (
					<option value="" disabled>
						Choose an option
					</option>
				)}
				{Object.entries(choices).map(([value, title]) => (
					<option key={value} value={value}>
						{title}
					</option>
				))}
			</select>
		</div>
	);
}

const matchReasons = {
	SAME_EMAIL: "Matching email",
	SAME_PHONE: "Matching phone",
	SAME_DOMAIN: "Matching domain",
	SAME_COMPANY: "Matching company",
	SIMILAR_COMPANY: "Similar company name",
};

function StatusBadge({
	children,
	tone = "neutral",
}: {
	children: React.ReactNode;
	tone?: "neutral" | "warning" | "success";
}) {
	return (
		<span className={`status-badge status-badge--${tone}`}>{children}</span>
	);
}

function CopyLeadId({ id }: { id: string }) {
	const [copied, setCopied] = useState(false);
	return (
		<span className="copy-id-wrap">
			<code className="short-id" title={id}>
				{id.slice(0, 8)}…{id.slice(-4)}
			</code>
			<button
				type="button"
				className="copy-id"
				aria-label={`Copy ID for full record ${id}`}
				title={`Copy full ID ${id}`}
				onClick={async () => {
					try {
						await navigator.clipboard.writeText(id);
						setCopied(true);
					} catch {
						setCopied(false);
					}
				}}
			>
				Copy ID
			</button>
			{copied && <span role="status">Copied</span>}
		</span>
	);
}

function MergeRecord({
	label,
	record,
}: {
	label: string;
	record: {
		id: string;
		name: string;
		company?: string;
		email?: string;
		phone?: string;
		domain?: string;
	};
}) {
	return (
		<section className="merge-record" aria-label={label}>
			<h4>{label}</h4>
			<dl>
				<div>
					<dt>Name</dt>
					<dd>{record.name}</dd>
				</div>
				{record.company && (
					<div>
						<dt>Company</dt>
						<dd>{record.company}</dd>
					</div>
				)}
				{record.email && (
					<div>
						<dt>Email</dt>
						<dd>{record.email}</dd>
					</div>
				)}
				{record.phone && (
					<div>
						<dt>Phone</dt>
						<dd>{record.phone}</dd>
					</div>
				)}
				{record.domain && (
					<div>
						<dt>Domain</dt>
						<dd>{record.domain}</dd>
					</div>
				)}
				<div>
					<dt>Record ID</dt>
					<dd>
						<CopyLeadId id={record.id} />
					</dd>
				</div>
			</dl>
		</section>
	);
}

function DuplicateReview({
	workspace,
	session,
	lead,
	canMerge,
	onMerged,
}: {
	workspace: string;
	session: Session;
	lead: {
		id: string;
		name: string;
		company: string;
		email: string;
		phone: string;
		domain: string;
	};
	canMerge: boolean;
	onMerged: () => Promise<void>;
}) {
	const [open, setOpen] = useState(false);
	const mergeHeading = useId();
	const [selection, setSelection] = useState<{
		id: string;
		name: string;
		company: string;
		key: string;
	}>();
	const merge = useMutation({
		mutationFn: (chosen: { id: string; key: string }) =>
			api.mergeLead(workspace, lead.id, chosen.id, chosen.key, session.csrf),
		onSuccess: async () => {
			setSelection(undefined);
			await onMerged();
		},
	});
	const matches = useQuery({
		queryKey: ["lead-candidates", workspace, session.email, lead.id],
		queryFn: ({ signal }) => api.leadCandidates(workspace, lead.id, signal),
		enabled: open,
		refetchInterval: open ? 30000 : false,
	});
	return (
		<div className="duplicate-review">
			<button
				type="button"
				aria-expanded={open}
				aria-label={`Review duplicates for ${lead.name}`}
				disabled={merge.isPending}
				onClick={() => {
					setSelection(undefined);
					merge.reset();
					setOpen(!open);
				}}
			>
				Review duplicates
			</button>
			{open && (
				<div className="duplicate-panel">
					{matches.isPending && <p role="status">Checking for matches…</p>}
					{matches.isError && (
						<p role="alert">
							{matches.error instanceof ApiError
								? matches.error.message
								: "Could not check for matches."}
						</p>
					)}
					{matches.isSuccess &&
						(matches.data.length ? (
							<ul aria-label="Possible matches">
								{matches.data.map((match) => (
									<li key={match.id} className="duplicate-candidate">
										<div className="candidate-summary">
											<strong className="candidate-name" title={match.name}>
												{match.name}
											</strong>
											{match.company && (
												<span
													className="candidate-company"
													title={match.company}
												>
													{match.company}
												</span>
											)}
											<StatusBadge tone="warning">
												{matchReasons[match.reason]}
											</StatusBadge>
											<CopyLeadId id={match.id} />
										</div>
										{canMerge && (
											<button
												type="button"
												className="candidate-action"
												aria-label={`Keep this lead; keep ${match.name} as the survivor`}
												disabled={merge.isPending}
												onClick={() => {
													merge.reset();
													setSelection({
														id: match.id,
														name: match.name,
														company: match.company,
														key:
															selection?.id === match.id
																? selection.key
																: crypto.randomUUID(),
													});
												}}
											>
												Keep this lead
											</button>
										)}
									</li>
								))}
							</ul>
						) : (
							<p>No visible matches found.</p>
						))}
				</div>
			)}
			{selection && (
				<section className="merge-confirmation" aria-labelledby={mergeHeading}>
					<h3 id={mergeHeading}>Confirm lead merge</h3>
					<div className="merge-records">
						<MergeRecord
							label="Record to keep"
							record={{
								id: selection.id,
								name: selection.name,
								company: selection.company,
							}}
						/>
						<MergeRecord label="Record to archive" record={lead} />
					</div>
					<div className="merge-actions">
						<button
							type="button"
							className="primary"
							disabled={merge.isPending}
							onClick={() => merge.mutate(selection)}
						>
							Confirm merge
						</button>
						<button
							type="button"
							disabled={merge.isPending}
							onClick={() => {
								setSelection(undefined);
								merge.reset();
							}}
						>
							Cancel merge
						</button>
					</div>
					{merge.error && (
						<p role="alert">
							{merge.error instanceof ApiError
								? merge.error.message
								: "Could not merge the leads. Try again."}
						</p>
					)}
				</section>
			)}
		</div>
	);
}

export function Leads({
	workspace,
	session,
}: {
	workspace: Workspace;
	session: Session;
}) {
	const queryClient = useQueryClient();
	const [history, setHistory] = useState<string[]>([]);
	const [showForm, setShowForm] = useState(false);
	const [notice, setNotice] = useState("");
	const page = history.at(-1);
	const scope = ["leads", workspace.id, session.email];
	const rows = useQuery({
		queryKey: [...scope, page],
		queryFn: ({ signal }) => api.leads(workspace.id, page, signal),
		refetchInterval: 30000,
	});
	const form = useRef<HTMLFormElement>(null);
	const retry = useRef<{ body: string; key: string } | null>(null);
	const formHeading = useId();
	const save = useMutation({
		mutationFn: (lead: LeadInput) => {
			const body = JSON.stringify(lead);
			if (retry.current?.body !== body)
				retry.current = { body, key: crypto.randomUUID() };
			return api.mutate(session.csrf, {
				path: `/v1/workspaces/${workspace.id}/leads`,
				body: lead,
				key: retry.current.key,
			});
		},
		onSuccess: async () => {
			retry.current = null;
			form.current?.reset();
			setNotice("Lead created.");
			setShowForm(false);
			setHistory([]);
			await Promise.all([
				queryClient.invalidateQueries({ queryKey: scope }),
				queryClient.invalidateQueries({
					queryKey: ["lead-candidates", workspace.id, session.email],
				}),
			]);
		},
	});
	const error = save.error;
	const next = rows.data?.length === 25 ? rows.data.at(-1)?.id : undefined;
	return (
		<section className="lead-section" aria-label="Leads">
			<div className="lead-toolbar">
				<h2>Leads</h2>
				<button
					className="primary"
					type="button"
					aria-expanded={showForm}
					onClick={() => {
						setNotice("");
						save.reset();
						setShowForm(!showForm);
					}}
				>
					{showForm ? "Close form" : "New lead"}
				</button>
			</div>
			{notice && <p role="status">{notice}</p>}
			{showForm && (
				<form
					className="panel lead-form"
					ref={form}
					aria-labelledby={formHeading}
					onSubmit={(event) => {
						event.preventDefault();
						const input = new FormData(event.currentTarget);
						const fields = Object.fromEntries(input.entries()) as LeadInput;
						save.mutate(fields);
					}}
				>
					<h3 id={formHeading}>Create lead</h3>
					<fieldset disabled={save.isPending}>
						<label>
							Lead name
							<input name="name" required maxLength={120} />
						</label>
						<label>
							Company
							<input name="company" maxLength={160} />
						</label>
						<label>
							Lead email
							<input name="email" inputMode="email" maxLength={254} />
						</label>
						<label>
							Phone with country code
							<input
								name="phone"
								type="tel"
								maxLength={40}
								placeholder="+1 202 555 0100"
							/>
						</label>
						<label>
							Company domain
							<input name="domain" maxLength={254} placeholder="example.test" />
						</label>
						<Options label="Source" name="source" choices={sources} />
						<Options label="Channel" name="channel" choices={channels} />
						<Options
							label="Permission basis"
							name="permissionBasis"
							choices={permissions}
							initial="UNKNOWN"
						/>
						<label className="lead-provenance">
							Source details
							<textarea name="provenance" required maxLength={500} />
						</label>
						<p className="lead-provenance">
							New leads are unverified. A permission basis records what you
							enter.
						</p>
						<button type="submit" className="primary">
							{save.isPending ? "Saving…" : "Save lead"}
						</button>
					</fieldset>
					{error && (
						<p role="alert">
							{error instanceof ApiError
								? (error.detail?.message ?? error.message)
								: "Could not save the lead. Try again."}
						</p>
					)}
				</form>
			)}
			{rows.isPending && <p role="status">Loading leads…</p>}
			{rows.isError && (
				<p role="alert">
					{rows.error instanceof ApiError
						? rows.error.message
						: "Could not load leads."}
				</p>
			)}
			{rows.isSuccess &&
				(rows.data.length === 0 ? (
					<p>No leads on this page.</p>
				) : (
					<ul className="panel lead-list" aria-label="Lead records">
						{rows.data.map((lead) => (
							<li key={lead.id} className="lead-card">
								<div className="lead-identity">
									<strong className="lead-name" title={lead.name}>
										{lead.name}
									</strong>
									{lead.company && (
										<p className="lead-company" title={lead.company}>
											{lead.company}
										</p>
									)}
								</div>
								<div className="lead-contact">
									<p className="lead-contact-values">
										{lead.email && (
											<span className="lead-email" title={lead.email}>
												{lead.email}
											</span>
										)}
										{[lead.phone, lead.domain].filter(Boolean).map((value) => (
											<span key={value} title={value}>
												{value}
											</span>
										))}
									</p>
									<p>
										{sources[lead.source]} · {channels[lead.channel]}
									</p>
								</div>
								<div>
									<p>{permissions[lead.permissionBasis]}</p>
									<StatusBadge>Unverified</StatusBadge>
									{lead.possibleDuplicate && (
										<StatusBadge tone="warning">Possible duplicate</StatusBadge>
									)}
								</div>
								<DuplicateReview
									workspace={workspace.id}
									session={session}
									lead={lead}
									canMerge={
										workspace.role === "OWNER" || workspace.role === "ADMIN"
									}
									onMerged={async () => {
										setNotice("Lead merged. The selected survivor is active.");
										setHistory([]);
										await Promise.all([
											queryClient.invalidateQueries({ queryKey: scope }),
											queryClient.invalidateQueries({
												queryKey: [
													"lead-candidates",
													workspace.id,
													session.email,
												],
											}),
										]);
									}}
								/>
								<details className="lead-source">
									<summary>Source details</summary>
									<p>{lead.provenance}</p>
								</details>
							</li>
						))}
					</ul>
				))}
			<div className="pager">
				{history.length > 0 && (
					<button
						type="button"
						onClick={() => setHistory(history.slice(0, -1))}
					>
						Previous leads
					</button>
				)}
				{next && (
					<button type="button" onClick={() => setHistory([...history, next])}>
						Next leads
					</button>
				)}
			</div>
		</section>
	);
}
