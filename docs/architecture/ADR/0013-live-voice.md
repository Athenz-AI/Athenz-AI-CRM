# Live voice on the host machine

Use short English turns over the existing admitted WebRTC call. The host must obtain spoken permission and confirm it in the CRM. A guest refusal overrides host confirmation. Only the remote track feeds the AudioWorklet. Speech interrupts playback locally. After roughly 400 ms of quiet or 14.8 seconds of input the browser sends 16 kHz signed PCM with a limited recent exchange to the authenticated CRM.

The CRM accepts one concurrent turn. It checks the approved voice run, record eligibility and access, runs local Whisper, checks stop requests before consulting Qwen and rechecks eligibility before synthesizing a reply. Audio and captions are transient. The application does not save the conversation. No tools are available to the conversational model. Its instructions are guidance and generated statements require host oversight.

A busy or failed worker hands the call back to the host. Browser cancellation stops playback and discards late results. Server inference already underway may still complete. PeerJS signaling and STUN require connectivity. No telephone provider or external inference endpoint is required.

For solo rehearsal, a user explicitly starts a microphone test on an approved voice run. The same recognizer, authorization and reply path run with local mic input and speaker output. This branch creates no peer or invite. Release the mic on stop, handoff, error, disconnect, unmount or the ten-minute limit.

For a private phone test the approved CRM host creates a one-time QR invitation locally. The existing HTTPS guest page supplies both microphone and playback. The host must confirm their own phone and explicitly start AI on admission. No desktop microphone or new public CRM endpoint is involved. Keep the authenticated host tab open.
Serialize speech turns in the browser. Interrupt playback, suppress superseded replies and preserve handoff requests. Bound pending audio to three turns and back off on HTTP 429.
