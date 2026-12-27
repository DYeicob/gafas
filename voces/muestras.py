#!/usr/bin/env python3
"""Genera la misma frase con varias voces de IA para compararlas de oído. Se ejecuta en GitHub (voces.yml)."""
import json, pathlib, re, subprocess, tarfile, time, urllib.request

import numpy as np
import sherpa_onnx as so
import soundfile as sf

BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"
FRASE = "¡Hola! Gafas al ochenta por ciento. Hoy hace catorce grados y está nublado. Ana dice: ¿quedamos a las ocho y media en la plaza?"
SALIDA = pathlib.Path("salida")
SALIDA.mkdir(exist_ok=True)


def bajar(n):
    f, _ = urllib.request.urlretrieve(f"{BASE}{n}.tar.bz2")
    tarfile.open(f).extractall(filter="data")
    return n


def motor(**modelo):
    c = so.OfflineTtsConfig(model=so.OfflineTtsModelConfig(num_threads=2, provider="cpu", **modelo))
    assert c.validate()
    return so.OfflineTts(c)


def tono(x, hz):
    """Tono medio de la voz en Hz, por autocorrelación: sirve para saber si es grave o aguda."""
    r, n = [], int(hz * .04)
    for i in range(0, len(x) - n, n):
        m = x[i:i + n] - x[i:i + n].mean()
        if np.sqrt((m ** 2).mean()) < .02:
            continue
        a = np.correlate(m, m, "full")[n - 1:]
        d, h = int(hz / 350), int(hz / 70)
        k = d + int(a[d:h].argmax())
        if a[k] > .5 * a[0]:
            r.append(hz / k)
    return round(float(np.median(r))) if r else 0


fichas = []


def muestra(t, clave, grupo, sid, **g):
    c = so.GenerationConfig()
    c.sid, c.speed = sid, 1.0
    for k, v in g.items():
        if k == "lang":
            c.extra["lang"] = v
        else:
            setattr(c, k, v)
    ini = time.time()
    # Kokoro y Piper solo devuelven una oración por llamada.
    partes = [FRASE] if grupo == "Supertonic" else re.split(r"(?<=[.!?])\s+", FRASE)
    l = []
    for p in partes:
        a = t.generate(p, c)
        l += [np.array(a.samples, dtype=np.float32), np.zeros(a.sample_rate // 4, dtype=np.float32)]
    tarda = time.time() - ini
    x = np.concatenate(l[:-1])
    assert len(x) > 6 * a.sample_rate, (clave, [len(y) / a.sample_rate for y in l])
    sf.write("t.wav", x, a.sample_rate)
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", "t.wav", "-af", "loudnorm=I=-18:TP=-2", "-ar", "44100", "-b:a", "96k", str(SALIDA / f"{clave}.mp3")], check=True)
    dura = len(x) / a.sample_rate
    fichas.append({"clave": clave, "grupo": grupo, "sid": sid, "tono": tono(x, a.sample_rate), "dura": round(dura, 1), "factor": round(tarda / dura, 2)})
    print(fichas[-1], flush=True)


n = bajar("sherpa-onnx-supertonic-3-tts-int8-2026-05-11")
t = motor(supertonic=so.OfflineTtsSupertonicModelConfig(
    duration_predictor=f"{n}/duration_predictor.int8.onnx", text_encoder=f"{n}/text_encoder.int8.onnx", vector_estimator=f"{n}/vector_estimator.int8.onnx",
    vocoder=f"{n}/vocoder.int8.onnx", tts_json=f"{n}/tts.json", unicode_indexer=f"{n}/unicode_indexer.bin", voice_style=f"{n}/voice.bin"))
for i in range(10):
    muestra(t, f"supertonic-{i}", "Supertonic", i, num_steps=8, lang="es")

n = bajar("kokoro-int8-multi-lang-v1_0")
t = motor(kokoro=so.OfflineTtsKokoroModelConfig(model=f"{n}/model.int8.onnx", voices=f"{n}/voices.bin", tokens=f"{n}/tokens.txt", data_dir=f"{n}/espeak-ng-data",
    dict_dir=f"{n}/dict", lexicon=f"{n}/lexicon-us-en.txt,{n}/lexicon-zh.txt", lang="es"))
for i, q in ((28, "dora"), (29, "alex")):
    muestra(t, f"kokoro-{q}", "Kokoro", i)

for q, sids in (("davefx", [0]), ("sharvard", [0, 1])):
    n = bajar(f"vits-piper-es_ES-{q}-medium")
    t = motor(vits=so.OfflineTtsVitsModelConfig(model=f"{n}/es_ES-{q}-medium.onnx", tokens=f"{n}/tokens.txt", data_dir=f"{n}/espeak-ng-data"))
    for i in sids:
        muestra(t, f"piper-{q}-{i}", "Piper", i)

(SALIDA / "fichas.json").write_text(json.dumps(fichas, indent=1))
