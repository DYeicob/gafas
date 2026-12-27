package io.github.dyeicob.gafas;

import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.os.Build;

/** Baja y ecualiza el sonido de una sesión de audio. La sesión 0 es la mezcla de todas las apps. */
final class Efecto {
    private static final int PRIORIDAD = 1000;
    /** Hasta qué frecuencia llega cada banda de Ajustes.HZ. */
    private static final int[] CORTES = {95, 245, 630, 1550, 6000, 20000};

    private final AudioEffect efecto;

    /** Lanza RuntimeException si el móvil no lo permite. */
    Efecto(int sesion, Ajustes a, boolean voz) {
        if (a.metodo() != Ajustes.ECUALIZADOR && Build.VERSION.SDK_INT >= 28) {
            efecto = new DynamicsProcessing(PRIORIDAD, sesion, new DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                    true, CORTES.length, false, 0, false, 0, false).build());
        } else {
            efecto = new Equalizer(PRIORIDAD, sesion);
        }
        try {
            ajustar(a, voz);
            if (efecto.setEnabled(true) != AudioEffect.SUCCESS || !efecto.hasControl()) throw new IllegalStateException("sin control");
        } catch (RuntimeException e) {
            efecto.release();
            throw e;
        }
    }

    /** Mientras habla la voz no se baja ni se ecualiza: tiene su propio volumen y la música está en pausa. */
    void ajustar(Ajustes a, boolean voz) {
        int bajada = voz ? 0 : a.num("bajada"), balance = a.balance();
        int[] eq = voz ? new int[CORTES.length] : a.eq();
        if (Build.VERSION.SDK_INT >= 28 && efecto instanceof DynamicsProcessing) {
            DynamicsProcessing d = (DynamicsProcessing) efecto;
            DynamicsProcessing.Eq e = new DynamicsProcessing.Eq(true, true, CORTES.length);
            for (int i = 0; i < CORTES.length; i++) e.setBand(i, new DynamicsProcessing.EqBand(true, CORTES[i], eq[i]));
            d.setPreEqAllChannelsTo(e);
            // Balance: solo se baja el lado contrario, nunca se sube ninguno.
            d.setInputGainbyChannel(0, -bajada - 2 * Math.max(0, balance));
            d.setInputGainbyChannel(1, -bajada - 2 * Math.max(0, -balance));
        } else {
            Equalizer q = (Equalizer) efecto;
            short[] r = q.getBandLevelRange();
            for (short b = 0; b < q.getNumberOfBands(); b++) {
                int hz = q.getCenterFreq(b) / 1000, i = 0;
                while (i < CORTES.length - 1 && hz > CORTES[i]) i++;
                q.setBandLevel(b, (short) Math.max(r[0], Math.min(r[1], 100 * (eq[i] - bajada))));
            }
        }
    }

    void soltar() { efecto.release(); }
}
