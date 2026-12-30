import { ApiError, api } from "./api";

function encode(data: ArrayBuffer) {
	const bytes = new Uint8Array(data);
	let text = "";
	for (let i = 0; i < bytes.length; i += 8192)
		text += String.fromCharCode(...bytes.subarray(i, i + 8192));
	return btoa(text);
}

export function listen(
	stream: MediaStream,
	audio: AudioContext,
	mix: MediaStreamAudioDestinationNode | undefined,
	workspace: string,
	record: string,
	run: string,
	csrf: string,
	notice: (message: string) => void,
	caption: (text: string) => void,
	stop: (reason: string, optOut?: boolean) => void,
	phone = false,
	meter?: (power: number) => void,
) {
	const input = audio;
	let source: MediaStreamAudioSourceNode | undefined;
	let closed = false;
	const controller = new AbortController();
	let generation = 0;
	let pending = 0;
	let queue = Promise.resolve();
	let playing: AudioBufferSourceNode | undefined;
	const exchanges: string[] = [];
	let echoTimer: number | undefined;
	let node: AudioWorkletNode | undefined;
	function interrupt() {
		generation++;
		if (playing) {
			playing.onended = null;
			playing.stop();
			playing = undefined;
		}
	}
	async function turn(data: ArrayBuffer, id: number, queuedAt: number) {
		if (closed || id !== generation) return;
		const signal = controller.signal;
		const startedAt = performance.now();
		if (id === generation) notice("Thinking…");
		try {
			const body = {
				pcm: encode(data),
				context: exchanges.join("\n"),
				consent: true,
			};
			let result: Awaited<ReturnType<typeof api.converse>>;
			for (let attempt = 0; ; attempt++) {
				if (closed) return;
				try {
					result = await api.converse(
						workspace,
						record,
						run,
						body,
						csrf,
						signal,
					);
					break;
				} catch (error) {
					if (!(error instanceof ApiError) || error.status !== 429) throw error;
					if (attempt >= 2) {
						if (!closed && generation === id)
							notice("Still connected. Please repeat your question.");
						return;
					}
					if (!closed && generation === id)
						notice("Assistant busy · retrying…");
					await new Promise((resolve) =>
						setTimeout(resolve, 300 * (attempt + 1)),
					);
				}
			}
			if (closed || (id !== generation && !result.handoff)) return;
			if (!result.heard) {
				notice("I couldn’t make that out · please try again");
				return;
			}
			caption(
				`${mix && !phone ? "Guest" : "You"} · ${result.heard}\nAssistant · ${result.reply}`,
			);
			if (result.handoff) {
				stop(
					!mix || phone
						? "Microphone test ended."
						: result.optOut
							? "Assistant stopped. Your guest may have opted out. Save it below."
							: "Assistant paused. Take over the conversation and note any opt-out.",
					result.optOut,
				);
				return;
			}
			exchanges.push(
				`Guest: ${result.heard.slice(0, 180)}\nAssistant: ${result.reply.slice(0, 140)}`,
			);
			if (exchanges.length > 3) exchanges.shift();
			const receivedAt = performance.now();
			const buffer = await audio.decodeAudioData(
				Uint8Array.from(atob(result.wav), (c) => c.charCodeAt(0)).buffer,
			);
			if (closed || id !== generation) return;
			playing = audio.createBufferSource();
			playing.buffer = buffer;
			if (mix) playing.connect(mix);
			if (phone) node?.port.postMessage("pause");
			if (!phone) playing.connect(audio.destination);
			playing.onended = () => {
				playing = undefined;
				if (phone) {
					echoTimer = window.setTimeout(() => {
						if (closed) return;
						node?.port.postMessage("resume");
						notice("Listening…");
					}, 250);
				} else notice("Listening…");
			};
			playing.start();
			console.info("Voice reply timing", {
				queueMs: Math.round(startedAt - queuedAt),
				requestMs: Math.round(receivedAt - startedAt),
				decodeMs: Math.round(performance.now() - receivedAt),
			});
			notice(
				!mix || phone
					? phone
						? "Speaking · mic resumes after reply"
						: "Speaking · interrupt anytime"
					: "Speaking · the guest can interrupt",
			);
		} catch {
			if (!closed && !signal.aborted)
				stop(
					!mix || phone
						? "Assistant unavailable. Start a new test to retry."
						: "Assistant unavailable. Continue the call with your guest.",
				);
		}
	}
	async function attach() {
		await input.resume();
		await input.audioWorklet.addModule("/assets/voice-input.js");
		if (closed) return;
		node = new AudioWorkletNode(input, "voice-input");
		node.port.onmessage = (e) => {
			if (closed) return;
			if (typeof e.data?.power === "number") {
				meter?.(e.data.power);
			} else if (e.data === "start") {
				interrupt();
				notice(mix && !phone ? "Listening to guest…" : "Hearing you…");
			} else {
				if (pending >= 3) {
					notice("Still connected · please repeat after a pause");
					return;
				}
				const id = generation;
				const queuedAt = performance.now();
				pending++;
				queue = queue
					.then(() => turn(e.data, id, queuedAt))
					.finally(() => {
						pending--;
					});
			}
		};
		source = input.createMediaStreamSource(stream);
		source.connect(node);
		node.connect(input.destination);
		notice("Listening…");
	}
	void attach().catch(() => {
		if (!closed) stop("Live speech needs a browser with AudioWorklet support.");
	});
	return () => {
		closed = true;
		clearTimeout(echoTimer);
		controller.abort();
		interrupt();
		node?.port.close();
		node?.disconnect();
		source?.disconnect();
	};
}
