package io.github.dyeicob.gafas;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Las gafas: cada cristal se llena según el volumen de lo que habla y de la música. */
final class Dibujo extends View {
    private final Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int tinta, cristal, ambar;
    private final String que;
    private int voz, musica;

    Dibujo(Context c, int tinta, int cristal, int ambar, String que) { super(c); this.que = que; this.tinta = tinta; this.cristal = cristal; this.ambar = ambar; }

    void niveles(int voz, int musica) {
        this.voz = voz;
        this.musica = musica;
        setContentDescription(que + " al " + voz + " %, música al " + musica + " %");
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) { int a = MeasureSpec.getSize(w); setMeasuredDimension(a, a * 140 / 350); }

    @Override protected void onDraw(Canvas c) {
        c.scale(getWidth() / 350f, getWidth() / 350f);
        lente(c, 26, voz, que);
        lente(c, 200, musica, "música");
        c.drawArc(new RectF(148, 38, 202, 74), 200, 140, false, q);
        c.drawLine(28, 38, 8, 30, q);
        c.drawLine(322, 38, 342, 30, q);
    }

    private void lente(Canvas c, float x, int nivel, String que) {
        Path p = new Path();
        p.addRoundRect(new RectF(x, 28, x + 124, 120), new float[]{16, 16, 16, 16, 40, 40, 40, 40}, Path.Direction.CW);
        c.save();
        c.clipPath(p);
        q.setStyle(Paint.Style.FILL);
        q.setColor(cristal);
        c.drawRect(x, 28, x + 124, 120, q);
        q.setColor(ambar);
        q.setAlpha(110);
        c.drawRect(x, 120 - .92f * nivel, x + 124, 120, q);
        c.restore();
        q.setColor(tinta);
        q.setTextAlign(Paint.Align.CENTER);
        q.setTextSize(24);
        q.setFakeBoldText(true);
        c.drawText(nivel + " %", x + 62, 76, q);
        q.setFakeBoldText(false);
        q.setTextSize(14);
        c.drawText(que, x + 62, 97, q);
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(5);
        q.setStrokeCap(Paint.Cap.ROUND);
        c.drawPath(p, q);
    }
}
