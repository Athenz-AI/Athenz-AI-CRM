import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
	ArrowRight,
	Building2,
	Copy,
	KeyRound,
	LogOut,
	Plus,
	ShieldCheck,
	UserPlus,
	Users,
	X,
} from "lucide-react";
import { useRef, useState } from "react";
import { z } from "zod";
import { SalesTeams } from "./Access";
import {
	ApiError,
	api,
	type Cursor,
	type Member,
	type Role,
	type Session,
	type Workspace,
} from "./api";
import { Customers } from "./Customers";
import { RecordFields } from "./Fields";
import { Leads } from "./Leads";
import { Pipelines } from "./Pipelines";

const labels: Record<Role, string> = {
	OWNER: "Owner",
	ADMIN: "Admin",
	MANAGER: "Sales manager",
	REP: "Sales rep",
	DELIVERY: "Delivery",
	READ_ONLY: "Read only",
};
const roles: Role[] = ["REP", "MANAGER", "DELIVERY", "READ_ONLY"];
export function allowed(role: Role): Role[] {
	if (role === "OWNER") return [...roles, "ADMIN"];
	return role === "ADMIN" ? roles : [];
}
function Message({ error }: { error: Error | null }) {
	return error ? (
		<p role="alert">
			{error instanceof ApiError
				? error.message
				: "Unable to reach the server. Refresh before trying again."}
		</p>
	) : null;
}
function Brand() {
	return (
		<div className="brand">
			<svg viewBox="0 0 36 34" aria-hidden="true">
				<path
					fill="currentColor"
					d="M0 32 16 2h5l-4 15-8 15zm13 0 10-26L36 32h-9l-5-11-2 5h3l2 6z"
				/>
			</svg>
			Athenz <span>CRM</span>
		</div>
	);
}
function Art() {
	return (
		<svg className="art" aria-hidden="true" viewBox="0 0 440 380">
			<defs>
				<linearGradient id="wing" x2="1" y2="1">
					<stop stopColor="white" />
					<stop offset="1" stopColor="#9df9ff" />
				</linearGradient>
			</defs>
			<g stroke="white" opacity=".4" fill="none">
				{[140, 181, 233, 293, 370].map((r) => (
					<circle key={r} cx="198" cy="214" r={r} />
				))}
				<path
					strokeDasharray="5 7"
					d="M-60 352C191 340 195 153 97 211S132 392 225 199"
				/>
			</g>
			<path fill="#1261da" d="m88 158 290-98-201 196-21-70z" />
			<path fill="url(#wing)" d="m88 158 290-98-222 126z" />
			<path fill="#5ddce9" d="M177 256l12-63 189-133z" />
			<path fill="url(#wing)" d="m189 193 189-133-99 208z" />
			<g fill="#fff">
				<circle cx="58" cy="214" r="4" />
				<circle cx="338" cy="214" r="4" />
				<circle cx="198" cy="33" r="3" />
			</g>
		</svg>
	);
}
function usePages() {
	const [history, setHistory] = useState<Cursor[]>([]);
	const cursor = history.at(-1);
	const restoreFocus = useRef(false);
	function change(next: Cursor[]) {
		restoreFocus.current = true;
		setHistory(next);
	}
	return {
		cursor,
		focus: cursor && "focus" in cursor ? cursor.focus : undefined,
		open: (focus: string) => setHistory([{ focus }]),
		restoreFocus,
		next: (after: string) => change([...history, { after }]),
		previous: cursor ? () => change(history.slice(0, -1)) : undefined,
	};
}
type Pages = ReturnType<typeof usePages>;
function Pager({
	pages,
	items,
	label,
}: {
	pages: Pages;
	items: { id: string }[];
	label: string;
}) {
	const next = items.length === 100 ? items.at(-1) : undefined;
	if (!next && !pages.previous) return null;
	return (
		<div
			className="pager"
			ref={(node) => {
				if (node && pages.restoreFocus.current) {
					node.querySelector("button")?.focus();
					pages.restoreFocus.current = false;
				}
			}}
		>
			{pages.previous && (
				<button
					type="button"
					aria-label={`Previous ${label}`}
					onClick={pages.previous}
				>
					Previous
				</button>
			)}
			{next && (
				<button
					type="button"
					aria-label={`Next ${label}`}
					onClick={() => pages.next(next.id)}
				>
					Next
				</button>
			)}
			{!items.length && <small role="status">No more {label}.</small>}
		</div>
	);
}
export function App() {
	const pages = usePages();
	const session = useQuery({
		queryKey: ["session", pages.cursor],
		queryFn: ({ signal }) => api.session(signal, pages.cursor),
		refetchInterval: 30000,
	});
	if (session.isPending)
		return <main aria-busy="true">Loading your workspaces…</main>;
	if (session.isError) {
		const login =
			session.error instanceof ApiError && session.error.status === 401;
		return (
			<main className="entry">
				<div className="welcome">
					<Brand />
					<div>
						<h1>{login ? "Welcome back" : "Connection interrupted"}</h1>
						{login ? (
							<>
								<p>Sign in to manage your sales workspace and team.</p>
								<a className="primary" href="/oauth2/authorization/keycloak">
									Sign in <ArrowRight />
								</a>
								<small>
									<ShieldCheck /> Continue with your organization’s identity
									provider.
								</small>
							</>
						) : (
							<>
								<Message error={session.error} />
								<button
									className="primary"
									type="button"
									onClick={() => session.refetch()}
								>
									Try again
								</button>
							</>
						)}
					</div>
				</div>
				<div className="sky">
					<Art />
				</div>
			</main>
		);
	}
	return (
		<Dashboard
			key={JSON.stringify([session.data.email, pages.cursor])}
			session={session.data}
			pages={pages}
		/>
	);
}
function useAction(csrf: string) {
	const query = useQueryClient();
	// Preserve a POST key across uncertain failures when the same form is resubmitted.
	const pending = useRef<{ payload: string; key: string } | null>(null);
	return useMutation({
		mutationFn: (
			action:
				| { path: string; body: object }
				| { path: string; method: "POST" | "DELETE" },
		) => {
			if (!("body" in action)) return api.mutate(csrf, action);
			const payload = JSON.stringify([action.path, action.body]);
			if (pending.current?.payload !== payload)
				pending.current = { payload, key: crypto.randomUUID() };
			return api.mutate(csrf, { ...action, key: pending.current.key });
		},
		onSuccess: () => {
			pending.current = null;
		},
		onError: (error) => {
			if (error instanceof ApiError && [401, 403, 404].includes(error.status))
				void query.invalidateQueries({ queryKey: ["session"] });
		},
	});
}
function Dashboard({ session, pages }: { session: Session; pages: Pages }) {
	const query = useQueryClient();
	const [selection, select] = useState<string | undefined>(pages.focus);
	const workspace = selection
		? session.workspaces.find((w) => w.id === selection)
		: session.workspaces[0];
	const dialog = useRef<HTMLDialogElement>(null);
	const [join, setJoin] = useState(false);
	const [invalid, setInvalid] = useState(false);
	const save = useAction(session.csrf);
	const logout = useAction(session.csrf);
	function open(accept: boolean) {
		save.reset();
		dialog.current?.querySelector("form")?.reset();
		setInvalid(false);
		setJoin(accept);
		dialog.current?.showModal();
	}
	const label = join ? "Join workspace" : "Create workspace";
	return (
		<div className="shell">
			<aside>
				<Brand />
				<nav aria-label="Workspaces">
					<strong>Workspaces</strong>
					<Pager pages={pages} items={session.workspaces} label="workspaces" />
					<div className="workspaces">
						{session.workspaces.map((w) => (
							<button
								type="button"
								key={w.id}
								aria-current={w === workspace}
								onClick={() => select(w.id)}
							>
								<Building2 />
								{w.name}
							</button>
						))}
					</div>
					<button type="button" onClick={() => open(false)}>
						<Plus />
						New workspace
					</button>
					<button type="button" onClick={() => open(true)}>
						<KeyRound />
						Join workspace
					</button>
				</nav>
				<div className="account">
					<b>{session.email}</b>
					<button
						type="button"
						disabled={logout.isPending}
						onClick={() =>
							logout.mutate(
								{ method: "POST", path: "/logout" },
								{
									onSuccess: () => {
										query.clear();
										window.location.replace("/");
									},
								},
							)
						}
					>
						<LogOut />
						Sign out of CRM
					</button>
					<Message error={logout.error} />
				</div>
			</aside>
			<main>
				{workspace ? (
					<Overview
						key={workspace.id}
						session={session}
						workspace={workspace}
					/>
				) : (
					<>
						<h1>
							{selection
								? "Workspace unavailable"
								: pages.cursor
									? "No more workspaces"
									: "Your first workspace"}
						</h1>
						<p>
							Choose an existing workspace, create one or join with an
							invitation.
						</p>
						<button
							type="button"
							className="primary"
							onClick={() => open(false)}
						>
							<Plus />
							Create workspace
						</button>
					</>
				)}
			</main>
			<dialog
				ref={dialog}
				aria-labelledby="form-title"
				onCancel={(e) => {
					if (save.isPending) e.preventDefault();
				}}
			>
				<form
					key={label}
					onSubmit={(event) => {
						event.preventDefault();
						const value = String(
							new FormData(event.currentTarget).get("value"),
						).trim();
						if (!value || (join && !z.uuid().safeParse(value).success)) {
							setInvalid(true);
							return;
						}
						setInvalid(false);
						save.mutate(
							{
								path: join
									? `/v1/workspaces/${value}/accept`
									: "/v1/workspaces",
								body: join ? {} : { name: value },
							},
							{
								onSuccess: (result) => {
									if (result)
										pages.open(join ? value.toLowerCase() : result.id);
									dialog.current?.close();
								},
							},
						);
					}}
				>
					<div className="row">
						<h2 id="form-title">{label}</h2>
						<button
							type="button"
							aria-label="Close"
							disabled={save.isPending}
							onClick={() => dialog.current?.close()}
						>
							<X />
						</button>
					</div>
					{join && (
						<p>
							Enter the ID shared by your administrator. You must sign in with
							the invited email.
						</p>
					)}
					<label>
						{join ? "Workspace ID" : "Workspace name"}
						<input
							name="value"
							required
							maxLength={join ? 36 : 80}
							aria-invalid={invalid}
						/>
					</label>
					{invalid && (
						<p role="alert">
							{join ? "Enter a valid workspace ID." : "Enter a workspace name."}
						</p>
					)}
					<Message error={save.error} />
					<button type="submit" className="primary" disabled={save.isPending}>
						{save.isPending ? "Saving…" : label}
					</button>
				</form>
			</dialog>
		</div>
	);
}
function Overview({
	session,
	workspace,
}: {
	session: Session;
	workspace: Workspace;
}) {
	const [copy, setCopy] = useState("");
	const [view, setView] = useState<
		"settings" | "leads" | "accounts" | "contacts" | "pipelines"
	>("settings");
	const canViewRecords =
		workspace.role !== "READ_ONLY" && workspace.role !== "DELIVERY";
	const activeView = canViewRecords ? view : "settings";
	const grants = allowed(workspace.role);
	return (
		<>
			<header>
				<Building2 /> Workspace settings
			</header>
			<section className="banner">
				<div>
					<span className="pill">{labels[workspace.role]}</span>
					<h1>{workspace.name}</h1>
					<div className="identifier">
						<code>{workspace.id}</code>
						<button
							type="button"
							aria-label="Copy workspace ID"
							onClick={async () => {
								try {
									await navigator.clipboard.writeText(workspace.id);
									setCopy("Copied");
								} catch {
									setCopy("Select the ID to copy manually");
								}
							}}
						>
							<Copy />
						</button>
						<span role="status">{copy}</span>
					</div>
				</div>
				<Art />
			</section>
			{canViewRecords && (
				<div className="workspace-views">
					{(
						["settings", "leads", "accounts", "contacts", "pipelines"] as const
					).map((target) => (
						<button
							type="button"
							key={target}
							aria-pressed={activeView === target}
							onClick={() => setView(target)}
						>
							{target[0]?.toUpperCase()}
							{target.slice(1)}
						</button>
					))}
				</div>
			)}
			{activeView === "pipelines" ? (
				<Pipelines workspace={workspace} session={session} />
			) : activeView === "leads" ? (
				<RecordFields
					key={activeView}
					workspace={workspace}
					session={session}
					kind={activeView}
				>
					<Leads key={workspace.id} workspace={workspace} session={session} />
				</RecordFields>
			) : activeView === "accounts" || activeView === "contacts" ? (
				<RecordFields
					key={activeView}
					workspace={workspace}
					session={session}
					kind={activeView}
				>
					<Customers
						key={activeView}
						kind={activeView}
						workspace={workspace}
						session={session}
					/>
				</RecordFields>
			) : grants.length ? (
				<Team
					key={workspace.role}
					workspace={workspace}
					session={session}
					grants={grants}
				/>
			) : (
				<p>Ask a workspace administrator to manage your team’s access.</p>
			)}
		</>
	);
}
function Team({
	workspace,
	session,
	grants,
}: {
	workspace: Workspace;
	session: Session;
	grants: Role[];
}) {
	const pages = usePages();
	const members = useQuery({
		queryKey: ["members", session.email, workspace.id, pages.cursor],
		queryFn: ({ signal }) => api.members(workspace.id, signal, pages.cursor),
		refetchInterval: 30000,
	});
	const path = `/v1/workspaces/${workspace.id}/members`;
	const invite = useAction(session.csrf);
	const revoke = useAction(session.csrf);
	function remove(member: Member) {
		if (
			window.confirm(`Revoke access for ${member.email} in ${workspace.name}?`)
		) {
			revoke.mutate(
				{ path: `${path}/${member.id}`, method: "DELETE" },
				{ onSuccess: () => members.refetch() },
			);
		}
	}
	if (members.isPending) return <p role="status">Loading members…</p>;
	if (members.isError)
		return (
			<>
				<Message error={members.error} />
				<button type="button" onClick={() => members.refetch()}>
					Retry
				</button>
			</>
		);
	return (
		<>
			<h2>
				<Users />
				Team access
			</h2>
			<div className="panel">
				<form
					onSubmit={(e) => {
						e.preventDefault();
						const form = e.currentTarget;
						const data = new FormData(form);
						invite.mutate(
							{
								path,

								body: {
									email: String(data.get("email")).trim(),
									role: data.get("role"),
								},
							},
							{
								onSuccess: () => {
									form.reset();
									return members.refetch();
								},
							},
						);
					}}
				>
					<div className="fields">
						<label>
							Email address
							<input
								name="email"
								type="email"
								required
								maxLength={254}
								placeholder="colleague@example.com"
							/>
						</label>
						<label>
							Role
							<select name="role">
								{grants.map((role) => (
									<option key={role} value={role}>
										{labels[role]}
									</option>
								))}
							</select>
						</label>
						<button
							type="submit"
							className="primary"
							disabled={invite.isPending}
						>
							<UserPlus />
							{invite.isPending ? "Inviting…" : "Invite member"}
						</button>
					</div>
					<small>
						Share the workspace ID directly. Invitations expire in 48 hours. No
						email will be sent.
					</small>
					{invite.isSuccess && (
						<p role="status">
							Invitation created. The invitee can join with the workspace ID.
						</p>
					)}
					<Message error={invite.error} />
				</form>
				<Message error={revoke.error} />
				<Pager pages={pages} items={members.data} label="members" />
				<ul aria-label="Team members">
					{members.data.map((member) => (
						<li key={member.id}>
							<b>
								<span className="avatar" aria-hidden="true">
									{member.email[0]?.toUpperCase()}
								</span>
								{member.email}
							</b>
							<span>{labels[member.role]}</span>
							<span
								className={member.status === "ACTIVE" ? "active" : "pending"}
							>
								{
									{ ACTIVE: "Active", INVITED: "Invited", EXPIRED: "Expired" }[
										member.status
									]
								}
							</span>
							{grants.includes(member.role) && (
								<button
									type="button"
									className="danger"
									aria-label={`Revoke access for ${member.email}`}
									disabled={revoke.isPending}
									onClick={() => remove(member)}
								>
									Revoke
								</button>
							)}
						</li>
					))}
				</ul>
			</div>
			<SalesTeams workspace={workspace.id} session={session} />
		</>
	);
}
