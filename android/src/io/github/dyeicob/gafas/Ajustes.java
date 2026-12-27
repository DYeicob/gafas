package io.github.dyeicob.gafas;

import android.content.Context;
import android.content.SharedPreferences;

/** Lo que el usuario ha elegido. */
final class Ajustes {
    static final int GENERAL = 0, ECUALIZADOR = 1, POR_APP = 2;
    final SharedPreferences p;

    Ajustes(Context c) { p = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE); }

    boolean activo() { return p.getBoolean("activo", false); }
    boolean soloGafas() { return p.getBoolean("soloGafas", true); }
    /** Cuánto baja todo el sonido, en decibelios. */
    int bajada() { return p.getInt("bajada", 12); }
    /** Cuánto se recortan además voces y agudos, en decibelios. */
    int agudos() { return p.getInt("agudos", 4); }
    int metodo() { return p.getInt("metodo", GENERAL); }
}
