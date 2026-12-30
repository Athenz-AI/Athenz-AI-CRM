import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CopyCheck, Pencil, Plus, X } from "lucide-react";
import { useCallback, useId, useRef, useState } from "react";
import { AccessControl } from "./Access";
import {
	ApiError,
	api,
	type Lead,
	type LeadInput,
	type Profile,
	type Session,
	type Workspace,
} from "./api";
import { Conversion } from "./Conversion";
import { ExportButton, LeadImport } from "./DataTools";
import { FieldDetails, FieldSettings, useFieldInputs } from "./Fields";
import { FollowUpAgent } from "./FollowUpAgent";
import { OutreachControls, PermissionControl } from "./Outreach";
import { ErasePerson } from "./Privacy";
import {
	ArchiveRecord,
	RecordEmpty,
	RecordError,
	RecordFilterControls,
	RecordPager,
	useRecordPages,
} from "./RecordControls";
import { RecordHistory } from "./Timeline";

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
				<CopyCheck aria-hidden="true" /> Review duplicates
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
	const pages = useRecordPages();
	const custom = useFieldInputs();
	const [showForm, setShowForm] = useState(false);
	const [notice, setNotice] = useState("");
	const canSeeUnassigned =
		workspace.role === "OWNER" || workspace.role === "ADMIN";
	const scope = ["leads", workspace.id, session.email];
	const rows = useQuery({
		queryKey: [...scope, pages.filters],
		queryFn: ({ signal }) => api.leads(workspace.id, pages.filters, signal),
		refetchInterval: 30000,
	});
	const visible = pages.visible(rows.data);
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
			pages.reset();
			await Promise.all([
				queryClient.invalidateQueries({ queryKey: scope }),
				queryClient.invalidateQueries({
					queryKey: ["lead-candidates", workspace.id, session.email],
				}),
			]);
		},
	});
	const error = save.error;
	const [importing, setImporting] = useState(false);
	const imported = useCallback(
		() => queryClient.invalidateQueries({ queryKey: ["leads", workspace.id] }),
		[queryClient, workspace.id],
	);
	async function changed(message: string) {
		setNotice(message);
		await Promise.all([
			queryClient.invalidateQueries({ queryKey: scope }),
			queryClient.invalidateQueries({
				queryKey: ["lead-candidates", workspace.id, session.email],
			}),
		]);
	}
	return (
		<section className="lead-section" aria-label="Leads">
			<div className="lead-toolbar">
				<div className="page-title">
					<h2>Leads</h2>
					{rows.isSuccess && (
						<span className="result-count" key={visible.length}>
							{visible.length} on this page
						</span>
					)}
				</div>
				<FieldSettings />
				<ExportButton kind="leads" state={pages.filters.state} />
				<button
					type="button"
					className="secondary"
					aria-expanded={importing}
					onClick={() => setImporting(!importing)}
				>
					{importing ? "Close import" : "Import CSV"}
				</button>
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
					{showForm ? <X /> : <Plus />} {showForm ? "Close form" : "New lead"}
				</button>
			</div>
			{notice && <p role="status">{notice}</p>}
			{importing && <LeadImport onImported={imported} />}
			<RecordFilterControls pages={pages} canSeeUnassigned={canSeeUnassigned} />
			{rows.isSuccess && <FollowUpAgent leads={visible} />}
			{showForm && (
				<form
					className="panel lead-form"
					ref={form}
					aria-labelledby={formHeading}
					onSubmit={(event) => {
						event.preventDefault();
						const input = new FormData(event.currentTarget);
						const customFields = custom.extract(input);
						const unassigned = input.has("unassigned");
						input.delete("unassigned");
						const fields = Object.fromEntries(input.entries()) as Omit<
							LeadInput,
							"unassigned" | "customFields"
						>;
						save.mutate({ ...fields, unassigned, customFields });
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
						{custom.inputs}
						{canSeeUnassigned && (
							<label className="record-checkbox">
								<input name="unassigned" type="checkbox" /> Leave unassigned
							</label>
						)}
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
				(visible.length === 0 ? (
					<RecordEmpty pages={pages} kind="leads" />
				) : (
					<ul
						ref={pages.listRef}
						className="lead-list"
						aria-label="Lead records"
					>
						{visible.map((lead) => (
							<li key={lead.id} className="lead-card">
								<div
									className="lead-identity"
									data-letter={Array.from(lead.name)[0]?.toUpperCase()}
								>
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
									<p>
										Permission ·{" "}
										<span
											className={
												lead.permissionBasis === "DO_NOT_CONTACT"
													? "danger"
													: undefined
											}
										>
											{permissions[lead.permissionBasis]}
										</span>
									</p>
									<StatusBadge>Unverified</StatusBadge>
									{lead.converted && (
										<StatusBadge tone="success">Converted</StatusBadge>
									)}
									{lead.archivedAt && <StatusBadge>Archived</StatusBadge>}
									{lead.ownerId === null && (
										<StatusBadge>Unassigned</StatusBadge>
									)}
									{lead.optedOut && (
										<StatusBadge tone="warning">Opted out</StatusBadge>
									)}
									{lead.possibleDuplicate && (
										<StatusBadge tone="warning">Possible duplicate</StatusBadge>
									)}
								</div>
								<div className="record-tools">
									{!lead.archivedAt && !lead.merged && !lead.converted && (
										<DuplicateReview
											workspace={workspace.id}
											session={session}
											lead={lead}
											canMerge={
												workspace.role === "OWNER" || workspace.role === "ADMIN"
											}
											onMerged={async () => {
												setNotice(
													"Lead merged. The selected survivor is active.",
												);
												pages.reset();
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
									)}
									<details className="lead-source">
										<summary>Source details</summary>
										<p>{lead.provenance}</p>
									</details>
									<FieldDetails record={lead} />
									<RecordHistory
										workspace={workspace}
										session={session}
										kind="leads"
										record={lead.id}
										name={lead.name}
									/>
									{!lead.merged && (!lead.archivedAt || lead.converted) && (
										<Conversion
											lead={lead}
											workspace={workspace.id}
											session={session}
											onChanged={changed}
										/>
									)}
									{!lead.archivedAt && !lead.merged && (
										<LeadLifecycle
											workspace={workspace.id}
											csrf={session.csrf}
											lead={lead}
											onChanged={changed}
										/>
									)}
									{!lead.archivedAt && !lead.merged && (
										<PermissionControl lead={lead} onChanged={changed} />
									)}
									<OutreachControls
										kind="leads"
										record={lead}
										onChanged={changed}
									/>
									{!lead.merged && lead.name !== "Erased person" && (
										<ErasePerson
											kind="leads"
											record={lead.id}
											name={lead.name}
											onErased={changed}
										/>
									)}
									{!lead.archivedAt && !lead.merged && canSeeUnassigned && (
										<AccessControl
											workspace={workspace.id}
											session={session}
											kind="leads"
											record={lead}
											onChanged={changed}
										/>
									)}
								</div>
							</li>
						))}
					</ul>
				))}
			<RecordPager pages={pages} rows={rows.data} noun="leads" />
		</section>
	);
}

const profileFields = {
	name: ["Lead name", 120],
	company: ["Company", 160],
	email: ["Lead email", 254],
	phone: ["Phone with country code", 40],
	domain: ["Company domain", 254],
} as const;

function LeadLifecycle({
	lead,
	workspace,
	csrf,
	onChanged,
}: {
	lead: Lead;
	workspace: string;
	csrf: string;
	onChanged: (message: string) => Promise<void>;
}) {
	const [edit, setEdit] = useState<Lead>();
	const custom = useFieldInputs(edit);
	const heading = useId();
	const update = useMutation({
		mutationFn: ({ snapshot, profile }: { snapshot: Lead; profile: Profile }) =>
			api.editLead(workspace, snapshot.id, profile, snapshot.version, csrf),
		onSuccess: async () => {
			setEdit(undefined);
			await onChanged("Lead updated.");
		},
	});
	return (
		<div className="record-lifecycle">
			{edit ? (
				<form
					aria-labelledby={heading}
					className="lead-form"
					onSubmit={(event) => {
						event.preventDefault();
						if (custom.pending) return;
						const form = new FormData(event.currentTarget);
						const customFields = custom.extract(form);
						const profile = Object.fromEntries(form) as Omit<
							Profile,
							"customFields"
						>;
						update.mutate({
							snapshot: edit,
							profile: { ...profile, customFields },
						});
					}}
				>
					<h3 id={heading}>Edit lead</h3>
					<fieldset disabled={update.isPending}>
						{Object.entries(profileFields).map(([key, [label, maxLength]]) => (
							<label key={key}>
								{label}
								<input
									name={key}
									defaultValue={edit[key as keyof typeof profileFields]}
									maxLength={maxLength}
									required={key === "name"}
								/>
							</label>
						))}
						{custom.inputs}
						<div className="record-actions">
							<button
								type="submit"
								className="primary"
								disabled={custom.pending}
							>
								Save changes
							</button>
							<button type="button" onClick={() => setEdit(undefined)}>
								Cancel edit
							</button>
						</div>
					</fieldset>
					<RecordError error={update.error} />
				</form>
			) : (
				<div className="record-actions">
					<button
						type="button"
						aria-label={`Edit lead ${lead.name}`}
						onClick={() => {
							update.reset();
							setEdit(lead);
						}}
					>
						<Pencil aria-hidden="true" /> Edit lead
					</button>
					<ArchiveRecord
						noun="lead"
						name={lead.name}
						archive={() =>
							api.archiveLead(workspace, lead.id, lead.version, csrf)
						}
						onArchived={() => onChanged("Lead archived.")}
					/>
				</div>
			)}
		</div>
	);
}
