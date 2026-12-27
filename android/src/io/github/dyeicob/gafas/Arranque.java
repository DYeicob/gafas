package io.github.dyeicob.gafas;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Al encender el móvil, vuelve a vigilar las gafas si estaba activado. */
public class Arranque extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()) && new Ajustes(c).activo()) Servicio.arrancar(c);
    }
}
