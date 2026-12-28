import { useLayoutEffect, useRef } from "react";

// Keep keyed rows mounted and move them from their old positions after a local filter or sort.
export function useRowMotion(query: string, order = "") {
	const list = useRef<HTMLUListElement>(null);
	const previous = useRef<{
		query: string;
		order: string;
		positions: Map<HTMLElement, number>;
	} | null>(null);
	useLayoutEffect(() => {
		const root = list.current;
		if (
			!root ||
			!window.matchMedia?.("(prefers-reduced-motion: no-preference)").matches
		) {
			previous.current = null;
			return;
		}
		const before = previous.current;
		const positions = new Map<HTMLElement, number>();
		for (const row of root.children) {
			if (row instanceof HTMLElement)
				positions.set(row, row.offsetTop - root.offsetTop);
		}
		previous.current = { query, order, positions };
		if (!before || (before.query === query && before.order === order)) return;
		for (const [row, top] of positions) {
			const from = before.positions.get(row);
			if (from === undefined || from === top) continue;
			const distance = Math.max(-110, Math.min(110, from - top));
			row.animate([{ translate: `0 ${distance}px` }, { translate: "0 0" }], {
				duration: 300,
				easing: "cubic-bezier(.2,.8,.25,1)",
			});
		}
	});
	return list;
}
