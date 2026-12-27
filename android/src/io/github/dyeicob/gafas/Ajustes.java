package io.github.dyeicob.gafas;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.LinkedHashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Lo que el usuario ha elegido: unos ajustes generales y otros que cambian con cada perfil. */
final class Ajustes {
    static final int GENERAL = 0, ECUALIZADOR = 1, POR_APP = 2;
    static final int[] HZ = {60, 150, 400, 1000, 2400, 15000};
    /** Lo que vale cada opción de un perfil si no se ha tocado. Volúmenes bajos: estas gafas se oyen desde fuera. */
    private static final String BASE = "{'nombre':'Normal','volVoz':30,'volMensajes':30,'volMusica':25,'bajada':12,'saludo':'Hola','mensajes':'encender',"
            + "'soloQuien':false,'musica':true,'bateria':false,'bateriaGafas':true,'agenda':false,'tiempo':false,"
            + "'apps':['com.whatsapp','com.whatsapp.w4b','org.telegram.messenger','com.google.android.apps.messaging','com.samsung.android.messaging']}";

    final SharedPreferences p;
    private final JSONObject base;

    Ajustes(Context c) {
        p = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE);
        try {
            base = new JSONObject(BASE);
            if (!p.contains("perfiles")) {
                int b = p.getInt("bajada", 12), a = p.getInt("agudos", 4); // Se conserva lo elegido en la versión 0.2.
                JSONArray l = new JSONArray();
                l.put(new JSONObject(BASE).put("bajada", b));
                l.put(new JSONObject(BASE).put("nombre", "Calle").put("volVoz", 60).put("volMensajes", 60).put("volMusica", 55).put("bajada", Math.max(0, b - 8)));
                l.put(new JSONObject(BASE).put("nombre", "Discreto").put("volVoz", 20).put("volMensajes", 20).put("volMusica", 15).put("bajada", Math.min(30, b + 6)).put("soloQuien", true));
                l.put(new JSONObject(BASE).put("nombre", "Concentración").put("saludo", "").put("mensajes", "no").put("bateriaGafas", false).put("bajada", b));
                SharedPreferences.Editor e = p.edit().putString("perfiles", l.toString());
                int[] eq = {0, 0, 0, -a / 2, -a, -a};
                for (int i = 0; i < eq.length; i++) e.putInt("eq" + i, eq[i]);
                e.apply();
            }
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    boolean activo() { return p.getBoolean("activo", false); }
    boolean soloGafas() { return p.getBoolean("soloGafas", true); }
    int metodo() { return p.getInt("metodo", GENERAL); }
    int tope() { return p.getInt("tope", 100); }
    int balance() { return p.getInt("balance", 0); }
    int[] eq() { int[] r = new int[HZ.length]; for (int i = 0; i < r.length; i++) r[i] = p.getInt("eq" + i, 0); return r; }

    JSONArray perfiles() {
        try { return new JSONArray(p.getString("perfiles", "[]")); } catch (JSONException e) { return new JSONArray(); }
    }
    int actual() { return Math.max(0, Math.min(perfiles().length() - 1, p.getInt("actual", 0))); }
    private Object valor(String k) {
        JSONObject o = perfiles().optJSONObject(actual());
        Object v = o == null ? null : o.opt(k);
        return v == null || !v.getClass().equals(base.opt(k).getClass()) ? base.opt(k) : v;
    }
    int num(String k) { return Math.max(0, Math.min(k.equals("bajada") ? 30 : 100, (Integer) valor(k))); }
    boolean si(String k) { return (Boolean) valor(k); }
    String txt(String k) { return (String) valor(k); }
    Set<String> apps() {
        Set<String> r = new LinkedHashSet<>();
        JSONArray a = (JSONArray) valor("apps");
        for (int i = 0; i < a.length(); i++) r.add(a.optString(i));
        return r;
    }
    void poner(String k, Object v) {
        JSONArray l = perfiles();
        try { l.getJSONObject(actual()).put(k, v); } catch (JSONException e) { return; }
        p.edit().putString("perfiles", l.toString()).apply();
    }

    void duplicar() {
        JSONArray l = perfiles();
        try { l.put(new JSONObject(l.getJSONObject(actual()).toString()).put("nombre", txt("nombre") + " copia")); } catch (JSONException e) { return; }
        p.edit().putString("perfiles", l.toString()).putInt("actual", l.length() - 1).apply();
    }
    void borrar() {
        JSONArray l = perfiles();
        if (l.length() < 2) return;
        l.remove(actual());
        p.edit().putString("perfiles", l.toString()).putInt("actual", 0).apply();
    }

    /** Todo menos si está activada: es de cada móvil. */
    String exportar() {
        JSONObject o = new JSONObject(p.getAll());
        o.remove("activo");
        o.remove("ultimaVez");
        return o.toString();
    }
    boolean importar(String t) {
        try {
            JSONObject o = new JSONObject(t);
            JSONArray l = new JSONArray(o.getString("perfiles"));
            for (int i = 0; i < l.length(); i++) l.getJSONObject(i);
            if (l.length() == 0) return false;
            SharedPreferences.Editor e = p.edit().putString("perfiles", l.toString()).putInt("actual", 0);
            for (int i = 0; i < HZ.length; i++) e.putInt("eq" + i, Math.max(-12, Math.min(4, o.optInt("eq" + i))));
            e.putInt("tope", Math.max(10, Math.min(100, o.optInt("tope", 100)))).putInt("balance", Math.max(-10, Math.min(10, o.optInt("balance"))));
            for (String k : new String[]{"ciudad", "appMusica", "boton"}) if (o.opt(k) instanceof String) e.putString(k, o.optString(k));
            e.remove("lugar").apply();
            return true;
        } catch (JSONException e) { return false; }
    }
}
