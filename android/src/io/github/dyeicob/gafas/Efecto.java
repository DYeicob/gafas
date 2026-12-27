package io.github.dyeicob.gafas;

import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.os.Build;

/** Baja el sonido de una sesión de audio. La sesión 0 es la mezcla de todas las apps. */
final class Efecto {
    private static final int PRIORIDAD = 1000;
    private static final float[] CORTES = {250, 1000, 2000, 4000, 20000};
    /** Parte del recorte de agudos que recibe cada banda. */
    private static final float[] PESO = {0, 0, .5f, 1, 1};

    private final AudioEffect efecto;

    /** Lanza RuntimeException si el móvil no lo permite. */
    Efecto(int sesion, boolean ecualizador, int bajada, int agudos) {
        if (!ecualizador && Build.VERSION.SDK_INT >= 28) {
            efecto = new DynamicsProcessing(PRIORIDAD, sesion, new DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                    true, CORTES.length, false, 0, false, 0, false).build());
        } else {
            efecto = new Equalizer(PRIORIDAD, sesion);
        }
        try {
            ajustar(bajada, agudos);
            if (efecto.setEnabled(true) != AudioEffect.SUCCESS || !efecto.hasControl()) throw new IllegalStateException("sin control");
        } catch (RuntimeException e) {
            efecto.release();
            throw e;
        }
    }

    void ajustar(int bajada, int agudos) {
        if (Build.VERSION.SDK_INT >= 28 && efecto instanceof DynamicsProcessing) {
            DynamicsProcessing d = (DynamicsProcessing) efecto;
            DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, CORTES.length);
            for (int i = 0; i < CORTES.length; i++) eq.setBand(i, new DynamicsProcessing.EqBand(true, CORTES[i], -agudos * PESO[i]));
            d.setPreEqAllChannelsTo(eq);
            d.setInputGainAllChannelsTo(-bajada);
        } else {
            Equalizer q = (Equalizer) efecto;
            int minimo = q.getBandLevelRange()[0];
            for (short b = 0; b < q.getNumberOfBands(); b++) {
                int hz = q.getCenterFreq(b) / 1000;
                float peso = hz < 1000 ? 0 : hz < 2000 ? .5f : 1;
                q.setBandLevel(b, (short) Math.max(minimo, -100 * (bajada + agudos * peso)));
            }
        }
    }

    void soltar() { efecto.release(); }
}
