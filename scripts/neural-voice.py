"""Offline Piper voice. Framed UTF-8 in, one JSON base64 WAV out per turn."""
import base64
import io
import json
import os
from pathlib import Path
import re
import struct
import sys
import wave

import onnxruntime as ort
from piper.config import PiperConfig, SynthesisConfig
from piper.voice import PiperVoice

path = ".local/piper/en_US-ljspeech-medium.onnx"
options = ort.SessionOptions()
options.intra_op_num_threads = 4
options.inter_op_num_threads = 1
config = PiperConfig.from_dict(json.loads(Path(path + ".json").read_text()))
voice = PiperVoice(config=config, session=ort.InferenceSession(
    path, sess_options=options, providers=["CPUExecutionProvider"]))
# Keep the phonemizer path short even in deep project checkouts.
os.chdir(voice.espeak_data_dir.parent)
voice.espeak_data_dir = Path("espeak-ng-data")
style = SynthesisConfig(length_scale=0.97, volume=0.98)


def speak(text):
    text = re.sub(r"\bCRM\b", "C R M", text, flags=re.I)
    text = re.sub(r"\bIoT\b", "I O T", text, flags=re.I)
    output = io.BytesIO()
    with wave.open(output, "wb") as wav:
        wav.setparams((1, 2, config.sample_rate, 0, "NONE", ""))
        for i, chunk in enumerate(voice.synthesize(text, style)):
            if i:
                wav.writeframesraw(bytes(2 * int(config.sample_rate * .13)))
            wav.writeframesraw(chunk.audio_int16_bytes)
            if output.tell() > 3200000:
                return ""
    return base64.b64encode(output.getvalue()).decode("ascii")


while header := sys.stdin.buffer.read(4):
    size, = struct.unpack(">I", header)
    if not 0 < size <= 12000:
        break
    phrase = sys.stdin.buffer.read(size).decode("utf-8")
    print(json.dumps(speak(phrase)), flush=True)
