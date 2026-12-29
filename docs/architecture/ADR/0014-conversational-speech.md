# Conversational speech

The local phone and microphone tests share the approved voice renderer. Use the English LJSpeech medium Piper voice in a dedicated subprocess, with a small pause between sentences. Keep it loaded across turns. Retain Flite for systems missing the neural runtime. The existing authenticated conversation interface still exchanges whole turns. No new external speech service or streaming connection is required.

Use Qwen 2.5 1.5B for live replies with a short spoken prompt, keeping 7B for other agent work and as a fallback if Ollama lacks the smaller model. The smaller model can miss nuance. Only exact greetings, sound checks, service introductions and thanks use fixed short replies after stop checks. A 400 ms endpoint trades off quicker responses against splitting longer pauses. Local startup warms the models using synthetic content. Users can still interrupt playback.

The setup script installs Piper and pulls its separate model locally. Review the runtime and model terms before redistributing them. Model files, dependencies and generated audio are excluded from source control.
