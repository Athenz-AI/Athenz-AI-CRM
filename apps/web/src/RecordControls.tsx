import { useMutation } from "@tanstack/react-query";
import { Archive, Inbox, Search, SearchX } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { ApiError, type Paged, type RecordFilters } from "./api";
import { useRowMotion } from "./useRowMotion";

const defaultFilters: RecordFilters = { state: "ACTIVE", ownership: "ALL" };

export function useRecordPages() {
	const [term, setTerm] = useState("");
	const [order, setOrder] = useState("");
	const listRef = useRowMotion(term, order);
	const [filters, setFilters] = useState(defaultFilters);
	const [history, setHistory] = useState<string[]>([]);
	return {
		listRef,
		term,
		setTerm,
		order,
		setOrder,
		visible<
			T extends {
				name: string;
				createdAt: string;
				email?: string;
				company?: string;
				phone?: string;
				domain?: string;
			},
		>(rows: T[] = []) {
			const query = term.trim().toLowerCase();
			const matches = rows.filter((r) =>
				[r.name, r.email, r.company, r.phone, r.domain].some((field) =>
					field?.toLowerCase().includes(query),
				),
			);
			if (order === "name")
				matches.sort((a, b) => a.name.localeCompare(b.name));
			if (order === "recent")
				matches.sort(
					(a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt),
				);
			return matches;
		},
		filters: { ...filters, after: history.at(-1) },
		setFilters(next: RecordFilters) {
			setHistory([]);
			setFilters(next);
		},
		reset() {
			setTerm("");
			setOrder("");
			setHistory([]);
			setFilters(defaultFilters);
		},
		previous: history.length
			? () => setHistory(history.slice(0, -1))
			: undefined,
		next: (id: string) => setHistory([...history, id]),
	};
}

export function RecordEmpty({
	kind,
	pages,
}: {
	kind: string;
	pages: ReturnType<typeof useRecordPages>;
}) {
	const filtered =
		pages.term.trim() !== "" ||
		pages.filters.state !== "ACTIVE" ||
		pages.filters.ownership !== "ALL";
	return (
		<div className="record-empty">
			{filtered ? <SearchX aria-hidden="true" /> : <Inbox aria-hidden="true" />}
			<p>
				{pages.term.trim()
					? "No matches on this page."
					: `No ${kind} on this page.`}
			</p>
			{filtered ? (
				<button className="secondary" type="button" onClick={pages.reset}>
					Clear filters
				</button>
			) : (
				<span>Use New {kind.slice(0, -1)} to add a record.</span>
			)}
		</div>
	);
}
export function RecordFilterControls({
	pages,
	canSeeUnassigned,
}: {
	pages: ReturnType<typeof useRecordPages>;
	canSeeUnassigned: boolean;
}) {
	return (
		<div className="record-filters">
			<label className="page-search">
				<Search aria-hidden="true" />
				<input
					type="search"
					aria-label="Search records on this page"
					placeholder="Search this page"
					value={pages.term}
					onChange={(event) => pages.setTerm(event.target.value)}
				/>
			</label>
			<label>
				Record state
				<select
					value={pages.filters.state}
					onChange={(event) => {
						const state = event.target.value as RecordFilters["state"];
						pages.setFilters({ ...pages.filters, state });
					}}
				>
					<option value="ACTIVE">Active</option>
					<option value="ARCHIVED">Archived</option>
					<option value="ALL">All states</option>
				</select>
			</label>
			{canSeeUnassigned && (
				<label>
					Ownership
					<select
						value={pages.filters.ownership}
						onChange={(event) => {
							const ownership = event.target
								.value as RecordFilters["ownership"];
							pages.setFilters({ ...pages.filters, ownership });
						}}
					>
						<option value="ALL">All visible records</option>
						<option value="UNASSIGNED">Unassigned only</option>
					</select>
				</label>
			)}
			<label>
				Sort this page
				<select
					value={pages.order}
					onChange={(e) => pages.setOrder(e.target.value)}
				>
					<option value="">Default order</option>
					<option value="name">Name A–Z</option>
					<option value="recent">Newest first</option>
				</select>
			</label>
		</div>
	);
}

export function RecordPager({
	pages,
	rows,
	noun,
}: {
	pages: ReturnType<typeof useRecordPages>;
	rows?: Paged<unknown>;
	noun: string;
}) {
	const next = rows?.next;
	return (
		<div className="pager">
			{pages.previous && (
				<button type="button" onClick={pages.previous}>
					Previous {noun}
				</button>
			)}
			{next && (
				<button type="button" onClick={() => pages.next(next)}>
					Next {noun}
				</button>
			)}
		</div>
	);
}

/** Moves the keyboard into a form that has just replaced the button that opened it. */
export function focusFirst(form: HTMLElement | null) {
	form
		?.querySelector<HTMLElement>("input:not([type=hidden]), select, textarea")
		?.focus();
}

/** Gives the keyboard back to the opening button when its form closes. */
export function useOpener(open: boolean) {
	const button = useRef<HTMLButtonElement>(null);
	const wasOpen = useRef(false);
	useEffect(() => {
		if (wasOpen.current && !open) button.current?.focus();
		wasOpen.current = open;
	}, [open]);
	return button;
}

export function RecordError({ error }: { error: Error | null }) {
	if (!error) return null;
	return (
		<p role="alert">
			{error instanceof ApiError
				? (error.detail?.message ?? error.message)
				: "The request could not be completed. Try again."}
		</p>
	);
}

export function ArchiveRecord({
	name,
	noun,
	archive,
	onArchived,
}: {
	name: string;
	noun: string;
	archive: () => Promise<unknown>;
	onArchived: () => Promise<void>;
}) {
	const mutation = useMutation({ mutationFn: archive, onSuccess: onArchived });
	return (
		<div>
			<button
				type="button"
				aria-label={`Archive ${noun} ${name}`}
				disabled={mutation.isPending}
				onClick={() => {
					if (window.confirm(`Archive ${name}?`)) mutation.mutate();
				}}
			>
				<Archive aria-hidden="true" /> Archive {noun}
			</button>
			<RecordError error={mutation.error} />
		</div>
	);
}
