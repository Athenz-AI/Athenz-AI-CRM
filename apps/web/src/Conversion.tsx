import {
	useInfiniteQuery,
	useMutation,
	useQuery,
	useQueryClient,
} from "@tanstack/react-query";
import { useRef, useState } from "react";
import {
	api,
	type ConversionDraft,
	type ConversionView,
	type Lead,
	type Session,
} from "./api";
import { useNewRecordFields } from "./Fields";
import { RecordError } from "./RecordControls";

type Scope = {
	workspace: string;
	lead: Lead;
	session: Session;
	onChanged: (message: string) => Promise<void>;
};

export function Conversion(props: Scope) {
	const [open, setOpen] = useState(false);
	return (
		<div className="record-lifecycle">
			<button type="button" aria-expanded={open} onClick={() => setOpen(!open)}>
				{props.lead.converted
					? "Conversion details"
					: "Qualification and conversion"}
			</button>
			{open && <ConversionPanel {...props} />}
		</div>
	);
}

function ConversionPanel({ workspace, session, lead, onChanged }: Scope) {
	const client = useQueryClient();
	const key = ["conversion", workspace, session.email, lead.id, lead.version];
	const status = useQuery({
		queryKey: key,
		queryFn: ({ signal }) => api.conversion(workspace, lead.id, signal),
		// A successful mutation can publish the new version before the lead list refetches.
		placeholderData: (previous) =>
			previous?.version === lead.version ? previous : undefined,
		refetchOnWindowFocus: lead.converted,
		refetchOnReconnect: lead.converted,
		refetchInterval: lead.converted ? 30000 : false,
		gcTime: 0,
	});
	async function saved(result: ConversionView) {
		client.setQueryData(key, result);
		const converted = result.status === "CONVERTED";
		if (converted)
			await Promise.all(
				["accounts", "contacts", "deals"].map((kind) =>
					client.invalidateQueries({
						queryKey: [kind, workspace, session.email],
					}),
				),
			);
		await onChanged(converted ? "Lead converted." : "Lead qualified.");
	}
	const qualify = useMutation({
		mutationFn: (version: number) =>
			api.qualify(workspace, lead.id, version, session.csrf),
		onSuccess: saved,
	});
	if (status.isError) return <RecordError error={status.error} />;
	if (status.isPending) return <p role="status">Checking qualification…</p>;
	const current = status.data;
	if (current.status === "CONVERTED")
		return (
			<section aria-label="Conversion results">
				{!current.accountId && !current.contactId && !current.dealId && (
					<p>No linked records are visible.</p>
				)}
				<dl className="record-details">
					{current.accountId && (
						<div>
							<dt>Account ID</dt>
							<dd>{current.accountId}</dd>
						</div>
					)}
					{current.contactId && (
						<div>
							<dt>Contact ID</dt>
							<dd>{current.contactId}</dd>
						</div>
					)}
					{current.dealId && (
						<div>
							<dt>Deal ID</dt>
							<dd>{current.dealId}</dd>
						</div>
					)}
				</dl>
			</section>
		);
	if (current.version !== lead.version)
		return (
			<p role="status">
				The lead has changed. Refresh the record before continuing.
			</p>
		);
	if (current.status === "NEW")
		return (
			<>
				<p>Qualify this lead to create a deal and link the customer records.</p>
				<button
					type="button"
					className="primary"
					disabled={qualify.isPending}
					onClick={() => qualify.mutate(current.version)}
				>
					Qualify lead
				</button>
				<RecordError error={qualify.error} />
			</>
		);
	return (
		<ConversionForm
			workspace={workspace}
			session={session}
			lead={lead}
			saved={saved}
		/>
	);
}

function ConversionForm({
	workspace,
	session,
	lead,
	saved,
}: Omit<Scope, "onChanged"> & {
	saved: (result: ConversionView) => Promise<void>;
}) {
	const retry = useRef<{ payload: string; key: string } | null>(null);
	const pipelines = usePipelinePages(workspace, session);
	const picker = useCustomerPicker(workspace, session);
	const { accountId, contactId, missingSelection } = picker;
	const dealFields = useNewRecordFields(
		workspace,
		session.email,
		"deals",
		true,
		lead,
	);
	const accountFields = useNewRecordFields(
		workspace,
		session.email,
		"accounts",
		!accountId,
	);
	const contactFields = useNewRecordFields(
		workspace,
		session.email,
		"contacts",
		!contactId,
	);
	const convert = useMutation({
		mutationFn: (draft: ConversionDraft) => {
			const payload = JSON.stringify(draft);
			if (retry.current?.payload !== payload)
				retry.current = { payload, key: crypto.randomUUID() };
			return api.convert(
				workspace,
				lead.id,
				draft,
				retry.current.key,
				session.csrf,
			);
		},
		onSuccess: saved,
	});
	const pending =
		pipelines.isPending ||
		picker.pending ||
		dealFields.pending ||
		accountFields.pending ||
		contactFields.pending;
	const error =
		pipelines.error ??
		picker.error ??
		dealFields.error ??
		(!accountId ? accountFields.error : null) ??
		(!contactId ? contactFields.error : null);
	return (
		<form
			aria-label="Convert qualified lead"
			className="lead-form"
			onSubmit={(event) => {
				event.preventDefault();
				if (pending || error || missingSelection) return;
				const data = new FormData(event.currentTarget);
				convert.mutate({
					version: lead.version,
					dealTitle: String(data.get("dealTitle")).trim(),
					pipelineId: String(data.get("pipelineId")),
					accountId: accountId || undefined,
					contactId: contactId || undefined,
					dealCustomFields: dealFields.extract(data),
					accountCustomFields: accountId
						? undefined
						: accountFields.extract(data),
					contactCustomFields: contactId
						? undefined
						: contactFields.extract(data),
				});
			}}
		>
			<h3>Convert qualified lead</h3>
			<fieldset disabled={convert.isPending}>
				<label>
					Deal title
					<input
						required
						maxLength={160}
						name="dealTitle"
						defaultValue={lead.company || lead.name}
					/>
				</label>
				<label>
					Pipeline
					<select name="pipelineId" required defaultValue="">
						<option disabled value="">
							Choose a pipeline
						</option>
						{pipelines.data?.pages.flat().map((p) => (
							<option key={p.id} value={p.id}>
								{p.name}
							</option>
						))}
					</select>
				</label>
				{pipelines.hasNextPage && (
					<button
						type="button"
						disabled={pipelines.isFetching}
						onClick={() => pipelines.fetchNextPage()}
					>
						More pipelines
					</button>
				)}
				{dealFields.inputs}
				{picker.inputs(lead, accountFields.inputs, contactFields.inputs)}
				<button
					type="submit"
					className="primary"
					disabled={pending || !!error || missingSelection}
				>
					Convert lead
				</button>
			</fieldset>
			{missingSelection && (
				<p role="alert">
					A selected record is unavailable. Reopen the conversion to choose
					again.
				</p>
			)}
			<RecordError error={error || convert.error} />
		</form>
	);
}

export function usePipelinePages(workspace: string, session: Session) {
	return useInfiniteQuery({
		queryKey: ["pipelines", workspace, session.email],
		initialPageParam: undefined as string | undefined,
		queryFn: ({ pageParam, signal }) =>
			api.pipelines(
				workspace,
				signal,
				pageParam ? { after: pageParam } : undefined,
			),
		getNextPageParam: (page) =>
			page.length === 100 ? page.at(-1)?.id : undefined,
	});
}
export function useCustomerPicker(workspace: string, session: Session) {
	const [accountId, setAccountId] = useState("");
	const [contactId, setContactId] = useState("");
	const [contactSearch, setContactSearch] = useState("");
	const accounts = useInfiniteQuery({
		queryKey: ["accounts", workspace, session.email, "picker"],
		initialPageParam: undefined as string | undefined,
		queryFn: ({ signal, pageParam }) =>
			api.accounts(
				workspace,
				{ state: "ACTIVE", ownership: "ALL", after: pageParam },
				signal,
			),
		getNextPageParam: (page) => page.next,
	});
	const contacts = useInfiniteQuery({
		queryKey: ["contacts", workspace, session.email, "picker"],
		initialPageParam: undefined as string | undefined,
		queryFn: ({ signal, pageParam }) =>
			api.contacts(
				workspace,
				{ state: "ACTIVE", ownership: "ALL", after: pageParam },
				signal,
			),
		getNextPageParam: (page) => page.next,
		enabled: !!accountId,
	});
	const linked =
		contacts.data?.pages
			.flat()
			.filter((contact) => contact.accountId === accountId) ?? [];
	const missingSelection =
		(!!accountId &&
			!accounts.data?.pages.flat().some((a) => a.id === accountId)) ||
		(!!contactId && !linked.some((c) => c.id === contactId));
	return {
		accountId,
		contactId,
		missingSelection,
		pending: accounts.isPending || (!!accountId && contacts.isPending),
		error: accounts.error ?? (accountId ? contacts.error : null),
		inputs: (
			lead?: Lead,
			accountInputs?: React.ReactNode,
			contactInputs?: React.ReactNode,
		) => (
			<>
				<label>
					Account
					<select
						name="accountId"
						required={!lead}
						value={accountId}
						onChange={(event) => {
							setAccountId(event.target.value);
							setContactId("");
							setContactSearch("");
						}}
					>
						<option value="">
							{lead
								? `Create account · ${lead.company || lead.name}`
								: "Choose an account"}
						</option>
						{accounts.data?.pages.flat().map((a) => (
							<option key={a.id} value={a.id}>
								{a.name} · {a.domain || a.id.slice(0, 8)}
							</option>
						))}
					</select>
				</label>
				{accounts.hasNextPage && (
					<button
						type="button"
						disabled={accounts.isFetching}
						onClick={() => accounts.fetchNextPage()}
					>
						More accounts
					</button>
				)}
				{!accountId && accountInputs}
				{lead ? (
					<label>
						Contact
						<select
							name="contactId"
							required={!lead}
							value={contactId}
							onChange={(event) => setContactId(event.target.value)}
						>
							<option value="">
								{lead
									? `Create contact · ${lead.name}`
									: "Choose a linked contact"}
							</option>
							{linked.map((c) => (
								<option key={c.id} value={c.id}>
									{c.name} · {c.email || c.id.slice(0, 8)}
								</option>
							))}
						</select>
					</label>
				) : (
					<div>
						<label>
							Contact
							<input
								type="text"
								required
								disabled={!accountId}
								placeholder={
									accountId ? "Type a name or email" : "Choose an account first"
								}
								value={contactSearch}
								onChange={(event) => {
									setContactSearch(event.target.value);
									setContactId("");
								}}
							/>
						</label>
						{accountId && !contactId && contactSearch.trim() && (
							<div>
								{linked
									.filter((contact) =>
										`${contact.name} ${contact.email ?? ""}`
											.toLowerCase()
											.includes(contactSearch.trim().toLowerCase()),
									)
									.slice(0, 8)
									.map((contact) => (
										<button
											key={contact.id}
											type="button"
											onClick={() => {
												setContactSearch(contact.name);
												setContactId(contact.id);
											}}
										>
											{contact.name} · {contact.email || contact.id.slice(0, 8)}
										</button>
									))}
								<small>
									Choose a matching contact to link it to this deal.
								</small>
							</div>
						)}
					</div>
				)}
				{accountId && contacts.hasNextPage && (
					<button
						type="button"
						disabled={contacts.isFetching}
						onClick={() => contacts.fetchNextPage()}
					>
						More contacts
					</button>
				)}
				{!contactId && contactInputs}
			</>
		),
	};
}
