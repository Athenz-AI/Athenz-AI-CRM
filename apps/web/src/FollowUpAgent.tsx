import { useQuery } from "@tanstack/react-query";
import { Mail } from "lucide-react";
import { useState } from "react";
import { api, type Lead } from "./api";
import { useScope } from "./Fields";
import { exclude, preview } from "./followUp";
import { RecordError } from "./RecordControls";

export function FollowUpAgent({ leads }: { leads: Lead[] }) {
	const [open, setOpen] = useState(false);
	const { definitions, workspace, session } = useScope();
	const date = definitions.find(
		(f) => f.name === "Next follow-up" && f.type === "DATE",
	);
	const project = definitions.find(
		(f) => f.name === "Project type" && f.type === "CHOICE",
	);
	const recipients = new Map<string, number>();
	for (const lead of leads) {
		const email = lead.email.trim().toLowerCase();
		recipients.set(email, (recipients.get(email) ?? 0) + 1);
	}
	const reviewed = leads.map((lead) => ({
		lead,
		reason:
			exclude(lead) ??
			((recipients.get(lead.email.trim().toLowerCase()) ?? 0) > 1
				? "Shared email on this page"
				: null),
	}));
	const candidates = reviewed.filter((item) => !item.reason);
	const values = useQuery({
		queryKey: [
			"follow-up-preview",
			workspace.id,
			session.email,
			date?.id,
			date?.version,
			project?.id,
			project?.version,
			candidates.map(({ lead }) => [lead.id, lead.version]),
		],
		enabled: open && !!date,
		gcTime: 0,
		refetchInterval: 30000,
		queryFn: async ({ signal }) =>
			Promise.all(
				candidates.map(async ({ lead }) => {
					const fields = await api.fieldValues(
						workspace.id,
						"leads",
						lead.id,
						signal,
					);
					const read = (field: typeof date) =>
						fields.find(
							(v) => v.fieldId === field?.id && v.version === field?.version,
						)?.value ?? "";
					return { id: lead.id, due: read(date), service: read(project) };
				}),
			),
	});
	const now = new Date();
	const today = new Date(now.getTime() - now.getTimezoneOffset() * 60000)
		.toISOString()
		.slice(0, 10);
	const results = reviewed.map(({ lead, reason }) => {
		const fields = values.data?.find((row) => row.id === lead.id);
		const draft = fields
			? preview(lead.name, fields.service, fields.due, today)
			: null;
		return {
			lead,
			draft,
			reason:
				reason ??
				(fields?.due ? `Scheduled for ${fields.due}` : "No follow-up date"),
		};
	});
	const count = results.filter((r) => r.draft).length;
	return (
		<details
			className="agent-panel"
			onToggle={(e) => setOpen(e.currentTarget.open)}
		>
			<summary>
				<Mail size={16} aria-hidden="true" /> Email follow-ups{" "}
				<span>Preview only</span>
			</summary>
			{open && (
				<>
					<p>
						Checks the filtered leads on this page using your local date. Open
						Agents → Email for Gmail delivery.
					</p>
					{!date ? (
						<p>
							Ask a workspace owner or admin to enable Studio fields under
							Manage custom fields, then set a next follow-up date on a lead.
						</p>
					) : values.isError ? (
						<RecordError error={values.error} />
					) : values.isPending ? (
						<p role="status">Checking dates…</p>
					) : (
						<>
							<strong>
								{count} due for review · {results.length - count} skipped
							</strong>
							{results.map(({ lead, draft, reason }) =>
								draft ? (
									<details key={lead.id}>
										<summary>{lead.name} · Review email</summary>
										<p>To {lead.email}</p>
										<strong>{draft.subject}</strong>
										<div className="agent-body">{draft.body}</div>
										<p>
											Sending blocked. The address is unverified, email consent
											needs confirmation and this template has not been
											approved.
										</p>
									</details>
								) : (
									<div className="agent-skip" key={lead.id}>
										{lead.name}
										<span>{reason}</span>
									</div>
								),
							)}
						</>
					)}
				</>
			)}
		</details>
	);
}
