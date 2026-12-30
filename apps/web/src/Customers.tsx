import {
	useInfiniteQuery,
	useMutation,
	useQuery,
	useQueryClient,
} from "@tanstack/react-query";
import { Pencil, Plus, X } from "lucide-react";
import { useId, useRef, useState } from "react";
import { AccessControl } from "./Access";
import {
	type Account,
	api,
	type Contact,
	type CustomerKind,
	type Paged,
	type Session,
	type Workspace,
} from "./api";
import { ExportButton } from "./DataTools";
import {
	FieldDetails,
	FieldSettings,
	useFieldInputs,
	useScope,
} from "./Fields";
import { OutreachControls } from "./Outreach";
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

type Customer = Account | Contact;

export function Customers({
	kind,
	workspace,
	session,
}: {
	kind: CustomerKind;
	workspace: Workspace;
	session: Session;
}) {
	const query = useQueryClient();
	const pages = useRecordPages();
	const [newForm, setNewForm] = useState(false);
	const [notice, setNotice] = useState("");
	const scope = [kind, workspace.id, session.email];
	const noun = kind === "accounts" ? "account" : "contact";
	const heading = kind === "accounts" ? "Accounts" : "Contacts";
	const canLeaveUnassigned =
		workspace.role === "OWNER" || workspace.role === "ADMIN";
	const rows = useQuery({
		queryKey: [...scope, pages.filters],
		queryFn: ({ signal }): Promise<Paged<Customer>> =>
			api[kind](workspace.id, pages.filters, signal),
		refetchInterval: 30000,
	});
	const visible = pages.visible(rows.data);
	async function changed(message: string) {
		setNotice(message);
		await query.invalidateQueries({ queryKey: scope });
	}
	return (
		<section aria-label={heading} className="lead-section">
			<div className="lead-toolbar">
				<div className="page-title">
					<h2>{heading}</h2>
					{rows.isSuccess && (
						<span className="result-count" key={visible.length}>
							{visible.length} on this page
						</span>
					)}
				</div>
				<FieldSettings />
				<ExportButton kind={kind} state={pages.filters.state} />
				<button
					type="button"
					className="primary"
					aria-expanded={newForm}
					onClick={() => setNewForm(!newForm)}
				>
					{newForm ? <X /> : <Plus />} {newForm ? "Close form" : `New ${noun}`}
				</button>
			</div>
			<RecordFilterControls
				pages={pages}
				canSeeUnassigned={canLeaveUnassigned}
			/>
			{notice && <p role="status">{notice}</p>}
			{newForm && (
				<CustomerForm
					kind={kind}
					workspace={workspace.id}
					session={session}
					canLeaveUnassigned={canLeaveUnassigned}
					onCancel={() => setNewForm(false)}
					onSaved={async () => {
						setNewForm(false);
						pages.reset();
						await changed(`${heading.slice(0, -1)} created.`);
					}}
				/>
			)}
			{rows.isPending && <p role="status">Loading {kind}…</p>}
			<RecordError error={rows.error} />
			{rows.isSuccess &&
				(visible.length ? (
					<ul
						aria-label={`${heading} records`}
						ref={pages.listRef}
						className="lead-list customer-list"
					>
						{visible.map((record) => (
							<CustomerCard
								key={record.id}
								record={record}
								canManageAccess={canLeaveUnassigned}
								kind={kind}
								workspace={workspace.id}
								session={session}
								onChanged={changed}
							/>
						))}
					</ul>
				) : (
					<RecordEmpty pages={pages} kind={kind} />
				))}
			<RecordPager pages={pages} rows={rows.data} noun={kind} />
		</section>
	);
}

function CustomerCard({
	record,
	canManageAccess,
	kind,
	workspace,
	session,
	onChanged,
}: {
	record: Customer;
	canManageAccess: boolean;
	kind: CustomerKind;
	workspace: string;
	session: Session;
	onChanged: (message: string) => Promise<void>;
}) {
	const scope = useScope();
	const [details, setDetails] = useState(false);
	const [edit, setEdit] = useState<Customer>();
	const noun = kind === "accounts" ? "account" : "contact";
	const label = kind === "accounts" ? "Account" : "Contact";
	const detail = useQuery({
		queryKey: [kind, workspace, session.email, record.id],
		queryFn: ({ signal }) => api.customer(workspace, kind, record.id, signal),
		enabled: details,
	});
	return (
		<li className="lead-card">
			<div
				className="lead-identity"
				data-letter={Array.from(record.name)[0]?.toUpperCase()}
			>
				<strong className="lead-name" title={record.name}>
					{record.name}
				</strong>
				{"industry" in record && (
					<p className="lead-company">
						{[record.industry, record.location].filter(Boolean).join(" · ")}
					</p>
				)}
			</div>
			<div className="lead-contact-values">
				{"domain" in record && record.domain && <span>{record.domain}</span>}
				{"email" in record && record.email && (
					<span className="lead-email" title={record.email}>
						{record.email}
					</span>
				)}
				{"phone" in record && record.phone && <span>{record.phone}</span>}
			</div>
			<div>
				<span className={record.archivedAt ? "status-badge" : "active"}>
					{record.archivedAt ? "Archived" : "Active"}
				</span>
				{record.ownerId === null && (
					<span className="status-badge">Unassigned</span>
				)}
				{"optedOut" in record && record.optedOut && (
					<span className="status-badge">Opted out</span>
				)}
			</div>
			<div className="record-tools">
				<details
					className="lead-source"
					onToggle={(event) => setDetails(event.currentTarget.open)}
				>
					<summary>{label} details</summary>
					{details && detail.isPending && <p role="status">Loading details…</p>}
					{details && <RecordError error={detail.error} />}
					{details && detail.isSuccess && (
						<CustomerDetails
							record={detail.data}
							workspace={workspace}
							session={session}
						/>
					)}
				</details>
				<FieldDetails record={record} />
				<RecordHistory
					workspace={scope.workspace}
					session={session}
					kind={kind}
					record={record.id}
					name={record.name}
				/>
				{kind === "contacts" && !record.archivedAt && (
					<ContactDuplicates
						workspace={workspace}
						session={session}
						record={record}
					/>
				)}
				{!record.archivedAt && (
					<div className="record-lifecycle">
						{edit ? (
							<CustomerForm
								kind={kind}
								workspace={workspace}
								session={session}
								record={edit}
								onCancel={() => setEdit(undefined)}
								onSaved={async () => {
									setEdit(undefined);
									await onChanged(`${label} updated.`);
								}}
							/>
						) : (
							<div className="record-actions">
								<button
									type="button"
									aria-label={`Edit ${noun} ${record.name}`}
									onClick={() => setEdit(record)}
								>
									<Pencil aria-hidden="true" /> Edit {noun}
								</button>
								<ArchiveRecord
									name={record.name}
									noun={noun}
									archive={() =>
										api.archiveCustomer(
											workspace,
											kind,
											record.id,
											record.version,
											session.csrf,
										)
									}
									onArchived={() => onChanged(`${label} archived.`)}
								/>
							</div>
						)}
					</div>
				)}
				{"optedOut" in record && (
					<OutreachControls
						kind="contacts"
						record={record}
						onChanged={onChanged}
					/>
				)}
				{kind === "contacts" && record.name !== "Erased person" && (
					<ErasePerson
						kind="contacts"
						record={record.id}
						name={record.name}
						onErased={onChanged}
					/>
				)}
				{!record.archivedAt && canManageAccess && (
					<AccessControl
						workspace={workspace}
						session={session}
						kind={kind}
						record={record}
						onChanged={onChanged}
					/>
				)}
			</div>
		</li>
	);
}

const reasons = {
	SAME_EMAIL: "Same email",
	SAME_PHONE: "Same phone",
	SAME_COMPANY: "Same company",
	SIMILAR_NAME: "Similar name in this account",
};

function ContactDuplicates({
	workspace,
	session,
	record,
}: {
	workspace: string;
	session: Session;
	record: Customer;
}) {
	const [open, setOpen] = useState(false);
	const matches = useQuery({
		queryKey: ["contacts", workspace, session.email, "duplicates", record.id],
		queryFn: ({ signal }) =>
			api.contactCandidates(workspace, record.id, signal),
		enabled: open,
	});
	return (
		<details
			className="lead-source"
			onToggle={(event) => setOpen(event.currentTarget.open)}
		>
			<summary aria-label={`Review duplicates of ${record.name}`}>
				Review duplicates
			</summary>
			<RecordError error={matches.error} />
			{open && matches.isPending && <p role="status">Checking…</p>}
			{matches.data &&
				(matches.data.length ? (
					<ul className="invitation-list" aria-label="Possible duplicates">
						{matches.data.map((match) => (
							<li key={match.id}>
								<strong>{match.name}</strong>
								<span>
									{match.kind === "leads" ? "Lead" : "Contact"} ·{" "}
									{reasons[match.reason]}
									{match.detail && ` · ${match.detail}`}
								</span>
							</li>
						))}
					</ul>
				) : (
					<p>No visible matches.</p>
				))}
		</details>
	);
}

function CustomerDetails({
	record,
	workspace,
	session,
}: {
	record: Customer;
	workspace: string;
	session: Session;
}) {
	const accountId = "accountId" in record ? record.accountId : null;
	const linked = useQuery({
		queryKey: ["accounts", workspace, session.email, accountId],
		queryFn: ({ signal }) =>
			api.customer(workspace, "accounts", accountId ?? "", signal),
		enabled: accountId !== null,
	});
	const profile =
		"domain" in record
			? [
					["Domain", record.domain],
					["Industry", record.industry],
					["Location", record.location],
					["Service fit", record.serviceFit],
				]
			: [
					["Email", record.email],
					["Phone", record.phone],
					["Source details", record.provenance],
					[
						"Account",
						linked.data?.name ??
							(accountId ? "Linked account" : "No visible account"),
					],
				];
	return (
		<dl className="record-details">
			{[["Name", record.name], ...profile]
				.filter(([, value]) => value)
				.map(([key, value]) => (
					<div key={key}>
						<dt>{key}</dt>
						<dd>{value}</dd>
					</div>
				))}
		</dl>
	);
}

function CustomerForm({
	kind,
	workspace,
	session,
	record,
	canLeaveUnassigned,
	onCancel,
	onSaved,
}: {
	kind: CustomerKind;
	workspace: string;
	session: Session;
	record?: Customer;
	canLeaveUnassigned?: boolean;
	onCancel: () => void;
	onSaved: () => Promise<void>;
}) {
	const request = useRef<{ body: string; key: string } | null>(null);
	const heading = useId();
	const label = kind === "accounts" ? "account" : "contact";
	const account = record && "domain" in record ? record : undefined;
	const contact = record && "email" in record ? record : undefined;
	const custom = useFieldInputs(record);
	const save = useMutation({
		mutationFn: (body: object) => {
			if (record)
				return api.editCustomer(
					workspace,
					kind,
					record.id,
					body,
					record.version,
					session.csrf,
				);
			const encoded = JSON.stringify(body);
			if (request.current?.body !== encoded)
				request.current = { body: encoded, key: crypto.randomUUID() };
			return api.mutate(session.csrf, {
				path: `/v1/workspaces/${workspace}/${kind}`,
				body,
				key: request.current.key,
			});
		},
		onSuccess: onSaved,
	});
	return (
		<form
			className="panel lead-form"
			aria-labelledby={heading}
			onSubmit={(event) => {
				event.preventDefault();
				if (custom.pending) return;
				const data = new FormData(event.currentTarget);
				const customFields = custom.extract(data);
				const unassigned = data.has("unassigned");
				data.delete("unassigned");
				const values = Object.fromEntries(data.entries());
				const body =
					kind === "contacts"
						? { ...values, accountId: values.accountId || null }
						: values;
				save.mutate({
					...body,
					customFields,
					...(record ? {} : { unassigned }),
				});
			}}
		>
			<h3 id={heading}>
				{record ? "Edit" : "Create"} {label}
			</h3>
			<fieldset disabled={save.isPending}>
				<label>
					{kind === "accounts" ? "Account name" : "Contact name"}
					<input
						required
						name="name"
						defaultValue={record?.name}
						maxLength={120}
					/>
				</label>
				{kind === "accounts" ? (
					<>
						<label>
							Company domain
							<input
								name="domain"
								defaultValue={account?.domain}
								maxLength={254}
							/>
						</label>
						<label>
							Industry
							<input
								name="industry"
								defaultValue={account?.industry}
								maxLength={120}
							/>
						</label>
						<label>
							Location
							<input
								name="location"
								defaultValue={account?.location}
								maxLength={160}
							/>
						</label>
						<label className="lead-provenance">
							Service fit
							<textarea
								name="serviceFit"
								defaultValue={account?.serviceFit}
								maxLength={500}
							/>
						</label>
					</>
				) : (
					<>
						<label>
							Contact email
							<input
								name="email"
								inputMode="email"
								defaultValue={contact?.email}
								maxLength={254}
							/>
						</label>
						<label>
							Phone with country code
							<input
								name="phone"
								type="tel"
								defaultValue={contact?.phone}
								maxLength={40}
							/>
						</label>
						<AccountPicker
							workspace={workspace}
							email={session.email}
							initial={contact?.accountId ?? ""}
						/>
						<label className="lead-provenance">
							Source details
							<textarea
								required
								name="provenance"
								defaultValue={contact?.provenance}
								maxLength={500}
							/>
						</label>
					</>
				)}
				{custom.inputs}
				{!record && canLeaveUnassigned && (
					<label className="record-checkbox">
						<input type="checkbox" name="unassigned" /> Leave unassigned
					</label>
				)}
				<div className="record-actions">
					<button type="submit" className="primary" disabled={custom.pending}>
						{record ? "Save changes" : `Save ${label}`}
					</button>
					<button type="button" onClick={onCancel}>
						Cancel
					</button>
				</div>
			</fieldset>
			<RecordError error={save.error} />
		</form>
	);
}

function AccountPicker({
	workspace,
	email,
	initial,
}: {
	workspace: string;
	email: string;
	initial: string;
}) {
	const [selected, setSelected] = useState(initial);
	const accounts = useInfiniteQuery({
		queryKey: ["accounts", workspace, email, "picker"],
		queryFn: ({ pageParam, signal }) =>
			api.accounts(
				workspace,
				{ state: "ACTIVE", ownership: "ALL", after: pageParam },
				signal,
			),
		initialPageParam: undefined as string | undefined,
		getNextPageParam: (last) => last.next,
	});
	const options = accounts.data?.pages.flat() ?? [];
	return (
		<div>
			<label>
				Linked account
				<select
					name="accountId"
					value={selected}
					onChange={(event) => setSelected(event.target.value)}
				>
					<option value="">No account</option>
					{initial && !options.some((option) => option.id === initial) && (
						<option value={initial}>Keep current linked account</option>
					)}
					{options.map((option) => (
						<option key={option.id} value={option.id}>
							{option.name}
						</option>
					))}
				</select>
			</label>
			{accounts.isPending && <p role="status">Loading accounts…</p>}
			<RecordError error={accounts.error} />
			{accounts.hasNextPage && (
				<button
					type="button"
					disabled={accounts.isFetchingNextPage}
					onClick={() => accounts.fetchNextPage()}
				>
					Load more accounts
				</button>
			)}
		</div>
	);
}
