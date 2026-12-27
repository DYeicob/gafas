#!/usr/bin/env python3
"""Genera la misma frase con varias voces de IA para compararlas de oído. Se ejecuta en GitHub (voces.yml)."""
import json, pathlib, subprocess, tarfile, time, urllib.request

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
    a = t.generate(FRASE, c)
    tarda = time.time() - ini
    x = np.array(a.samples, dtype=np.float32)
    assert len(x) > 6 * a.sample_rate, clave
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

(SALIDA / "fichas.json").write_text(json.dumps(fichas, indent=1))
