import { useEffect, useState } from "react";
export function Playback({ script }: { script: string }) {
	const [playing, setPlaying] = useState(false);
	const [notice, setNotice] = useState("");
	useEffect(() => {
		if (!playing) return;
		const synth = window.speechSynthesis;
		const voice = synth
			?.getVoices()
			.find((v) => v.localService && v.lang.startsWith("en"));
		if (!voice) {
			setNotice("No local English voice available. Use the script above.");
			setPlaying(false);
			return;
		}
		const utterance = new SpeechSynthesisUtterance(script);
		utterance.voice = voice;
		utterance.onend = () => setPlaying(false);
		utterance.onerror = () => {
			setNotice("Playback unavailable.");
			setPlaying(false);
		};
		synth.speak(utterance);
		return () => {
			utterance.onend = null;
			utterance.onerror = null;
			synth.cancel();
		};
	}, [playing, script]);
	return (
		<div className="record-actions">
			<button
				type="button"
				onClick={() => {
					setNotice("");
					setPlaying(!playing);
				}}
			>
				{playing ? "Stop playback" : "Play agent response"}
			</button>
			<span role="status">{notice}</span>
		</div>
	);
}
