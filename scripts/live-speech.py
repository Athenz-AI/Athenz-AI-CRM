"""One offline English recognizer, framed PCM from the authenticated CRM process."""
import json
import struct
import sys
import numpy as np
from faster_whisper import WhisperModel

model = WhisperModel(".local/whisper-en", device="cpu", compute_type="int8",
                     cpu_threads=4, local_files_only=True)
while header := sys.stdin.buffer.read(4):
    size, = struct.unpack(">I", header)
    if not 6400 <= size <= 480000 or size % 2:
        break
    samples = np.frombuffer(sys.stdin.buffer.read(size), dtype="<i2").astype(np.float32) / 32768
    peak = float(np.quantile(np.abs(samples), .99))
    if .001 < peak < .30:
        samples = np.clip(samples * min(12, .30 / peak), -1, 1)
    segments, _ = model.transcribe(samples, language="en", beam_size=1, temperature=0,
                                   condition_on_previous_text=False, without_timestamps=True)
    text = " ".join(s.text.strip() for s in segments if s.no_speech_prob < .72 and s.avg_logprob > -1.2)
    print(json.dumps(text[:500]), flush=True)
