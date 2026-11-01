"""Builds the Butler voice's pronunciation lists from misaki, Kokoro's own G2P data.

    python tools/kokoro/build_lexicon.py <misaki-*.whl> <feature/butler/src/main/assets/tts>

Writes lexicon_gb.tsv and lexicon_us.tsv: one "word<TAB>phonemes" per line, lower-case words,
gold entries over silver, heteronyms resolved to their DEFAULT reading, and only entries whose
every symbol is in the Kokoro vocabulary (read from PhonemeEncoder.kt). misaki is Apache-2.0
(github.com/hexgrad/misaki); see the LICENSE-misaki.txt written beside the lists.
"""
import json
import re
import sys
import zipfile

wheel, out = sys.argv[1], sys.argv[2]
encoder = open("feature/butler/src/main/kotlin/com/sassybutler/alarm/PhonemeEncoder.kt", encoding="utf-8").read()
vocab_block = encoder[encoder.index("val VOCAB"):encoder.index("val LEXICON_EN_US")]
vocab = set()
for m in re.finditer(r'"((?:\\u[0-9a-fA-F]{4}|\\.|[^"\\])+)" to \d+', vocab_block):
    # Kotlin writes most symbols as \uXXXX escapes; decode them to the real characters.
    vocab.add(re.sub(r"\\u([0-9a-fA-F]{4})", lambda e: chr(int(e.group(1), 16)), m.group(1))
              .replace('\\"', '"').replace("\\\\", "\\"))

z = zipfile.ZipFile(wheel)
z_license = z.read(next(n for n in z.namelist() if n.endswith("dist-info/LICENSE")))
open(f"{out}/LICENSE-misaki.txt", "wb").write(
    b"Pronunciation data in lexicon_gb.tsv and lexicon_us.tsv is derived from misaki\n"
    b"(https://github.com/hexgrad/misaki), Copyright hexgrad, licensed under Apache-2.0:\n\n" + z_license)

for dialect, name in (("gb", "lexicon_gb.tsv"), ("us", "lexicon_us.tsv")):
    merged = {}
    for tier in ("silver", "gold"):  # gold last, so it wins
        for word, value in json.loads(z.read(f"misaki/data/{dialect}_{tier}.json")).items():
            if isinstance(value, dict):
                value = value.get("DEFAULT") or next((v for v in value.values() if v), None)
            if not value or not re.fullmatch(r"[a-z']+", word.lower()):
                continue
            if all(ch in vocab for ch in value):
                key = word.lower()
                # The lower-case spelling's own entry beats a capitalised one (e.g. "polish").
                if key not in merged or word == key:
                    merged[key] = value
    with open(f"{out}/{name}", "w", encoding="utf-8", newline="\n") as f:
        for word in sorted(merged):
            f.write(f"{word}\t{merged[word]}\n")
    print(name, len(merged), "words")
