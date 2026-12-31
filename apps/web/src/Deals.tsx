import {
	useInfiniteQuery,
	useMutation,
	useQuery,
	useQueryClient,
} from "@tanstack/react-query";
import { BriefcaseBusiness, Columns3, Plus, Table2, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { AccessControl } from "./Access";
import {
	api,
	type Deal,
	type DealDraft,
	type DealMove,
	type Pipeline,
	type Session,
	type Workspace,
} from "./api";
import { usePipelinePages } from "./Conversion";
import { ExportButton } from "./DataTools";
import {
	FieldDetails,
	FieldSettings,
	ProjectSummary,
	useFieldInputs,
} from "./Fields";
import {
	ArchiveRecord,
	RecordError,
	RecordFilterControls,
	RecordPager,
	useRecordPages,
} from "./RecordControls";
import { RecordHistory } from "./Timeline";

type Scope = { workspace: Workspace; session: Session };
type Context = Scope & {
	pipeline: Pipeline;
	admin: boolean;
	changed: (message: string) => Promise<void>;
};
type Selection = { record: Deal; stageId?: string };
function closing(
	record: Pick<Deal, "amount" | "currency" | "closeDate" | "lostReason">,
) {
	return record.amount
		? `${record.currency} ${record.amount} · ${record.closeDate}`
		: record.lostReason;
}
export function Deals({ workspace, session }: Scope) {
	const client = useQueryClient();
	const pages = useRecordPages();
	const pipelines = usePipelinePages(workspace.id, session);
	const [pipelineId, setPipeline] = useState("");
	const [stageId, setStage] = useState("");
	const [view, setView] = useState<"table" | "board" | "projects">("table");
	const [create, setCreate] = useState(false);
	const [notice, setNotice] = useState("");
	const [selected, select] = useState<Selection>();
	const available = pipelines.data?.pages.flat() ?? [];
	const pipeline = available.find((p) => p.id === pipelineId) ?? available[0];
	const projects = view === "projects";
	const won = pipeline?.stages.filter((s) => s.outcome === "WON") ?? [];
	const filter = projects
		? (won.find((s) => s.id === stageId) ?? won[0])?.id
		: stageId;
	const admin = ["OWNER", "ADMIN"].includes(workspace.role);
	const scope = ["deals", workspace.id, session.email];
	const rows = useQuery({
		queryKey: [...scope, pipeline?.id, filter, pages.filters],
		queryFn: ({ signal }) =>
			api.deals(
				workspace.id,
				pages.filters,
				pipeline?.id ?? "",
				filter ?? "",
				signal,
			),
		enabled: !!pipeline && filter !== undefined,
		refetchInterval: 30000,
		gcTime: 0,
	});
	async function changed(message: string) {
		setNotice(message);
		select(undefined);
		setCreate(false);
		if (create) {
			pages.reset();
			setStage("");
		}
		await client.invalidateQueries({ queryKey: scope });
	}
	if (pipelines.isError) return <RecordError error={pipelines.error} />;
	if (!pipeline)
		return (
			<p role="status">
				{pipelines.isPending ? "Loading pipelines…" : "No pipelines available."}
			</p>
		);
	const context = { session, workspace, admin, pipeline, changed };
	const records = rows.isSuccess ? rows.data : [];
	function open(record: Deal, stageId?: string) {
		setCreate(false);
		setNotice("");
		select({ record, stageId });
	}
	return (
		<section aria-label="Deals" className="lead-section">
			<div className="lead-toolbar">
				<div className="page-title">
					<h2>Deals</h2>
				</div>
				<FieldSettings />
				<ExportButton kind="deals" state={pages.filters.state} />
				<button
					type="button"
					className="primary"
					aria-expanded={create}
					onClick={() => {
						select(undefined);
						setNotice("");
						setCreate(!create);
					}}
				>
					{create ? <X /> : <Plus />} {create ? "Close form" : "New deal"}
				</button>
			</div>
			<div className="record-filters deal-filters">
				<label>
					Pipeline
					<select
						value={pipeline.id}
						onChange={(e) => {
							setPipeline(e.target.value);
							setStage("");
							pages.reset();
							select(undefined);
							setCreate(false);
							setNotice("");
						}}
					>
						{available.map((p) => (
							<option value={p.id} key={p.id}>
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
				<label>
					Filter by stage
					<select
						value={filter ?? ""}
						disabled={projects && won.length <= 1}
						onChange={(e) => {
							setStage(e.target.value);
							pages.setFilters(pages.filters);
							select(undefined);
						}}
					>
						{!projects && <option value="">All stages</option>}
						{(projects ? won : pipeline.stages).map((s) => (
							<option key={s.id} value={s.id}>
								{s.name}
							</option>
						))}
					</select>
				</label>
				<RecordFilterControls pages={pages} canSeeUnassigned={admin} />
			</div>
			<div className="record-actions view-options">
				{(
					[
						["table", Table2, "Table"],
						["board", Columns3, "Kanban"],
						["projects", BriefcaseBusiness, "Projects"],
					] as const
				).map(([key, Icon, label]) => (
					<button
						key={key}
						type="button"
						aria-pressed={view === key}
						onClick={() => {
							if (projects !== (key === "projects")) {
								pages.setFilters(pages.filters);
								setStage("");
								select(undefined);
								setCreate(false);
								setNotice("");
							}
							setView(key);
						}}
					>
						<Icon />
						{label}
					</button>
				))}
			</div>
			{notice && <p role="status">{notice}</p>}
			{create && <NewDeal {...context} />}
			{projects && (
				<p className="studio-note">
					Won work in this pipeline. Open a project and edit the deal to update
					delivery milestones.
				</p>
			)}
			{filter === undefined ? (
				<p>No won stage in this pipeline.</p>
			) : (
				rows.isPending && <p role="status">Loading deals…</p>
			)}
			<RecordError error={rows.error} />
			{selected && records.some((d) => d.id === selected.record.id) && (
				<DealPanel
					key={selected.record.id + (selected.stageId ?? "")}
					{...context}
					{...selected}
					close={() => select(undefined)}
				/>
			)}
			{rows.isSuccess &&
				(projects ? (
					<div className="studio-projects">
						{records.length === 0 ? (
							<p>No won projects match this page.</p>
						) : (
							records.map((d) => (
								<article className="panel" key={d.id}>
									<h3>{d.title}</h3>
									<p>{closing(d)}</p>
									<ProjectSummary record={d} />
									<button
										type="button"
										aria-label={`Open project ${d.title}`}
										onClick={() => open(d)}
									>
										Open project
									</button>
								</article>
							))
						)}
					</div>
				) : view === "board" ? (
					<Board pipeline={pipeline} rows={records} open={open} />
				) : records.length ? (
					<div className="panel deal-table">
						<table aria-label="Deals">
							<thead>
								<tr>
									<th>Deal</th>
									<th>Stage</th>
									<th>Outcome</th>
									<th>Action</th>
								</tr>
							</thead>
							<tbody>
								{records.map((d) => (
									<tr key={d.id}>
										<th scope="row">
											<span className="lead-name" title={d.title}>
												{d.title}
											</span>
											{!d.ownerId && (
												<span className="status-badge">Unassigned</span>
											)}
											{d.archivedAt && (
												<span className="status-badge">Archived</span>
											)}
										</th>
										<td>{d.stageName}</td>
										<td>
											{d.outcome}
											<span
												className="lead-company"
												title={closing(d) ?? undefined}
											>
												{closing(d)}
											</span>
										</td>
										<td>
											<button
												type="button"
												aria-label={`Open deal ${d.title}`}
												onClick={() => open(d)}
											>
												Open deal
											</button>
										</td>
									</tr>
								))}
							</tbody>
						</table>
					</div>
				) : (
					<div className="record-empty">
						<BriefcaseBusiness aria-hidden="true" />
						<p>No deals on this page.</p>
					</div>
				))}
			<RecordPager pages={pages} rows={rows.data} noun="deals" />
		</section>
	);
}

function Board({
	pipeline,
	rows,
	open,
}: {
	pipeline: Pipeline;
	rows: Deal[];
	open: (d: Deal, stage?: string) => void;
}) {
	const dragging = useRef<Deal | null>(null);
	return (
		<>
			<p>
				Drag a deal to a stage or open it to select a stage. Confirm the move in
				the form.
			</p>
			<div className="deal-board">
				{pipeline.stages.map((stage) => (
					<section
						className="panel deal-column"
						key={stage.id}
						aria-label={stage.name}
						onDragOver={(e) => {
							if (dragging.current) e.preventDefault();
						}}
						onDrop={(e) => {
							e.preventDefault();
							const d = dragging.current;
							if (
								d &&
								rows.some((row) => row.id === d.id) &&
								stage.id !== d.stageId
							)
								open(d, stage.id);
							dragging.current = null;
						}}
					>
						<h3>{stage.name}</h3>
						<p>
							{stage.probability}% · {stage.outcome}
						</p>
						{rows
							.filter((d) => d.stageId === stage.id)
							.map((d) => (
								<button
									key={d.id}
									type="button"
									className="deal-tile"
									aria-label={`Open deal ${d.title}`}
									onClick={() => open(d)}
									draggable={!d.archivedAt}
									onDragStart={(e) => {
										dragging.current = d;
										e.dataTransfer.setData("application/x-athenz-deal", d.id);
									}}
									onDragEnd={() => {
										dragging.current = null;
									}}
								>
									<span className="lead-name" title={d.title}>
										{d.title}
									</span>
									{d.archivedAt && <span>Archived</span>}
									{!d.ownerId && <span>Unassigned</span>}
									{d.amount && (
										<span>
											{d.currency} {d.amount}
										</span>
									)}
								</button>
							))}
					</section>
				))}
			</div>
		</>
	);
}

function NewDeal({ workspace, session, pipeline, admin, changed }: Context) {
	const fields = useFieldInputs();
	const request = useRef<{ key: string; body: string } | null>(null);
	const save = useMutation({
		mutationFn: (draft: DealDraft) => {
			const body = JSON.stringify(draft);
			if (request.current?.body !== body)
				request.current = { key: crypto.randomUUID(), body };
			return api.createDeal(
				workspace.id,
				draft,
				request.current.key,
				session.csrf,
			);
		},
		onSuccess: () => changed("Deal created."),
	});
	return (
		<form
			className="panel lead-form"
			aria-label="New deal"
			onSubmit={(e) => {
				e.preventDefault();

				const data = new FormData(e.currentTarget);
				save.mutate({
					title: String(data.get("title")).trim(),
					pipelineId: pipeline.id,
					details: String(data.get("details")).trim(),
					requirements: String(data.get("requirements")).trim(),
					deliveryTeam: String(data.get("deliveryTeam")).trim(),
					customFields: fields.extract(data),
					unassigned: data.has("unassigned"),
				});
			}}
		>
			<h3>New deal · {pipeline.name}</h3>
			<fieldset disabled={save.isPending}>
				<label>
					Deal title
					<input required name="title" maxLength={160} />
				</label>
				<label>
					Deal details
					<textarea required name="details" maxLength={2000} rows={4} />
				</label>
				<label>
					Client requirements
					<textarea required name="requirements" maxLength={2000} rows={4} />
				</label>
				<label>
					Delivery team
					<input
						required
						name="deliveryTeam"
						maxLength={200}
						placeholder="Team or people working on this deal"
					/>
				</label>
				{fields.inputs}
				{admin && (
					<label className="record-checkbox">
						<input type="checkbox" name="unassigned" />
						Leave unassigned
					</label>
				)}
				<div className="record-actions">
					<button className="primary" type="submit" disabled={fields.pending}>
						Save deal
					</button>
				</div>
			</fieldset>
			<RecordError error={save.error} />
		</form>
	);
}

function DealPanel({
	workspace,
	session,
	pipeline,
	admin,
	changed,
	record,
	stageId,
	close,
}: Context & Selection & { close: () => void }) {
	const heading = useRef<HTMLHeadingElement>(null);
	useEffect(() => {
		heading.current?.focus();
	}, []);
	const [edit, setEdit] = useState(false);
	const key = ["deals", workspace.id, session.email, record.id];
	const detail = useQuery({
		queryKey: key,
		queryFn: ({ signal }) => api.deal(workspace.id, record.id, signal),
		refetchInterval: 30000,
		gcTime: 0,
	});
	const history = useInfiniteQuery({
		queryKey: [...key, "history", detail.data?.version],
		initialPageParam: undefined as number | undefined,
		queryFn: ({ pageParam, signal }) =>
			api.dealHistory(workspace.id, record.id, pageParam, signal),
		getNextPageParam: (page) =>
			page.length === 100 ? page.at(-1)?.version : undefined,
		gcTime: 0,
		enabled: detail.isSuccess,
	});
	const d = detail.data;
	return (
		<section className="panel deal-panel" aria-label="Deal details">
			<div className="lead-toolbar">
				<h3 tabIndex={-1} ref={heading}>
					Deal details
				</h3>
				<button type="button" onClick={close}>
					Close details
				</button>
			</div>
			<RecordError error={detail.error} />
			{detail.isSuccess && d && (
				<>
					<h3>{d.title}</h3>
					<p>
						{d.stageName} · {d.outcome} {closing(d)}
					</p>
					<dl className="record-details">
						{[
							["Deal ID", d.id],
							["Owner", d.ownerId ?? "Unassigned"],
							["Account ID", d.accountId],
							["Contact ID", d.contactId],
							["Deal details", d.details],
							["Client requirements", d.requirements],
							["Delivery team", d.deliveryTeam],
						].map(
							([name, value]) =>
								value && (
									<div key={name}>
										<dt>{name}</dt>
										<dd>{value}</dd>
									</div>
								),
						)}
					</dl>
					<FieldDetails record={d} />
					<RecordHistory
						workspace={workspace}
						session={session}
						kind="deals"
						record={d.id}
						name={d.title}
					/>
					{d.version !== record.version ? (
						<p role="alert">
							This deal changed. Close details and reopen the latest record.
						</p>
					) : (
						!d.archivedAt && (
							<>
								<div className="record-actions">
									<button type="button" onClick={() => setEdit(!edit)}>
										{edit ? "Cancel edit" : "Edit deal"}
									</button>
									<ArchiveRecord
										name={d.title}
										noun="deal"
										archive={() =>
											api.archiveDeal(
												workspace.id,
												d.id,
												d.version,
												session.csrf,
											)
										}
										onArchived={() => changed("Deal archived.")}
									/>
								</div>
								{edit ? (
									<EditDeal
										workspace={workspace}
										session={session}
										record={d}
										changed={changed}
									/>
								) : (
									<MoveDeal
										workspace={workspace}
										session={session}
										record={d}
										pipeline={pipeline}
										stageId={stageId}
										changed={changed}
									/>
								)}
								{admin && (
									<AccessControl
										workspace={workspace.id}
										session={session}
										record={{ id: d.id, name: d.title }}
										kind="deals"
										onChanged={changed}
									/>
								)}
							</>
						)
					)}
					<h3>Stage history</h3>
					<RecordError error={history.error} />
					{history.isSuccess && (
						<ol aria-label="Stage history">
							{history.data.pages.flat().map((entry) => (
								<li key={entry.version}>
									{entry.fromStageName ?? "Created"} → {entry.toStageName} ·{" "}
									{entry.outcome} {closing(entry)}{" "}
									<time dateTime={entry.createdAt}>
										{new Date(entry.createdAt).toLocaleString()}
									</time>
								</li>
							))}
						</ol>
					)}
					{history.hasNextPage && (
						<button
							type="button"
							disabled={history.isFetching}
							onClick={() => history.fetchNextPage()}
						>
							Earlier changes
						</button>
					)}
				</>
			)}
		</section>
	);
}

type WriteProps = Scope & Selection & Pick<Context, "changed">;
function EditDeal({ workspace, session, record, changed }: WriteProps) {
	const fields = useFieldInputs(record);
	const edit = useMutation({
		mutationFn: (data: FormData) =>
			api.editDeal(
				workspace.id,
				record.id,
				{
					version: record.version,
					title: String(data.get("title")).trim(),
					customFields: fields.extract(data),
				},
				session.csrf,
			),
		onSuccess: () => changed("Deal updated."),
	});
	return (
		<form
			className="lead-form"
			aria-label="Edit deal"
			onSubmit={(e) => {
				e.preventDefault();
				edit.mutate(new FormData(e.currentTarget));
			}}
		>
			<fieldset disabled={edit.isPending}>
				<label>
					Deal title
					<input
						required
						maxLength={160}
						name="title"
						defaultValue={record.title}
					/>
				</label>
				{fields.inputs}
				<button type="submit" className="primary" disabled={fields.pending}>
					Save changes
				</button>
			</fieldset>
			<RecordError error={edit.error} />
		</form>
	);
}

function MoveDeal({
	workspace,
	session,
	pipeline,
	record,
	changed,
	stageId,
}: WriteProps & { pipeline: Pipeline }) {
	const [target, setTarget] = useState(stageId ?? "");
	const stage = pipeline.stages.find((s) => s.id === target);
	const move = useMutation({
		mutationFn: (body: DealMove) =>
			api.moveDeal(workspace.id, record.id, body, session.csrf),
		onSuccess: () => changed("Deal moved."),
	});
	return (
		<form
			className="lead-form"
			aria-label="Move deal"
			onSubmit={(e) => {
				e.preventDefault();
				if (!stage) return;
				const data = new FormData(e.currentTarget);
				const body: DealMove = { version: record.version, stageId: stage.id };
				if (stage.outcome === "WON") {
					body.amount = String(data.get("amount"));
					body.currency = String(data.get("currency")).toUpperCase();
					body.closeDate = String(data.get("date"));
				} else if (stage.outcome === "LOST")
					body.lostReason = String(data.get("reason")).trim();
				move.mutate(body);
			}}
		>
			<fieldset disabled={move.isPending}>
				<label>
					Move to stage
					<select
						required
						value={target}
						onChange={(e) => setTarget(e.target.value)}
					>
						<option value="">Select a stage</option>
						{pipeline.stages
							.filter((s) => s.id !== record.stageId)
							.map((s) => (
								<option value={s.id} key={s.id}>
									{s.name} · {s.outcome}
								</option>
							))}
					</select>
				</label>
				{stage?.outcome === "WON" && (
					<>
						<label>
							Amount
							<input
								required
								name="amount"
								inputMode="decimal"
								pattern="(?!0([.]0+)?$)(0|[1-9][0-9]{0,14})([.][0-9]{1,4})?"
								title="Positive amount with up to 15 whole digits and 4 decimal places"
							/>
						</label>
						<label>
							Currency (ISO code)
							<input
								name="currency"
								required
								pattern="[A-Za-z]{3}"
								maxLength={3}
								placeholder="USD"
							/>
						</label>
						<label>
							Close date
							<input name="date" required type="date" />
						</label>
					</>
				)}
				{stage?.outcome === "LOST" && (
					<label>
						Lost reason
						<textarea name="reason" required maxLength={500} />
					</label>
				)}
				{stage?.outcome === "OPEN" && record.outcome !== "OPEN" && (
					<p>
						Reopening clears the current closing details and preserves them in
						history.
					</p>
				)}
				<div className="record-actions">
					<button type="submit" className="primary" disabled={!stage}>
						Move deal
					</button>
				</div>
			</fieldset>
			<RecordError error={move.error} />
		</form>
	);
}
