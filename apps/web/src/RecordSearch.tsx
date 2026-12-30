import { useQuery } from "@tanstack/react-query";
import { FileSearch, X } from "lucide-react";
import { useDeferredValue, useRef, useState } from "react";
import { api, type SalesKind, type Session, type Workspace } from "./api";
import { RecordError } from "./RecordControls";
import { nouns } from "./Tasks";
import { History } from "./Timeline";

type Scope = { workspace: Workspace; session: Session };
type Hit = { kind: SalesKind; id: string; title: string };

export function RecordSearch({ workspace, session }: Scope) {
	const dialog = useRef<HTMLDialogElement>(null);
	const [open, setOpen] = useState(false);
	const [text, setText] = useState("");
	const [selected, select] = useState<Hit>();
	const term = useDeferredValue(text.trim());
	const results = useQuery({
		queryKey: ["search", workspace.id, session.email, term],
		enabled: open && term.length >= 2,
		gcTime: 0,
		queryFn: async ({ signal }) => {
			// Wait for a pause in typing before asking the server.
			await new Promise((resolve) => setTimeout(resolve, 250));
			if (signal.aborted) throw signal.reason;
			return api.search(workspace.id, { text: term }, session.csrf, signal);
		},
	});
	const found = results.data?.filter((group) => group.total > 0) ?? [];
	return (
		<>
			<button
				type="button"
				title="Search records"
				aria-label="Search records"
				onClick={() => {
					setText("");
					select(undefined);
					setOpen(true);
					dialog.current?.showModal();
				}}
			>
				<FileSearch aria-hidden="true" />
			</button>
			<dialog
				ref={dialog}
				aria-label="Record search"
				onClose={() => {
					setOpen(false);
					select(undefined);
				}}
			>
				<div className="row">
					<h2>{selected ? selected.title : "Search records"}</h2>
					<button
						type="button"
						aria-label="Close record search"
						onClick={() => dialog.current?.close()}
					>
						<X aria-hidden="true" />
					</button>
				</div>
				{!open ? null : selected ? (
					<>
						<button type="button" onClick={() => select(undefined)}>
							Back to results
						</button>
						<RecordSummary
							workspace={workspace}
							session={session}
							kind={selected.kind}
							id={selected.id}
						/>
						<History
							workspace={workspace}
							session={session}
							kind={selected.kind}
							record={selected.id}
							name={selected.title}
						/>
					</>
				) : (
					<>
						<label>
							Name, company, email, domain or deal title
							<input
								type="search"
								value={text}
								maxLength={100}
								onChange={(event) => setText(event.target.value)}
							/>
						</label>
						<RecordError error={results.error} />
						<p role="status">
							{term.length < 2
								? "Type at least two characters."
								: results.isPending
									? "Searching…"
									: found.length === 0
										? "No records you can see match."
										: ""}
						</p>
						{found.map((group) => (
							<section
								key={group.kind}
								aria-label={`${nouns[group.kind]} results`}
							>
								<h3>
									{nouns[group.kind]}s · {group.total}
								</h3>
								<ul className="invitation-list">
									{group.hits.map((hit) => (
										<li key={hit.id}>
											<button
												type="button"
												onClick={() =>
													select({
														kind: group.kind,
														id: hit.id,
														title: hit.title,
													})
												}
											>
												{hit.title}
											</button>
											<span>{hit.detail}</span>
										</li>
									))}
								</ul>
							</section>
						))}
					</>
				)}
			</dialog>
		</>
	);
}

function RecordSummary({
	workspace,
	session,
	kind,
	id,
}: Scope & { kind: SalesKind; id: string }) {
	const record = useQuery({
		queryKey: [kind, workspace.id, session.email, "summary", id],
		queryFn: async ({ signal }): Promise<[string, string | null][]> => {
			if (kind === "leads") {
				const lead = await api.lead(workspace.id, id, signal);
				return [
					["Company", lead.company],
					["Email", lead.email],
					["Phone", lead.phone],
					["Outreach", lead.optedOut ? "Opted out" : null],
					["State", lead.archivedAt ? "Archived" : "Active"],
				];
			}
			if (kind === "deals") {
				const deal = await api.deal(workspace.id, id, signal);
				return [
					["Stage", deal.stageName],
					["Amount", deal.amount && `${deal.currency} ${deal.amount}`],
					["State", deal.archivedAt ? "Archived" : "Active"],
				];
			}
			const customer = await api.customer(workspace.id, kind, id, signal);
			return "email" in customer
				? [
						["Email", customer.email],
						["Phone", customer.phone],
						["Outreach", customer.optedOut ? "Opted out" : null],
						["State", customer.archivedAt ? "Archived" : "Active"],
					]
				: [
						["Domain", customer.domain],
						["Industry", customer.industry],
						["State", customer.archivedAt ? "Archived" : "Active"],
					];
		},
	});
	if (record.isPending) return <p role="status">Loading record…</p>;
	if (record.isError) return <RecordError error={record.error} />;
	return (
		<dl className="record-details">
			{record.data
				.filter(([, value]) => value)
				.map(([label, value]) => (
					<div key={label}>
						<dt>{label}</dt>
						<dd>{value}</dd>
					</div>
				))}
		</dl>
	);
}
