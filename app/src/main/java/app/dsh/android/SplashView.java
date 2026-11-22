package app.dsh.android;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;

/** Keeps the wordmark and the startup status on the same left edge. */
final class SplashView extends FrameLayout {
    private static final int INK = 0xFFF3F3F3;
    private static final int SECONDARY = 0xFFADADAD;
    private static final String PREPARING = "正在准备运行环境…";
    private final ScrollView scroll;
    private final BrandView brand;
    private final TextView statusText;
    private final TextView detailText;
    private final SplashLoaderView loader;
    private final LinearLayout failureActions;
    private ValueAnimator entrance;
    private boolean entered;
    private boolean failedStatus;

    SplashView(Activity activity, StartupReport report, Runnable retry) {
        super(activity);
        Context context = activity;
        setBackgroundColor(UiKit.BG);
        ImageView graphite = new ImageView(context);
        graphite.setImageResource(R.drawable.splash_graphite);
        graphite.setScaleType(ImageView.ScaleType.CENTER_CROP);
        graphite.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int clear = UiKit.BG & 0x00FFFFFF;
        GradientDrawable edgeFade = new GradientDrawable();
        edgeFade.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        edgeFade.setColors(new int[] {UiKit.BG, clear, clear, UiKit.BG}, new float[] {0f, .09f, .91f, 1f});
        graphite.setForeground(edgeFade);
        addView(graphite, new FrameLayout.LayoutParams(-1, -1));

        scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        addView(scroll, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER_HORIZONTAL));

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(32), dp(24), dp(32), dp(44));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        content.addView(new Space(context), new LinearLayout.LayoutParams(1, 0, 4));
        brand = new BrandView(context);
        content.addView(brand, new LinearLayout.LayoutParams(-1, -2));
        content.addView(new Space(context), new LinearLayout.LayoutParams(1, 0, 5));
        loader = new SplashLoaderView(context);
        add(content, loader, -1, dp(8), 48);
        statusText = text(context, PREPARING, 14, 0xFFDEDEDE);
        statusText.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        add(content, statusText, -1, -2, 13);
        detailText = text(context, "初始化 Android 应用组件", 12, SECONDARY);
        detailText.setTypeface(Typeface.MONOSPACE);
        detailText.setMaxLines(1);
        detailText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        detailText.setLineSpacing(dp(4), 1f);
        add(content, detailText, -1, -2, 7);
        failureActions = new LinearLayout(activity);
        failureActions.setOrientation(LinearLayout.VERTICAL);
        Button share = report.shareButton(activity);
        UiKit.styleSecondaryButton(share, activity);
        add(failureActions, share, -1, -2, 0);
        Button retryButton = new Button(activity);
        retryButton.setText("重试");
        UiKit.styleSecondaryButton(retryButton, activity);
        retryButton.setOnClickListener(view -> retry.run());
        add(failureActions, retryButton, -1, -2, 8);
        failureActions.setVisibility(GONE);
        add(content, failureActions, -1, -2, 20);
    }

    private int dp(int value) { return UiKit.dp(getContext(), value); }

    private static TextView text(Context context, String value, float size, int color) {
        TextView view = UiKit.label(context, value, size, color, Typeface.NORMAL);
        view.setIncludeFontPadding(false);
        return view;
    }

    private static String appVersion(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException unavailable) {
            return null;
        }
    }

    private void add(LinearLayout parent, View child, int width, int height, int margin) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(width, height);
        layout.topMargin = dp(margin);
        parent.addView(child, layout);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        scroll.getLayoutParams().width = Math.min(MeasureSpec.getSize(widthSpec), dp(520));
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (!visible) {
            finishEntrance();
            return;
        }
        if (entered || !ValueAnimator.areAnimatorsEnabled()) return;
        entered = true;
        brand.setReveal(0f);
        entrance = ValueAnimator.ofFloat(0f, 1f);
        entrance.setDuration(610);
        entrance.setInterpolator(new PathInterpolator(.22f, .7f, .24f, 1f));
        entrance.addUpdateListener(animation -> brand.setReveal((float) animation.getAnimatedValue()));
        entrance.start();
    }

    @Override protected void onDetachedFromWindow() {
        finishEntrance();
        super.onDetachedFromWindow();
    }

    private void finishEntrance() {
        if (entrance == null) return;
        entrance.cancel();
        entrance = null;
        brand.setReveal(1f);
    }

    void setProgress(String summary, String detail) { showStatus(summary, detail, false); }

    void setFailure(String summary, String detail) { showStatus(summary, detail, true); }

    private void showStatus(String summary, String detail, boolean failed) {
        if (failedStatus != failed) {
            failedStatus = failed;
            loader.setFailed(failed);
            failureActions.setVisibility(failed ? VISIBLE : GONE);
            detailText.setMaxLines(failed ? Integer.MAX_VALUE : 1);
            detailText.setEllipsize(failed ? null : TextUtils.TruncateAt.MIDDLE);
        }
        if (!summary.contentEquals(statusText.getText())) statusText.setText(summary);
        if (!detail.contentEquals(detailText.getText())) detailText.setText(detail);
    }

    private final class BrandView extends LinearLayout {
        private final TextView title;
        private float reveal = 1f;

        BrandView(Context context) {
            super(context);
            setOrientation(VERTICAL);
            ImageView logo = new ImageView(context);
            logo.setImageResource(R.drawable.app_icon);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            // Isolate the dark mark in the existing app icon and print it in white.
            logo.setColorFilter(new ColorMatrixColorFilter(new float[] {
                0, 0, 0, 0, 243,
                0, 0, 0, 0, 243,
                0, 0, 0, 0, 243,
                -1, 0, 0, 1, 0
            }));
            addView(logo, new LinearLayout.LayoutParams(dp(47), dp(47)));
            logo.setTranslationX(-dp(3));

            title = text(context, "DSHAN", 64, INK);
            title.setMaxLines(1);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title.setLetterSpacing(-.045f);
            title.setAccessibilityHeading(true);
            SplashView.this.add(this, title, -1, -2, 16);
            SplashView.this.add(this, text(context, "Deepseek Harness for Android Native", 13, SECONDARY),
                -1, -2, 12);
            String version = appVersion(context);
            if (version != null && !version.isEmpty()) {
                TextView versionLabel = text(context, "v" + version, 11, 0xFF909090);
                versionLabel.setTypeface(Typeface.MONOSPACE);
                SplashView.this.add(this, versionLabel, -1, -2, 9);
            }
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            // The wordmark scales with its column. Other text follows the system font scale.
            float titleSize = Math.min(dp(72), MeasureSpec.getSize(widthSpec) / 3.55f);
            if (titleSize > 0 && title.getTextSize() != titleSize) {
                title.setTextSize(TypedValue.COMPLEX_UNIT_PX, titleSize);
            }
            super.onMeasure(widthSpec, heightSpec);
        }

        void setReveal(float reveal) {
            this.reveal = reveal;
            invalidate();
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (reveal >= 1f) {
                super.dispatchDraw(canvas);
                return;
            }
            canvas.save();
            canvas.clipRect(0, 0, getWidth() * reveal, getHeight());
            super.dispatchDraw(canvas);
            canvas.restore();
        }
    }
}
