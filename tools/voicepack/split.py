# Cut one generated take (phrases separated by blank lines) into one clip per phrase, using its word timings.
# usage: python -I split.py <group> <take.mp3> <out_dir> <word_timings.json>   (24 kHz mono mp3; appends "<code text>\t<file>" lines to out_dir/index.tsv)
import sys, os
import av, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from phrases import GROUPS

group, src, out = sys.argv[1], sys.argv[2], sys.argv[3]
items = GROUPS[group]
RATE = 24000

c = av.open(src)
r = av.AudioResampler(format="s16", layout="mono", rate=RATE)
pcm = np.concatenate([fr.to_ndarray().ravel() for f in c.decode(audio=0) for fr in r.resample(f)]).astype(np.float32)
c.close()

# Phrase edges from the word timings ElevenLabs returns (the take has almost no silence between phrases).
import json
words = json.load(open(sys.argv[4], encoding="utf-8"))
counts = [len(say.split()) for _, say in items]
print(group, "phrases", len(items), "words", sum(counts), "timed", len(words))
if sum(counts) != len(words):
    sys.exit("word count mismatch")
spans, k = [], 0
for n in counts:
    spans.append((words[k][0], words[k + n - 1][1])); k += n
# Cut in the middle of the real silence between two phrases, found in the audio: the word timings are a little off,
# and cutting by them left the next phrase's first sound ("اوء", "ك") at the end of a clip (owner 2026-12-02).
W = RATE // 200  # 5 ms frames
energy = np.array([np.sqrt(np.mean(pcm[i:i + W] ** 2)) for i in range(0, len(pcm) - W, W)])
SILENT = np.percentile(energy, 99) * 0.015

def silence_mid(t0, t1):
    """Centre (s) of the longest silent run between t0 and t1."""
    f0, f1 = max(0, int(t0 * 200)), min(len(energy), int(t1 * 200))
    best, run_start, best_mid = 0, None, (t0 + t1) / 2
    for f in range(f0, f1 + 1):
        quiet = f < f1 and energy[f] < SILENT
        if quiet and run_start is None: run_start = f
        if not quiet and run_start is not None:
            if f - run_start > best: best, best_mid = f - run_start, (run_start + f) / 2 / 200
            run_start = None
    if best * 5 < 40: sys.exit(f"no silence between {t0:.2f} and {t1:.2f}")
    return best_mid

mids = [silence_mid(spans[i][1] - 0.3, spans[i + 1][0] + 0.3) for i in range(len(spans) - 1)]
cuts = [(0.0 if i == 0 else mids[i - 1], len(pcm) / RATE if i == len(spans) - 1 else mids[i]) for i in range(len(spans))]

def trim(clip):
    # The silence off both ends (the app adds its own even pause): 20 ms before the voice, the whole ring-out after it.
    e = np.array([np.sqrt(np.mean(clip[i:i + W] ** 2)) for i in range(0, len(clip) - W + 1, W)])
    on = np.where(e > SILENT)[0]
    return clip[max(0, (on[0] - 4) * W):min(len(clip), (on[-1] + 9) * W)]

os.makedirs(out, exist_ok=True)
with open(os.path.join(out, "index.tsv"), "a", encoding="utf-8") as idx:
    for n, ((a, b), (code, _)) in enumerate(zip(cuts, items)):
        clip = trim(pcm[int(a * RATE):int(b * RATE)].copy())
        fin, fout = min(len(clip), RATE // 200), min(len(clip), RATE * 3 // 100)  # 5 ms in, 30 ms out: no click, a soft end
        clip[:fin] *= np.linspace(0, 1, fin); clip[-fout:] *= np.linspace(1, 0, fout) ** 2
        name = f"{group}_{n:02d}.mp3"  # the app decodes and joins the pieces itself (WAV made the APK too big to send)
        o = av.open(os.path.join(out, name), "w")
        st = o.add_stream("libmp3lame", rate=RATE)
        st.layout = "mono"; st.bit_rate = 64000
        frame = av.AudioFrame.from_ndarray(np.clip(clip, -32768, 32767).astype(np.int16).reshape(1, -1), format="s16", layout="mono")
        frame.sample_rate = RATE
        for p in st.encode(frame): o.mux(p)
        for p in st.encode(None): o.mux(p)
        o.close()
        idx.write(f"{code}\t{name}\n")
