import {
	useInfiniteQuery,
	useMutation,
	useQueryClient,
} from "@tanstack/react-query";
import { useId, useRef, useState } from "react";
import { api, type SalesKind, type Session, type Workspace } from "./api";
import { focusFirst, RecordError, useOpener } from "./RecordControls";
import { nouns, TaskList } from "./Tasks";

const types = { NOTE: "Note", CALL: "Call", MEETING: "Meeting" };
type Props = {
	workspace: Workspace;
	session: Session;
	kind: SalesKind;
	record: string;
	name: string;
};

/** Local date and time in the format a datetime-local input expects. */
function localNow() {
	const now = new Date();
	return new Date(now.getTime() - now.getTimezoneOffset() * 60000)
		.toISOString()
		.slice(0, 16);
}

export function RecordHistory(props: Props) {
	const [open, setOpen] = useState(false);
	return (
		<details
			className="lead-source"
			onToggle={(event) => {
				if (event.target === event.currentTarget)
					setOpen(event.currentTarget.open);
			}}
		>
			<summary aria-label={`Activity and tasks for ${props.name}`}>
				Activity and tasks
			</summary>
			{open && <History {...props} />}
		</details>
	);
}

export function History({ workspace, session, kind, record }: Props) {
	const [logging, setLogging] = useState(false);
	const opener = useOpener(logging);
	const rows = useInfiniteQuery({
		queryKey: ["timeline", workspace.id, session.email, kind, record],
		initialPageParam: undefined as string | undefined,
		queryFn: ({ pageParam, signal }) =>
			api.timeline(workspace.id, kind, record, pageParam, signal),
		getNextPageParam: (page) => page.next,
	});
	const entries = rows.data?.pages.flat() ?? [];
	return (
		<>
			<section aria-label="Open tasks">
				<h3>Open tasks</h3>
				<TaskList
					workspace={workspace}
					session={session}
					filters={{ status: "OPEN", due: "ALL", owner: "ALL", kind, record }}
					link={{ kind, record }}
					empty="No open tasks."
				/>
			</section>
			<section aria-label="Timeline">
				<h3>Timeline</h3>
				{logging ? (
					<LogForm
						workspace={workspace}
						session={session}
						kind={kind}
						record={record}
						onDone={() => setLogging(false)}
					/>
				) : (
					<div className="record-actions">
						<button type="button" ref={opener} onClick={() => setLogging(true)}>
							Log activity
						</button>
					</div>
				)}
				<RecordError error={rows.error} />
				{rows.isPending && <p role="status">Loading timeline…</p>}
				{rows.isSuccess && !entries.length && <p>No activity yet.</p>}
				{entries.length > 0 && (
					<ol className="invitation-list" aria-label="Timeline entries">
						{entries.map((entry) => (
							<li key={entry.id}>
								<div>
									<strong>
										{types[entry.type]} · {entry.subject}
									</strong>
									<p>
										{new Date(entry.occurredAt).toLocaleString()} ·{" "}
										{entry.actor}
										{entry.recordId !== record && ` · ${nouns[entry.kind]}`}
									</p>
									{entry.body && <p className="agent-body">{entry.body}</p>}
								</div>
							</li>
						))}
					</ol>
				)}
				{rows.hasNextPage && (
					<button
						type="button"
						disabled={rows.isFetchingNextPage}
						onClick={() => rows.fetchNextPage()}
					>
						Earlier activity
					</button>
				)}
			</section>
		</>
	);
}

function LogForm({
	workspace,
	session,
	kind,
	record,
	onDone,
}: Omit<Props, "name"> & { onDone: () => void }) {
	const heading = useId();
	const client = useQueryClient();
	const retry = useRef<{ payload: string; key: string } | null>(null);
	const save = useMutation({
		mutationFn: (form: FormData) => {
			const body = {
				...Object.fromEntries(form),
				occurredAt: new Date(String(form.get("occurredAt"))).toISOString(),
			};
			const payload = JSON.stringify(body);
			if (retry.current?.payload !== payload)
				retry.current = { payload, key: crypto.randomUUID() };
			return api.addActivity(
				workspace.id,
				kind,
				record,
				body,
				retry.current.key,
				session.csrf,
			);
		},
		onSuccess: async () => {
			await client.invalidateQueries({ queryKey: ["timeline", workspace.id] });
			onDone();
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
			<h4 id={heading}>Log activity</h4>
			<fieldset disabled={save.isPending}>
				<label>
					Activity type
					<select name="type" defaultValue="NOTE">
						{Object.entries(types).map(([value, label]) => (
							<option key={value} value={value}>
								{label}
							</option>
						))}
					</select>
				</label>
				<label>
					When it happened
					<input
						name="occurredAt"
						type="datetime-local"
						required
						defaultValue={localNow()}
						max={localNow()}
					/>
				</label>
				<label>
					Summary
					<input name="subject" required maxLength={160} />
				</label>
				<label className="lead-provenance">
					Notes
					<textarea name="body" maxLength={4000} />
				</label>
				<div className="record-actions">
					<button type="submit" className="primary">
						Save activity
					</button>
					<button type="button" onClick={onDone}>
						Cancel
					</button>
				</div>
			</fieldset>
			<RecordError error={save.error} />
		</form>
	);
}
