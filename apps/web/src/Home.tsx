import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { api, type Session, type Workspace } from "./api";
import { RecordError } from "./RecordControls";
import { showDate } from "./Tasks";

type Scope = { workspace: Workspace; session: Session };
export type Destination = "tasks" | "leads" | "deals" | "settings";
const sources: Record<string, string> = {
	REFERRAL: "Referral",
	WEBSITE: "Website",
	EVENT: "Event",
	OUTBOUND: "Outbound",
	OTHER: "Other",
};

/** Formats a decimal string without converting it, so large amounts keep every digit. */
export function money(amount: string) {
	const [whole = "0", fraction] = amount.split(".");
	const grouped = new Intl.NumberFormat(undefined).format(BigInt(whole));
	return fraction ? `${grouped}.${fraction.padEnd(2, "0")}` : grouped;
}

export function Home({
	workspace,
	session,
	onOpen,
}: Scope & { onOpen: (view: Destination) => void }) {
	const [days, setDays] = useState(30);
	const report = useQuery({
		queryKey: ["dashboard", workspace.id, session.email, days],
		queryFn: ({ signal }) => api.dashboard(workspace.id, days, signal),
		refetchInterval: 60000,
	});
	const data = report.data;
	const closed = data ? data.wonDeals + data.lostDeals : 0;
	return (
		<section className="lead-section" aria-label="Home">
			<div className="page-title">
				<h2>Home</h2>
				{data && (
					<span className="result-count">
						{showDate(data.from)} to {showDate(data.to)}
					</span>
				)}
			</div>
			<GettingStarted workspace={workspace} session={session} onOpen={onOpen} />
			<div className="record-filters">
				<label>
					Period
					<select
						value={days}
						onChange={(event) => setDays(Number(event.target.value))}
					>
						<option value={30}>Last 30 days</option>
						<option value={90}>Last 90 days</option>
						<option value={365}>Last 12 months</option>
					</select>
				</label>
			</div>
			<RecordError error={report.error} />
			{report.isPending && <p role="status">Loading dashboard…</p>}
			{data && (
				<>
					<section className="panel" aria-label="Needs attention">
						<h3>Needs attention</h3>
						<div className="record-actions">
							<button type="button" onClick={() => onOpen("tasks")}>
								{data.overdueTasks} overdue{" "}
								{data.overdueTasks === 1 ? "task" : "tasks"}
							</button>
							<button type="button" onClick={() => onOpen("deals")}>
								{data.staleDeals} stale{" "}
								{data.staleDeals === 1 ? "deal" : "deals"}
							</button>
						</div>
						{data.stale.length > 0 && (
							<ul className="invitation-list" aria-label="Stale deals">
								{data.stale.map((deal) => (
									<li key={deal.id}>
										<strong>{deal.title}</strong>
										<span>
											{deal.stage} · last activity {showDate(deal.lastActivity)}
										</span>
									</li>
								))}
							</ul>
						)}
						<p>
							A deal is stale after 14 days without a stage change or logged
							activity.
						</p>
					</section>
					<section className="panel" aria-label="Results">
						<h3>Results</h3>
						<dl className="record-details">
							{data.won.map((total) => (
								<div key={total.currency}>
									<dt>Won in {total.currency}</dt>
									<dd>
										{money(total.amount)} from {total.deals}{" "}
										{total.deals === 1 ? "deal" : "deals"}
									</dd>
								</div>
							))}
							<div>
								<dt>Won and lost</dt>
								<dd>
									{data.wonDeals} won, {data.lostDeals} lost
								</dd>
							</div>
							<div>
								<dt>Win rate</dt>
								<dd>
									{closed
										? `${Math.round((100 * data.wonDeals) / closed)}% of ${closed} closed deals`
										: "No deals closed in this period"}
								</dd>
							</div>
						</dl>
						<p>
							Won deals count on their closing date. Currencies are not
							combined.
						</p>
					</section>
					<section className="panel" aria-label="Open pipeline">
						<h3>Open pipeline</h3>
						<table>
							<thead>
								<tr>
									<th scope="col">Pipeline</th>
									<th scope="col">Stage</th>
									<th scope="col">Open deals</th>
								</tr>
							</thead>
							<tbody>
								{data.open.map((row) => (
									<tr key={`${row.pipeline}:${row.stage}`}>
										<td>{row.pipeline}</td>
										<td>{row.stage}</td>
										<td>{row.deals}</td>
									</tr>
								))}
							</tbody>
						</table>
					</section>
					<section className="panel" aria-label="Lead sources">
						<h3>Lead sources</h3>
						{data.sources.length ? (
							<table>
								<thead>
									<tr>
										<th scope="col">Source</th>
										<th scope="col">New leads</th>
										<th scope="col">Converted</th>
									</tr>
								</thead>
								<tbody>
									{data.sources.map((row) => (
										<tr key={row.source}>
											<td>{sources[row.source] ?? row.source}</td>
											<td>{row.leads}</td>
											<td>{row.converted}</td>
										</tr>
									))}
								</tbody>
							</table>
						) : (
							<p>No new leads in this period.</p>
						)}
					</section>
				</>
			)}
		</section>
	);
}

/** Shown to administrators until the workspace has a team and some records. */
function GettingStarted({
	workspace,
	session,
	onOpen,
}: Scope & { onOpen: (view: Destination) => void }) {
	const manages = workspace.role === "OWNER" || workspace.role === "ADMIN";
	const use = useQuery({
		queryKey: ["usage", workspace.id, session.email],
		queryFn: ({ signal }) => api.workspaceUse(workspace.id, signal),
		enabled: manages,
	});
	if (!manages || !use.data) return null;
	const steps: [boolean, string, string, Destination][] = [
		[
			use.data.members > 1,
			"Invite your team",
			"Choose what each person can see and do.",
			"settings",
		],
		[
			use.data.records > 0,
			"Add your first leads",
			"Import a CSV file or type one in.",
			"leads",
		],
	];
	if (steps.every(([done]) => done)) return null;
	return (
		<section className="panel" aria-label="Getting started">
			<h3>Getting started</h3>
			<ol className="invitation-list">
				{steps.map(([done, title, detail, view]) => (
					<li key={title}>
						<div>
							<strong>{title}</strong>
							<p>{done ? "Done" : detail}</p>
						</div>
						{!done && (
							<button type="button" onClick={() => onOpen(view)}>
								{title}
							</button>
						)}
					</li>
				))}
			</ol>
			<p>
				Then open a lead, log what you know, and add a follow-up task. Check the
				time zone in Settings, because due dates use it.
			</p>
		</section>
	);
}
