package io.github.dyeicob.gafas;

import android.Manifest;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

public class Pantalla extends Activity {
    private Ajustes ajustes;
    private LinearLayout lista;
    private TextView estado, conexion;
    private int tinta, suave, ambar;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ajustes = new Ajustes(this);
        boolean noche = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int cielo = noche ? 0xff10202b : 0xffdfe8ef;
        tinta = noche ? 0xffeaf1f6 : 0xff14232e;
        suave = noche ? 0xffa5b8c5 : 0xff4a606e;
        ambar = noche ? 0xffffb62e : 0xffa86400;
        getWindow().setStatusBarColor(cielo);
        getWindow().setNavigationBarColor(cielo);
        if (!noche) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        lista.setPadding(dp(20), dp(24), dp(20), dp(32));
        ScrollView v = new ScrollView(this);
        v.setBackgroundColor(cielo);
        v.addView(lista);
        setContentView(v);

        texto("Gafas", 30, tinta, true, 0);
        estado = texto("", 18, ambar, true, 8);
        conexion = texto("", 15, suave, false, 2);

        interruptor("Bajar el sonido", ajustes.activo(), (x, si) -> {
            ajustes.p.edit().putBoolean("activo", si).apply();
            if (si) Servicio.arrancar(this); // Al apagarlo, el servicio lo ve en los ajustes y se cierra solo.
        });
        control("Cuánto baja todo", "bajada", ajustes.bajada(), 30);
        control("Cuánto recorta voces y agudos", "agudos", ajustes.agudos(), 12);
        texto("Es lo que más se oye desde fuera. Si la música te suena apagada, bájalo.", 15, suave, false, 0);
        interruptor("Solo con las gafas conectadas", ajustes.soloGafas(), (x, si) -> ajustes.p.edit().putBoolean("soloGafas", si).apply());

        texto("Si no notas diferencia", 20, tinta, true, 28);
        texto("Con música puesta, prueba otro método. No todos funcionan en todos los móviles.", 15, suave, false, 2);
        RadioGroup g = new RadioGroup(this);
        String[] metodos = {"Método 1", "Método 2 (baja 15 dB como mucho)", "Método 3 (cierra y abre la app de música)"};
        for (int i = 0; i < metodos.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(i + 1);
            r.setText(metodos[i]);
            r.setTextSize(17);
            r.setTextColor(tinta);
            r.setButtonTintList(ColorStateList.valueOf(ambar));
            r.setMinHeight(dp(48));
            g.addView(r);
        }
        g.check(ajustes.metodo() + 1);
        g.setOnCheckedChangeListener((x, id) -> ajustes.p.edit().putInt("metodo", id - 1).apply());
        lista.addView(g);
        texto(Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE, 14, suave, false, 24);

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        if (ajustes.activo()) Servicio.arrancar(this);
    }

    @Override protected void onResume() { super.onResume(); Servicio.alCambiar = this::pintar; pintar(); }
    @Override protected void onPause() { super.onPause(); Servicio.alCambiar = null; }

    private void pintar() {
        estado.setText(Servicio.estado);
        String n = Servicio.gafas(getSystemService(AudioManager.class));
        conexion.setText(n == null ? "Las gafas no están conectadas" : "Conectadas: " + n);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView texto(String t, int tam, int color, boolean negrita, int arriba) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(tam);
        v.setTextColor(color);
        if (negrita) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, dp(arriba), 0, dp(4));
        lista.addView(v);
        return v;
    }

    private void interruptor(String t, boolean si, CompoundButton.OnCheckedChangeListener l) {
        Switch s = new Switch(this);
        s.setText(t);
        s.setTextSize(18);
        s.setTextColor(tinta);
        s.setMinHeight(dp(64));
        s.setChecked(si);
        s.setOnCheckedChangeListener(l);
        lista.addView(s);
    }

    private void control(String t, String clave, int valor, int maximo) {
        TextView n = texto(t + ": " + valor + " dB", 18, tinta, false, 12);
        SeekBar s = new SeekBar(this);
        s.setMax(maximo);
        s.setProgress(valor);
        s.setContentDescription(t);
        s.setMinimumHeight(dp(48));
        s.setProgressTintList(ColorStateList.valueOf(ambar));
        s.setThumbTintList(ColorStateList.valueOf(ambar));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar x, int v, boolean u) {
                n.setText(t + ": " + v + " dB");
                ajustes.p.edit().putInt(clave, v).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar x) { }
            @Override public void onStopTrackingTouch(SeekBar x) { }
        });
        lista.addView(s);
    }
}
