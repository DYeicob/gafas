package io.github.dyeicob.gafas;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.tts.Voice;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import org.json.JSONArray;

public class Pantalla extends Activity {
    private static final String[] PESTANAS = {"Al encender", "Sonido", "Controles", "Preparar"};
    private static int pestana; // Se conserva al girar el móvil o cambiar de tema.
    private Ajustes ajustes;
    private LinearLayout lista, pie;
    private ScrollView hoja;
    private TextView estado, conexion;
    private SeekBar volumenAhora;
    private Button pitido, bajada;
    private final Runnable cuenta = this::contar;
    private int cielo, tinta, suave, ambar, fondo;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ajustes = new Ajustes(this);
        boolean noche = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        cielo = noche ? 0xff10202b : 0xffdfe8ef;
        tinta = noche ? 0xffeaf1f6 : 0xff14232e;
        suave = noche ? 0xffa5b8c5 : 0xff4a606e;
        ambar = noche ? 0xffffb62e : 0xff8a5200;
        fondo = noche ? 0xff1d3442 : 0xffc6d5e0;
        getWindow().setStatusBarColor(cielo);
        getWindow().setNavigationBarColor(fondo);
        if (!noche) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        LinearLayout todo = columna();
        todo.setBackgroundColor(cielo);
        LinearLayout cabeza = columna();
        cabeza.setPadding(dp(20), dp(12), dp(20), dp(8));
        estado = texto(cabeza, "", 17, ambar, true, 0);
        conexion = texto(cabeza, "", 14, suave, false, 0);
        todo.addView(cabeza);
        hoja = new ScrollView(this);
        todo.addView(hoja, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        pie = new LinearLayout(this);
        pie.setBackgroundColor(fondo);
        for (int i = 0; i < PESTANAS.length; i++) {
            int n = i;
            Button x = new Button(this);
            x.setText(PESTANAS[i]);
            x.setAllCaps(false);
            x.setTextSize(13);
            x.setPadding(0, 0, 0, 0);
            x.setBackgroundColor(0);
            x.setOnClickListener(v -> { pestana = n; pintar(0); });
            pie.addView(x, new LinearLayout.LayoutParams(0, dp(56), 1));
        }
        todo.addView(pie);
        setContentView(todo);
        if (Build.VERSION.SDK_INT >= 33 && b == null) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        if (ajustes.activo()) Servicio.orden(this, null);
    }

    @Override protected void onResume() { super.onResume(); Servicio.alCambiar = this::refrescar; pintar(); }
    @Override protected void onPause() { super.onPause(); Servicio.alCambiar = null; }
    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { pintar(); }

    /** Lo que cambia solo, sin rehacer la pantalla. */
    private void refrescar() {
        estado.setText(Servicio.estado);
        String n = Servicio.gafas(this);
        int b = Servicio.bateriaGafas(this);
        long u = ajustes.p.getLong("ultimaVez", 0);
        conexion.setText(n != null ? "Conectadas: " + n + (b < 0 ? "" : ", batería al " + b + " %")
                : "Las gafas no están conectadas" + (u == 0 ? "" : ". Última vez: " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(new java.util.Date(u))));
        if (volumenAhora != null && !volumenAhora.isPressed()) volumenAhora.setProgress(getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_MUSIC));
        if (pitido != null) pitido.setText(Servicio.pitan() ? "Parar" : "Hacerlas pitar");
    }

    private void pintar() { pintar(hoja.getScrollY()); }
    private void pintar(int y) {
        volumenAhora = null;
        pitido = null;
        bajada = null;
        for (int i = 0; i < PESTANAS.length; i++) {
            Button x = (Button) pie.getChildAt(i);
            x.setTextColor(i == pestana ? ambar : suave);
            x.setTypeface(i == pestana ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            x.setSelected(i == pestana);
        }
        lista = columna();
        lista.setPadding(dp(20), dp(8), dp(20), dp(32));
        lista.setFocusableInTouchMode(true); // Para que el teclado no se abra solo.
        if (pestana == 0) encender(); else if (pestana == 1) sonido(); else if (pestana == 2) controles(); else preparar();
        hoja.removeAllViews();
        hoja.addView(lista);
        hoja.post(() -> hoja.scrollTo(0, y));
        refrescar();
        contar();
    }

    /** Va diciendo cuánto lleva la descarga de voces. */
    private void contar() {
        if (bajada == null || Ia.bajando < 0) return;
        bajada.setText("Descargando voces: " + Ia.bajando + " %");
        hoja.removeCallbacks(cuenta);
        hoja.postDelayed(cuenta, 500);
    }

    // Pestañas

    private void encender() {
        titulo("Al encender las gafas");
        interruptor("App activada", ajustes.activo(), si -> {
            ajustes.p.edit().putBoolean("activo", si).apply();
            if (si) Servicio.orden(this, null); // Al apagarla, el servicio lo ve en los ajustes y se cierra solo.
        });
        LinearLayout f = new LinearLayout(this);
        JSONArray l = ajustes.perfiles();
        for (int i = 0; i < l.length(); i++) {
            int n = i;
            Button x = boton(f, l.optJSONObject(i).optString("nombre"), () -> { ajustes.p.edit().putInt("actual", n).apply(); pintar(); });
            if (i == ajustes.actual()) { x.setBackgroundTintList(ColorStateList.valueOf(ambar)); x.setTextColor(cielo); x.setSelected(true); }
        }
        HorizontalScrollView h = new HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(f);
        lista.addView(h);
        Dibujo d = new Dibujo(this, tinta, cielo, ambar, Avisos.incluido(this) ? "mensajes" : "voz");
        d.niveles(ajustes.num(Avisos.incluido(this) ? "volMensajes" : "volVoz"), ajustes.num("volMusica"));
        lista.addView(d);
        boton(lista, "Probar ahora", () -> pedir("probar"));
        IntConsumer dibujar = v -> d.niveles(ajustes.num(Avisos.incluido(this) ? "volMensajes" : "volVoz"), ajustes.num("volMusica"));

        escribir("Saludo", ajustes.txt("saludo"), "Sin saludo", 120, t -> ajustes.poner("saludo", t));
        parte("Volumen de la voz", "volVoz", dibujar);
        String voz = ajustes.p.getString("voz", ""), tono = voz.startsWith("ia:") ? "tonoIa" : "tonoVoz";
        fila("Voz", voz.isEmpty() ? "La del móvil. Toca para probar otras" : voz.startsWith("ia:") ? "IA " + (voz.charAt(3) - '0' + 1) + ". Toca para probar otras" : "Otra del móvil. Toca para probar más", this::elegirVoz);
        if (!Ia.hay(this)) {
            bajada = boton(lista, "Descargar 10 voces de IA (" + Ia.MEGAS + " MB)", () -> {
                Ia.bajar(getApplicationContext(), bien -> runOnUiThread(() -> { decir(bien ? "Voces listas. Toca Voz para elegir una." : "No se han podido descargar. Prueba otra vez."); if (!isDestroyed()) pintar(); }));
                contar();
            });
            nota("Suenan mucho más naturales. Se descargan una vez, mejor con wifi, y hablan sin internet.");
        }
        control("Tono de la voz", 50, 130, ajustes.p.getInt(tono, voz.startsWith("ia:") ? 100 : 90), v -> v + " %", v -> ajustes.p.edit().putInt(tono, v).apply());
        control("Velocidad de la voz", 60, 160, ajustes.p.getInt("ritmoVoz", 100), v -> v + " %", v -> ajustes.p.edit().putInt("ritmoVoz", v).apply());
        nota("Más bajo el tono, más grave.");
        boton(lista, "Oír la voz", () -> pedir("muestra"));
        opcion("Batería de las gafas", "bateriaGafas");
        nota("También avisa si baja del 20 %.");
        opcion("Batería del móvil", "bateria");
        opcion("Eventos de hoy", "agenda");
        opcion("Tiempo que hace", "tiempo");
        if (ajustes.si("tiempo") && ajustes.p.getString("ciudad", "").isEmpty()) nota("Falta escribir tu ciudad en Preparar.");

        if (Avisos.incluido(this)) mensajes(dibujar);

        seccion("Música");
        parte("Volumen de la música", "volMusica", dibujar);
        opcion("Seguir con la música", "musica");
        aplicacion("App de música", "appMusica", "La última que sonó", new Intent(Intent.ACTION_MEDIA_BUTTON));

        seccion("Este perfil");
        escribir("Nombre", ajustes.txt("nombre"), "Nombre", 24, t -> { if (!t.trim().isEmpty()) ajustes.poner("nombre", t.trim()); });
        boton(lista, "Duplicar perfil", () -> { ajustes.duplicar(); pintar(0); });
        if (l.length() > 1) boton(lista, "Borrar perfil", () -> new AlertDialog.Builder(this).setMessage("¿Borrar el perfil " + ajustes.txt("nombre") + "?")
                .setPositiveButton("Borrar", (x, y) -> { ajustes.borrar(); pintar(0); }).setNegativeButton("Cancelar", null).show());
    }

    private void mensajes(IntConsumer dibujar) {
        seccion("Mensajes");
        String[] m = {"encender", "momento", "no"}, mt = {"Al encender las gafas", "Al llegar", "Nunca"};
        int cual = 2;
        for (int i = 0; i < 3; i++) if (m[i].equals(ajustes.txt("mensajes"))) cual = i;
        elegir("Leer los mensajes", mt, cual, i -> ajustes.poner("mensajes", m[i]));
        parte("Volumen de los mensajes", "volMensajes", dibujar);
        opcion("Decir solo quién escribe", "soloQuien");
        List<String> nombres = new ArrayList<>();
        for (String a : ajustes.apps()) { String n = Avisos.app(this, a); if (!n.equals(a)) nombres.add(n); }
        fila("Apps que se leen", nombres.isEmpty() ? "Ninguna" : String.join(", ", nombres), this::elegirApps);
    }

    private void sonido() {
        titulo("Sonido");
        seccion("Que no se oiga desde fuera");
        control("Bajar todo el sonido", 0, 30, ajustes.num("bajada"), v -> v + " dB", v -> ajustes.poner("bajada", v));
        nota("Cambia con cada perfil. Cuanto más alto, más flojo suena cada punto de volumen.");
        control("Volumen máximo", 10, 100, ajustes.tope(), v -> v == 100 ? "sin límite" : v + " %", v -> ajustes.p.edit().putInt("tope", v).apply());

        seccion("Ecualizador para todas las apps");
        nota("Toca un tono para oírlo. Los de 1 kHz en adelante son los que más se oyen desde fuera.");
        String[] n = {"60 Hz", "150 Hz", "400 Hz", "1 kHz", "2,4 kHz", "15 kHz"};
        int[] eq = ajustes.eq();
        for (int i = 0; i < n.length; i++) {
            int k = i;
            control(n[i], -12, 4, eq[i], v -> (v > 0 ? "+" : "") + v + " dB", v -> ajustes.p.edit().putInt("eq" + k, v).apply());
            boton(lista, "Oír " + n[i], () -> pedir("tono:" + Ajustes.HZ[k] + ":0"));
        }
        boton(lista, "Ecualizador plano", () -> { for (int i = 0; i < n.length; i++) ajustes.p.edit().putInt("eq" + i, 0).apply(); pintar(); });

        seccion("Altavoces");
        control("Balance", -10, 10, ajustes.balance(), v -> v == 0 ? "centrado" : (v < 0 ? "izquierda " : "derecha ") + Math.abs(v), v -> ajustes.p.edit().putInt("balance", v).apply());
        LinearLayout f = new LinearLayout(this);
        lista.addView(f);
        boton(f, "Izquierdo", () -> pedir("tono:600:-1"));
        boton(f, "Derecho", () -> pedir("tono:600:1"));

        seccion("Encontrar las gafas");
        nota("Suenan a todo volumen mientras estén encendidas y conectadas. Quítatelas antes.");
        pitido = boton(lista, "Hacerlas pitar", () -> pedir("pitar"));

        seccion("Si no notas diferencia");
        elegir("Método de sonido", new String[]{"Método 1", "Método 2 (baja 15 dB como mucho, sin balance)", "Método 3 (cierra y abre la app de música)"}, ajustes.metodo(), i -> ajustes.p.edit().putInt("metodo", i).apply());
    }

    private void controles() {
        titulo("Controles");
        AudioManager a = getSystemService(AudioManager.class);
        TextView t = texto(lista, "Volumen ahora", 18, tinta, false, 8);
        volumenAhora = barra(0, a.getStreamMaxVolume(AudioManager.STREAM_MUSIC), a.getStreamVolume(AudioManager.STREAM_MUSIC), t.getText().toString(), x -> a.setStreamVolume(AudioManager.STREAM_MUSIC, x, 0));
        LinearLayout v = new LinearLayout(this), m = new LinearLayout(this);
        lista.addView(v);
        lista.addView(m);
        boton(v, "Bajar", () -> pedir("menos"));
        boton(v, "Subir", () -> pedir("mas"));
        boton(m, "Anterior", () -> pedir("anterior"));
        boton(m, "Pausa", () -> pedir("charla"));
        boton(m, "Siguiente", () -> pedir("siguiente"));
        if (Avisos.incluido(this)) boton(lista, "Leer mis mensajes", () -> pedir("leer"));
        boton(lista, "Decir hora y batería", () -> pedir("info"));

        seccion("Llamadas");
        if (Build.VERSION.SDK_INT >= 31) {
            control("Volumen de las llamadas", 0, 100, ajustes.p.getInt("volLlamada", 30), x -> ajustes.p.contains("volLlamada") ? x + " %" : "sin elegir", x -> ajustes.p.edit().putInt("volLlamada", x).apply());
            nota("Se pone solo al empezar cada llamada con las gafas. También puedes moverlo mientras hablas.");
        }
        nota("Si al 0 % sigue fuerte, ese mínimo lo ponen las gafas. Entonces, en Bluetooth, abre los ajustes de las gafas y apaga Llamadas: la música seguirá en ellas y las llamadas sonarán en el móvil.");
        boton(lista, "Abrir Bluetooth", () -> abrir(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));

        seccion("Botón de asistente de las gafas");
        String q = ajustes.p.getString("boton", "");
        String[] c = {"", "leer", "info", "perfil", "charla", "app:"}, ct = {"El asistente del móvil", Avisos.incluido(this) ? "Leer mis mensajes" : "Nada", "Decir hora y batería", "Cambiar de perfil", "Pausar o seguir", "Abrir una app"};
        int cual = 0;
        for (int i = 1; i < c.length; i++) if (q.startsWith(c[i])) cual = i;
        if (cual == 5) ct[5] = "Abrir " + Avisos.app(this, q.substring(4));
        elegir("Al pulsar dos veces encendido", ct, cual, i -> {
            if (i == 5) elegirUna("Abrir una app", apps(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)), p -> ponerBoton("app:" + p));
            else ponerBoton(c[i]);
        });
        nota("Por ejemplo, abrir Claude, ChatGPT o Traductor. La primera vez, Android te preguntará qué app usar: elige Gafas y Siempre. Algunos móviles no dejan cambiarlo.");

        seccion("Los demás botones");
        nota("Pausar, subir, bajar y pasar de canción vienen fijados en las gafas y no se pueden cambiar. Si no consigues bajar el volumen con ellas, hazlo aquí o en el aviso fijo del móvil.");
    }

    @SuppressLint("BatteryLife")
    private void preparar() {
        titulo("Preparar");
        nota("Toca cada línea hasta que ponga Listo.");
        boolean bt = Build.VERSION.SDK_INT < 31 || tiene(Manifest.permission.BLUETOOTH_CONNECT);
        paso("Aviso fijo", Build.VERSION.SDK_INT < 33 || tiene(Manifest.permission.POST_NOTIFICATIONS), "Mantiene la app funcionando.", () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1));
        if (Avisos.incluido(this)) paso("Leer los mensajes", Avisos.permitido(this), "Activa Gafas en la lista.", () -> abrir(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        if (Avisos.incluido(this) && !Avisos.permitido(this)) {
            nota("Si Android dice que es un ajuste restringido, abre la información de la app, toca los tres puntos de arriba y Permitir ajustes restringidos. Después, vuelve a intentarlo.");
            boton(lista, "Información de la app", () -> abrir(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        }
        paso("Batería de las gafas", bt, "Permiso de dispositivos cercanos.", () -> requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1));
        paso("Eventos de hoy", tiene(Manifest.permission.READ_CALENDAR), "Permiso de calendario. Solo si quieres oírlos.", () -> requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, 1));
        paso("Que Android no la cierre", getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()), "Sin límite de batería para esta app.",
                () -> abrir(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));

        seccion("Tu ciudad, para el tiempo");
        escribir("Ciudad", ajustes.p.getString("ciudad", ""), "Por ejemplo, Madrid", 60, t -> ajustes.p.edit().putString("ciudad", t.trim()).remove("lugar").apply());
        nota("Solo se envía la ciudad, a open-meteo.com. Las voces de IA se descargan de github.com. Los mensajes, el calendario y lo demás no salen del móvil.");

        seccion("Tus gafas");
        List<String> d = new ArrayList<>();
        d.add("Automático");
        for (AudioDeviceInfo i : getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (Servicio.esBluetooth(i) && !d.contains(i.getProductName().toString())) d.add(i.getProductName().toString());
        String mias = ajustes.p.getString("misGafas", "");
        if (!mias.isEmpty() && !d.contains(mias)) d.add(mias);
        elegir("Cuáles son", d.toArray(new String[0]), mias.isEmpty() ? 0 : d.indexOf(mias), i -> ajustes.p.edit().putString("misGafas", i == 0 ? "" : d.get(i)).apply());
        interruptor("Solo con las gafas conectadas", ajustes.soloGafas(), si -> ajustes.p.edit().putBoolean("soloGafas", si).apply());
        nota("Déjalo activado. Apagado, todo suena también por el altavoz del móvil.");
        fila("Más voces", "Descargarlas en los ajustes de Android", () -> abrir(new Intent("com.android.settings.TTS_SETTINGS")));

        seccion("Pasar los ajustes a otro móvil");
        ClipboardManager p = getSystemService(ClipboardManager.class);
        boton(lista, "Copiar ajustes", () -> { p.setPrimaryClip(ClipData.newPlainText("Gafas", ajustes.exportar())); decir("Copiado"); });
        boton(lista, "Cargar lo copiado", () -> {
            ClipData x = p.getPrimaryClip();
            boolean si = x != null && x.getItemCount() > 0 && ajustes.importar(String.valueOf(x.getItemAt(0).coerceToText(this)));
            if (si) Orden.preparar(this, !ajustes.p.getString("boton", "").isEmpty());
            decir(si ? "Ajustes cargados" : "Lo copiado no son ajustes de esta app");
            pintar();
        });
        String version = "";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (PackageManager.NameNotFoundException e) { /* Es esta misma app. */ }
        nota(Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ". Gafas " + version + (Ia.medida.isEmpty() ? "" : ". La voz de IA tardó " + Ia.medida + " en empezar"));
        nota("Voces de IA: Supertonic 3, de Supertone, con licencia Open RAIL-M, y sherpa-onnx, con licencia Apache 2.0.");
    }

    // Acciones

    private void pedir(String q) {
        if (!ajustes.activo()) decir("Primero activa la app en Al encender");
        else if (ajustes.soloGafas() && Servicio.gafas(this) == null) decir("Conecta las gafas");
        else Servicio.orden(this, q);
    }
    private void decir(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }
    private void abrir(Intent i) { try { startActivity(i); } catch (RuntimeException e) { decir("Tu móvil no tiene esa pantalla"); } }
    private boolean tiene(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }
    private void ponerBoton(String q) { ajustes.p.edit().putString("boton", q).apply(); Orden.preparar(this, !q.isEmpty()); pintar(); }

    /** Nombre de cada app que responde a algo, por orden alfabético. */
    private TreeMap<String, String> apps(Intent i) {
        TreeMap<String, String> r = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<ResolveInfo> l = Intent.ACTION_MAIN.equals(i.getAction()) ? getPackageManager().queryIntentActivities(i, 0) : getPackageManager().queryBroadcastReceivers(i, 0);
        for (ResolveInfo x : l) if (!x.activityInfo.packageName.equals(getPackageName())) r.put(Avisos.app(this, x.activityInfo.packageName), x.activityInfo.packageName);
        return r;
    }

    private void elegirUna(String t, TreeMap<String, String> m, Consumer<String> f) {
        String[] n = m.keySet().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle(t).setItems(n, (d, i) -> f.accept(m.get(n[i]))).show();
    }

    private void aplicacion(String t, String clave, String ninguna, Intent cuales) {
        String v = ajustes.p.getString(clave, "");
        fila(t, v.isEmpty() ? ninguna : Avisos.app(this, v), () -> {
            TreeMap<String, String> m = apps(cuales);
            m.put(ninguna, "");
            elegirUna(t, m, x -> { ajustes.p.edit().putString(clave, x).apply(); pintar(); });
        });
    }

    /** Cada toque guarda la voz y la hace sonar, para compararlas sin salir. */
    private void elegirVoz() {
        if (!ajustes.activo() || Servicio.vivo == null) { decir("Primero activa la app"); return; }
        List<String> n = new ArrayList<>(), v = new ArrayList<>();
        n.add("La del móvil");
        v.add("");
        if (Ia.hay(this)) for (int i = 0; i < Ia.VOCES; i++) { n.add("IA " + (i + 1) + (i < 5 ? ", aguda" : ", grave")); v.add("ia:" + i); }
        int k = 0;
        for (Voice x : Servicio.vivo.voz.voces()) { n.add("Móvil " + ++k + ", " + x.getLocale().getDisplayCountry(new Locale("es"))); v.add(x.getName()); }
        new AlertDialog.Builder(this).setTitle("Toca una para oírla").setSingleChoiceItems(n.toArray(new String[0]), Math.max(0, v.indexOf(ajustes.p.getString("voz", ""))), (d, i) -> {
            ajustes.p.edit().putString("voz", v.get(i)).apply();
            pedir("muestra");
        }).setPositiveButton("Listo", null).setOnDismissListener(d -> pintar()).show();
    }

    private void elegirApps() {
        TreeMap<String, String> m = apps(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER));
        Set<String> si = ajustes.apps();
        String[] n = m.keySet().toArray(new String[0]);
        boolean[] b = new boolean[n.length];
        for (int i = 0; i < n.length; i++) b[i] = si.contains(m.get(n[i]));
        new AlertDialog.Builder(this).setTitle("Apps que se leen")
                .setMultiChoiceItems(n, b, (d, i, x) -> { if (x) si.add(m.get(n[i])); else si.remove(m.get(n[i])); })
                .setPositiveButton("Guardar", (d, i) -> { ajustes.poner("apps", new JSONArray(si)); pintar(); }).setNegativeButton("Cancelar", null).show();
    }

    // Piezas

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private LinearLayout columna() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private void titulo(String t) { texto(lista, t, 28, tinta, true, 4); }
    private void seccion(String t) { texto(lista, t, 20, tinta, true, 28); }
    private void nota(String t) { texto(lista, t, 15, suave, false, 2); }

    private TextView texto(LinearLayout donde, String t, int tam, int color, boolean negrita, int arriba) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(tam);
        v.setTextColor(color);
        if (negrita) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, dp(arriba), 0, dp(4));
        donde.addView(v);
        return v;
    }

    private Button boton(LinearLayout donde, String t, Runnable r) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(tinta);
        b.setBackgroundTintList(ColorStateList.valueOf(fondo));
        b.setMinHeight(dp(48));
        b.setOnClickListener(v -> r.run());
        donde.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private void interruptor(String t, boolean si, Consumer<Boolean> f) {
        Switch s = new Switch(this);
        s.setText(t);
        s.setTextSize(18);
        s.setTextColor(tinta);
        s.setMinHeight(dp(56));
        s.setChecked(si);
        s.setOnCheckedChangeListener((CompoundButton v, boolean x) -> f.accept(x));
        lista.addView(s);
    }
    private void opcion(String t, String k) { interruptor(t, ajustes.si(k), si -> { ajustes.poner(k, si); if (k.equals("tiempo")) pintar(); }); }

    private SeekBar barra(int min, int max, int valor, String t, IntConsumer f) {
        SeekBar s = new SeekBar(this);
        s.setMax(max - min);
        s.setProgress(valor - min);
        s.setContentDescription(t);
        s.setMinimumHeight(dp(48));
        s.setProgressTintList(ColorStateList.valueOf(ambar));
        s.setThumbTintList(ColorStateList.valueOf(ambar));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar x, int v, boolean u) { if (u) f.accept(v + min); }
            @Override public void onStartTrackingTouch(SeekBar x) { }
            @Override public void onStopTrackingTouch(SeekBar x) { }
        });
        lista.addView(s);
        return s;
    }

    private void control(String t, int min, int max, int valor, IntFunction<String> como, IntConsumer f) {
        TextView n = texto(lista, t + ": " + como.apply(valor), 18, tinta, false, 12);
        barra(min, max, valor, t, v -> { f.accept(v); n.setText(t + ": " + como.apply(v)); });
    }
    private void parte(String t, String k, IntConsumer despues) { control(t, 0, 100, ajustes.num(k), v -> v + " %", v -> { ajustes.poner(k, v); despues.accept(v); }); }

    private void fila(String t, String valor, Runnable r) {
        TextView v = texto(lista, t + "\n" + valor, 18, tinta, false, 10);
        android.text.SpannableString s = new android.text.SpannableString(v.getText());
        s.setSpan(new android.text.style.ForegroundColorSpan(ambar), t.length(), s.length(), 0);
        s.setSpan(new android.text.style.RelativeSizeSpan(.85f), t.length(), s.length(), 0);
        v.setText(s);
        v.setMinHeight(dp(56));
        v.setOnClickListener(x -> r.run());
    }
    private void elegir(String t, String[] n, int cual, IntConsumer f) {
        fila(t, n[Math.max(0, cual)], () -> new AlertDialog.Builder(this).setTitle(t).setSingleChoiceItems(n, cual, (d, i) -> { d.dismiss(); f.accept(i); pintar(); }).show());
    }
    private void paso(String t, boolean listo, String que, Runnable r) { fila(t, listo ? "Listo" : que, r); }

    private void escribir(String t, String valor, String pista, int max, Consumer<String> f) {
        texto(lista, t, 18, tinta, false, 12);
        EditText e = new EditText(this);
        e.setText(valor);
        e.setHint(pista);
        e.setContentDescription(t);
        e.setSingleLine(true);
        e.setTextColor(tinta);
        e.setHintTextColor(suave);
        e.setMinHeight(dp(48));
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { f.accept(s.toString()); }
        });
        lista.addView(e);
    }
}
