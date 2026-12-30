import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useState } from "react";
import { api, type Lead, type OutreachKind } from "./api";
import { useScope } from "./Fields";
import { focusFirst, RecordError, useOpener } from "./RecordControls";

const channels = {
	EMAIL: "Email",
	PHONE: "Phone",
	LIVE_CALL: "During a CRM call",
	WEB: "Website",
	IN_PERSON: "In person",
	OTHER: "Other",
};
const bases = {
	CONSENT_RECORDED: "Consent recorded",
	OTHER_BASIS_RECORDED: "Other basis recorded",
	UNKNOWN: "Unknown",
	DO_NOT_CONTACT: "Do not contact",
};

function useOutreachRefresh() {
	const client = useQueryClient();
	return () =>
		Promise.all(
			["leads", "contacts", "agent-history", "agent-activity", "outreach"].map(
				(key) => client.invalidateQueries({ queryKey: [key] }),
			),
		);
}

export function OptOutForm({
	kind,
	record,
	name,
	channel = "EMAIL",
	onSaved,
	onCancel,
}: {
	kind: OutreachKind;
	record: string;
	name?: string;
	channel?: keyof typeof channels;
	onSaved?: (message: string) => unknown;
	onCancel?: () => void;
}) {
	const { workspace, session } = useScope();
	const refresh = useOutreachRefresh();
	const heading = useId();
	const save = useMutation({
		mutationFn: (form: FormData) =>
			api.optOut(
				workspace.id,
				kind,
				record,
				{
					channel: String(form.get("channel")),
					reason: String(form.get("reason")).trim(),
				},
				session.csrf,
			),
		onSuccess: async (result) => {
			await onSaved?.(
				result.inFlight
					? "Opt-out saved. One message was already being sent. No further outreach is allowed."
					: "Opt-out saved. Drafts and calls for this person are cancelled.",
			);
			await refresh();
		},
	});
	return (
		<form
			ref={focusFirst}
			className="lead-form"
			aria-labelledby={heading}
			onSubmit={(event) => {
				event.preventDefault();
				save.mutate(new FormData(event.currentTarget));
			}}
		>
			<h3 id={heading}>Record opt-out{name ? ` for ${name}` : ""}</h3>
			<p>
				This blocks email and calls to every record with the same address or
				number, for the whole workspace.
			</p>
			<fieldset disabled={save.isPending}>
				<label>
					How they told us
					<select name="channel" defaultValue={channel}>
						{Object.entries(channels).map(([value, label]) => (
							<option key={value} value={value}>
								{label}
							</option>
						))}
					</select>
				</label>
				<label>
					What they asked for
					<input name="reason" required maxLength={500} />
				</label>
				<div className="record-actions">
					<button type="submit" className="primary">
						Save opt-out
					</button>
					{onCancel && (
						<button type="button" onClick={onCancel}>
							Cancel
						</button>
					)}
				</div>
			</fieldset>
			<RecordError error={save.error} />
		</form>
	);
}

export function OutreachControls({
	kind,
	record,
	onChanged,
}: {
	kind: OutreachKind;
	record: { id: string; name: string; optedOut: boolean };
	onChanged: (message: string) => Promise<void>;
}) {
	const { workspace } = useScope();
	const [open, setOpen] = useState(false);
	const opener = useOpener(open);
	const canRestore = workspace.role === "OWNER" || workspace.role === "ADMIN";
	if (record.optedOut && !canRestore) return null;
	if (!open)
		return (
			<div className="record-actions">
				<button
					type="button"
					ref={opener}
					aria-label={`${record.optedOut ? "Review opt-out" : "Record opt-out"} for ${record.name}`}
					onClick={() => setOpen(true)}
				>
					{record.optedOut ? "Review opt-out" : "Record opt-out"}
				</button>
			</div>
		);
	const close = () => setOpen(false);
	const saved = async (message: string) => {
		close();
		await onChanged(message);
	};
	return record.optedOut ? (
		<RestoreForm kind={kind} record={record} onSaved={saved} onCancel={close} />
	) : (
		<OptOutForm
			kind={kind}
			record={record.id}
			name={record.name}
			onSaved={saved}
			onCancel={close}
		/>
	);
}

function RestoreForm({
	kind,
	record,
	onSaved,
	onCancel,
}: {
	kind: OutreachKind;
	record: { id: string; name: string };
	onSaved: (message: string) => Promise<void>;
	onCancel: () => void;
}) {
	const { workspace, session } = useScope();
	const refresh = useOutreachRefresh();
	const heading = useId();
	const history = useQuery({
		queryKey: ["outreach", workspace.id, session.email, kind, record.id],
		queryFn: ({ signal }) =>
			api.outreachHistory(workspace.id, kind, record.id, signal),
	});
	const restore = useMutation({
		mutationFn: (form: FormData) =>
			api.restoreOutreach(
				workspace.id,
				kind,
				record.id,
				{
					reason: String(form.get("reason")).trim(),
					evidence: String(form.get("evidence")).trim(),
				},
				session.csrf,
			),
		onSuccess: async () => {
			await onSaved("Opt-out lifted. Cancelled work stays cancelled.");
			await refresh();
		},
	});
	return (
		<form
			ref={focusFirst}
			className="lead-form"
			aria-labelledby={heading}
			onSubmit={(event) => {
				event.preventDefault();
				restore.mutate(new FormData(event.currentTarget));
			}}
		>
			<h3 id={heading}>Opt-out for {record.name}</h3>
			<RecordError error={history.error} />
			{history.isSuccess &&
				(history.data.length ? (
					<ul aria-label="Opt-out history">
						{history.data.map((event) => (
							<li key={event.id}>
								{event.operation === "RESTORED" ? "Lifted" : "Opted out"} ·{" "}
								{new Date(event.createdAt).toLocaleString()} · {event.actor}
								<br />
								{event.reason}
								{event.evidence && ` · ${event.evidence}`}
							</li>
						))}
					</ul>
				) : (
					<p>Recorded on another record with the same address or number.</p>
				))}
			<fieldset disabled={restore.isPending}>
				<label>
					Why the opt-out is being lifted
					<input name="reason" required maxLength={500} />
				</label>
				<label>
					New consent evidence
					<input
						name="evidence"
						required
						minLength={8}
						maxLength={500}
						placeholder="Source and date of the new consent"
					/>
				</label>
				<div className="record-actions">
					<button type="submit" className="primary">
						Lift opt-out
					</button>
					<button type="button" onClick={onCancel}>
						Cancel
					</button>
				</div>
			</fieldset>
			<RecordError error={restore.error} />
		</form>
	);
}

export function PermissionControl({
	lead,
	onChanged,
}: {
	lead: Lead;
	onChanged: (message: string) => Promise<void>;
}) {
	const { workspace, session } = useScope();
	const [open, setOpen] = useState(false);
	const opener = useOpener(open);
	const heading = useId();
	const change = useMutation({
		mutationFn: (form: FormData) =>
			api.changePermission(
				workspace.id,
				lead.id,
				{
					version: lead.version,
					permissionBasis: String(form.get("permissionBasis")),
					evidence: String(form.get("evidence")).trim(),
				},
				session.csrf,
			),
		onSuccess: async () => {
			setOpen(false);
			await onChanged("Permission basis updated.");
		},
	});
	if (!open)
		return (
			<div className="record-actions">
				<button
					type="button"
					ref={opener}
					aria-label={`Change permission for ${lead.name}`}
					onClick={() => {
						change.reset();
						setOpen(true);
					}}
				>
					Change permission
				</button>
			</div>
		);
	return (
		<form
			ref={focusFirst}
			className="lead-form"
			aria-labelledby={heading}
			onSubmit={(event) => {
				event.preventDefault();
				change.mutate(new FormData(event.currentTarget));
			}}
		>
			<h3 id={heading}>Change permission for {lead.name}</h3>
			{lead.optedOut && <p>This does not lift the opt-out.</p>}
			<fieldset disabled={change.isPending}>
				<label>
					New permission basis
					<select name="permissionBasis" required defaultValue="">
						<option value="" disabled>
							Choose a basis
						</option>
						{Object.entries(bases)
							.filter(([value]) => value !== lead.permissionBasis)
							.map(([value, label]) => (
								<option key={value} value={value}>
									{label}
								</option>
							))}
					</select>
				</label>
				<label>
					Evidence
					<input
						name="evidence"
						required
						minLength={8}
						maxLength={500}
						placeholder="Source and date"
					/>
				</label>
				<div className="record-actions">
					<button type="submit" className="primary">
						Save permission
					</button>
					<button type="button" onClick={() => setOpen(false)}>
						Cancel
					</button>
				</div>
			</fieldset>
			<RecordError error={change.error} />
		</form>
	);
}
