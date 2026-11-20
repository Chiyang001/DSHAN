package app.dsh.android;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/** A separate process holds the foreground while the embedded Node process restarts. */
public final class RestartActivity extends Activity {
    private final StartupReport startupReport = new StartupReport();
    private SplashView splash;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        splash = new SplashView(this, startupReport, this::launchMain);
        splash.setProgress("正在重启内核…", "结束当前 Harness 进程");
        setContentView(splash);
        int previousPid = getIntent().getIntExtra("previousPid", -1);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (previousPid > 0 && previousPid != android.os.Process.myPid()) android.os.Process.killProcess(previousPid);
            splash.setProgress("正在重启内核…", "重新打开应用");
            new Handler(Looper.getMainLooper()).postDelayed(this::launchMain, 600);
        }, 350);
    }

    private void launchMain() {
        try {
            Intent launch = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(launch);
            finish();
        } catch (RuntimeException error) {
            startupReport.stage("重新打开应用失败");
            startupReport.error(error);
            splash.setFailure("重新打开应用失败", "请重试");
        }
    }
}
