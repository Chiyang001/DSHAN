package app.dsh.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;

/** A short, constant-width mark travels along the status rule. */
final class SplashLoaderView extends AmbientAnimationView {
    private static final float CYCLE_SECONDS = 2.8f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private boolean failed;

    SplashLoaderView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setFailed(boolean failed) {
        this.failed = failed;
        setMotionPaused(failed);
    }

    @Override protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float top = (getHeight() - density) * .5f;
        paint.setColor(failed ? 0xFF555555 : 0xFF353535);
        canvas.drawRect(0, top, width, top + density, paint);
        if (failed) return;

        float length = Math.min(38f * density, width * .2f);
        float phase = ((seconds + .45f) % CYCLE_SECONDS) / CYCLE_SECONDS;
        float ease = phase * phase * (3f - 2f * phase);
        float left = -length + (width + length) * ease;
        paint.setColor(0xFFF3F3F3);
        canvas.drawRect(Math.max(0, left), top, Math.min(width, left + length), top + density, paint);
    }
}
