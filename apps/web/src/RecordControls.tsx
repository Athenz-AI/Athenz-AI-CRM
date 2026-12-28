import { useMutation } from "@tanstack/react-query";
import { useState } from "react";
import { ApiError, type RecordFilters, recordPageSize } from "./api";

const defaultFilters: RecordFilters = { state: "ACTIVE", ownership: "ALL" };

export function useRecordPages() {
	const [filters, setFilters] = useState(defaultFilters);
	const [history, setHistory] = useState<string[]>([]);
	return {
		filters: { ...filters, after: history.at(-1) },
		setFilters(next: RecordFilters) {
			setHistory([]);
			setFilters(next);
		},
		reset() {
			setHistory([]);
			setFilters(defaultFilters);
		},
		previous: history.length
			? () => setHistory(history.slice(0, -1))
			: undefined,
		next: (id: string) => setHistory([...history, id]),
	};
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
		</div>
	);
}

export function RecordPager({
	pages,
	rows,
	noun,
}: {
	pages: ReturnType<typeof useRecordPages>;
	rows?: { id: string }[];
	noun: string;
}) {
	const next = rows?.length === recordPageSize ? rows.at(-1)?.id : undefined;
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
				Archive {noun}
			</button>
			<RecordError error={mutation.error} />
		</div>
	);
}
