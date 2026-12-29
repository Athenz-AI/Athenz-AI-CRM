import { useInfiniteQuery, useMutation } from "@tanstack/react-query";
import { useRef, useState } from "react";
import {
	api,
	type Pipeline,
	type PipelineDraft,
	type Session,
	type StageDraft,
	type Workspace,
} from "./api";
import { RecordError } from "./RecordControls";

type Scope = { workspace: Workspace; session: Session };
export function Pipelines({ workspace, session }: Scope) {
	const [edit, setEdit] = useState<Pipeline | "new">();
	const [notice, setNotice] = useState("");
	const canManage = workspace.role === "OWNER" || workspace.role === "ADMIN";
	const rows = useInfiniteQuery({
		queryKey: ["pipelines", workspace.id, session.email],
		initialPageParam: undefined as string | undefined,
		queryFn: ({ signal, pageParam }) =>
			api.pipelines(
				workspace.id,
				signal,
				pageParam ? { after: pageParam } : undefined,
			),
		getNextPageParam: (page) =>
			page.length === 100 ? page.at(-1)?.id : undefined,
	});
	if (edit && canManage)
		return (
			<PipelineForm
				workspace={workspace}
				session={session}
				current={edit === "new" ? undefined : edit}
				cancel={() => setEdit(undefined)}
				saved={async (pipeline) => {
					await rows.refetch();
					setNotice(`Saved ${pipeline.name}.`);
					setEdit(undefined);
				}}
			/>
		);
	return (
		<section aria-label="Pipelines">
			<div className="lead-toolbar">
				<h2>Pipelines</h2>
				{canManage && (
					<button
						type="button"
						className="primary"
						onClick={() => setEdit("new")}
					>
						New pipeline
					</button>
				)}
			</div>
			{notice && <p role="status">{notice}</p>}
			{rows.isPending && <p role="status">Loading pipelines…</p>}
			<RecordError error={rows.error} />
			{rows.isSuccess &&
				rows.data.pages.flat().map((pipeline) => (
					<article
						key={pipeline.id}
						className="panel pipeline"
						aria-label={pipeline.name}
					>
						<div className="lead-toolbar">
							<h3>{pipeline.name}</h3>
							{canManage && (
								<button
									type="button"
									aria-label={`Edit pipeline ${pipeline.name}`}
									onClick={() => setEdit(pipeline)}
								>
									Edit pipeline
								</button>
							)}
						</div>
						<ol aria-label="Stages">
							{pipeline.stages.map((stage) => (
								<li className="pipeline-stage" key={stage.id}>
									<strong>{stage.name}</strong>
									<span className="stage-chance">
										<progress
											aria-label={`Probability for ${stage.name}`}
											max="100"
											value={stage.probability}
										/>
										{stage.probability}%
									</span>
									<span className="status-badge">{stage.outcome}</span>
								</li>
							))}
						</ol>
					</article>
				))}
			{rows.hasNextPage && (
				<button
					type="button"
					disabled={rows.isFetching}
					onClick={() => rows.fetchNextPage()}
				>
					More pipelines
				</button>
			)}
		</section>
	);
}

const startingStages: StageDraft[] = [
	{ name: "New", outcome: "OPEN", probability: 10 },
	{ name: "Won", outcome: "WON", probability: 100 },
	{ name: "Lost", outcome: "LOST", probability: 0 },
];

function PipelineForm({
	workspace,
	session,
	current,
	saved,
	cancel,
}: Scope & {
	current?: Pipeline;
	saved: (pipeline: Pipeline) => Promise<void>;
	cancel: () => void;
}) {
	const [stages, setStages] = useState(() =>
		(current?.stages ?? startingStages).map((stage) => ({
			...stage,
			key: stage.id ?? crypto.randomUUID(),
		})),
	);
	const [error, setError] = useState("");
	const retry = useRef<{ payload: string; key: string } | null>(null);
	const save = useMutation({
		mutationFn: (draft: PipelineDraft) => {
			if (current)
				return api.editPipeline(
					workspace.id,
					current.id,
					{ ...draft, version: current.version },
					session.csrf,
				);
			const payload = JSON.stringify(draft);
			if (retry.current?.payload !== payload)
				retry.current = { payload, key: crypto.randomUUID() };
			return api.createPipeline(
				workspace.id,
				draft,
				retry.current.key,
				session.csrf,
			);
		},
		onSuccess: saved,
	});
	function move(from: number, to: number) {
		const next = stages.slice();
		const [moving] = next.splice(from, 1);
		if (!moving) return;
		next.splice(to, 0, moving);
		setStages(next);
	}
	function add() {
		const next = stages.slice();
		next.splice(-2, 0, {
			key: crypto.randomUUID(),
			name: "",
			outcome: "OPEN",
			probability: 50,
		});
		setStages(next);
	}
	function submit(data: FormData) {
		const draft = stages.map(({ id, key, outcome, probability }) => ({
			id,
			outcome,
			name: String(data.get(`name-${key}`)).trim(),
			probability:
				outcome === "OPEN"
					? Number(data.get(`probability-${key}`))
					: probability,
		}));
		const name = String(data.get("pipeline")).trim();
		if (!name || draft.some((stage) => !stage.name)) {
			setError("Enter a pipeline name and a name for every stage.");
			return;
		}
		if (
			new Set(draft.map((stage) => stage.name.toLowerCase())).size !==
			draft.length
		) {
			setError("Give each stage a unique name.");
			return;
		}
		setError("");
		save.mutate({ name, stages: draft });
	}
	return (
		<form
			className="pipeline panel"
			onSubmit={(event) => {
				event.preventDefault();
				submit(new FormData(event.currentTarget));
			}}
		>
			<h2>{current ? "Edit pipeline" : "New pipeline"}</h2>
			<fieldset disabled={save.isPending}>
				<label>
					Pipeline name
					<input
						required
						maxLength={80}
						name="pipeline"
						defaultValue={current?.name}
					/>
				</label>
				{stages.map((stage, index) => {
					const pos = index + 1;
					return (
						<div key={stage.key} className="stage-editor">
							<label>
								Stage {pos} name
								<input
									required
									maxLength={80}
									name={`name-${stage.key}`}
									defaultValue={stage.name}
								/>
							</label>
							<label>
								Probability (%)
								<input
									type="number"
									min={0}
									max={100}
									step={1}
									required
									readOnly={stage.outcome !== "OPEN"}
									name={`probability-${stage.key}`}
									defaultValue={stage.probability}
									aria-label={`Probability (%) for stage ${pos}`}
								/>
							</label>
							{stage.outcome === "OPEN" ? (
								<div className="record-actions">
									<button
										type="button"
										aria-label={`Move stage ${pos} up`}
										disabled={index === 0}
										onClick={() => move(index, index - 1)}
									>
										Move up
									</button>
									<button
										type="button"
										aria-label={`Move stage ${pos} down`}
										disabled={index === stages.length - 3}
										onClick={() => move(index, index + 1)}
									>
										Move down
									</button>
									{!stage.id && stages.length > 3 && (
										<button
											type="button"
											aria-label={`Remove stage ${pos}`}
											onClick={() =>
												setStages(stages.filter((row) => row.key !== stage.key))
											}
										>
											Remove
										</button>
									)}
								</div>
							) : (
								<span className="status-badge">{stage.outcome}</span>
							)}
						</div>
					);
				})}
				<div className="record-actions">
					{stages.length < 30 && (
						<button type="button" onClick={add}>
							Add open stage
						</button>
					)}
					<button type="submit" className="primary">
						Save pipeline
					</button>
					<button type="button" onClick={cancel}>
						Cancel
					</button>
				</div>
			</fieldset>
			{error && <p role="alert">{error}</p>}
			<RecordError error={save.error} />
		</form>
	);
}
