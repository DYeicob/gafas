package io.github.dyeicob.gafas;

import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Log;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
    private final Ia ia;
    private boolean lista, rota, iaRota, ocupada;
    private int turno, previo, puesto;
    private AudioFocusRequest foco;

    Voz(Servicio servicio) {
        s = servicio;
        ia = new Ia(s);
        tts = new TextToSpeech(s, r -> s.hilo.post(() -> preparar(r)), "com.google.android.tts"); // Si no está, Android usa la del móvil.
        s.hilo.postDelayed(() -> { if (!lista) { rota = true; seguir(); } }, 8000); // Sin voz, que al menos suene la música.
    }

    private void preparar(int r) {
        rota = r != TextToSpeech.SUCCESS;
        lista = !rota;
        if (lista) {
            tts.setAudioAttributes(MEDIOS);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { s.hilo.post(() -> fin(Integer.parseInt(id), "dicho")); }
                @Override public void onError(String id) { s.hilo.post(() -> fin(Integer.parseInt(id), "error de voz")); }
            });
        }
        Log.i(Servicio.ETIQUETA, "voz: " + (lista ? "lista, " + voces().size() + " en español" : "no hay"));
        seguir();
    }

    /** Voces en español que funcionan sin internet: primero las de España y las de más calidad. */
    List<Voice> voces() {
        List<Voice> r = new ArrayList<>();
        Set<Voice> todas = null;
        try { if (lista) todas = tts.getVoices(); } catch (RuntimeException e) { Log.w(Servicio.ETIQUETA, "sin lista de voces: " + e); }
        if (todas != null) for (Voice v : todas)
            if (v.getLocale().getLanguage().matches("es|spa") && !v.isNetworkConnectionRequired() && !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) r.add(v);
        r.sort(Comparator.comparing((Voice v) -> !v.getLocale().getCountry().matches("ES|ESP")).thenComparing(v -> -v.getQuality()).thenComparing(Voice::getName));
        return r;
    }

    private void elegir() {
        SharedPreferences p = new Ajustes(s).p;
        String quiero = p.getString("voz", "");
        Voice v = null;
        if (!quiero.isEmpty()) for (Voice x : voces()) if (x.getName().equals(quiero)) v = x;
        Locale es = new Locale("es", "ES");
        if (v != null) tts.setVoice(v); else if (tts.isLanguageAvailable(es) >= TextToSpeech.LANG_AVAILABLE) tts.setLanguage(es);
        tts.setPitch(p.getInt("tonoVoz", 90) / 100f);
        tts.setSpeechRate(p.getInt("ritmoVoz", 100) / 100f);
    }

    void decir(String que, int volumen, Supplier<String> t) { cola.add(new Paso(que, t, volumen, null)); seguir(); }
    void hacer(String que, Runnable a) { cola.add(new Paso(que, null, 0, a)); seguir(); }

    /** Número de la voz de IA elegida, o -1 si habla la del móvil. */
    private int cualIa() {
        String v = new Ajustes(s).p.getString("voz", "");
        return v.matches("ia:\\d") && !iaRota && Ia.hay(s) ? v.charAt(3) - '0' : -1;
    }

    /** La voz de IA tarda en cargarse: se prepara en cuanto se conectan las gafas. */
    void calentar() { if (cualIa() >= 0) ia.cargar(); }

    private void seguir() {
        while (!ocupada && (lista || rota || cualIa() >= 0)) {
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
            int voz = cualIa();
            if ((rota && voz < 0) || t == null || t.trim().isEmpty()) continue;
            Log.i(Servicio.ETIQUETA, "paso: " + p.que); // Nunca el texto: puede ser un mensaje privado.
            ocupada = true;
            int mio = ++turno;
            if (voz < 0) empezar(mio, p.volumen, () -> hablar(mio, t));
            else {
                SharedPreferences a = new Ajustes(s).p;
                s.hilo.postDelayed(() -> { if (mio == turno && ocupada) { ia.callar(); fin(mio, "voz sin respuesta"); } }, 30000 + 300L * t.length());
                // La música no se para hasta que la primera frase está lista.
                ia.decir(t, voz, a.getInt("ritmoVoz", 100) / 100f, a.getInt("tonoIa", 100) / 100f,
                        suena -> s.hilo.post(() -> empezar(mio, p.volumen, suena)),
                        bien -> s.hilo.post(() -> {
                            if (mio != turno || !ocupada) return;
                            if (!bien) { iaRota = true; cola.addFirst(p); } // Lo repite la voz del móvil.
                            fin(mio, bien ? "dicho" : "error de voz");
                        }));
            }
        }
    }

    /** Pide silencio a la música, pone el volumen de la voz y la hace sonar. */
    private void empezar(int mio, int volumen, Runnable suena) {
        if (mio != turno || !ocupada) return;
        if (!s.puedeSonar()) { cancelar(); return; }
        boolean sonaba = foco == null && s.audio.isMusicActive();
        if (foco == null) {
            puesto = -1;
            previo = s.audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            foco = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(MEDIOS).setOnAudioFocusChangeListener(c -> { }, s.hilo).build();
            s.audio.requestAudioFocus(foco);
        }
        // La música tarda un momento en callarse: sin esperar, se oiría un golpe a otro volumen.
        s.hilo.postDelayed(() -> {
            if (mio != turno || !ocupada) return;
            s.hablar(true);
            s.volumen(volumen);
            puesto = s.audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            suena.run();
        }, sonaba ? 500 : 0);
    }

    private void hablar(int mio, String t) {
        elegir();
        if (tts.speak(t, TextToSpeech.QUEUE_FLUSH, new Bundle(), String.valueOf(mio)) != TextToSpeech.SUCCESS) { fin(mio, "error de voz"); return; }
        s.hilo.postDelayed(() -> fin(mio, "voz sin respuesta"), 6000 + 200L * t.length());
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
        AudioFocusRequest f = foco;
        foco = null;
        if (s.puestas() && puesto >= 0 && s.audio.getStreamVolume(AudioManager.STREAM_MUSIC) == puesto) s.audio.setStreamVolume(AudioManager.STREAM_MUSIC, previo, 0);
        s.hablar(false);
        s.audio.abandonAudioFocusRequest(f);
    }

    void cancelar() {
        cola.clear();
        turno++;
        ocupada = false;
        if (lista) tts.stop();
        ia.callar();
        soltar();
    }

    void cerrar() { cancelar(); tts.shutdown(); ia.cerrar(); }
}
