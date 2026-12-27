package io.github.dyeicob.gafas;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Al encender el móvil o actualizar la app, vuelve a vigilar las gafas si estaba activada. */
public class Arranque extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (new Ajustes(c).activo()) Servicio.orden(c, null);
    }
}
