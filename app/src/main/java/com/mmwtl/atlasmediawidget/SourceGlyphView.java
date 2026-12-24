package com.mmwtl.atlasmediawidget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.view.View;

final class SourceGlyphView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Drawable usbDrawable;
    private MediaSource.Id source = MediaSource.Id.UNKNOWN;

    SourceGlyphView(Context context) {
        super(context);
        paint.setColor(CardTheme.color(context, R.color.card_text));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        usbDrawable = context.getDrawable(R.drawable.ic_source_usb).mutate();
        usbDrawable.setTint(paint.getColor());
    }

    void setSource(MediaSource.Id value) {
        source = value == null ? MediaSource.Id.UNKNOWN : value;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        switch (source.displayId()) {
            case BT -> drawBluetooth(canvas);
            case RADIO -> drawRadio(canvas);
            case USB -> drawUsb(canvas);
            case ONLINE -> drawOnline(canvas);
            case CPAA -> drawPhoneProjection(canvas);
            case CARPLAY -> drawCarPlay(canvas);
            case ANDROID_AUTO -> drawAndroidAuto(canvas);
            default -> drawNote(canvas);
        }
    }

    private void drawBluetooth(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        float cx = width / 2f;
        float top = height * 0.16f;
        float bottom = height * 0.84f;
        float right = width * 0.78f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, width * 0.1f));
        path.reset();
        path.moveTo(cx, top);
        path.lineTo(right, height * 0.36f);
        path.lineTo(cx, height * 0.5f);
        path.lineTo(right, height * 0.68f);
        path.lineTo(cx, bottom);
        path.close();
        canvas.drawPath(path, paint);
        canvas.drawLine(width * 0.23f, height * 0.31f, right, height * 0.68f, paint);
        canvas.drawLine(width * 0.23f, height * 0.69f, right, height * 0.36f, paint);
    }

    private void drawNote(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, width * 0.1f));
        canvas.drawLine(width * 0.47f, height * 0.22f,
                width * 0.47f, height * 0.66f, paint);
        canvas.drawLine(width * 0.47f, height * 0.22f,
                width * 0.76f, height * 0.15f, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawOval(width * 0.18f, height * 0.59f,
                width * 0.5f, height * 0.85f, paint);
    }

    private void drawRadio(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, w * 0.085f));
        canvas.drawRoundRect(w * 0.13f, h * 0.34f, w * 0.87f, h * 0.84f,
                w * 0.1f, w * 0.1f, paint);
        canvas.drawLine(w * 0.28f, h * 0.34f, w * 0.72f, h * 0.09f, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(w * 0.35f, h * 0.59f, w * 0.12f, paint);
        canvas.drawRoundRect(w * 0.55f, h * 0.52f, w * 0.76f, h * 0.58f,
                w * 0.03f, w * 0.03f, paint);
        canvas.drawRoundRect(w * 0.55f, h * 0.65f, w * 0.76f, h * 0.71f,
                w * 0.03f, w * 0.03f, paint);
    }

    private void drawUsb(Canvas canvas) {
        usbDrawable.setBounds(0, 0, getWidth(), getHeight());
        usbDrawable.draw(canvas);
    }

    private void drawOnline(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float cx = w * 0.5f;
        float cy = h * 0.54f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, w * 0.075f));
        canvas.drawCircle(cx, cy, w * 0.34f, paint);
        canvas.drawOval(w * 0.34f, h * 0.2f, w * 0.66f, h * 0.88f, paint);
        canvas.drawLine(w * 0.18f, cy, w * 0.82f, cy, paint);
        canvas.drawArc(w * 0.2f, h * 0.32f, w * 0.8f, h * 0.76f, 200f, 140f, false, paint);
        canvas.drawArc(w * 0.2f, h * 0.32f, w * 0.8f, h * 0.76f, 20f, 140f, false, paint);
    }

    // Monochrome paths from AtlasLauncher CarShortcutIcons.
    private void drawCarPlay(Canvas canvas) {
        float u = Math.min(getWidth(), getHeight()) / 24f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.4f, 1.85f * u));
        canvas.drawArc(3 * u, 3 * u, 21 * u, 21 * u, 35, 290, false, paint);
        paint.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(9 * u, 6.5f * u);
        path.lineTo(17.5f * u, 12 * u);
        path.lineTo(9 * u, 17.5f * u);
        path.close();
        canvas.drawPath(path, paint);
    }

    private void drawAndroidAuto(Canvas canvas) {
        float u = Math.min(getWidth(), getHeight()) / 24f;
        paint.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(10.85f * u, 2.75f * u);
        path.quadTo(12f * u, 0.8f * u, 13.15f * u, 2.75f * u);
        path.lineTo(21.65f * u, 17.55f * u);
        path.quadTo(22.6f * u, 19.3f * u, 20.65f * u, 19.3f * u);
        path.lineTo(18.9f * u, 19.3f * u);
        path.lineTo(12f * u, 7.2f * u);
        path.lineTo(5.1f * u, 19.3f * u);
        path.lineTo(3.35f * u, 19.3f * u);
        path.quadTo(1.4f * u, 19.3f * u, 2.35f * u, 17.55f * u);
        path.close();

        path.moveTo(12f * u, 9.4f * u);
        path.lineTo(19.05f * u, 21.75f * u);
        path.lineTo(18.65f * u, 22.15f * u);
        path.lineTo(12f * u, 19.55f * u);
        path.lineTo(5.35f * u, 22.15f * u);
        path.lineTo(4.95f * u, 21.75f * u);
        path.close();
        canvas.drawPath(path, paint);
    }

    private void drawPhoneProjection(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, w * 0.075f));
        canvas.drawRoundRect(w * 0.18f, h * 0.09f, w * 0.64f, h * 0.91f,
                w * 0.09f, w * 0.09f, paint);
        canvas.drawLine(w * 0.35f, h * 0.18f, w * 0.47f, h * 0.18f, paint);
        canvas.drawCircle(w * 0.41f, h * 0.8f, w * 0.025f, paint);
        canvas.drawArc(w * 0.48f, h * 0.27f, w * 0.83f, h * 0.67f,
                -70f, 140f, false, paint);
        canvas.drawArc(w * 0.55f, h * 0.35f, w * 0.75f, h * 0.59f,
                -70f, 140f, false, paint);
    }
}
