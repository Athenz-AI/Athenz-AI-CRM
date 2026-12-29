# Live English replies

For a local host running the existing Qwen and FFmpeg stack, run scripts/setup-speech.sh at the repository root with Python venv, pip and curl installed. It downloads the English Whisper base model and verifies four checksums. Launch the CRM from the repository root with local agents enabled. Only one live turn can run at a time.

AgentIT exercises unapproved runs, missing consent, invalid audio, access denial, empty recognition, stop requests, spoken answers, a currency-bearing reply and recognizer failure. Its speech and inference dependencies are simulated.

The separate two-browser test passed with the public guest page and the local Whisper, Qwen and Flite processes. Using the synthetic environment in apps/web, run CRM_LOCAL_AI_TEST=yes CRM_CALL_TEST=yes npx --no-install playwright test -g 'Email follow-ups'. It plays and stops a script, verifies the consent gate, injects a restaurant website question into the guest microphone, checks the caption, detects returning audio while the host is muted, interrupts with “Please stop talking”, checks handoff and ends the call. This tests audio transport with synthetic speech. Physical microphones, echo, accents, adverse networks and subjective response quality remain unverified.

Guest page version 1 remains public. The Sites connector returned “Sites project not found” on version save. The host must ask for permission aloud and confirm it in the CRM. The guest can leave the call or request a spoken stop. A host must monitor the call and stop assistance manually if needed.

The full make verify-milestone gate passed 215 tests (45 Java unit, 108 integration, 47 web unit and 15 browser). Line coverage was 92.43% and branch coverage was 75.59%.

Solo rehearsal passed the optional microphone start, no invitation, end and subsequent two-browser call checks with simulated devices. The repeated milestone gate passed with 92.48% line and 75.67% branch coverage.

Phone rehearsal uses the published HTTPS guest client. Run the optional call test above with CRM_PHONE_TEST=yes as well. An initial failure showed the remote track needed an active playback element for browser audio processing. With muted desktop playback attached, the two-context test passed in 27.6 seconds. The host rejected local microphone requests during phone mode, admitted the second browser, displayed the recognized website question and returned detectable audio. The spoken stop command ended the test. A physical phone, QR camera and network traversal outside this network remain untested.
Phone build passed make verify-milestone with 92.43% line and 75.59% branch coverage.
Phone retry regression passed in 51.4 seconds. Injected HTTP 429 on the first conversation POST, verified two attempts and returning audio, then confirmed spoken stop. Physical handset retest pending.

## Neural speech and timing

The installed Piper runtime and verified English LJSpeech medium model synthesized a 4.69 s WAV at 22,050 Hz in 86 ms after warmup. Local English recognition took 245 ms for synthetic restaurant audio. These are separate observations.

The same restaurant question, prompt, JSON output schema, seed 42, 2048 context and six CPU threads produced warm text generation times of 1.749, 1.612, 1.753 seconds (7B) and 0.494, 0.691, 0.454 seconds (1.5B), after discarding the first sample per model. Responses differed in wording and length. Model loading and competing processes can increase latency.

The optional phone test with CRM_NEURAL_TEST=yes checked the approved script WAV sample rate, forced a busy response, observed a successful retry, verified the transcript, detected reply audio and tested spoken stop. Playwright measured 985 ms from forwarding the successful retry to detecting audio in the guest browser. This excludes the initial forced error, retry wait and 400 ms silence detection. It does not measure physical handset latency or listener preference.
Final make verify-milestone passed with 91.44% line and 75.14% branch coverage including malformed input tests.

Phone speaker mode now pauses speech detection during playback and for 250 ms afterward. That prevents speaker echo from interrupting the reply. The test received audio and sent a spoken stop after the mic resumed. Forwarded request to guest audio took 1,099 ms (228 ms recognition, 616 ms model, 94 ms synthesis). The test used browser contexts and synthetic input. Physical speaker audibility requires a handset retest. Live inference has a 2.4 s request deadline and returns a short spoken fallback on timeout.

The quiet-input regression sends the synthetic question at 9% amplitude through the published WebRTC guest page. It verifies the transcript names both the website and restaurant. The guest analyser sampled every 20 ms. The successful request reached audible output after 1,094 ms and the longest quiet gap between active samples was 100 ms. This test substitutes a synthetic stream for the handset microphone and measures browser audio rather than physical playback. The original handset spike could not be correlated to an individual request from the prior status sampling. New host console timings report queue, request and decode durations without logging speech. Busy retries have a 900 ms total backoff and superseded queued turns are skipped.

The live prompt now uses the confirmed Studio service areas and short discovery guidance. The browser sends up to three previous exchanges, with each speaker's text bounded, and the latest caller message is placed last and labeled explicitly. A four-turn local smoke test moved from a restaurant website to online booking, dinner capacity and a separate CRM question. Model responses took 0.92–1.25 seconds in that run. One reply phrased thirty seats awkwardly and the samples did not verify handset naturalness. No pricing, team roster, portfolio or other unverified company details were added.
