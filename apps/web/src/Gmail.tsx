import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type AgentRun, api, type Session } from "./api";
import { useScope } from "./Fields";
import { RecordError } from "./RecordControls";

function useMailbox(workspace: string, session: Session) {
	return useQuery({
		queryKey: ["gmail", workspace, session.email],
		queryFn: ({ signal }) => api.mailbox(workspace, signal),
		enabled: session.features.gmail,
		staleTime: 15000,
	});
}
export function Gmail({
	workspace,
	session,
}: {
	workspace: string;
	session: Session;
}) {
	const mailbox = useMailbox(workspace, session);
	const change = useMutation({
		mutationFn: async (disconnect: boolean) => {
			if (disconnect) {
				await api.disconnectMailbox(workspace, session.csrf);
				await mailbox.refetch();
				return;
			}
			const { url } = await api.connectMailbox(workspace, session.csrf);
			if (new URL(url).origin !== "https://accounts.google.com")
				throw Error("Invalid Google authorization endpoint.");
			location.assign(url);
		},
	});
	if (!session.features.gmail)
		return <p className="studio-note">Gmail is off on this server.</p>;
	if (mailbox.isError) return <RecordError error={mailbox.error} />;
	if (mailbox.isPending) return <p>Checking Gmail…</p>;
	const { available, connected, sender } = mailbox.data;
	if (!available)
		return (
			<p className="studio-note">
				Gmail is unavailable for this account. Sign in as the configured sender
				to connect it.
			</p>
		);
	return (
		<>
			<div className="agent-skip">
				<span>
					{connected ? "Connected" : "Gmail"} · {sender}
				</span>
				<button
					type="button"
					disabled={change.isPending}
					onClick={() => change.mutate(connected)}
				>
					{connected ? "Disconnect Gmail" : "Connect Gmail"}
				</button>
			</div>
			<RecordError error={change.error} />
		</>
	);
}

const states: Record<string, string> = {
	ACCEPTED: "Gmail accepted this message. Delivery has not been confirmed.",
	UNKNOWN:
		"Gmail’s response was uncertain. Check Sent before following up. No automatic retry.",
	REJECTED: "Gmail rejected the message. Review the mailbox permissions.",
	SENDING:
		"Gmail is processing this message. Check Sent if this status persists.",
	CANCELLED: "Cancelled before sending. Nothing was submitted.",
	PENDING: "Submission reserved. Check Gmail Sent if this status persists.",
};

export function EmailDelivery({
	id,
	run,
	draft,
}: {
	id: string;
	run: AgentRun;
	draft: string;
}) {
	const { workspace, session } = useScope();
	const client = useQueryClient();
	const mailbox = useMailbox(workspace.id, session);
	const check = useQuery({
		queryKey: ["delivery", workspace.id, session.email, id, run.id],
		queryFn: ({ signal }) => api.delivery(workspace.id, id, run.id, signal),
		enabled: !!mailbox.data?.connected,
	});
	const submit = useMutation({
		mutationFn: async (evidence: string) => {
			if (check.data?.state !== "UNSENT")
				throw Error("Check delivery status before sending.");
			return api.approveFollowUp(
				workspace.id,
				id,
				run.id,
				{ draft, recipient: check.data.recipient, evidence },
				session.csrf,
			);
		},
		retry: false,
		onSettled: async () => {
			await check.refetch();
			await client.invalidateQueries({
				queryKey: ["agent-history", workspace.id, session.email, id, "EMAIL"],
			});
			await client.invalidateQueries({
				queryKey: ["agent-activity", workspace.id, session.email],
			});
		},
	});
	if (!mailbox.data?.connected) return null;
	if (check.isError) return <RecordError error={check.error} />;
	if (!check.data) return <p>Checking delivery…</p>;
	const { state, recipient } = check.data;
	if (state !== "UNSENT")
		return (
			<p role="status">
				{recipient} · {states[state] ?? "Review delivery status."}
			</p>
		);
	return (
		<form
			className="gmail-send"
			aria-label="Gmail delivery"
			onSubmit={(e) => {
				e.preventDefault();
				submit.mutate(
					String(new FormData(e.currentTarget).get("evidence") ?? "").trim(),
				);
			}}
		>
			<h4>Send with Gmail</h4>
			<p>
				From {mailbox.data.sender} to <strong>{recipient}</strong>
			</p>
			<p>Subject · ATHENZ Studio follow-up</p>
			<label>
				How did you verify this address and email consent?
				<input
					name="evidence"
					required
					minLength={8}
					maxLength={300}
					placeholder="Source and date of the client’s opt-in"
				/>
			</label>
			<label className="record-checkbox">
				<input type="checkbox" required /> I confirmed the address and consent,
				checked for replies, bounces and opt-outs, and approve this exact
				message for immediate delivery.
			</label>
			<button
				type="submit"
				className="primary"
				disabled={submit.isPending || !draft.trim()}
			>
				{submit.isPending ? "Submitting…" : "Approve and send now"}
			</button>
			<RecordError error={submit.error} />
		</form>
	);
}
