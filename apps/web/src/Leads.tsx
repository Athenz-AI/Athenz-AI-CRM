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

function DuplicateReview({
	workspace,
	email,
	lead,
}: {
	workspace: string;
	email: string;
	lead: { id: string; name: string };
}) {
	const [open, setOpen] = useState(false);
	const matches = useQuery({
		queryKey: ["lead-candidates", workspace, email, lead.id],
		queryFn: ({ signal }) => api.leadCandidates(workspace, lead.id, signal),
		enabled: open,
		refetchInterval: open ? 30000 : false,
	});
	return (
		<div>
			<button
				type="button"
				aria-expanded={open}
				aria-label={`Review duplicates for ${lead.name}`}
				onClick={() => setOpen(!open)}
			>
				Review duplicates
			</button>
			{open && (
				<div>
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
									<li key={match.id}>
										<strong>{match.name}</strong>
										{match.company && ` · ${match.company}`} ·{" "}
										{matchReasons[match.reason]}
									</li>
								))}
							</ul>
						) : (
							<p>No visible matches found.</p>
						))}
				</div>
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
	const [saved, setSaved] = useState(false);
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
			setSaved(true);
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
						setSaved(false);
						save.reset();
						setShowForm(!showForm);
					}}
				>
					{showForm ? "Close form" : "New lead"}
				</button>
			</div>
			{saved && <p role="status">Lead created.</p>}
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
							<li key={lead.id}>
								<div>
									<strong>{lead.name}</strong>
									{lead.company && <p>{lead.company}</p>}
								</div>
								<div>
									<p>
										{[lead.email, lead.phone, lead.domain]
											.filter(Boolean)
											.join(" · ")}
									</p>
									<p>
										{sources[lead.source]} · {channels[lead.channel]}
									</p>
								</div>
								<div>
									<p>{permissions[lead.permissionBasis]}</p>
									<p>Unverified</p>
									{lead.possibleDuplicate && (
										<p className="lead-duplicate">Possible duplicate</p>
									)}
								</div>
								<DuplicateReview
									workspace={workspace.id}
									email={session.email}
									lead={lead}
								/>
								<details>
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
