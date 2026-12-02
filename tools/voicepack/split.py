# Cut one generated take (phrases separated by blank lines) into one mp3 per phrase, using its word timings.
# usage: python -I split.py <group> <take.mp3> <out_dir> <word_timings.json>   (appends "<code text>\t<file>" lines to out_dir/index.tsv)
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
# cut halfway into each gap, so nothing of the neighbour is heard
cuts = [(max(0.0, a - 0.05) if i == 0 else (spans[i - 1][1] + a) / 2, b + 0.12 if i == len(spans) - 1 else (b + spans[i + 1][0]) / 2) for i, (a, b) in enumerate(spans)]
os.makedirs(out, exist_ok=True)
with open(os.path.join(out, "index.tsv"), "a", encoding="utf-8") as idx:
    for n, ((a, b), (code, _)) in enumerate(zip(cuts, items)):
        clip = pcm[int(a * RATE):int(b * RATE)].copy()
        fade = min(len(clip), RATE // 100)  # 10 ms fades: no click at the cut
        clip[:fade] *= np.linspace(0, 1, fade); clip[-fade:] *= np.linspace(1, 0, fade)
        clip = clip.astype(np.int16)
        name = f"{group}_{n:02d}.mp3"
        o = av.open(os.path.join(out, name), "w")
        st = o.add_stream("libmp3lame", rate=RATE)
        st.layout = "mono"; st.bit_rate = 48000
        frame = av.AudioFrame.from_ndarray(clip.reshape(1, -1), format="s16", layout="mono")
        frame.sample_rate = RATE
        for p in st.encode(frame): o.mux(p)
        for p in st.encode(None): o.mux(p)
        o.close()
        idx.write(f"{code}\t{name}\n")
