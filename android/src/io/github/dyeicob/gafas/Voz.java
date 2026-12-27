package io.github.dyeicob.gafas;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.function.Supplier;

/** Cola de frases y acciones, una detrás de otra. Antes de cada una comprueba que las gafas siguen puestas. */
final class Voz {
    private static final class Paso {
        final String que; final Supplier<String> texto; final int volumen; final Runnable accion;
        Paso(String q, Supplier<String> t, int v, Runnable a) { que = q; texto = t; volumen = v; accion = a; }
    }

    private static final AudioAttributes MEDIOS = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private final Servicio s;
    private final ArrayDeque<Paso> cola = new ArrayDeque<>();
    private final TextToSpeech tts;
    private boolean lista, rota, ocupada;
    private int turno, previo, puesto;
    private AudioFocusRequest foco;

    Voz(Servicio servicio) {
        s = servicio;
        tts = new TextToSpeech(s, r -> s.hilo.post(() -> preparar(r)));
        s.hilo.postDelayed(() -> { if (!lista) { rota = true; seguir(); } }, 8000); // Sin voz, que al menos suene la música.
    }

    private void preparar(int r) {
        rota = r != TextToSpeech.SUCCESS;
        lista = !rota;
        if (lista) {
            tts.setAudioAttributes(MEDIOS);
            Locale es = new Locale("es", "ES");
            if (tts.isLanguageAvailable(es) >= TextToSpeech.LANG_AVAILABLE) tts.setLanguage(es);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { s.hilo.post(() -> fin(Integer.parseInt(id), "dicho")); }
                @Override public void onError(String id) { s.hilo.post(() -> fin(Integer.parseInt(id), "error de voz")); }
            });
        }
        Log.i(Servicio.ETIQUETA, "voz: " + (lista ? "lista" : "no hay"));
        seguir();
    }

    boolean hay() { return !rota; }
    void decir(String que, int volumen, Supplier<String> t) { cola.add(new Paso(que, t, volumen, null)); seguir(); }
    void hacer(String que, Runnable a) { cola.add(new Paso(que, null, 0, a)); seguir(); }

    private void seguir() {
        while (!ocupada && (lista || rota)) {
            Paso p = cola.poll();
            if (p == null) { soltar(); return; }
            if (!s.puedeSonar()) { cancelar(); return; }
            if (p.accion != null) {
                soltar();
                Log.i(Servicio.ETIQUETA, "paso: " + p.que);
                p.accion.run();
                continue;
            }
            String t = p.texto.get();
            if (rota || t == null || t.trim().isEmpty()) continue;
            Log.i(Servicio.ETIQUETA, "paso: " + p.que); // Nunca el texto: puede ser un mensaje privado.
            ocupada = true;
            int mio = ++turno;
            if (foco == null) {
                previo = s.audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                foco = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(MEDIOS).setOnAudioFocusChangeListener(c -> { }, s.hilo).build();
                s.audio.requestAudioFocus(foco);
            }
            s.volumen(p.volumen);
            puesto = s.audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (tts.speak(t, TextToSpeech.QUEUE_FLUSH, new Bundle(), String.valueOf(mio)) != TextToSpeech.SUCCESS) { ocupada = false; continue; }
            s.hilo.postDelayed(() -> fin(mio, "voz sin respuesta"), 6000 + 150L * t.length());
        }
    }

    private void fin(int n, String como) {
        if (n != turno || !ocupada) return;
        Log.i(Servicio.ETIQUETA, "fin: " + como);
        ocupada = false;
        seguir();
    }

    /** Devuelve la música y su volumen, salvo que alguien lo haya cambiado mientras tanto. */
    private void soltar() {
        if (foco == null) return;
        if (s.puestas() && s.audio.getStreamVolume(AudioManager.STREAM_MUSIC) == puesto) s.audio.setStreamVolume(AudioManager.STREAM_MUSIC, previo, 0);
        s.audio.abandonAudioFocusRequest(foco);
        foco = null;
    }

    void cancelar() {
        cola.clear();
        turno++;
        ocupada = false;
        if (lista) tts.stop();
        soltar();
    }

    void cerrar() { cancelar(); tts.shutdown(); }
}
