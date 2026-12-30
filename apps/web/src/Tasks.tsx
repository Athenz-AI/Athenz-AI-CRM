import {
	useInfiniteQuery,
	useMutation,
	useQuery,
	useQueryClient,
} from "@tanstack/react-query";
import { useId, useRef, useState } from "react";
import {
	api,
	type SalesKind,
	type Session,
	type Task,
	type TaskFilters,
	type TaskInput,
	type Workspace,
} from "./api";
import { todayIn } from "./followUp";
import { focusFirst, RecordError, useOpener } from "./RecordControls";

type Scope = { workspace: Workspace; session: Session };
export type Link = { kind: SalesKind; record: string };
const types = {
	CALL: "Call",
	EMAIL: "Email",
	MEETING: "Meeting",
	TODO: "To do",
};
const priorities = { HIGH: "High", NORMAL: "Normal", LOW: "Low" };
export const nouns: Record<SalesKind, string> = {
	leads: "Lead",
	contacts: "Contact",
	accounts: "Account",
	deals: "Deal",
};

export function showDate(date: string) {
	return new Date(`${date}T00:00:00`).toLocaleDateString(undefined, {
		dateStyle: "medium",
	});
}

function TaskForm({
	workspace,
	session,
	task,
	link,
	onDone,
}: Scope & { task?: Task; link?: Link; onDone: (message?: string) => void }) {
	const heading = useId();
	const client = useQueryClient();
	const retry = useRef<{ payload: string; key: string } | null>(null);
	const people = useQuery({
		queryKey: ["assignees", workspace.id, session.email],
		queryFn: ({ signal }) => api.assignees(workspace.id, signal),
	});
	const self = people.data?.find(
		(p) => p.email === session.email.toLowerCase(),
	);
	const save = useMutation({
		mutationFn: async (input: TaskInput) => {
			if (task)
				return api.editTask(
					workspace.id,
					task.id,
					{ ...input, version: task.version },
					session.csrf,
				);
			const body = {
				...input,
				...(link && { kind: link.kind, recordId: link.record }),
			};
			const payload = JSON.stringify(body);
			if (retry.current?.payload !== payload)
				retry.current = { payload, key: crypto.randomUUID() };
			return api.createTask(
				workspace.id,
				body,
				retry.current.key,
				session.csrf,
			);
		},
		onSuccess: async () => {
			onDone(task ? "Task updated." : "Task created.");
			await client.invalidateQueries({ queryKey: ["tasks", workspace.id] });
		},
	});
	if (people.isPending) return <p role="status">Loading people…</p>;
	if (people.isError) return <RecordError error={people.error} />;
	const missing =
		task && !people.data.some((person) => person.id === task.assigneeId);
	return (
		<form
			ref={focusFirst}
			className="lead-form"
			aria-labelledby={heading}
			onSubmit={(event) => {
				event.preventDefault();
				save.mutate(
					Object.fromEntries(new FormData(event.currentTarget)) as TaskInput,
				);
			}}
		>
			<h3 id={heading}>{task ? "Edit task" : "New task"}</h3>
			<fieldset disabled={save.isPending}>
				<label>
					Task
					<input
						name="title"
						required
						maxLength={160}
						defaultValue={task?.title}
					/>
				</label>
				<label>
					Due date
					<input
						name="dueDate"
						type="date"
						required
						defaultValue={task?.dueDate ?? todayIn(workspace.timeZone)}
					/>
				</label>
				<label>
					Task type
					<select name="type" defaultValue={task?.type ?? "CALL"}>
						{Object.entries(types).map(([value, label]) => (
							<option key={value} value={value}>
								{label}
							</option>
						))}
					</select>
				</label>
				<label>
					Priority
					<select name="priority" defaultValue={task?.priority ?? "NORMAL"}>
						{Object.entries(priorities).map(([value, label]) => (
							<option key={value} value={value}>
								{label}
							</option>
						))}
					</select>
				</label>
				<label>
					Assigned to
					<select
						name="assigneeId"
						required
						defaultValue={task?.assigneeId ?? self?.id}
					>
						{missing && (
							<option value={task.assigneeId}>{task.assignee}</option>
						)}
						{people.data.map((person) => (
							<option key={person.id} value={person.id}>
								{person.email}
							</option>
						))}
					</select>
				</label>
				<label className="lead-provenance">
					Details
					<textarea
						name="details"
						maxLength={2000}
						defaultValue={task?.details}
					/>
				</label>
				<div className="record-actions">
					<button type="submit" className="primary">
						Save task
					</button>
					<button type="button" onClick={() => onDone()}>
						Cancel
					</button>
				</div>
			</fieldset>
			<RecordError error={save.error} />
		</form>
	);
}

function TaskItem({
	workspace,
	session,
	task,
	onMoved,
}: Scope & { task: Task; onMoved: () => void }) {
	const client = useQueryClient();
	const [editing, setEditing] = useState(false);
	const opener = useOpener(editing);
	const move = useMutation({
		mutationFn: (status: Task["status"]) =>
			api.moveTask(
				workspace.id,
				task.id,
				{ version: task.version, status },
				session.csrf,
			),
		// The finished task leaves the list and takes the focused button with it.
		onSuccess: onMoved,
		onSettled: () =>
			client.invalidateQueries({ queryKey: ["tasks", workspace.id] }),
	});
	return (
		<li className="lead-card">
			<div className="lead-identity" data-letter={types[task.type][0]}>
				<strong className="lead-name" title={task.title}>
					{task.title}
				</strong>
				{task.recordTitle && task.kind && (
					<p className="lead-company" title={task.recordTitle}>
						{nouns[task.kind]} · {task.recordTitle}
					</p>
				)}
			</div>
			<div className="lead-contact">
				<p>
					{task.status === "DONE" && task.completedAt
						? `Done ${new Date(task.completedAt).toLocaleDateString()}`
						: `Due ${showDate(task.dueDate)}`}
				</p>
				<p className="lead-email" title={task.assignee}>
					{task.assignee}
				</p>
			</div>
			<div>
				{task.overdue && <span className="status-badge danger">Overdue</span>}
				{task.priority !== "NORMAL" && (
					<span className="status-badge">
						{priorities[task.priority]} priority
					</span>
				)}
				{task.status === "CANCELLED" && (
					<span className="status-badge">Cancelled</span>
				)}
			</div>
			<div className="record-tools">
				{task.details && <p className="agent-body">{task.details}</p>}
				{editing ? (
					<TaskForm
						workspace={workspace}
						session={session}
						task={task}
						onDone={() => setEditing(false)}
					/>
				) : (
					<div className="record-actions">
						{task.status === "OPEN" ? (
							<>
								<button
									type="button"
									className="primary"
									aria-label={`Complete ${task.title}`}
									disabled={move.isPending}
									onClick={() => move.mutate("DONE")}
								>
									Complete
								</button>
								<button
									type="button"
									ref={opener}
									aria-label={`Edit task ${task.title}`}
									onClick={() => setEditing(true)}
								>
									Edit task
								</button>
								<button
									type="button"
									aria-label={`Cancel task ${task.title}`}
									disabled={move.isPending}
									onClick={() => move.mutate("CANCELLED")}
								>
									Cancel task
								</button>
							</>
						) : (
							<button
								type="button"
								aria-label={`Reopen ${task.title}`}
								disabled={move.isPending}
								onClick={() => move.mutate("OPEN")}
							>
								Reopen
							</button>
						)}
					</div>
				)}
				<RecordError error={move.error} />
			</div>
		</li>
	);
}

export function TaskList({
	workspace,
	session,
	filters,
	link,
	empty,
}: Scope & { filters: TaskFilters; link?: Link; empty: string }) {
	const [adding, setAdding] = useState(false);
	const opener = useOpener(adding);
	const [notice, setNotice] = useState("");
	const rows = useInfiniteQuery({
		queryKey: ["tasks", workspace.id, session.email, filters],
		initialPageParam: undefined as string | undefined,
		queryFn: ({ pageParam, signal }) =>
			api.tasks(workspace.id, { ...filters, after: pageParam }, signal),
		getNextPageParam: (page) => page.next,
	});
	const tasks = rows.data?.pages.flat() ?? [];
	return (
		<>
			{notice && <p role="status">{notice}</p>}
			{adding ? (
				<TaskForm
					workspace={workspace}
					session={session}
					link={link}
					onDone={(message) => {
						setAdding(false);
						setNotice(message ?? "");
					}}
				/>
			) : (
				<div className="record-actions">
					<button type="button" ref={opener} onClick={() => setAdding(true)}>
						Add task
					</button>
				</div>
			)}
			<RecordError error={rows.error} />
			{rows.isPending && <p role="status">Loading tasks…</p>}
			{rows.isSuccess && !tasks.length && <p>{empty}</p>}
			{tasks.length > 0 && (
				<ul className="lead-list" aria-label="Tasks">
					{tasks.map((task) => (
						<TaskItem
							key={`${task.id}:${task.version}`}
							workspace={workspace}
							session={session}
							task={task}
							onMoved={() => opener.current?.focus()}
						/>
					))}
				</ul>
			)}
			{rows.hasNextPage && (
				<button
					type="button"
					disabled={rows.isFetchingNextPage}
					onClick={() => rows.fetchNextPage()}
				>
					More tasks
				</button>
			)}
		</>
	);
}

export function Tasks({ workspace, session }: Scope) {
	const [filters, setFilters] = useState<TaskFilters>({
		status: "OPEN",
		due: "ALL",
		owner: "MINE",
	});
	const counts = useQuery({
		queryKey: ["tasks", workspace.id, session.email, "counts", filters.owner],
		queryFn: ({ signal }) =>
			api.taskCounts(workspace.id, filters.owner, signal),
		refetchInterval: 60000,
	});
	const change = (next: Partial<TaskFilters>) =>
		setFilters({ ...filters, ...next });
	return (
		<section className="lead-section" aria-label="Tasks">
			<div className="page-title">
				<h2>Tasks</h2>
				{counts.data && (
					<span className="result-count">
						{counts.data.overdue} overdue · {counts.data.today} today ·{" "}
						{counts.data.upcoming} upcoming
					</span>
				)}
			</div>
			<div className="record-filters">
				<label>
					Whose tasks
					<select
						value={filters.owner}
						onChange={(event) =>
							change({ owner: event.target.value as TaskFilters["owner"] })
						}
					>
						<option value="MINE">Assigned to me</option>
						<option value="ALL">All I can see</option>
					</select>
				</label>
				<label>
					Due
					<select
						value={filters.due}
						onChange={(event) =>
							change({ due: event.target.value as TaskFilters["due"] })
						}
					>
						<option value="ALL">Any date</option>
						<option value="OVERDUE">Before today</option>
						<option value="TODAY">Today</option>
						<option value="UPCOMING">After today</option>
					</select>
				</label>
				<label>
					Status
					<select
						value={filters.status}
						onChange={(event) =>
							change({ status: event.target.value as TaskFilters["status"] })
						}
					>
						<option value="OPEN">Open</option>
						<option value="DONE">Done</option>
						<option value="CANCELLED">Cancelled</option>
						<option value="ALL">All</option>
					</select>
				</label>
			</div>
			<TaskList
				workspace={workspace}
				session={session}
				filters={filters}
				empty="No tasks match these filters."
			/>
		</section>
	);
}
