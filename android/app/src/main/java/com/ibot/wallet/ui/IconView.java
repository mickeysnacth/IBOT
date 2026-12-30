package com.ibot.wallet.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Small hand-drawn vector icons so the app needs no icon library. */
public class IconView extends View {
    public static final int HOME = 0;
    public static final int SEND = 1;
    public static final int RECEIVE = 2;
    public static final int ACTIVITY = 3;
    public static final int MORE = 4;
    public static final int LOCK = 5;
    public static final int COPY = 6;
    public static final int SHARE = 7;
    public static final int CHEVRON = 8;
    public static final int BACK = 9;
    public static final int REFRESH = 10;
    public static final int CHECK = 11;
    public static final int SHIELD = 12;
    public static final int BELL = 13;
    public static final int DIR = 14;

    private final int kind;
    private int color = Ui.MUTED;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public IconView(Context c, int kind, int sizeDp, int color) {
        super(c);
        this.kind = kind;
        this.color = color;
        paint.setColor(color);
        setLayoutParams(new android.view.ViewGroup.LayoutParams(Ui.dp(c, sizeDp), Ui.dp(c, sizeDp)));
    }

    public void setColor(int color) {
        this.color = color;
        paint.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f;
        float cy = h / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(s * 0.075f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        switch (kind) {
            case HOME: {
                Path p = new Path();
                p.moveTo(cx - s * 0.30f, cy + s * 0.02f);
                p.lineTo(cx, cy - s * 0.28f);
                p.lineTo(cx + s * 0.30f, cy + s * 0.02f);
                p.moveTo(cx - s * 0.22f, cy);
                p.lineTo(cx - s * 0.22f, cy + s * 0.28f);
                p.lineTo(cx + s * 0.22f, cy + s * 0.28f);
                p.lineTo(cx + s * 0.22f, cy);
                canvas.drawPath(p, paint);
                break;
            }
            case SEND: {
                canvas.drawLine(cx - s * 0.26f, cy + s * 0.26f, cx + s * 0.24f, cy - s * 0.24f, paint);
                canvas.drawLine(cx - s * 0.04f, cy - s * 0.24f, cx + s * 0.24f, cy - s * 0.24f, paint);
                canvas.drawLine(cx + s * 0.24f, cy - s * 0.24f, cx + s * 0.24f, cy + s * 0.04f, paint);
                break;
            }
            case RECEIVE: {
                canvas.drawLine(cx + s * 0.26f, cy - s * 0.26f, cx - s * 0.24f, cy + s * 0.24f, paint);
                canvas.drawLine(cx + s * 0.04f, cy + s * 0.24f, cx - s * 0.24f, cy + s * 0.24f, paint);
                canvas.drawLine(cx - s * 0.24f, cy + s * 0.24f, cx - s * 0.24f, cy - s * 0.04f, paint);
                break;
            }
            case ACTIVITY: {
                canvas.drawLine(cx - s * 0.30f, cy - s * 0.18f, cx + s * 0.30f, cy - s * 0.18f, paint);
                canvas.drawLine(cx - s * 0.30f, cy, cx + s * 0.10f, cy, paint);
                canvas.drawLine(cx - s * 0.30f, cy + s * 0.18f, cx + s * 0.22f, cy + s * 0.18f, paint);
                break;
            }
            case MORE: {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx - s * 0.24f, cy, s * 0.075f, paint);
                canvas.drawCircle(cx, cy, s * 0.075f, paint);
                canvas.drawCircle(cx + s * 0.24f, cy, s * 0.075f, paint);
                break;
            }
            case LOCK: {
                RectF body = new RectF(cx - s * 0.24f, cy - s * 0.04f, cx + s * 0.24f, cy + s * 0.30f);
                canvas.drawRoundRect(body, s * 0.06f, s * 0.06f, paint);
                RectF arc = new RectF(cx - s * 0.15f, cy - s * 0.32f, cx + s * 0.15f, cy + s * 0.02f);
                canvas.drawArc(arc, 180, 180, false, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx, cy + s * 0.13f, s * 0.045f, paint);
                break;
            }
            case COPY: {
                RectF back = new RectF(cx - s * 0.28f, cy - s * 0.26f, cx + s * 0.14f, cy + s * 0.16f);
                canvas.drawRoundRect(back, s * 0.05f, s * 0.05f, paint);
                RectF front = new RectF(cx - s * 0.12f, cy - s * 0.10f, cx + s * 0.28f, cy + s * 0.30f);
                canvas.drawRoundRect(front, s * 0.05f, s * 0.05f, paint);
                break;
            }
            case SHARE: {
                canvas.drawCircle(cx - s * 0.20f, cy + s * 0.16f, s * 0.065f, paint);
                canvas.drawCircle(cx + s * 0.20f, cy - s * 0.18f, s * 0.065f, paint);
                canvas.drawCircle(cx + s * 0.18f, cy + s * 0.22f, s * 0.065f, paint);
                canvas.drawLine(cx - s * 0.14f, cy + s * 0.12f, cx + s * 0.15f, cy - s * 0.13f, paint);
                canvas.drawLine(cx - s * 0.14f, cy + s * 0.20f, cx + s * 0.13f, cy + s * 0.22f, paint);
                break;
            }
            case CHEVRON: {
                canvas.drawLine(cx - s * 0.08f, cy - s * 0.18f, cx + s * 0.10f, cy, paint);
                canvas.drawLine(cx + s * 0.10f, cy, cx - s * 0.08f, cy + s * 0.18f, paint);
                break;
            }
            case BACK: {
                canvas.drawLine(cx + s * 0.10f, cy - s * 0.20f, cx - s * 0.12f, cy, paint);
                canvas.drawLine(cx - s * 0.12f, cy, cx + s * 0.10f, cy + s * 0.20f, paint);
                break;
            }
            case REFRESH: {
                RectF oval = new RectF(cx - s * 0.26f, cy - s * 0.26f, cx + s * 0.26f, cy + s * 0.26f);
                canvas.drawArc(oval, 40, 280, false, paint);
                canvas.drawLine(cx + s * 0.14f, cy - s * 0.44f, cx + s * 0.28f, cy - s * 0.17f, paint);
                canvas.drawLine(cx + s * 0.28f, cy - s * 0.17f, cx + s * 0.02f, cy - s * 0.17f, paint);
                break;
            }
            case CHECK: {
                canvas.drawLine(cx - s * 0.24f, cy + s * 0.02f, cx - s * 0.06f, cy + s * 0.20f, paint);
                canvas.drawLine(cx - s * 0.06f, cy + s * 0.20f, cx + s * 0.26f, cy - s * 0.20f, paint);
                break;
            }
            case SHIELD: {
                Path p = new Path();
                p.moveTo(cx, cy - s * 0.30f);
                p.lineTo(cx + s * 0.24f, cy - s * 0.20f);
                p.lineTo(cx + s * 0.24f, cy + s * 0.04f);
                p.quadTo(cx + s * 0.22f, cy + s * 0.24f, cx, cy + s * 0.32f);
                p.quadTo(cx - s * 0.22f, cy + s * 0.24f, cx - s * 0.24f, cy + s * 0.04f);
                p.lineTo(cx - s * 0.24f, cy - s * 0.20f);
                p.close();
                canvas.drawPath(p, paint);
                canvas.drawLine(cx - s * 0.10f, cy, cx - s * 0.02f, cy + s * 0.09f, paint);
                canvas.drawLine(cx - s * 0.02f, cy + s * 0.09f, cx + s * 0.12f, cy - s * 0.08f, paint);
                break;
            }
            case BELL: {
                Path p = new Path();
                p.moveTo(cx - s * 0.22f, cy + s * 0.14f);
                p.quadTo(cx - s * 0.15f, cy + s * 0.04f, cx - s * 0.15f, cy - s * 0.08f);
                p.quadTo(cx - s * 0.15f, cy - s * 0.24f, cx, cy - s * 0.24f);
                p.quadTo(cx + s * 0.15f, cy - s * 0.24f, cx + s * 0.15f, cy - s * 0.08f);
                p.quadTo(cx + s * 0.15f, cy + s * 0.04f, cx + s * 0.22f, cy + s * 0.14f);
                p.close();
                canvas.drawPath(p, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx, cy + s * 0.24f, s * 0.055f, paint);
                break;
            }
            case DIR: {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
                Path p = new Path();
                if (color == Ui.ACCENT) {
                    p.moveTo(cx - s * 0.20f, cy - s * 0.22f);
                    p.lineTo(cx + s * 0.22f, cy - s * 0.22f);
                    p.lineTo(cx + s * 0.22f, cy + s * 0.04f);
                } else {
                    p.moveTo(cx + s * 0.20f, cy + s * 0.22f);
                    p.lineTo(cx - s * 0.22f, cy + s * 0.22f);
                    p.lineTo(cx - s * 0.22f, cy - s * 0.04f);
                }
                canvas.drawPath(p, paint);
                break;
            }
            default:
                break;
        }
    }
}
