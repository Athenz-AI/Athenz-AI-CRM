import { useEffect, useRef, useSyncExternalStore } from "react";

const motion = window.matchMedia(
	"(prefers-reduced-motion: no-preference) and (not (prefers-reduced-transparency: reduce))",
);
function subscribe(onChange: () => void) {
	motion.addEventListener("change", onChange);
	return () => motion.removeEventListener("change", onChange);
}

// Sample two travelling swells. The second harmonic overtakes the first,
// changing the shape of the crest. Every frame has matching SVG commands.
function contour(level: number, phase: number, time: number) {
	let path = "M -50 310";
	for (let x = -50; x <= 1050; x += 10) {
		const u = x / 1000;
		const y =
			level -
			90 * u ** 4 +
			34 * Math.sin(u * 7 - time + phase) +
			13 * Math.sin(u * 12 - 2 * time + phase * 1.5);
		path += ` L${x} ${y.toFixed(2)}`;
	}
	return `${path} V310 Z`;
}

const layers = [
	{ level: 148, phase: 0, seconds: 30, color: "#4089ff" },
	{ level: 191, phase: 2, seconds: 23, color: "#265ef2" },
	{ level: 226, phase: 4, seconds: 18, color: "#37caff" },
];

export function Waves() {
	const animate = useSyncExternalStore(subscribe, () => motion.matches);
	const svg = useRef<SVGSVGElement>(null);
	useEffect(() => {
		const paths = svg.current?.querySelectorAll("path");
		if (!paths) return;
		const draw = (elapsed: number) => {
			layers.forEach(({ level, phase, seconds }, i) => {
				paths[i]?.setAttribute(
					"d",
					contour(level, phase, (elapsed * 2 * Math.PI) / (seconds * 1000)),
				);
			});
		};
		if (!animate) {
			draw(0);
			return;
		}
		const start = performance.now();
		let last = start;
		let frame: number;
		function tick(now: number) {
			if (now - last >= 32) {
				draw(now - start);
				last = now;
			}
			frame = requestAnimationFrame(tick);
		}
		frame = requestAnimationFrame(tick);
		return () => cancelAnimationFrame(frame);
	}, [animate]);
	return (
		<svg
			ref={svg}
			aria-hidden="true"
			className="waves"
			viewBox="0 0 1000 300"
			preserveAspectRatio="none"
		>
			{layers.map(({ color, level, phase }, i) => (
				<g key={color}>
					<linearGradient id={`swell-${i}`} x1="0" x2="0" y1="0" y2="1">
						<stop stopColor="#e0faff" stopOpacity=".85" />
						<stop offset=".45" stopColor={color} stopOpacity=".6" />
						<stop offset="1" stopColor="#84caff" stopOpacity=".35" />
					</linearGradient>
					<path
						d={contour(level, phase, 0)}
						fill={`url(#swell-${i})`}
						stroke="#edfbff"
						strokeOpacity=".72"
						strokeWidth="1.4"
						vectorEffect="non-scaling-stroke"
					/>
				</g>
			))}
		</svg>
	);
}
