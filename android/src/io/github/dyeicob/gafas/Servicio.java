package io.github.dyeicob.gafas;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.audiofx.AudioEffect;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.CalendarContract;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.view.KeyEvent;
import java.text.DateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Vigila si las gafas están conectadas y, solo entonces, hace todo lo demás. */
public class Servicio extends Service {
    static final String CANAL = "estado", ETIQUETA = "Gafas";
    private static final String BATERIA = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED", VOLUMEN = "android.media.VOLUME_CHANGED_ACTION";
    static volatile Servicio vivo;
    static volatile String estado = "Apagada";
    /** La pantalla, si está abierta. */
    static Runnable alCambiar;

    final Handler hilo = new Handler(Looper.getMainLooper());
    AudioManager audio;
    private final Map<Integer, Efecto> efectos = new HashMap<>();
    private final Set<Integer> sesiones = new HashSet<>();
    private Ajustes ajustes;
    Voz voz;
    private int metodoPuesto = -1, perfilPuesto = -1;
    private boolean mensajes, hablando, conectadas, avisadaBateria, pitando;
    private String tiempo;
    private AudioTrack tono;

    private final Runnable rehacer = () -> { soltar(); aplicar(); };
    private final Runnable saludar = this::alConectar;
    private final SharedPreferences.OnSharedPreferenceChangeListener cambios = (p, k) -> { aplicar(); if ("volLlamada".equals(k)) llamada(); };
    private final AudioDeviceCallback dispositivos = new AudioDeviceCallback() {
        // Al cambiar la salida, Android tarda un poco en mover el sonido: se rehace cuando ya está en su sitio.
        private void cambio() { aplicar(); hilo.removeCallbacks(rehacer); hilo.postDelayed(rehacer, 1500); }
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { cambio(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { cambio(); }
    };
    private final BroadcastReceiver sucesos = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = String.valueOf(i.getAction());
            if (a.equals(VOLUMEN)) { limitar(); return; }
            if (a.equals(BATERIA)) { bateriaBaja(); return; }
            if (a.equals(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) { hilo.removeCallbacks(saludar); voz.cancelar(); return; }
            int s = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0);
            if (s <= 0) return;
            if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(a)) sesiones.add(s);
            else { sesiones.remove(s); Efecto e = efectos.remove(s); if (e != null) e.soltar(); }
            aplicar();
        }
    };

    /** Arranca el servicio si hace falta y le pide algo (null: nada más). */
    static void orden(Context c, String que) { c.startForegroundService(new Intent(c, Servicio.class).setAction(que)); }

    static boolean esBluetooth(AudioDeviceInfo d) {
        return d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || d.getType() == 26 || d.getType() == 27; // 26 y 27: Bluetooth LE.
    }

    /** Nombre de las gafas si están conectadas; si no, null. */
    static String gafas(Context c) {
        String mias = new Ajustes(c).p.getString("misGafas", "");
        for (AudioDeviceInfo d : c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            String n = String.valueOf(d.getProductName());
            if (esBluetooth(d) && (mias.isEmpty() ? n.toLowerCase().matches(".*(oho|sunshine).*") : n.equals(mias))) return n;
        }
        return null;
    }

    /** Batería de las gafas, o -1 si no se sabe. */
    static int bateriaGafas(Context c) {
        String n = gafas(c);
        if (n == null || (Build.VERSION.SDK_INT >= 31 && c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)) return -1;
        try {
            for (BluetoothDevice d : c.getSystemService(BluetoothManager.class).getAdapter().getBondedDevices())
                if (n.equals(d.getName())) {
                    int b = (Integer) BluetoothDevice.class.getMethod("getBatteryLevel").invoke(d); // Sin método público en Android.
                    if (b >= 0 && b <= 100) return b;
                }
        } catch (ReflectiveOperationException | RuntimeException e) { Log.w(ETIQUETA, "sin batería de las gafas: " + e); }
        return -1;
    }

    @Override public void onCreate() {
        vivo = this;
        ajustes = new Ajustes(this);
        audio = getSystemService(AudioManager.class);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CANAL, "Estado de las gafas", NotificationManager.IMPORTANCE_LOW));
        mensajes = Avisos.incluido(this);
        startForeground(1, aviso());
        voz = new Voz(this);
        IntentFilter f = new IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        for (String a : new String[]{AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, AudioManager.ACTION_AUDIO_BECOMING_NOISY, VOLUMEN, BATERIA}) f.addAction(a);
        registerReceiver(sucesos, f);
        conectadas = gafas(this) != null; // Si ya estaban puestas al arrancar, no se saluda ni se pone música.
        audio.registerAudioDeviceCallback(dispositivos, hilo);
        // El sonido de la llamada pasa a las gafas un poco después de contestar: se repite por si acaso.
        if (Build.VERSION.SDK_INT >= 31) audio.addOnModeChangedListener(getMainExecutor(), m -> { hilo.postDelayed(this::llamada, 500); hilo.postDelayed(this::llamada, 2500); });
        ajustes.p.registerOnSharedPreferenceChangeListener(cambios);
        // Android a veces suelta la lectura de mensajes al actualizar o cerrar la app.
        if (Avisos.vivo == null && Avisos.permitido(this)) NotificationListenerService.requestRebind(Avisos.nombre(this));
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        startForeground(1, aviso());
        aplicar();
        if (i != null && i.getAction() != null && ajustes.activo()) atender(i.getAction());
        return START_STICKY;
    }

    @Override public void onDestroy() {
        vivo = null;
        hilo.removeCallbacksAndMessages(null);
        ajustes.p.unregisterOnSharedPreferenceChangeListener(cambios);
        audio.unregisterAudioDeviceCallback(dispositivos);
        unregisterReceiver(sucesos);
        callar();
        voz.cerrar();
        soltar();
        decirEstado("Apagada");
    }

    @Override public IBinder onBind(Intent i) { return null; }

    /** Con «Solo con las gafas» apagado, el altavoz del móvil cuenta como si fueran las gafas. */
    boolean puestas() { return !ajustes.soloGafas() || gafas(this) != null; }
    boolean puedeSonar() { return puestas() && audio.getMode() == AudioManager.MODE_NORMAL; } // Nunca encima de una llamada.

    // Sonido

    private void soltar() {
        for (Efecto e : efectos.values()) e.soltar();
        efectos.clear();
    }

    private void aplicar() {
        if (!ajustes.activo()) { stopSelf(); return; }
        boolean ahora = gafas(this) != null;
        if (ahora != conectadas) {
            conectadas = ahora;
            hilo.removeCallbacks(saludar);
            if (ahora) {
                avisadaBateria = false;
                mirarTiempo();
                voz.calentar();
                hilo.postDelayed(saludar, 2000);
            } else {
                ajustes.p.edit().putLong("ultimaVez", System.currentTimeMillis()).apply();
                callar();
                voz.cancelar();
            }
        }
        if (!puestas()) { soltar(); decirEstado("Esperando a las gafas"); return; }
        if (perfilPuesto != ajustes.actual()) {
            if (perfilPuesto >= 0) volumen(ajustes.num("volMusica"));
            perfilPuesto = ajustes.actual();
        }
        limitar();
        if (pitando) { soltar(); return; }
        int metodo = ajustes.metodo();
        if (metodo != metodoPuesto) { soltar(); metodoPuesto = metodo; }
        Set<Integer> donde = new HashSet<>();
        if (metodo == Ajustes.POR_APP) donde.addAll(sesiones); else donde.add(0);
        boolean fallo = false;
        for (int s : donde) {
            try {
                Efecto e = efectos.get(s);
                if (e == null) efectos.put(s, new Efecto(s, ajustes, hablando)); else e.ajustar(ajustes, hablando);
            } catch (RuntimeException e) {
                Log.w(ETIQUETA, "No se ha podido en la sesión " + s, e);
                Efecto roto = efectos.remove(s);
                if (roto != null) roto.soltar();
                fallo = true;
            }
        }
        if (!efectos.isEmpty()) decirEstado("Perfil " + ajustes.txt("nombre") + ", sonido " + ajustes.num("bajada") + " dB más bajo");
        else if (fallo) decirEstado("Este método de sonido no funciona en tu móvil. Prueba otro.");
        else decirEstado("Cierra tu app de música y vuelve a abrirla");
    }

    void hablar(boolean si) { if (hablando != si) { hablando = si; aplicar(); } }

    /** Pone el volumen en tanto por ciento, sin pasar del tope. */
    void volumen(int parte) {
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), v = Math.round(Math.min(parte, ajustes.tope()) * max / 100f);
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, parte > 0 ? Math.max(1, v) : 0, 0);
    }

    /** Volumen elegido para las llamadas. Solo durante una llamada, y nunca si no se ha tocado el control. */
    private void llamada() {
        int parte = ajustes.p.getInt("volLlamada", -1), modo = audio.getMode();
        if (parte < 0 || !puestas() || (modo != AudioManager.MODE_IN_CALL && modo != AudioManager.MODE_IN_COMMUNICATION)) return;
        // El 6 es el canal de llamadas por Bluetooth: en muchos móviles baja más que el normal. En otros ya no existe.
        for (int canal : new int[]{AudioManager.STREAM_VOICE_CALL, 6}) {
            try {
                int max = audio.getStreamMaxVolume(canal), min = Build.VERSION.SDK_INT >= 28 && canal != 6 ? audio.getStreamMinVolume(canal) : 0;
                audio.setStreamVolume(canal, min + Math.round(parte * (max - min) / 100f), 0);
                Log.i(ETIQUETA, "llamada: canal " + canal + " a " + audio.getStreamVolume(canal) + " de " + max);
            } catch (RuntimeException e) { Log.i(ETIQUETA, "llamada: canal " + canal + " no se puede"); }
        }
    }

    private void limitar() {
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), tope = Math.max(1, Math.round(ajustes.tope() * max / 100f));
        if (!pitando && puestas() && audio.getStreamVolume(AudioManager.STREAM_MUSIC) > tope) audio.setStreamVolume(AudioManager.STREAM_MUSIC, tope, 0);
        if (alCambiar != null) alCambiar.run();
    }

    // Lo que pasa al encenderlas

    private void mirarTiempo() {
        tiempo = null;
        if (ajustes.si("tiempo")) new Thread(() -> { String t = Tiempo.mirar(ajustes); hilo.post(() -> tiempo = t); }).start();
    }

    private void alConectar() {
        int v = ajustes.num("volVoz");
        voz.decir("saludo", v, () -> ajustes.txt("saludo"));
        if (ajustes.si("bateriaGafas")) voz.decir("batería de las gafas", v, this::fraseGafas);
        if (ajustes.si("bateria")) voz.decir("batería del móvil", v, this::fraseMovil);
        if (ajustes.si("agenda")) voz.decir("agenda", v, this::agenda);
        if (ajustes.txt("mensajes").equals("encender")) leer(false);
        if (ajustes.si("tiempo")) voz.decir("tiempo", v, () -> tiempo);
        voz.hacer("volumen de la música", () -> volumen(ajustes.num("volMusica")));
        if (ajustes.si("musica")) voz.hacer("reproducir", this::reproducir);
    }

    private String fraseGafas() { int b = bateriaGafas(this); return b < 0 ? null : "Gafas al " + b + " por ciento."; }
    private String fraseMovil() { return "Móvil al " + getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " por ciento."; }

    private void bateriaBaja() {
        int b = bateriaGafas(this);
        if (alCambiar != null) alCambiar.run();
        if (b < 0 || b > 20 || avisadaBateria || !conectadas || !ajustes.si("bateriaGafas")) return;
        avisadaBateria = true;
        voz.decir("batería baja", ajustes.num("volVoz"), () -> "Queda poca batería en las gafas: " + b + " por ciento.");
    }

    private String agenda() {
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null;
        Calendar fin = Calendar.getInstance();
        fin.set(Calendar.HOUR_OF_DAY, 23);
        fin.set(Calendar.MINUTE, 59);
        long ya = System.currentTimeMillis();
        Uri.Builder u = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(u, ya);
        ContentUris.appendId(u, fin.getTimeInMillis());
        StringBuilder r = new StringBuilder();
        try (Cursor c = getContentResolver().query(u.build(), new String[]{CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY}, null, null, CalendarContract.Instances.BEGIN)) {
            for (int n = 0; c != null && n < 5 && c.moveToNext(); n++)
                r.append(c.getInt(2) == 1 ? "Hoy" : "A las " + hora(c.getLong(1))).append(", ").append(c.getString(0)).append(". ");
        }
        return r.toString();
    }

    static String hora(long t) { return DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(t)); }

    /** Lee lo pendiente. Si lo pide el usuario, repite lo ya leído y avisa si no hay nada. */
    private void leer(boolean pedido) {
        int v = ajustes.num("volMensajes");
        if (Avisos.vivo == null) {
            if (pedido && mensajes) voz.decir("falta permiso", v, () -> "Falta el permiso para leer los mensajes. Actívalo en Preparar.");
            return;
        }
        List<String> l = Avisos.vivo.pendientes(ajustes, pedido);
        if (l.isEmpty()) { if (pedido) voz.decir("sin mensajes", v, () -> "No tienes mensajes."); return; }
        voz.decir("aviso de mensajes", v, () -> l.size() == 1 ? "Tienes un mensaje." : "Tienes " + l.size() + " mensajes.");
        for (String t : l) voz.decir("mensaje", v, () -> t);
    }

    void llega(StatusBarNotification n) {
        if (!ajustes.activo() || !ajustes.txt("mensajes").equals("momento") || !puedeSonar()) return;
        String t = Avisos.texto(this, ajustes, n, false);
        if (t != null) voz.decir("mensaje", ajustes.num("volMensajes"), () -> t);
    }

    // Música

    private void tecla(int k) {
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, k));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, k));
    }

    /** Sigue con la app elegida o, si no hay ninguna, con la última que sonó. */
    private void reproducir() {
        if (audio.isMusicActive()) return;
        String app = ajustes.p.getString("appMusica", "");
        if (!app.isEmpty()) {
            if (Avisos.vivo != null) for (MediaController m : getSystemService(MediaSessionManager.class).getActiveSessions(Avisos.nombre(this)))
                if (m.getPackageName().equals(app)) { m.getTransportControls().play(); return; }
            Intent i = new Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(app);
            for (ResolveInfo r : getPackageManager().queryBroadcastReceivers(i, 0)) {
                i.setComponent(new ComponentName(app, r.activityInfo.name));
                for (int a : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) sendOrderedBroadcast(new Intent(i).putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(a, KeyEvent.KEYCODE_MEDIA_PLAY)), null);
                return;
            }
        }
        tecla(KeyEvent.KEYCODE_MEDIA_PLAY);
    }

    // Órdenes de la pantalla, el aviso y el botón de las gafas

    private void atender(String q) {
        if (q.equals("callar")) { callar(); aplicar(); return; }
        if (q.equals("perfil")) {
            ajustes.p.edit().putInt("actual", (ajustes.actual() + 1) % ajustes.perfiles().length()).apply();
            voz.decir("perfil", ajustes.num("volVoz"), () -> "Perfil " + ajustes.txt("nombre"));
            return;
        }
        if (!puestas()) return;
        switch (q) {
            case "probar": voz.cancelar(); mirarTiempo(); hilo.removeCallbacks(saludar); hilo.postDelayed(saludar, ajustes.si("tiempo") ? 1500 : 0); break;
            case "muestra": voz.cancelar(); voz.decir("muestra", ajustes.num("volVoz"), () -> "Hola, así suena mi voz en las gafas."); break;
            case "leer": leer(true); break;
            case "info": voz.decir("información", ajustes.num("volVoz"), () -> { String g = fraseGafas(); return "Son las " + hora(System.currentTimeMillis()) + ". " + (g == null ? "" : g + " ") + fraseMovil(); }); break;
            case "charla": tecla(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); break;
            case "anterior": tecla(KeyEvent.KEYCODE_MEDIA_PREVIOUS); break;
            case "siguiente": tecla(KeyEvent.KEYCODE_MEDIA_NEXT); break;
            case "menos": audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0); break;
            case "mas": audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0); break;
            case "pitar": pitar(); break;
            default: if (q.startsWith("tono:")) { String[] t = q.split(":"); callar(); sonar(Integer.parseInt(t[1]), Integer.parseInt(t[2]), 1.2f, .15f, false); }
        }
    }

    /** Un tono. Lado: -1 izquierdo, 1 derecho, 0 los dos. */
    private void sonar(int hz, int lado, float segundos, float nivel, boolean bucle) {
        int ritmo = 44100, n = Math.round(segundos * ritmo), borde = ritmo / 50;
        short[] m = new short[(bucle ? 2 : 1) * n * 2]; // En bucle, la segunda mitad es silencio.
        for (int i = 0; i < n; i++) {
            double x = Math.sin(2 * Math.PI * hz * i / ritmo) * nivel * Short.MAX_VALUE * Math.min(1, Math.min(i, n - i) / (double) borde);
            if (lado <= 0) m[2 * i] = (short) x;
            if (lado >= 0) m[2 * i + 1] = (short) x;
        }
        tono = new AudioTrack.Builder().setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(m.length * 2)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(ritmo).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()).build();
        tono.write(m, 0, m.length);
        if (bucle) tono.setLoopPoints(0, m.length / 2, -1);
        tono.play();
        Log.i(ETIQUETA, "paso: tono");
    }

    static boolean pitan() { return vivo != null && vivo.pitando; }

    /** Pitido fuerte para encontrarlas: sin bajar el sonido y a todo volumen hasta que se para. */
    private void pitar() {
        if (pitando) { callar(); aplicar(); return; }
        callar();
        pitando = true;
        soltar();
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0);
        sonar(2600, 0, .3f, .6f, true);
        decirEstado("Pitando. No te pongas las gafas.");
    }

    private void callar() {
        if (tono != null) { tono.release(); tono = null; }
        if (!pitando) return;
        pitando = false;
        if (puestas()) volumen(ajustes.num("volMusica"));
    }

    // Aviso fijo

    private void decirEstado(String e) {
        if (!e.equals(estado)) Log.i(ETIQUETA, "estado: " + e);
        boolean igual = e.equals(estado);
        estado = e;
        if (!igual && ajustes.activo()) getSystemService(NotificationManager.class).notify(1, aviso());
        if (alCambiar != null) alCambiar.run();
    }

    private Notification.Action boton(String t, String q) {
        return new Notification.Action.Builder(null, t, PendingIntent.getForegroundService(this, q.hashCode(), new Intent(this, Servicio.class).setAction(q), PendingIntent.FLAG_IMMUTABLE)).build();
    }

    private Notification aviso() {
        Notification.Builder b = new Notification.Builder(this, CANAL).setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentTitle("Gafas").setContentText(estado).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(boton("Bajar volumen", "menos")).addAction(boton("Otro perfil", "perfil"))
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Pantalla.class), PendingIntent.FLAG_IMMUTABLE));
        if (mensajes) b.addAction(boton("Leer mensajes", "leer"));
        return b.build();
    }
}
