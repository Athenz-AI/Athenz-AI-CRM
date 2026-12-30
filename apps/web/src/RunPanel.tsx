import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import type { Mode } from "./agentRules";
import { type AgentRun, ApiError, api } from "./api";
import { CallHost } from "./CallHost";
import { useScope } from "./Fields";
import { EmailDelivery } from "./Gmail";
import { Playback } from "./Playback";
import { RecordError } from "./RecordControls";

type Action =
	| {
			decision: "APPROVED" | "REJECTED" | "CANCELLED";
			run: string;
			draft: string;
	  }
	| { delayMinutes: number; key: string };
const labels = {
	QUEUED: "Scheduled",
	RUNNING: "Generating…",
	REVIEW: "Ready for review",
	APPROVED: "Approved",
	REJECTED: "Rejected",
	CANCELLED: "Cancelled",
	FAILED: "Generation failed",
};
const failures: Partial<Record<AgentRun["failure"], string>> = {
	MODEL_UNAVAILABLE:
		"The AI model did not respond after three attempts. Check that it is running, then try again.",
	INVALID_OUTPUT: "The AI model returned an unusable draft. Try again.",
	RECORD_CHANGED:
		"The record changed or is no longer eligible. Refresh it, then try again.",
	ACCESS_LOST: "Access to this record was removed before the run finished.",
	TIMED_OUT: "The run was interrupted three times. Try again.",
};
const active = (run: AgentRun) =>
	run.status === "QUEUED" || run.status === "RUNNING";

export function RunPanel({
	focus,
	id,
	version,
	mode,
}: {
	id: string;
	focus?: string;
	version: number;
	mode: Mode;
}) {
	const { session, workspace } = useScope();
	const client = useQueryClient();
	const code = mode === "Project manager" ? "PROJECT" : mode.toUpperCase();
	const [delay, setDelay] = useState(0);
	const history = useQuery({
		queryKey: ["agent-history", workspace.id, session.email, id, code],
		queryFn: ({ signal }) => api.agentHistory(workspace.id, id, code, signal),
		gcTime: 0,
		refetchInterval: (q) => (q.state.data?.some(active) ? 4000 : false),
	});
	const save = useMutation({
		mutationFn: (action: Action) =>
			"run" in action
				? api.reviewAgent(
						workspace.id,
						id,
						action.run,
						{ mode: code, decision: action.decision, draft: action.draft },
						session.csrf,
					)
				: api.startAgent(
						workspace.id,
						id,
						{ mode: code, version, delayMinutes: action.delayMinutes },
						action.key,
						session.csrf,
					),
		onSettled: async () => {
			await history.refetch();
			await client.invalidateQueries({
				queryKey: ["agent-activity", workspace.id, session.email],
			});
		},
	});
	if (history.isError) return <RecordError error={history.error} />;
	if (history.isPending) return <p role="status">Loading private history…</p>;
	const busy = history.data.some(active);
	const { ai, voice } = session.features;
	const available = ai && (mode !== "Voice" || voice);
	return (
		<section className="run-history" aria-label="AI drafts">
			<h4>AI drafts</h4>
			<p className="studio-note">
				Runs on this computer using selected project fields and your last
				approved wording for this record. Verify the details before use.
			</p>
			{!available && (
				<p>{ai ? "Live voice is" : "AI drafting is"} off on this server.</p>
			)}
			{available && !busy && !focus && (
				<div className="record-actions">
					<select
						aria-label="Generate when"
						value={delay}
						onChange={(e) => setDelay(Number(e.target.value))}
					>
						<option value={0}>Now</option>
						<option value={15}>In 15 minutes</option>
						<option value={60}>In 1 hour</option>
						<option value={1440}>In 24 hours</option>
					</select>
					<button
						type="button"
						className="primary"
						disabled={save.isPending}
						onClick={() =>
							save.mutate({ delayMinutes: delay, key: crypto.randomUUID() })
						}
					>
						{delay ? "Schedule draft" : "Generate AI draft"}
					</button>
				</div>
			)}
			{save.error instanceof ApiError && save.error.status === 503 ? (
				<p role="alert">AI generation is disabled on this server.</p>
			) : (
				<RecordError error={save.error} />
			)}
			{focus && !history.data.some((run) => run.id === focus) && (
				<p>Outside the last 20 runs for this record.</p>
			)}
			{history.data
				.filter((run) => !focus || run.id === focus)
				.map((run, index) => (
					<Run
						recordId={id}
						key={run.id}
						run={run}
						latest={index === 0}
						version={version}
						mode={mode}
						busy={save.isPending}
						act={save.mutate}
					/>
				))}
		</section>
	);
}

function Run({
	recordId,
	run,
	version,
	mode,
	busy,
	act,
	latest,
}: {
	recordId: string;
	run: AgentRun;
	version: number;
	mode: Mode;
	busy: boolean;
	latest: boolean;
	act: (action: Action) => void;
}) {
	const { voice } = useScope().session.features;
	const [draft, setDraft] = useState<string>();
	const value = draft ?? run.draft;
	const stale = run.version !== version;
	const content = (
		<>
			<p className="studio-note">
				{run.model} · Record v{run.version} · {run.tokens} tokens{" "}
				{stale ? "· Record changed" : ""}
			</p>
			{active(run) && (
				<button
					type="button"
					disabled={busy}
					onClick={() => act({ run: run.id, decision: "CANCELLED", draft: "" })}
				>
					Cancel run
				</button>
			)}
			{run.status === "FAILED" && (
				<p role="alert">
					{failures[run.failure] ?? "The run stopped. Try again."}
				</p>
			)}
			{run.status === "QUEUED" && run.failure && (
				<p role="status">
					The last attempt did not finish. It will retry automatically.
				</p>
			)}
			{run.status === "REVIEW" ? (
				<>
					<textarea
						aria-label="Edit AI draft"
						rows={9}
						maxLength={3000}
						value={value}
						onChange={(e) => setDraft(e.target.value)}
					/>
					<div className="record-actions">
						<button
							type="button"
							className="primary"
							disabled={busy || stale || !value.trim()}
							onClick={() =>
								act({ run: run.id, decision: "APPROVED", draft: value })
							}
						>
							Approve draft
						</button>
						<button
							type="button"
							disabled={busy}
							onClick={() =>
								act({ run: run.id, decision: "REJECTED", draft: "" })
							}
						>
							Reject
						</button>
					</div>
				</>
			) : (
				run.draft && (
					<div className="agent-body">{run.revision || run.draft}</div>
				)
			)}
			{run.status === "APPROVED" && !stale && (
				<button
					type="button"
					onClick={() => {
						const email = mode === "Email";
						const data = email
							? `X-Unsent: 1\r\nSubject: ATHENZ Studio follow-up\r\nMIME-Version: 1.0\r\nContent-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n${btoa(
									String.fromCharCode(
										...new TextEncoder().encode(run.revision),
									),
								)
									.match(/.{1,76}/g)
									?.join("\r\n")}`
							: run.revision;
						download(
							new Blob([data], {
								type: email ? "message/rfc822" : "text/plain",
							}),
							email ? "ATHENZ-draft.eml" : `ATHENZ-${mode}.txt`,
						);
					}}
				>
					{mode === "Email"
						? "Download unsent email"
						: "Download approved draft"}
				</button>
			)}
			{mode === "Email" &&
				!stale &&
				["REVIEW", "APPROVED"].includes(run.status) && (
					<EmailDelivery
						id={recordId}
						run={run}
						draft={run.revision || value}
					/>
				)}
			{mode === "Voice" && voice && run.status === "APPROVED" && !stale && (
				<CallHost record={recordId} run={run.id} />
			)}
			{mode === "Voice" && ["REVIEW", "APPROVED"].includes(run.status) && (
				<>
					<Playback
						key={run.revision || value}
						script={run.revision || value}
					/>
					{!stale && (run.status === "APPROVED" || value === run.draft) && (
						<DownloadVoice id={recordId} run={run.id} />
					)}
				</>
			)}
		</>
	);
	const heading = (
		<>
			{" "}
			{labels[run.status]} · {new Date(run.dueAt).toLocaleString()}
		</>
	);
	return latest ? (
		<div>
			<h4 role="status">{heading}</h4>
			{content}
		</div>
	) : (
		<details>
			<summary>{heading}</summary>
			{content}
		</details>
	);
}

function DownloadVoice({ id, run }: { id: string; run: string }) {
	const { workspace, session } = useScope();
	const voice = useMutation({
		mutationFn: async () => {
			const response = await api.renderVoice(
				workspace.id,
				id,
				run,
				session.csrf,
			);
			const bytes = Uint8Array.from(atob(response.wav), (c) => c.charCodeAt(0));
			download(
				new Blob([bytes], { type: "audio/wav" }),
				"ATHENZ-follow-up.wav",
			);
		},
	});
	return (
		<>
			<button
				type="button"
				disabled={voice.isPending}
				onClick={() => voice.mutate()}
			>
				{voice.isPending ? "Rendering…" : "Download voice WAV"}
			</button>
			<RecordError error={voice.error} />
		</>
	);
}

function download(blob: Blob, name: string) {
	const anchor = document.createElement("a");
	const url = URL.createObjectURL(blob);
	anchor.href = url;
	anchor.download = name;
	anchor.click();
	setTimeout(() => URL.revokeObjectURL(url), 10000);
}
