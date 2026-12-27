package io.github.dyeicob.gafas;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.PlaybackParams;
import android.os.SystemClock;
import android.util.Log;
import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.GenerationConfig;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.DigestInputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Voces de IA (Supertonic 3 con sherpa-onnx). Se descargan una vez y hablan sin internet. */
final class Ia {
    static final int VOCES = 10, MEGAS = 124;
    private static final String URL_VOCES = "https://github.com/DYeicob/gafas/releases/download/voces-1/supertonic-3.zip";
    private static final String HUELLA = "f15b8156618781d43cb416cda564e1afdd259698558c459e9957767091b1197c";
    private static final List<String> ARCHIVOS = Arrays.asList("duration_predictor.int8.onnx", "text_encoder.int8.onnx", "vector_estimator.int8.onnx",
            "vocoder.int8.onnx", "tts.json", "unicode_indexer.bin", "voice.bin", "LICENSE");

    // Descarga

    /** Tanto por ciento descargado, o -1 si no se está descargando. */
    static volatile int bajando = -1;

    private static File carpeta(Context c) { return new File(c.getFilesDir(), "voces-1"); }
    static boolean hay(Context c) { return carpeta(c).isDirectory(); }

    private static void vaciar(File d) {
        File[] l = d.listFiles();
        if (l != null) for (File f : l) f.delete();
        d.delete();
    }

    /** Descarga y descomprime a la vez. La carpeta solo aparece con su nombre si todo está completo y la huella coincide. */
    static void bajar(Context c, Consumer<Boolean> fin) {
        if (bajando >= 0) return;
        bajando = 0;
        new Thread(() -> {
            File d = new File(c.getFilesDir(), "voces.parte");
            vaciar(d);
            boolean bien = false;
            try {
                if (!d.mkdirs()) throw new IOException("sin carpeta");
                HttpURLConnection h = (HttpURLConnection) new URL(URL_VOCES).openConnection();
                h.setConnectTimeout(15000);
                h.setReadTimeout(30000);
                long total = Math.max(1, h.getContentLengthLong()), van = 0;
                MessageDigest m = MessageDigest.getInstance("SHA-256");
                byte[] b = new byte[65536];
                try (InputStream i = new DigestInputStream(h.getInputStream(), m)) {
                    ZipInputStream z = new ZipInputStream(i);
                    int n;
                    for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                        if (!ARCHIVOS.contains(e.getName())) throw new IOException("archivo inesperado");
                        long antes = van;
                        try (OutputStream o = new FileOutputStream(new File(d, e.getName()))) {
                            for (long k = 0; (n = z.read(b)) > 0; ) {
                                o.write(b, 0, n);
                                k += n;
                                van = antes + k;
                                bajando = (int) Math.min(99, van * 90 / total); // Descomprimido ocupa algo más.
                            }
                        }
                    }
                    while (i.read(b) > 0) { /* El índice final del zip también cuenta para la huella. */ }
                } finally { h.disconnect(); }
                StringBuilder s = new StringBuilder();
                for (byte x : m.digest()) s.append(String.format("%02x", x));
                if (!HUELLA.contentEquals(s)) throw new IOException("la descarga no es la esperada");
                bien = d.list().length == ARCHIVOS.size() && d.renameTo(carpeta(c));
            } catch (IOException | GeneralSecurityException | RuntimeException e) { Log.w(Servicio.ETIQUETA, "voces de IA: " + e); }
            if (!bien) vaciar(d);
            Log.i(Servicio.ETIQUETA, "voces de IA: " + (bien ? "descargadas" : "sin descargar"));
            bajando = -1;
            fin.accept(bien);
        }).start();
    }

    // Voz

    /** Cuánto tardó en empezar la última frase, para enseñarlo en Preparar. */
    static volatile String medida = "";

    private final Context c;
    private final ScheduledExecutorService hilo = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> cierre;
    private OfflineTts motor;
    private volatile int turno;

    Ia(Context c) { this.c = c; }

    void cargar() { hilo.execute(() -> { try { abrir(); } catch (RuntimeException | LinkageError e) { Log.w(Servicio.ETIQUETA, "voz de IA: " + e); } }); }

    private void abrir() {
        // Ocupa mucha memoria: se suelta tras dos minutos sin hablar.
        if (cierre != null) cierre.cancel(false);
        cierre = hilo.schedule(this::soltar, 2, TimeUnit.MINUTES);
        if (motor != null) return;
        String d = carpeta(c).getPath() + "/";
        motor = new OfflineTts(OfflineTtsConfig.builder().setModel(OfflineTtsModelConfig.builder()
                .setSupertonic(OfflineTtsSupertonicModelConfig.builder().setDurationPredictor(d + ARCHIVOS.get(0)).setTextEncoder(d + ARCHIVOS.get(1)).setVectorEstimator(d + ARCHIVOS.get(2))
                        .setVocoder(d + ARCHIVOS.get(3)).setTtsJson(d + ARCHIVOS.get(4)).setUnicodeIndexer(d + ARCHIVOS.get(5)).setVoiceStyle(d + ARCHIVOS.get(6)).build())
                .setNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2))).build()).build());
    }

    private void soltar() { if (motor != null) { motor.release(); motor = null; } }

    /** Trozos cortos: mientras suena uno se prepara el siguiente. */
    static List<String> partir(String t) {
        List<String> r = new ArrayList<>();
        for (String f : t.split("(?<=[.!?…])\\s+|\\n+")) {
            while (f.length() > 140) {
                int k = Math.max(f.lastIndexOf(", ", 140) + 1, 0);
                if (k < 40) k = f.lastIndexOf(' ', 140);
                if (k < 40) k = 140;
                r.add(f.substring(0, k).trim());
                f = f.substring(k).trim();
            }
            if (!f.trim().isEmpty()) r.add(f.trim());
        }
        return r;
    }

    private GeneratedAudio generar(String t, int voz, float ritmo) {
        GenerationConfig g = new GenerationConfig();
        g.setSid(voz);
        g.setSpeed(ritmo);
        g.setNumSteps(8);
        g.setExtra(Collections.singletonMap("lang", "es"));
        GeneratedAudio a = motor.generateWithConfig(t, g);
        if (a == null || a.getSamples() == null || a.getSamples().length == 0) throw new IllegalStateException("sin audio");
        return a;
    }

    /**
     * Prepara la primera frase, avisa con `lista` y suena cuando se llama a lo que recibe. Al acabar llama a `fin` con falso si no se ha podido.
     * Si se interrumpe con callar(), no llama a nadie más. Los avisos llegan desde otro hilo.
     */
    void decir(String texto, int voz, float ritmo, float tono, Consumer<Runnable> lista, Consumer<Boolean> fin) {
        int mio = ++turno;
        hilo.execute(() -> {
            if (mio != turno) return;
            boolean bien = false;
            try {
                long ini = SystemClock.elapsedRealtime();
                abrir();
                List<String> l = partir(Numeros.conLetras(texto));
                if (l.isEmpty()) l = Collections.singletonList("Mensaje sin texto.");
                GeneratedAudio a = generar(l.get(0), voz, ritmo);
                medida = String.format(java.util.Locale.ROOT, "%.1f s", (SystemClock.elapsedRealtime() - ini) / 1000f);
                Log.i(Servicio.ETIQUETA, "voz de IA lista en " + medida);
                java.util.concurrent.CountDownLatch ya = new java.util.concurrent.CountDownLatch(1);
                lista.accept(ya::countDown);
                while (!ya.await(50, TimeUnit.MILLISECONDS)) if (mio != turno) return;
                for (int i = 0; i < l.size() && mio == turno; i++) {
                    AudioTrack t = pista(a, tono);
                    try {
                        t.play();
                        long tope = SystemClock.elapsedRealtime() + 1500 + 1000L * t.getBufferSizeInFrames() / a.getSampleRate();
                        int hasta = t.getBufferSizeInFrames() - a.getSampleRate() / 10;
                        if (i + 1 < l.size()) a = generar(l.get(i + 1), voz, ritmo);
                        while (mio == turno && t.getPlaybackHeadPosition() < hasta && SystemClock.elapsedRealtime() < tope) Thread.sleep(20);
                    } finally { t.release(); }
                }
                bien = true;
            } catch (InterruptedException e) { return; } catch (RuntimeException | LinkageError e) { Log.w(Servicio.ETIQUETA, "voz de IA", e); }
            if (mio == turno) fin.accept(bien);
        });
    }

    private static AudioTrack pista(GeneratedAudio a, float tono) {
        float[] x = a.getSamples();
        float pico = .001f;
        for (float v : x) pico = Math.max(pico, Math.abs(v));
        float g = Math.min(4, .9f / pico) * Short.MAX_VALUE; // Todas las frases igual de fuertes.
        short[] m = new short[x.length + a.getSampleRate() / 5]; // Un respiro entre frases.
        for (int i = 0; i < x.length; i++) m[i] = (short) (x[i] * g);
        AudioTrack t = new AudioTrack.Builder().setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(m.length * 2)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(a.getSampleRate()).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).build();
        t.write(m, 0, m.length);
        if (tono != 1) t.setPlaybackParams(new PlaybackParams().setSpeed(1).setPitch(tono));
        return t;
    }

    void callar() { turno++; }
    void cerrar() { callar(); hilo.execute(this::soltar); hilo.shutdown(); }
}
