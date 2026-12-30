import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useState } from "react";
import { api, type OutreachKind, type Session, type Workspace } from "./api";
import { save as saveFile } from "./DataTools";
import { useScope } from "./Fields";
import { focusFirst, RecordError, useOpener } from "./RecordControls";

type Scope = { workspace: Workspace; session: Session };

export function ErasePerson({
	kind,
	record,
	name,
	onErased,
}: {
	kind: OutreachKind;
	record: string;
	name: string;
	onErased: (message: string) => Promise<void>;
}) {
	const { workspace, session } = useScope();
	const client = useQueryClient();
	const heading = useId();
	const [open, setOpen] = useState(false);
	const opener = useOpener(open);
	const erase = useMutation({
		mutationFn: () => api.erasePerson(workspace.id, kind, record, session.csrf),
		onSuccess: async () => {
			setOpen(false);
			await onErased("Person erased.");
			await client.invalidateQueries();
		},
	});
	if (workspace.role !== "OWNER" && workspace.role !== "ADMIN") return null;
	if (!open)
		return (
			<div className="record-actions">
				<button
					type="button"
					ref={opener}
					aria-label={`Erase person ${name}`}
					onClick={() => {
						erase.reset();
						setOpen(true);
					}}
				>
					Erase person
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
				erase.mutate();
			}}
		>
			<h3 id={heading}>Erase {name}</h3>
			<p>
				This permanently removes their name, contact details, notes, tasks and
				custom fields from this record and every record linked to it. Deals stay
				without the personal details. An opt-out stays in force. This cannot be
				undone.
			</p>
			<fieldset disabled={erase.isPending}>
				<label>
					Type ERASE to confirm
					<input
						required
						pattern="ERASE"
						autoComplete="off"
						title="Type ERASE in capital letters"
					/>
				</label>
				<div className="record-actions">
					<button type="submit" className="danger">
						Erase permanently
					</button>
					<button type="button" onClick={() => setOpen(false)}>
						Cancel
					</button>
				</div>
			</fieldset>
			<RecordError error={erase.error} />
		</form>
	);
}

export function WorkspaceData({ workspace, session }: Scope) {
	const client = useQueryClient();
	const [open, setOpen] = useState(false);
	const [closing, setClosing] = useState(false);
	const [months, setMonths] = useState(
		workspace.retentionMonths?.toString() ?? "",
	);
	const use = useQuery({
		queryKey: ["usage", workspace.id, session.email],
		queryFn: ({ signal }) => api.workspaceUse(workspace.id, signal),
		enabled: open,
	});
	const refresh = () => client.invalidateQueries({ queryKey: ["session"] });
	const download = useMutation({
		mutationFn: () => api.exportWorkspace(workspace.id, session.csrf),
		onSuccess: (file) => saveFile(file, "athenz-workspace.zip"),
	});
	const retain = useMutation({
		mutationFn: () =>
			api.setRetention(
				workspace.id,
				{ version: workspace.version, months: months ? Number(months) : null },
				session.csrf,
			),
		onSettled: refresh,
	});
	const close = useMutation({
		mutationFn: (confirmation: string | null) =>
			confirmation === null
				? api.cancelClosure(workspace.id, workspace.version, session.csrf)
				: api.closeWorkspace(
						workspace.id,
						{ version: workspace.version, confirmation },
						session.csrf,
					),
		onSuccess: () => setClosing(false),
		onSettled: refresh,
	});
	return (
		<details
			className="panel"
			onToggle={(event) => setOpen(event.currentTarget.open)}
		>
			<summary>Data and privacy</summary>
			<RecordError error={use.error} />
			{use.data && (
				<dl className="record-details">
					<div>
						<dt>Records</dt>
						<dd>
							{use.data.records.toLocaleString()} of{" "}
							{use.data.recordLimit.toLocaleString()}
						</dd>
					</div>
					<div>
						<dt>Members and invitations</dt>
						<dd>
							{use.data.members} of {use.data.memberLimit}
						</dd>
					</div>
				</dl>
			)}
			{workspace.role === "OWNER" && (
				<>
					<div className="record-actions">
						<button
							type="button"
							disabled={download.isPending}
							onClick={() => download.mutate()}
						>
							{download.isPending ? "Preparing…" : "Download all data"}
						</button>
					</div>
					<p>
						A ZIP file with every record in this workspace. It contains personal
						data, so store it safely.
					</p>
					<RecordError error={download.error} />
					<form
						aria-label="Data retention"
						onSubmit={(event) => {
							event.preventDefault();
							retain.mutate();
						}}
					>
						<label>
							Erase archived people automatically
							<select
								value={months}
								onChange={(event) => setMonths(event.target.value)}
							>
								<option value="">Never</option>
								{[...new Set([12, 24, 36, 60, workspace.retentionMonths ?? 24])]
									.sort((a, b) => a - b)
									.map((value) => (
										<option key={value} value={value}>
											After {value} months
										</option>
									))}
							</select>
						</label>
						<button
							type="submit"
							disabled={
								retain.isPending ||
								months === (workspace.retentionMonths?.toString() ?? "")
							}
						>
							Save retention
						</button>
						<RecordError error={retain.error} />
					</form>
					{workspace.closesAt ? (
						<div className="record-actions">
							<button
								type="button"
								disabled={close.isPending}
								onClick={() => close.mutate(null)}
							>
								Keep this workspace
							</button>
						</div>
					) : closing ? (
						<form
							ref={focusFirst}
							aria-label="Close workspace"
							onSubmit={(event) => {
								event.preventDefault();
								close.mutate(
									String(new FormData(event.currentTarget).get("name")),
								);
							}}
						>
							<p>
								Everything in this workspace is permanently deleted after 30
								days. You can change your mind until then. Download your data
								first.
							</p>
							<label>
								Type the workspace name to confirm
								<input name="name" required autoComplete="off" />
							</label>
							<div className="record-actions">
								<button
									type="submit"
									className="danger"
									disabled={close.isPending || retain.isPending}
								>
									Close in 30 days
								</button>
								<button type="button" onClick={() => setClosing(false)}>
									Cancel
								</button>
							</div>
						</form>
					) : (
						<div className="record-actions">
							<button
								type="button"
								disabled={retain.isPending}
								onClick={() => setClosing(true)}
							>
								Close workspace
							</button>
						</div>
					)}
					<RecordError error={close.error} />
				</>
			)}
		</details>
	);
}

export function ClosureNotice({ workspace }: { workspace: Workspace }) {
	if (!workspace.closesAt) return null;
	return (
		<p role="alert" className="panel">
			This workspace closes on{" "}
			{new Date(workspace.closesAt).toLocaleDateString(undefined, {
				dateStyle: "long",
				timeZone: workspace.timeZone,
			})}
			. Everything in it will then be deleted. An owner can stop this in
			Settings.
		</p>
	);
}
