package io.github.dyeicob.gafas;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Mensajes que hay en la barra de notificaciones. No guarda ni envía ninguno. */
public class Avisos extends NotificationListenerService {
    static volatile Avisos vivo;
    /** Lo ya leído, para no repetirlo. Solo en memoria y como número, sin el texto. */
    private static final Map<Integer, Boolean> leidos = new LinkedHashMap<Integer, Boolean>() {
        private static final long serialVersionUID = 1;
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, Boolean> e) { return size() > 300; }
    };

    static ComponentName nombre(Context c) { return new ComponentName(c, Avisos.class); }
    /** Falso en la versión normal, que no lleva la lectura de mensajes en el manifiesto. */
    static boolean incluido(Context c) {
        try { return c.getPackageManager().getServiceInfo(nombre(c), 0) != null; } catch (PackageManager.NameNotFoundException e) { return false; }
    }
    static boolean permitido(Context c) {
        String l = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return l != null && Arrays.asList(l.split(":")).contains(nombre(c).flattenToString());
    }

    @Override public void onListenerConnected() { vivo = this; }
    @Override public void onListenerDisconnected() { vivo = null; }
    @Override public void onNotificationPosted(StatusBarNotification n) {
        if (Servicio.vivo != null) Servicio.vivo.llega(n);
    }

    /** Mensajes pendientes de las apps elegidas, del más antiguo al más nuevo. */
    List<String> pendientes(Ajustes a, boolean repetir) {
        List<String> r = new ArrayList<>();
        StatusBarNotification[] l;
        try { l = getActiveNotifications(); } catch (RuntimeException e) { return r; }
        if (l == null) return r;
        Arrays.sort(l, (x, y) -> Long.compare(x.getPostTime(), y.getPostTime()));
        for (StatusBarNotification n : l) {
            String t = texto(this, a, n, repetir);
            if (t != null) r.add(t);
        }
        return r.size() > 10 ? r.subList(r.size() - 10, r.size()) : r;
    }

    /** Lo que hay que decir, o null si no toca leerlo. */
    static String texto(Context c, Ajustes a, StatusBarNotification s, boolean repetir) {
        Notification n = s.getNotification();
        if (!a.apps().contains(s.getPackageName()) || (n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_GROUP_SUMMARY)) != 0) return null;
        if (n.category != null && Arrays.asList(Notification.CATEGORY_CALL, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE).contains(n.category)) return null;
        CharSequence quien = n.extras.getCharSequence(Notification.EXTRA_TITLE), que = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        if (quien == null && que == null) return null;
        int huella = (s.getKey() + "|" + quien + "|" + que).hashCode();
        synchronized (leidos) { if (leidos.put(huella, true) != null && !repetir) return null; }
        String app = app(c, s.getPackageName());
        if (a.si("soloQuien") || que == null) return app + ", " + (quien == null ? "un mensaje" : quien) + ".";
        String t = que.toString().replaceAll("https?://\\S+", "un enlace");
        return app + ", " + (quien == null ? "" : quien + ": ") + (t.length() > 300 ? t.substring(0, 300) + "…" : t);
    }

    static String app(Context c, String paquete) {
        PackageManager m = c.getPackageManager();
        try { return m.getApplicationLabel(m.getApplicationInfo(paquete, 0)).toString(); } catch (PackageManager.NameNotFoundException e) { return paquete; }
    }
}
