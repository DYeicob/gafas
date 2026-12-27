package io.github.dyeicob.gafas;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** El tiempo de la ciudad escrita en Preparar. Con la descarga de las voces de IA, es lo único que la app pide por internet. */
final class Tiempo {
    private Tiempo() { }

    private static JSONObject pedir(String u) throws IOException, JSONException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(4000);
        try (InputStream i = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n);
            return new JSONObject(o.toString("UTF-8"));
        } finally { c.disconnect(); }
    }

    /** Se llama fuera del hilo principal. Devuelve null si no hay ciudad o no hay conexión, tras probar dos veces. */
    static String mirar(Ajustes a) {
        String t = una(a);
        return t != null || a.p.getString("ciudad", "").trim().isEmpty() ? t : una(a);
    }

    private static String una(Ajustes a) {
        String ciudad = a.p.getString("ciudad", "").trim();
        if (ciudad.isEmpty()) return null;
        try {
            String lugar = a.p.getString("lugar", "");
            if (lugar.isEmpty()) {
                JSONArray r = pedir("https://geocoding-api.open-meteo.com/v1/search?count=1&language=es&name=" + URLEncoder.encode(ciudad, "UTF-8")).optJSONArray("results");
                if (r == null || r.length() == 0) return null;
                lugar = "latitude=" + r.getJSONObject(0).getDouble("latitude") + "&longitude=" + r.getJSONObject(0).getDouble("longitude");
                a.p.edit().putString("lugar", lugar).apply();
            }
            JSONObject t = pedir("https://api.open-meteo.com/v1/forecast?" + lugar + "&current=temperature_2m,weather_code&daily=temperature_2m_max,precipitation_probability_max&timezone=auto&forecast_days=1");
            JSONObject ahora = t.getJSONObject("current"), hoy = t.getJSONObject("daily");
            int lluvia = hoy.getJSONArray("precipitation_probability_max").optInt(0);
            return "Hace " + grados(ahora.getDouble("temperature_2m")) + " y " + cielo(ahora.getInt("weather_code")) + ". Máxima de "
                    + grados(hoy.getJSONArray("temperature_2m_max").getDouble(0)) + (lluvia >= 40 ? ". Probabilidad de lluvia, " + lluvia + " por ciento." : ".");
        } catch (IOException | JSONException e) {
            android.util.Log.i(Servicio.ETIQUETA, "sin tiempo: " + e.getClass().getSimpleName()); // Sin el mensaje: lleva el lugar.
            return null;
        }
    }

    private static String grados(double g) {
        long n = Math.round(g);
        return (n < 0 ? "menos " : "") + Math.abs(n) + (Math.abs(n) == 1 ? " grado" : " grados");
    }

    /** Códigos de la Organización Meteorológica Mundial. */
    private static String cielo(int c) {
        if (c == 0) return "está despejado";
        if (c <= 2) return "hay algunas nubes";
        if (c == 3) return "está nublado";
        if (c <= 48) return "hay niebla";
        if (c <= 57) return "llovizna";
        if (c <= 67 || (c >= 80 && c <= 82)) return "está lloviendo";
        if (c <= 77 || c == 85 || c == 86) return "está nevando";
        return "hay tormenta";
    }
}
