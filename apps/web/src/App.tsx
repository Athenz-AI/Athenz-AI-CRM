import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
	ArrowRight,
	Bell,
	BookUser,
	Bot,
	BriefcaseBusiness,
	Building2,
	Check,
	CheckCheck,
	ChevronRight,
	Copy,
	Crown,
	Ellipsis,
	GitBranch,
	House,
	Info,
	KeyRound,
	ListTodo,
	LogOut,
	Mail,
	PanelLeftClose,
	PanelLeftOpen,
	PanelsTopLeft,
	Plus,
	ScanLine,
	Search,
	Settings,
	ShieldCheck,
	UserMinus,
	UserPlus,
	Users,
	X,
} from "lucide-react";
import { type ReactNode, useEffect, useRef, useState } from "react";
import { z } from "zod";
import { SalesTeams } from "./Access";
import { Agents } from "./Agents";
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
import { AuditLog } from "./DataTools";
import { Deals } from "./Deals";
import { RecordFields } from "./Fields";
import { Home } from "./Home";
import { Leads } from "./Leads";
import { Pipelines } from "./Pipelines";
import { ClosureNotice, WorkspaceData } from "./Privacy";
import { RecordSearch } from "./RecordSearch";
import { Tasks } from "./Tasks";
import { useRowMotion } from "./useRowMotion";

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
				? (error.detail?.message ?? error.message)
				: "Unable to reach the server. Refresh before trying again."}
		</p>
	) : null;
}
function Brand() {
	return (
		<div className="brand">
			<img
				className="brand-icon"
				src="/assets/athenz-icon-black.svg"
				alt="ATHENZ"
			/>
			<img
				className="wordmark"
				src="/assets/athenz-wordmark-black.svg"
				alt="ATHENZ"
			/>
			<span className="brand-product">CRM</span>
		</div>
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
		return (
			<main className="loading panel" aria-busy="true">
				Loading your workspaces…
			</main>
		);
	if (session.isError) {
		const denied =
			session.error instanceof ApiError && session.error.status === 403;
		const login =
			denied ||
			(session.error instanceof ApiError && session.error.status === 401);
		return (
			<main className="entry">
				<div className="welcome">
					<Brand />
					<div>
						<h1>
							{denied
								? "Access denied"
								: login
									? "Sign in"
									: "Connection interrupted"}
						</h1>
						{login ? (
							<>
								{denied ? (
									<p role="alert">
										Sign in again with a verified work email. If access is still
										denied, contact your administrator.
									</p>
								) : (
									<p>
										Manage client enquiries, proposals and projects at ATHENZ
										Studio.
									</p>
								)}
								<a className="primary" href="/oauth2/authorization/keycloak">
									Sign in <ArrowRight />
								</a>
								{session.error instanceof ApiError &&
									session.error.googleLogin && (
										<a
											className="secondary google-login"
											href="/oauth2/authorization/keycloak?provider=google"
										>
											<img
												src="/assets/google-g.png"
												width="20"
												height="20"
												alt=""
											/>
											Continue with Google
										</a>
									)}
								<small>
									<ShieldCheck /> Your identity provider handles sign-in.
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
function revealWorkspace(button: HTMLButtonElement | null) {
	button?.scrollIntoView?.({ block: "nearest", inline: "nearest" });
}

type View = (typeof workspaceViews)[number]["id"];

function readSidebarPreference() {
	try {
		return localStorage.getItem("athenz.sidebar") !== "expanded";
	} catch {
		return false;
	}
}

function Dashboard({ session, pages }: { session: Session; pages: Pages }) {
	const query = useQueryClient();
	const [selection, select] = useState<string | undefined>(pages.focus);
	const workspace = selection
		? session.workspaces.find((w) => w.id === selection)
		: session.workspaces[0];
	const workspaceNav = useRef<HTMLElement>(null);
	const [view, setView] = useState<View>("settings");
	const [preferCompact, setCollapsed] = useState(readSidebarPreference);
	const autoSidebar = preferCompact && !!workspace;
	const [hovering, setHovering] = useState(false);
	const [switching, setSwitching] = useState(false);
	const [workspaceFocus, setWorkspaceFocus] = useState(false);
	const preview = autoSidebar && (hovering || workspaceFocus);
	const collapsed = autoSidebar && !preview;
	useEffect(() => {
		if (!hovering) return;
		function dismiss(event: KeyboardEvent) {
			if (event.key === "Escape") setHovering(false);
		}
		document.addEventListener("keydown", dismiss);
		return () => document.removeEventListener("keydown", dismiss);
	}, [hovering]);
	const canViewRecords =
		workspace &&
		workspace.role !== "DELIVERY" &&
		workspace.role !== "READ_ONLY";
	const activeView = canViewRecords ? view : "settings";
	const toggleLabel = preview
		? "Pin sidebar"
		: collapsed
			? "Expand sidebar"
			: "Collapse sidebar";
	function toggleSidebar() {
		setHovering(false);
		setWorkspaceFocus(false);
		setCollapsed(!autoSidebar);
		try {
			localStorage.setItem(
				"athenz.sidebar",
				autoSidebar ? "expanded" : "compact",
			);
		} catch {
			// The current session still supports the toggle when storage is blocked.
		}
	}
	function chooseWorkspace(id: string) {
		if (workspace?.id !== id) setView("settings");
		setSwitching(false);
		select(id);
	}
	const dialog = useRef<HTMLDialogElement>(null);
	const [join, setJoin] = useState(false);
	const [invalid, setInvalid] = useState(false);
	const save = useAction(session.csrf);
	const logout = useAction(session.csrf);
	function signOut() {
		logout.mutate(
			{ method: "POST", path: "/logout" },
			{
				onSuccess: () => {
					query.clear();
					window.location.replace("/");
				},
			},
		);
	}
	function open(accept: boolean) {
		save.reset();
		dialog.current?.querySelector("form")?.reset();
		setInvalid(false);
		setJoin(accept);
		dialog.current?.showModal();
	}
	const label = join ? "Join workspace" : "Create workspace";
	return (
		<div className={autoSidebar ? "shell auto-sidebar" : "shell"}>
			<aside
				id="sidebar"
				className={collapsed ? "compact" : undefined}
				onPointerEnter={(event) => {
					if (
						autoSidebar &&
						event.pointerType === "mouse" &&
						window.matchMedia?.("(min-width: 741px)").matches
					)
						setHovering(true);
				}}
				onPointerLeave={() => setHovering(false)}
				onPointerCancel={() => setHovering(false)}
			>
				<div className="sidebar-glass">
					<div className="sidebar-top">
						<Brand />
						<button
							type="button"
							className="collapse"
							disabled={!workspace}
							aria-label={toggleLabel}
							title={toggleLabel}
							aria-expanded={!collapsed}
							aria-controls="sidebar"
							onClick={toggleSidebar}
						>
							{autoSidebar ? <PanelLeftOpen /> : <PanelLeftClose />}
							{preview && <span>Pin sidebar</span>}
						</button>
					</div>
					{workspace && (
						<fieldset
							className="workspace-views"
							aria-label="Workspace sections"
						>
							{workspaceViews
								.filter(({ id }) => canViewRecords || id === "settings")
								.map(({ id, label, icon: Icon }) => (
									<button
										type="button"
										key={id}
										title={label}
										aria-label={label}
										aria-pressed={activeView === id}
										onClick={() => {
											setView(id);
											setSwitching(false);
											setHovering(false);
											document.documentElement.scrollTop = 0;
										}}
									>
										<Icon aria-hidden="true" />
										<span>{label}</span>
									</button>
								))}
						</fieldset>
					)}
					<nav
						ref={workspaceNav}
						aria-label="Workspaces"
						className={switching ? "switching" : undefined}
					>
						{workspace && (
							<button
								type="button"
								className="mobile-switch"
								aria-expanded={switching}
								aria-controls="workspace-list"
								aria-label="Switch workspace"
								onClick={() => setSwitching(!switching)}
							>
								{switching ? <X /> : <Building2 />}
							</button>
						)}
						<strong className="workspace-heading">Workspaces</strong>
						<Pager
							pages={pages}
							items={session.workspaces}
							label="workspaces"
						/>
						<div className="workspaces" id="workspace-list">
							{session.workspaces.map((w) => (
								<button
									type="button"
									key={w.id}
									onFocus={(event) =>
										setWorkspaceFocus(
											event.currentTarget.matches(":focus-visible"),
										)
									}
									onBlur={() => setWorkspaceFocus(false)}
									aria-current={w === workspace}
									ref={w === workspace ? revealWorkspace : undefined}
									aria-label={w.name}
									title={w.name}
									onClick={() => chooseWorkspace(w.id)}
								>
									<span
										className="workspace-icon"
										aria-hidden="true"
										data-initial={Array.from(w.name)[0]?.toUpperCase()}
									/>
									<span className="workspace-name">{w.name}</span>
									{w === workspace && (
										<Check className="current-check" aria-hidden="true" />
									)}
								</button>
							))}
						</div>
						{collapsed && workspace && (
							<button
								className="show-workspaces"
								type="button"
								title="Show workspaces"
								aria-label="Show workspaces"
								onClick={() => {
									toggleSidebar();
									requestAnimationFrame(() =>
										workspaceNav.current
											?.querySelector<HTMLButtonElement>(
												'[aria-current="true"]',
											)
											?.focus(),
									);
								}}
							>
								<Building2 />
							</button>
						)}
						<div className="workspace-actions">
							{session.canCreateWorkspaces && (
								<button
									type="button"
									title="New workspace"
									aria-label="New workspace"
									onClick={() => open(false)}
								>
									<Plus />
									<span>New workspace</span>
								</button>
							)}
							<button
								type="button"
								title="Join workspace"
								aria-label="Join workspace"
								onClick={() => open(true)}
							>
								<KeyRound />
								<span>Join workspace</span>
							</button>
						</div>
					</nav>
					<div className="account">
						<div className="account-identity">
							<span className="avatar" aria-hidden="true">
								{session.email[0]?.toUpperCase()}
							</span>
							<b title={session.email}>{session.email}</b>
						</div>
						<button
							type="button"
							disabled={logout.isPending}
							aria-label="Sign out of CRM"
							title="Sign out of CRM"
							onClick={signOut}
						>
							<LogOut />
						</button>
						<Message error={logout.error} />
					</div>
				</div>
			</aside>
			<main>
				{workspace ? (
					<Overview
						key={workspace.id}
						onSelect={chooseWorkspace}
						activeView={activeView}
						onOpen={setView}
						account={
							<AccountMenu
								session={session}
								workspace={workspace}
								signOut={signOut}
								pending={logout.isPending}
								error={logout.error}
								settings={() => {
									setView("settings");
									window.scrollTo(0, 0);
								}}
							/>
						}
						session={session}
						workspace={workspace}
					/>
				) : (
					<div className="no-workspace panel">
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
						{session.canCreateWorkspaces ? (
							<button
								type="button"
								className="primary"
								onClick={() => open(false)}
							>
								<Plus />
								Create workspace
							</button>
						) : (
							<p>
								Ask an administrator to invite you, then join with the workspace
								ID.
							</p>
						)}
					</div>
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
const workspaceViews = [
	{ id: "home", label: "Home", icon: House },
	{ id: "tasks", label: "Tasks", icon: ListTodo },
	{ id: "leads", label: "Leads", icon: ScanLine },
	{ id: "accounts", label: "Accounts", icon: Building2 },
	{ id: "contacts", label: "Contacts", icon: BookUser },
	{ id: "deals", label: "Deals", icon: BriefcaseBusiness },
	{ id: "pipelines", label: "Pipelines", icon: GitBranch },
	{ id: "agents", label: "Agents", icon: Bot },
	{ id: "settings", label: "Settings", icon: Settings },
] as const;

function useMembers(session: Session, workspace: Workspace, pages: Pages) {
	return useQuery({
		queryKey: ["members", session.email, workspace.id, pages.cursor],
		queryFn: ({ signal }) => api.members(workspace.id, signal, pages.cursor),
		refetchInterval: 30000,
	});
}

function InvitationUpdates({
	session,
	workspace,
}: {
	session: Session;
	workspace: Workspace;
}) {
	const pages = usePages();
	const members = useMembers(session, workspace, pages);
	if (members.isPending) return <p role="status">Checking invitations…</p>;
	if (members.isError) return <Message error={members.error} />;
	const invitations = members.data.filter(
		(member) => member.status !== "ACTIVE",
	);
	return (
		<>
			{!invitations.length && (
				<p>No pending or expired invitations on this page.</p>
			)}
			<ul className="invitation-list">
				{invitations.map((member) => (
					<li key={member.id}>
						{member.email}
						<span className="pending">
							{member.status === "INVITED" ? "Pending" : "Expired"}
						</span>
					</li>
				))}
			</ul>
			<Pager pages={pages} items={members.data} label="members" />
		</>
	);
}

type WorkspaceProps = {
	session: Session;
	workspace: Workspace;
	onSelect: (id: string) => void;
};

function focusSearch(input: HTMLInputElement | null) {
	input?.focus();
}

function WorkspaceTools({ session, workspace, onSelect }: WorkspaceProps) {
	const [tool, setTool] = useState<"search" | "invitations">();
	const [term, setTerm] = useState("");
	const dialog = useRef<HTMLDialogElement>(null);
	const canManage = allowed(workspace.role).length > 0;
	const searchButton = useRef<HTMLButtonElement>(null);
	useEffect(() => {
		function searchShortcut(event: KeyboardEvent) {
			if (
				(event.ctrlKey || event.metaKey) &&
				event.key.toLowerCase() === "k" &&
				!document.querySelector("dialog[open]")
			) {
				event.preventDefault();
				searchButton.current?.click();
			}
		}
		window.addEventListener("keydown", searchShortcut);
		return () => window.removeEventListener("keydown", searchShortcut);
	}, []);
	const searchList = useRowMotion(term);
	const matches = session.workspaces.filter((item) =>
		item.name.toLowerCase().includes(term.trim().toLowerCase()),
	);
	return (
		<div className="workspace-tools">
			<button
				type="button"
				ref={searchButton}
				className="search-trigger"
				title="Search workspaces"
				aria-label="Search workspaces"
				aria-keyshortcuts="Control+k Meta+k"
				onClick={() => {
					setTerm("");
					setTool("search");
					dialog.current?.showModal();
				}}
			>
				<Search />
				<span>Search workspaces</span>
				<kbd
					data-shortcut={
						navigator.platform.startsWith("Mac") ? "⌘ K" : "Ctrl K"
					}
				/>
			</button>
			{canManage && (
				<button
					type="button"
					title="Invitation updates"
					aria-label="Invitation updates"
					onClick={() => {
						setTool("invitations");
						dialog.current?.showModal();
					}}
				>
					<Bell />
				</button>
			)}
			<dialog
				ref={dialog}
				aria-labelledby="tools-title"
				onClose={() => setTool(undefined)}
			>
				<div className="row">
					<h2 id="tools-title">
						{tool === "search" ? "Search workspaces" : "Invitation updates"}
					</h2>
					<button
						type="button"
						aria-label="Close"
						onClick={() => dialog.current?.close()}
					>
						<X />
					</button>
				</div>
				{tool === "search" && (
					<>
						<label>
							Workspace name on this page
							<input
								type="search"
								value={term}
								onChange={(event) => setTerm(event.target.value)}
								ref={focusSearch}
							/>
						</label>
						{!matches.length && <p role="status">No matching workspaces.</p>}
						<ul ref={searchList} className="search-results">
							{matches.map((item) => (
								<li key={item.id}>
									<button
										type="button"
										onClick={() => {
											dialog.current?.close();
											onSelect(item.id);
										}}
									>
										<Building2 />
										{item.name}
									</button>
								</li>
							))}
						</ul>
					</>
				)}
				{tool === "invitations" && canManage && (
					<InvitationUpdates session={session} workspace={workspace} />
				)}
			</dialog>
		</div>
	);
}

function AccountMenu({
	session,
	workspace,
	settings,
	signOut,
	pending,
	error,
}: {
	session: Session;
	workspace: Workspace;
	settings: () => void;
	signOut: () => void;
	pending: boolean;
	error: Error | null;
}) {
	const menu = useRef<HTMLElement>(null);
	return (
		<>
			<button
				type="button"
				className="avatar profile"
				popoverTarget="account-menu"
				aria-label="Account menu"
				title={session.email}
			>
				{session.email[0]?.toUpperCase()}
			</button>
			<section
				id="account-menu"
				className="account-menu"
				ref={menu}
				popover="auto"
				aria-label="Your account"
			>
				<div className="account-summary">
					<strong>{session.email}</strong>
					<p>
						{workspace.name} · {labels[workspace.role]}
					</p>
				</div>
				<button
					type="button"
					onClick={() => {
						menu.current?.hidePopover();
						settings();
					}}
				>
					<Settings />
					Workspace settings
				</button>
				<button type="button" disabled={pending} onClick={signOut}>
					<LogOut />
					{pending ? "Signing out…" : "Sign out"}
				</button>
				<Message error={error} />
			</section>
		</>
	);
}

function Overview({
	account,
	session,
	workspace,
	onSelect,
	activeView,
	onOpen,
}: WorkspaceProps & {
	activeView: View;
	account: ReactNode;
	onOpen: (view: View) => void;
}) {
	const [copy, setCopy] = useState("");
	useEffect(() => {
		if (copy !== "Copied") return;
		const timer = window.setTimeout(() => setCopy(""), 2200);
		return () => window.clearTimeout(timer);
	}, [copy]);
	const grants = allowed(workspace.role);
	return (
		<>
			<header>
				<PanelsTopLeft aria-hidden="true" />
				<h1 title={workspace.name}>{workspace.name}</h1>
				<ChevronRight aria-hidden="true" />
				<span className="workspace-location" key={activeView}>
					{workspaceViews.find(({ id }) => id === activeView)?.label}
				</span>
				{!["DELIVERY", "READ_ONLY"].includes(workspace.role) && (
					<div className="workspace-tools">
						<RecordSearch
							key={workspace.id}
							session={session}
							workspace={workspace}
						/>
					</div>
				)}
				<WorkspaceTools
					session={session}
					workspace={workspace}
					onSelect={onSelect}
				/>
				{account}
			</header>
			<div className="content" key={activeView}>
				{activeView === "settings" && (
					<div className="settings-heading">
						<div className="title-line">
							<h2>Workspace settings</h2>
							<span className="role-label">
								{workspace.role === "OWNER" && <Crown aria-hidden="true" />}
								{labels[workspace.role]}
							</span>
						</div>
						<div className="identifier">
							<span>Workspace ID</span>
							<code>{workspace.id}</code>
							<button
								type="button"
								aria-label="Copy workspace ID"
								title="Copy workspace ID"
								onClick={async () => {
									try {
										await navigator.clipboard.writeText(workspace.id);
										setCopy("Copied");
									} catch {
										setCopy("Select the ID to copy manually");
									}
								}}
							>
								{copy === "Copied" ? <CheckCheck /> : <Copy />}
							</button>
							<span role="status">{copy}</span>
						</div>
					</div>
				)}
				<ClosureNotice workspace={workspace} />
				{activeView === "home" ? (
					<Home
						workspace={workspace}
						session={session}
						key={workspace.id}
						onOpen={onOpen}
					/>
				) : activeView === "tasks" ? (
					<Tasks workspace={workspace} session={session} key={workspace.id} />
				) : activeView === "agents" ? (
					<Agents workspace={workspace} session={session} key={workspace.id} />
				) : activeView === "pipelines" ? (
					<Pipelines workspace={workspace} session={session} />
				) : activeView !== "settings" ? (
					<RecordFields
						key={activeView}
						workspace={workspace}
						session={session}
						kind={activeView}
					>
						{activeView === "deals" ? (
							<Deals
								key={workspace.id}
								workspace={workspace}
								session={session}
							/>
						) : activeView === "leads" ? (
							<Leads
								key={workspace.id}
								workspace={workspace}
								session={session}
							/>
						) : (
							<Customers
								kind={activeView}
								workspace={workspace}
								session={session}
							/>
						)}
					</RecordFields>
				) : grants.length ? (
					<>
						<TimeZone
							key={workspace.version}
							workspace={workspace}
							session={session}
						/>
						<Team
							key={workspace.role}
							workspace={workspace}
							session={session}
							grants={grants}
						/>
						<WorkspaceData
							key={`data:${workspace.id}`}
							workspace={workspace}
							session={session}
						/>
						<AuditLog workspace={workspace} session={session} />
					</>
				) : (
					<p>Ask a workspace administrator to manage your team’s access.</p>
				)}
			</div>
		</>
	);
}
function TimeZone({
	workspace,
	session,
}: {
	workspace: Workspace;
	session: Session;
}) {
	const query = useQueryClient();
	const [zone, setZone] = useState(workspace.timeZone);
	const zones = Intl.supportedValuesOf("timeZone");
	const save = useMutation({
		mutationFn: () =>
			api.configureWorkspace(
				workspace.id,
				{ version: workspace.version, timeZone: zone },
				session.csrf,
			),
		onSettled: () => query.invalidateQueries({ queryKey: ["session"] }),
	});
	return (
		<form
			className="panel"
			aria-label="Workspace time zone"
			onSubmit={(event) => {
				event.preventDefault();
				save.mutate();
			}}
		>
			<label>
				Time zone for due dates
				<select value={zone} onChange={(event) => setZone(event.target.value)}>
					{(zones.includes(workspace.timeZone)
						? zones
						: [workspace.timeZone, ...zones]
					).map((name) => (
						<option key={name}>{name}</option>
					))}
				</select>
			</label>
			<button
				type="submit"
				disabled={save.isPending || zone === workspace.timeZone}
			>
				Save time zone
			</button>
			<Message error={save.error} />
		</form>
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
	const members = useMembers(session, workspace, pages);
	const path = `/v1/workspaces/${workspace.id}/members`;
	const invite = useAction(session.csrf);
	const revoke = useAction(session.csrf);
	const [memberTerm, setMemberTerm] = useState("");
	const [status, setStatus] = useState("");
	const memberList = useRowMotion(memberTerm, status);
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
	const directory = members.data.filter(
		(member) =>
			(!status || member.status === status) &&
			member.email.toLowerCase().includes(memberTerm.trim().toLowerCase()),
	);
	return (
		<div className="settings-grid">
			<section className="panel team-access">
				<div className="directory-title">
					<h3>
						<Users aria-hidden="true" />
						Team access
					</h3>
					<span className="result-count" key={directory.length}>
						{directory.length} on this page
					</span>
				</div>
				<div className="directory-controls">
					<label className="page-search">
						<Search aria-hidden="true" />
						<input
							type="search"
							aria-label="Search members on this page"
							placeholder="Find a member"
							value={memberTerm}
							onChange={(e) => setMemberTerm(e.target.value)}
						/>
					</label>
					<select
						aria-label="Filter members by status"
						value={status}
						onChange={(e) => setStatus(e.target.value)}
					>
						<option value="">All statuses</option>
						<option value="ACTIVE">Active members</option>
						<option value="INVITED">Invitations</option>
						<option value="EXPIRED">Expired invitations</option>
					</select>
				</div>
				<Message error={revoke.error} />
				<Pager pages={pages} items={members.data} label="members" />
				<div className="member-columns" aria-hidden="true">
					<span>Member</span>
					<span>Role</span>
					<span>Status</span>
				</div>
				<ul ref={memberList} aria-label="Team members">
					{directory.map((member) => (
						<li key={member.id}>
							<b>
								<span className="avatar" aria-hidden="true">
									{member.email[0]?.toUpperCase()}
								</span>
								<span>{member.email}</span>
								{member.email === session.email && (
									<span className="self">You</span>
								)}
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
							{grants.includes(member.role) ? (
								<button
									type="button"
									className="danger"
									aria-label={`Revoke access for ${member.email}`}
									disabled={revoke.isPending}
									onClick={() => remove(member)}
								>
									<UserMinus aria-hidden="true" /> Revoke
								</button>
							) : (
								<MemberDetails member={member} />
							)}
						</li>
					))}
				</ul>
				{!directory.length && (
					<p className="directory-empty">No matching members on this page.</p>
				)}
			</section>
			<section className="panel invite-panel">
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
									setStatus("");
									setMemberTerm("");
									return members.refetch();
								},
							},
						);
					}}
				>
					<h3>
						<Mail aria-hidden="true" />
						Invite a teammate
					</h3>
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
						<Info aria-hidden="true" />
						Share the workspace ID directly. Invitations expire in 48 hours and
						no email is sent.
					</small>
					{invite.isSuccess && (
						<p role="status">
							Invitation created. The invitee can join with the workspace ID.
						</p>
					)}
					<Message error={invite.error} />
				</form>
			</section>
			<SalesTeams workspace={workspace.id} session={session} />
		</div>
	);
}

function MemberDetails({ member }: { member: Member }) {
	const [open, setOpen] = useState(false);
	return (
		<>
			<button
				type="button"
				className="member-details"
				aria-label={`Member details for ${member.email}`}
				onClick={() => setOpen(true)}
			>
				<Ellipsis />
			</button>
			{open && (
				<dialog
					ref={(node) => node?.showModal()}
					aria-label="Member details"
					onClose={() => setOpen(false)}
				>
					<div className="row">
						<h2>Member details</h2>
						<button
							type="button"
							aria-label="Close"
							onClick={(event) =>
								event.currentTarget.closest("dialog")?.close()
							}
						>
							<X />
						</button>
					</div>
					<dl className="record-details">
						<dt>Email address</dt>
						<dd>{member.email}</dd>
						<dt>Role</dt>
						<dd>{labels[member.role]}</dd>
						<dt>Member ID</dt>
						<dd>
							<code>{member.id}</code>
						</dd>
					</dl>
				</dialog>
			)}
		</>
	);
}
