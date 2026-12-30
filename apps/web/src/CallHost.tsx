import type { DataConnection, MediaConnection, Peer } from "peerjs";
import { QRCodeSVG } from "qrcode.react";
import { useCallback, useEffect, useRef, useState } from "react";
import { api } from "./api";
import { useScope } from "./Fields";
import { listen } from "./liveSpeech";
import { OptOutForm } from "./Outreach";

export function CallHost({ record, run }: { record: string; run: string }) {
	const { session, workspace } = useScope();
	const [micLevel, setMicLevel] = useState(0);
	const [phone, setPhone] = useState(false);
	const [invite, link] = useState("");
	const [status, notice] = useState("");
	const [phase, set] = useState<
		"idle" | "starting" | "waiting" | "ringing" | "connecting" | "live" | "solo"
	>("idle");
	const [muted, mute] = useState(false);
	const [consent, confirm] = useState(false);
	const [blocked, block] = useState(false);
	const [asked, ask] = useState<"heard" | "ended">();
	const [live, toggle] = useState(false);
	const [last, caption] = useState("");
	const [speaking, speak] = useState(false);
	const speaker = useRef<HTMLAudioElement>(null);
	const active = useRef<{
		peer?: Peer;
		control?: DataConnection;
		stop?: () => void;
		call?: MediaConnection;
		mic?: MediaStream;
		audio?: AudioContext;
		mix?: MediaStreamAudioDestinationNode;
		source?: AudioBufferSourceNode;
		request?: symbol;
		timer?: number;
		guest?: boolean;
	}>({});
	const cleanup = useCallback(() => {
		const room = active.current;
		active.current = {};
		room.stop?.();
		clearTimeout(room.timer);
		room.mic?.getTracks().forEach((t) => {
			t.stop();
		});
		room.mix?.stream.getTracks().forEach((t) => {
			t.stop();
		});
		room.call?.close();
		room.peer?.destroy();
		void room.audio?.close();
		if (speaker.current) {
			speaker.current.srcObject = null;
			speaker.current.muted = false;
		}
	}, []);
	useEffect(() => {
		window.addEventListener("pagehide", cleanup);
		return () => {
			window.removeEventListener("pagehide", cleanup);
			cleanup();
		};
	}, [cleanup]);
	function pause(reason: string, revoked = false) {
		const room = active.current;
		room.stop?.();
		room.stop = undefined;
		if (room.control?.open) room.control.send("stopped");
		toggle(false);
		caption("");
		confirm(false);
		block(revoked);
		notice(reason);
	}
	function enable() {
		const r = active.current;
		const stream = speaker.current?.srcObject;
		if (
			!consent ||
			blocked ||
			!r.audio ||
			!r.mix ||
			!(stream instanceof MediaStream)
		)
			return;
		try {
			r.stop = listen(
				stream,
				r.audio,
				r.mix,
				workspace.id,
				record,
				run,
				session.csrf,
				notice,
				caption,
				(reason, optOut) => {
					pause(reason, true);
					if (optOut) ask("heard");
				},
			);
			toggle(true);
			if (r.control?.open) r.control.send("started");
		} catch {
			pause("Use a browser with live audio support.");
		}
	}
	function end(reason: string) {
		// A guest call always closes with the chance to save an opt-out.
		if (active.current.guest) ask((current) => current ?? "ended");
		setPhone(false);
		setMicLevel(0);
		confirm(false);
		block(false);
		toggle(false);
		caption("");
		cleanup();
		notice(reason);
		set("idle");
		link("");
		mute(false);
		speak(false);
	}
	async function start(solo = false, mobile = false) {
		setPhone(mobile);
		ask(undefined);
		cleanup();
		const room = active.current;
		set("starting");
		notice(mobile ? "Creating private phone link…" : "Preparing microphone…");
		const token = crypto.randomUUID();
		const stop = (reason: string) => {
			if (active.current === room) end(reason);
		};
		try {
			const audio = new AudioContext();
			room.audio = audio;
			await audio.resume();
			room.mix = audio.createMediaStreamDestination();
			if (!mobile) {
				const mic = await navigator.mediaDevices.getUserMedia({
					audio: true,
					video: false,
				});
				if (active.current !== room) {
					mic.getTracks().forEach((t) => {
						t.stop();
					});
					return;
				}
				room.mic = mic;
				if (solo) {
					set("solo");
					const finish = (reason: string) => {
						if (active.current === room) end(reason);
					};
					const track = mic.getAudioTracks()[0];
					if (!track) throw Error("Missing audio track");
					track.onended = () => finish("Microphone disconnected.");
					room.timer = window.setTimeout(
						() => finish("Test ended after 10 minutes."),
						600000,
					);
					room.stop = listen(
						mic,
						audio,
						undefined,
						workspace.id,
						record,
						run,
						session.csrf,
						notice,
						caption,
						finish,
					);
					return;
				}
				audio.createMediaStreamSource(mic).connect(room.mix);
			}
			const { Peer } = await import("peerjs");
			if (active.current !== room) return;
			const peer = new Peer(crypto.randomUUID(), {
				config: { iceServers: [{ urls: "stun:stun.l.google.com:19302" }] },
			});
			room.peer = peer;
			room.timer = window.setTimeout(() => stop("Invite expired."), 600000);
			peer.on("error", () =>
				stop("Connection unavailable. Check your network."),
			);
			peer.on("open", (id) => {
				if (active.current !== room) return;
				link(
					`https://athenz-studio-calls.ps-tech-solu-0127.chatgpt.site/#${id}.${token}`,
				);
				notice(
					mobile
						? "Scan with your phone within 10 minutes."
						: "Waiting for a guest. This link expires in 10 minutes.",
				);
				set("waiting");
			});
			peer.on("connection", (control) => {
				if (
					active.current !== room ||
					room.control ||
					control.metadata?.token !== token
				) {
					control.close();
					return;
				}
				room.control = control;
				control.on("data", (message) => {
					if (message === "stop" && active.current === room) {
						if (mobile) stop("Phone test stopped.");
						else pause("Your guest stopped AI assistance.", true);
					}
				});
				control.on("close", () => {
					if (active.current === room) {
						if (mobile) stop("Phone disconnected.");
						else pause("Guest control disconnected.", true);
					}
				});
			});
			peer.on("call", (call) => {
				if (
					active.current !== room ||
					room.call ||
					call.metadata?.token !== token
				) {
					call.close();
					return;
				}
				room.call = call;
				if (mobile && call.metadata?.consent === false) {
					stop("AI assistance declined on phone.");
					return;
				}
				if (call.metadata?.consent === false) block(true);
				link("");
				notice(
					mobile
						? "Only accept your own phone. Admission starts AI transcription and spoken replies."
						: "Someone requested to join. Admit only your expected guest.",
				);
				set("ringing");
				clearTimeout(room.timer);
				room.timer = window.setTimeout(
					() => stop("Request timed out."),
					120000,
				);
				call.on("close", () => stop("Call ended."));
				call.on("error", () => stop("Audio connection failed."));
				call.on("stream", (stream) => {
					if (
						active.current !== room ||
						!speaker.current ||
						speaker.current.srcObject
					)
						return;
					if (mobile && room.stop) return;
					clearTimeout(room.timer);
					if (mobile) {
						if (room.stop || !room.mix) return;
						// Keep WebRTC playout active for the worklet without desktop echo.
						speaker.current.muted = true;
						speaker.current.srcObject = stream;
						void speaker.current
							.play()
							.catch(() => stop("Phone audio could not start."));
						set("solo");
						room.timer = window.setTimeout(
							() => stop("Phone test ended after 10 minutes."),
							600000,
						);
						try {
							room.stop = listen(
								stream,
								audio,
								room.mix,
								workspace.id,
								record,
								run,
								session.csrf,
								notice,
								caption,
								stop,
								true,
								setMicLevel,
							);
							if (room.control?.open) room.control.send("started");
						} catch {
							stop("Could not start phone audio.");
						}
						return;
					}
					speaker.current.srcObject = stream;
					room.guest = true;
					set("live");
					notice("Connected · audio only");
					void speaker.current
						.play()
						.catch(() => notice("Press play to hear your guest."));
					call.peerConnection.addEventListener("connectionstatechange", () => {
						if (
							["failed", "closed", "disconnected"].includes(
								call.peerConnection.connectionState,
							)
						)
							stop("Guest disconnected.");
					});
				});
			});
		} catch {
			stop(
				"Could not start the call. Allow microphone access on HTTPS or localhost.",
			);
		}
	}
	async function play() {
		const room = active.current;
		if (!room.audio || !room.mix) return;
		const request = Symbol();
		room.request = request;
		speak(true);
		try {
			const { wav } = await api.renderVoice(
				workspace.id,
				record,
				run,
				session.csrf,
			);
			if (active.current !== room || room.request !== request) return;
			const source = room.audio.createBufferSource();
			source.buffer = await room.audio.decodeAudioData(
				Uint8Array.from(atob(wav), (c) => c.charCodeAt(0)).buffer,
			);
			if (active.current !== room || room.request !== request) return;
			room.source = source;
			source.connect(room.mix);
			source.connect(room.audio.destination);
			source.onended = () => {
				if (active.current === room && room.request === request) {
					room.source = undefined;
					speak(false);
				}
			};
			source.start();
		} catch {
			if (active.current === room && room.request === request) {
				notice("Could not play this script.");
				speak(false);
			}
		}
	}
	return (
		<section className="run-history" aria-label="Browser call">
			<h4>
				{phone
					? "Phone microphone test"
					: phase === "solo"
						? "Microphone test"
						: "Browser call"}
			</h4>
			{phase === "solo" ? (
				<p className="agent-body">
					{last || "Ask a question in English, then pause for a reply."}
				</p>
			) : phone ? (
				<p>
					On your phone, tap Request to join and allow the mic. Then admit your
					phone here. Keep this tab open. Only your phone sends and plays audio.
				</p>
			) : phase === "idle" ? (
				<p>
					Guest calls may reveal your network address. Test the agent with your
					mic. Speech is transcribed locally. No guest joins or receives a link.
					Use headphones.
				</p>
			) : (
				<p className="studio-note">
					Share the private link with one guest. Audio connects directly when
					you admit them. Your network address may be visible to the guest.
					Headphones recommended.
				</p>
			)}
			{phone && invite && (
				<QRCodeSVG
					title="Scan to join your private phone test"
					value={invite}
					size={232}
					marginSize={4}
					style={{ maxWidth: "100%", height: "auto" }}
				/>
			)}
			<p role="status">{status}</p>
			{phone && phase === "solo" && !status.startsWith("Speaking") && (
				<label>
					Phone microphone signal
					<meter
						min={0}
						max={1}
						value={Math.min(1, Math.sqrt(micLevel) * 12)}
					/>
				</label>
			)}
			{invite && (
				<label>
					Private call link
					<input readOnly value={invite} onFocus={(e) => e.target.select()} />
				</label>
			)}
			<audio ref={speaker} autoPlay controls hidden={phase !== "live"}>
				<track kind="captions" />
			</audio>
			{phase === "live" && (
				<section className="live-speech">
					<h4>Live English assistant</h4>
					{live ? (
						<>
							<p className="agent-body">{last}</p>
							<button
								type="button"
								onClick={() =>
									pause("Assistant stopped. The call is still live.")
								}
							>
								Stop assistant
							</button>
						</>
					) : blocked ? (
						<p>AI listening is off for the remainder of this call.</p>
					) : (
						<>
							<p>
								Tell your guest the AI will transcribe and respond on this
								computer. The conversation is not saved. Ask for permission
								before starting. They can say “stop” to return to you.
							</p>
							<label className="record-checkbox">
								<input
									type="checkbox"
									checked={consent}
									onChange={(e) => confirm(e.target.checked)}
								/>{" "}
								My guest agreed to live AI transcription and replies.
							</label>
							<button
								type="button"
								className="primary"
								disabled={!consent || speaking}
								onClick={enable}
							>
								Start live assistant
							</button>
						</>
					)}
				</section>
			)}
			{asked && (
				<section aria-label="Guest opt-out">
					<p role="alert">
						{asked === "heard"
							? "Your guest may have asked not to be contacted. Confirm and save the opt-out."
							: "Did your guest ask not to be contacted again?"}
					</p>
					<OptOutForm
						kind="leads"
						record={record}
						channel="LIVE_CALL"
						onSaved={(message) => {
							ask(undefined);
							notice(message);
						}}
						onCancel={() => ask(undefined)}
					/>
				</section>
			)}
			<div className="record-actions">
				{phase === "idle" ? (
					<>
						<button
							type="button"
							className="primary"
							onClick={() => start(true)}
						>
							Start microphone test
						</button>
						<button type="button" onClick={() => start(false, true)}>
							Test with my phone
						</button>
						<button type="button" onClick={() => start(false)}>
							Create call link
						</button>
					</>
				) : (
					<>
						{invite && (
							<button
								type="button"
								onClick={() =>
									navigator.clipboard
										.writeText(invite)
										.then(() => notice("Link copied. Waiting for guest."))
										.catch(() => notice("Select and copy the link above."))
								}
							>
								Copy call link
							</button>
						)}
						{phase === "ringing" && (
							<button
								type="button"
								onClick={() => {
									const r = active.current;
									if (!r.call || !r.mix) return;
									set("connecting");
									notice("Connecting…");
									r.call.answer(r.mix.stream);
								}}
							>
								{phone ? "Admit my phone and start AI" : "Admit guest"}
							</button>
						)}
						{phase === "live" && (
							<>
								<button
									type="button"
									onClick={() => {
										for (const t of active.current.mic?.getTracks() ?? [])
											t.enabled = muted;
										mute(!muted);
									}}
								>
									{muted ? "Unmute" : "Mute"}
								</button>
								<button
									disabled={live}
									type="button"
									onClick={() => {
										if (!speaking) return play();
										const r = active.current;
										r.request = undefined;
										r.source?.stop();
										r.source = undefined;
										speak(false);
									}}
								>
									{speaking ? "Stop script" : "Play approved script to guest"}
								</button>
							</>
						)}
						<button type="button" onClick={() => end("Call ended.")}>
							{phase === "solo"
								? "End test"
								: phase === "ringing"
									? "Decline"
									: "End call"}
						</button>
					</>
				)}
			</div>
		</section>
	);
}
