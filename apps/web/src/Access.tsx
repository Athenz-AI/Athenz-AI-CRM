import {
	useInfiniteQuery,
	useMutation,
	useQuery,
	useQueryClient,
} from "@tanstack/react-query";
import { Network, ShieldCheck } from "lucide-react";
import { useRef, useState } from "react";
import {
	type AccessKind,
	api,
	type Member,
	type Session,
	type TeamView,
} from "./api";
import { RecordError } from "./RecordControls";

type Scope = { workspace: string; session: Session };

function useSalesMembers({ workspace, session }: Scope) {
	return useQuery({
		queryKey: ["sales-members", workspace, session.email],
		gcTime: 0,
		refetchOnMount: "always",
		refetchOnReconnect: false,
		queryFn: async ({ signal }) => {
			const active: Member[] = [];
			let after: string | undefined;
			do {
				const page = await api.members(
					workspace,
					signal,
					after ? { after } : undefined,
				);
				active.push(
					...page.filter(
						(member) =>
							member.status === "ACTIVE" &&
							member.role !== "READ_ONLY" &&
							member.role !== "DELIVERY",
					),
				);
				after = page.length === 100 ? page.at(-1)?.id : undefined;
			} while (after);
			return active;
		},
		refetchOnWindowFocus: false,
	});
}

function MemberChoices({
	members,
	initial,
	legend,
	disabled,
}: {
	members: Member[];
	initial: string[];
	legend: string;
	disabled: boolean;
}) {
	const [ids, setIds] = useState(
		() =>
			new Set(members.filter((m) => initial.includes(m.id)).map((m) => m.id)),
	);
	return (
		<fieldset className="member-options" disabled={disabled}>
			<legend>{legend}</legend>
			{members.length === 0 && <small>No eligible members.</small>}
			{members.map((member) => (
				<label key={member.id} className="record-checkbox">
					<input
						type="checkbox"
						name="member"
						value={member.id}
						checked={ids.has(member.id)}
						disabled={!ids.has(member.id) && ids.size >= 100}
						onChange={(event) => {
							const next = new Set(ids);
							if (event.target.checked) next.add(member.id);
							else next.delete(member.id);
							setIds(next);
						}}
					/>
					{member.email} ({member.role})
				</label>
			))}
			{ids.size >= 100 && <small>Up to 100 members.</small>}
		</fieldset>
	);
}

function selection(form: FormData) {
	return form.getAll("member").map(String);
}

export function SalesTeams(scope: Scope) {
	const [open, setOpen] = useState(false);
	return (
		<section aria-label="Sales teams" className="team-management panel">
			<div className="team-management-heading">
				<div>
					<h3>
						<Network aria-hidden="true" />
						Sales teams
					</h3>
					<p>
						Sales managers can access records owned by members of their teams.
					</p>
				</div>
				<button
					type="button"
					className="secondary"
					aria-expanded={open}
					onClick={() => setOpen(!open)}
				>
					{open ? "Hide teams" : "Manage teams"}
				</button>
			</div>
			{open && <TeamList {...scope} />}
		</section>
	);
}

function TeamList(scope: Scope) {
	const [editing, setEditing] = useState<TeamView | "new">();
	const [notice, setNotice] = useState("");
	const teams = useInfiniteQuery({
		queryKey: ["teams", scope.workspace, scope.session.email],
		initialPageParam: undefined as string | undefined,
		queryFn: ({ pageParam, signal }) =>
			api.teams(
				scope.workspace,
				signal,
				pageParam ? { after: pageParam } : undefined,
			),
		getNextPageParam: (page) =>
			page.length === 100 ? page.at(-1)?.id : undefined,
	});
	if (editing)
		return (
			<TeamForm
				{...scope}
				team={editing === "new" ? undefined : editing}
				onClose={() => setEditing(undefined)}
				onSaved={async () => {
					setEditing(undefined);
					setNotice("Team saved.");
					await teams.refetch();
				}}
			/>
		);
	return (
		<div className="sales-teams">
			<button
				className="primary"
				type="button"
				onClick={() => setEditing("new")}
			>
				New team
			</button>
			{notice && <p role="status">{notice}</p>}
			<RecordError error={teams.error} />
			{teams.isPending && <p role="status">Loading teams…</p>}
			{teams.isSuccess &&
				teams.data.pages.flat().map((team) => (
					<div className="row" key={team.id}>
						<strong>{team.name}</strong>
						<button
							type="button"
							aria-label={`Edit team ${team.name}`}
							onClick={() => setEditing(team)}
						>
							Edit team
						</button>
					</div>
				))}
			{teams.hasNextPage && (
				<button
					type="button"
					disabled={teams.isFetching}
					onClick={() => teams.fetchNextPage()}
				>
					More teams
				</button>
			)}
		</div>
	);
}

function TeamForm({
	workspace,
	session,
	team,
	onClose,
	onSaved,
}: Scope & {
	team?: TeamView;
	onClose: () => void;
	onSaved: () => Promise<void>;
}) {
	const members = useSalesMembers({ workspace, session });
	const attempt = useRef<{ payload: string; key: string } | null>(null);
	const save = useMutation({
		mutationFn: (form: FormData) => {
			const draft = {
				name: String(form.get("name")).trim(),
				memberIds: selection(form),
			};
			if (team)
				return api.editTeam(
					workspace,
					team.id,
					{ ...draft, version: team.version },
					session.csrf,
				);
			const payload = JSON.stringify(draft);
			if (attempt.current?.payload !== payload)
				attempt.current = { payload, key: crypto.randomUUID() };
			return api.createTeam(
				workspace,
				draft,
				attempt.current.key,
				session.csrf,
			);
		},
		onSuccess: onSaved,
	});
	return (
		<form
			className="panel lead-form access-form"
			aria-label="Sales team"
			onSubmit={(event) => {
				event.preventDefault();
				save.mutate(new FormData(event.currentTarget));
			}}
		>
			<label>
				Team name
				<input
					name="name"
					defaultValue={team?.name}
					required
					maxLength={80}
					disabled={save.isPending}
				/>
			</label>
			{!members.isFetchedAfterMount && <p role="status">Loading members…</p>}
			<RecordError error={members.error ?? save.error} />
			{members.isSuccess && members.isFetchedAfterMount && (
				<MemberChoices
					members={members.data}
					initial={team?.memberIds ?? []}
					legend="Team members"
					disabled={save.isPending}
				/>
			)}
			<div className="record-actions">
				<button
					type="submit"
					className="primary"
					disabled={
						!members.isSuccess || !members.isFetchedAfterMount || save.isPending
					}
				>
					Save team
				</button>
				<button type="button" disabled={save.isPending} onClick={onClose}>
					Cancel
				</button>
			</div>
		</form>
	);
}

type RecordScope = Scope & {
	kind: AccessKind;
	record: { id: string; name: string };
	onChanged: (message: string) => Promise<void>;
};

export function AccessControl(props: RecordScope) {
	const [open, setOpen] = useState(false);
	return (
		<div className="record-lifecycle">
			<button
				type="button"
				aria-expanded={open}
				aria-label={`Manage access for ${props.record.name}`}
				onClick={() => setOpen(!open)}
			>
				<ShieldCheck aria-hidden="true" /> Manage access
			</button>
			{open && <AccessForm {...props} close={() => setOpen(false)} />}
		</div>
	);
}

function AccessForm({
	workspace,
	session,
	kind,
	record,
	onChanged,
	close,
}: RecordScope & { close: () => void }) {
	const members = useSalesMembers({ workspace, session });
	const client = useQueryClient();
	const queryKey = ["record-access", workspace, session.email, kind, record.id];
	const access = useQuery({
		queryKey,
		queryFn: ({ signal }) => api.access(workspace, kind, record.id, signal),
		refetchOnWindowFocus: false,
		refetchOnReconnect: false,
		refetchOnMount: "always",
		gcTime: 0,
	});
	const save = useMutation({
		mutationFn: ({ form, version }: { form: FormData; version: number }) => {
			const ownerId = String(form.get("owner") || "") || null;
			const memberIds = selection(form);
			return api.saveAccess(
				workspace,
				kind,
				record.id,
				{ ownerId, memberIds, version },
				session.csrf,
			);
		},
		onSuccess: async (updated) => {
			client.setQueryData(queryKey, updated);
			close();
			await onChanged("Record access updated.");
		},
	});
	if (access.isError || members.isError)
		return <RecordError error={access.error ?? members.error} />;
	if (
		access.isPending ||
		members.isPending ||
		!access.isFetchedAfterMount ||
		!members.isFetchedAfterMount
	)
		return <p role="status">Loading access…</p>;
	const current = access.data;
	return (
		<form
			key={current.version}
			className="lead-form access-form"
			aria-label={`Access for ${record.name}`}
			onSubmit={(event) => {
				event.preventDefault();
				save.mutate({
					form: new FormData(event.currentTarget),
					version: current.version,
				});
			}}
		>
			<label>
				Record owner
				<select
					defaultValue={current.ownerId ?? ""}
					name="owner"
					disabled={save.isPending}
				>
					<option value="">Unassigned</option>
					{current.ownerId &&
						!members.data.some((m) => m.id === current.ownerId) && (
							<option value={current.ownerId}>Inactive owner</option>
						)}
					{members.data.map((member) => (
						<option key={member.id} value={member.id}>
							{member.email}
						</option>
					))}
				</select>
			</label>
			<MemberChoices
				legend="Shared editors"
				members={members.data}
				initial={current.memberIds}
				disabled={save.isPending}
			/>
			<small>Shared editors keep access when ownership changes.</small>
			<RecordError error={save.error} />
			<div className="record-actions">
				<button type="submit" className="primary" disabled={save.isPending}>
					Save access
				</button>
				<button type="button" onClick={close} disabled={save.isPending}>
					Cancel
				</button>
			</div>
		</form>
	);
}
