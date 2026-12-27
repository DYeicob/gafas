package io.github.dyeicob.gafas;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;

/** Se abre cuando las gafas piden el asistente. Hace lo elegido en Controles y se cierra. */
public class Orden extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String q = new Ajustes(this).p.getString("boton", "");
        if (q.startsWith("app:")) {
            Intent i = getPackageManager().getLaunchIntentForPackage(q.substring(4));
            if (i != null) startActivity(i);
        } else if (!q.isEmpty()) Servicio.orden(this, q);
        finish();
    }

    /** Sin acción elegida, la app no se ofrece y responde el asistente del móvil. */
    static void preparar(Context c, boolean si) {
        c.getPackageManager().setComponentEnabledSetting(new ComponentName(c, Orden.class),
                si ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }
}
