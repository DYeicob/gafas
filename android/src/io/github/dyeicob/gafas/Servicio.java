package io.github.dyeicob.gafas;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Vigila si las gafas están conectadas y, solo entonces, baja el sonido. */
public class Servicio extends Service {
    static final String CANAL = "estado", ETIQUETA = "Gafas";
    static volatile String estado = "Apagado";
    /** La pantalla, si está abierta. */
    static Runnable alCambiar;

    private final Handler hilo = new Handler(Looper.getMainLooper());
    private final Map<Integer, Efecto> efectos = new HashMap<>();
    private final Set<Integer> sesiones = new HashSet<>();
    private Ajustes ajustes;
    private AudioManager audio;
    private int metodoPuesto = -1;

    private final Runnable rehacer = () -> { soltar(); aplicar(); };
    private final SharedPreferences.OnSharedPreferenceChangeListener cambios = (p, k) -> aplicar();
    private final AudioDeviceCallback dispositivos = new AudioDeviceCallback() {
        // Al cambiar la salida, Android tarda un poco en mover el sonido: se rehace cuando ya está en su sitio.
        private void cambio() { aplicar(); hilo.removeCallbacks(rehacer); hilo.postDelayed(rehacer, 1500); }
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { cambio(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { cambio(); }
    };
    private final BroadcastReceiver reproductores = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int s = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0);
            if (s <= 0) return;
            if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(i.getAction())) sesiones.add(s);
            else { sesiones.remove(s); Efecto e = efectos.remove(s); if (e != null) e.soltar(); }
            aplicar();
        }
    };

    static void arrancar(Context c) { c.startForegroundService(new Intent(c, Servicio.class)); }

    /** Nombre de las gafas si están conectadas; si no, null. */
    static String gafas(AudioManager a) {
        for (AudioDeviceInfo d : a.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            String n = String.valueOf(d.getProductName());
            boolean bluetooth = d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || d.getType() == 26 || d.getType() == 27; // 26 y 27: Bluetooth LE.
            if (bluetooth && n.toLowerCase().matches(".*(oho|sunshine).*")) return n;
        }
        return null;
    }

    @Override public void onCreate() {
        ajustes = new Ajustes(this);
        audio = getSystemService(AudioManager.class);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CANAL, "Estado de las gafas", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, aviso());
        IntentFilter f = new IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        f.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        registerReceiver(reproductores, f);
        audio.registerAudioDeviceCallback(dispositivos, hilo);
        ajustes.p.registerOnSharedPreferenceChangeListener(cambios);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        startForeground(1, aviso());
        aplicar();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        hilo.removeCallbacks(rehacer);
        ajustes.p.unregisterOnSharedPreferenceChangeListener(cambios);
        audio.unregisterAudioDeviceCallback(dispositivos);
        unregisterReceiver(reproductores);
        soltar();
        decir("Apagado");
    }

    @Override public IBinder onBind(Intent i) { return null; }

    private void soltar() {
        for (Efecto e : efectos.values()) e.soltar();
        efectos.clear();
    }

    private void aplicar() {
        if (!ajustes.activo()) { stopSelf(); return; }
        String nombre = gafas(audio);
        if (ajustes.soloGafas() && nombre == null) { soltar(); decir("Esperando a las gafas"); return; }
        int metodo = ajustes.metodo();
        if (metodo != metodoPuesto) { soltar(); metodoPuesto = metodo; }
        Set<Integer> donde = new HashSet<>();
        if (metodo == Ajustes.POR_APP) donde.addAll(sesiones); else donde.add(0);
        boolean fallo = false;
        for (int s : donde) {
            try {
                Efecto e = efectos.get(s);
                if (e == null) efectos.put(s, new Efecto(s, metodo == Ajustes.ECUALIZADOR, ajustes.bajada(), ajustes.agudos()));
                else e.ajustar(ajustes.bajada(), ajustes.agudos());
            } catch (RuntimeException e) {
                Log.w(ETIQUETA, "No se ha podido en la sesión " + s, e);
                Efecto roto = efectos.remove(s);
                if (roto != null) roto.soltar();
                fallo = true;
            }
        }
        if (!efectos.isEmpty()) decir("Bajando el sonido " + ajustes.bajada() + " dB");
        else if (fallo) decir("Este método no funciona en tu móvil. Prueba otro.");
        else decir("Cierra tu app de música y vuelve a abrirla");
    }

    private void decir(String e) {
        if (!e.equals(estado)) Log.i(ETIQUETA, "estado: " + e);
        estado = e;
        if (ajustes.activo()) getSystemService(NotificationManager.class).notify(1, aviso());
        if (alCambiar != null) alCambiar.run();
    }

    private Notification aviso() {
        return new Notification.Builder(this, CANAL).setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentTitle("Gafas").setContentText(estado).setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Pantalla.class), PendingIntent.FLAG_IMMUTABLE)).build();
    }
}
