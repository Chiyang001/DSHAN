package app.dsh.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.Button;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;

import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;

final class StartupReport {
    private static final String ENDPOINT = "https://dshanp2p.chiyang001.top/startup-reports";
    private static final Pattern VERSION = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][a-zA-Z0-9.-]+)?");
    private static final Pattern NODE_ERROR = Pattern.compile(
        "(?m)^(?:\\x1b\\[[0-9;]*m)*(TypeError|SyntaxError|ReferenceError|RangeError|Error)(?=[: \\[])"
        + "|\\bcode:\\s*['\"](ERR_DLOPEN_FAILED|ERR_MODULE_NOT_FOUND|ERR_PACKAGE_PATH_NOT_EXPORTED"
        + "|ERR_UNKNOWN_FILE_EXTENSION|ERR_REQUIRE_ESM|ERR_INVALID_ARG_TYPE|ERR_INVALID_PACKAGE_CONFIG"
        + "|ERR_UNSUPPORTED_DIR_IMPORT|ERR_WORKER_OUT_OF_MEMORY|MODULE_NOT_FOUND|EACCES|EPERM"
        + "|ENOENT|ENOSPC|EADDRINUSE|EIO|EROFS|ENOMEM)['\"]");
    private static final Pattern NODE_FRAME = Pattern.compile(
        "(?m)^\\s*at [^\\r\\n]*?/node_modules/(@deepseek-ai/dsh(?:-[a-z0-9-]+)?/lib/[a-zA-Z0-9_.-]+\\.[cm]?js:[0-9]+:[0-9]+)");
    private final ArrayDeque<String> stages = new ArrayDeque<>();
    private final LinkedHashSet<String> signals = new LinkedHashSet<>();
    private final LinkedHashSet<String> frames = new LinkedHashSet<>();
    private String kernel = "unknown";

    synchronized void stage(String name) {
        if (name.equals(stages.peekLast())) return;
        if (stages.size() == 20) stages.removeFirst();
        stages.addLast(name);
    }

    synchronized void kernel(String version) {
        if (version.length() <= 64 && VERSION.matcher(version).matches()) kernel = version;
    }

    synchronized void signal(String name) { add(signals, name); }

    synchronized void error(Throwable error) {
        for (int depth = 0; error != null && depth < 4; depth++, error = error.getCause()) {
            add(signals, error.getClass().getSimpleName());
            for (StackTraceElement frame : error.getStackTrace()) {
                if (frame.getClassName().startsWith("app.dsh.android.")) {
                    add(frames, frame.getClassName() + "." + frame.getMethodName() + ":" + frame.getLineNumber());
                }
            }
        }
    }

    private static void add(LinkedHashSet<String> set, String value) {
        if (!value.isEmpty() && value.length() <= 160 && !set.contains(value)) {
            if (set.size() == 12) set.remove(set.iterator().next());
            set.add(value);
        }
    }

    private synchronized String snapshot(Context context, byte[] output) throws Exception {
        String version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        if (version == null || version.length() > 64 || !VERSION.matcher(version).matches()) version = "unknown";
        if (output != null && output.length != 0) {
            // Keep machine-readable error codes and bundled source locations only.
            String source = new String(output, StandardCharsets.UTF_8);
            var errors = NODE_ERROR.matcher(source);
            while (errors.find()) add(signals, errors.group(1) == null ? errors.group(2) : errors.group(1));
            var locations = NODE_FRAME.matcher(source);
            while (locations.find()) add(frames, locations.group(1));
        }
        return new JSONObject().put("app", version).put("kernel", kernel).put("sdk", Build.VERSION.SDK_INT)
            .put("stages", new JSONArray(stages)).put("signals", new JSONArray(signals))
            .put("frames", new JSONArray(frames)).toString(2);
    }

    Button button(Activity activity) {
        Button upload = new Button(activity);
        upload.setText("上传日志");
        upload.setOnClickListener(view -> upload(activity, upload));
        return upload;
    }

    private void upload(Activity activity, Button button) {
        button.setEnabled(false);
        button.setText("正在上传…");
        new Thread(() -> {
            String report = null;
            String receipt = null;
            try {
                report = snapshot(activity, NodeRuntime.startupOutput());
                NodeRuntime.discardStartupOutput();
                receipt = send(report);
            } catch (Exception | LinkageError ignored) {
                // The same minimal report is available for manual sharing if offline.
            }
            String shareText = report;
            String received = receipt;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed() || !button.isShown()) return;
                button.setText(received == null ? "上传日志" : "日志已上传");
                button.setEnabled(received == null);
                if (received != null) {
                    new AlertDialog.Builder(activity).setMessage("日志已上传。反馈编号 " + received)
                        .setPositiveButton("确定", null).show();
                } else if (shareText != null) {
                    new AlertDialog.Builder(activity).setMessage("日志上传失败。可重试，或通过其他应用分享诊断日志。")
                        .setPositiveButton("分享日志", (dialog, which) -> share(activity, shareText))
                        .setNegativeButton("关闭", null).show();
                } else {
                    Toast.makeText(activity, "无法生成诊断日志，请重试", Toast.LENGTH_LONG).show();
                }
            });
        }, "dsh-startup-report").start();
    }

    private static String send(String report) throws Exception {
        byte[] bytes = report.getBytes(StandardCharsets.UTF_8);
        HttpsURLConnection connection = (HttpsURLConnection) new URL(ENDPOINT).openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(7000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setFixedLengthStreamingMode(bytes.length);
            try (var body = connection.getOutputStream()) { body.write(bytes); }
            String receipt = connection.getHeaderField("X-Startup-Report-Id");
            if (connection.getResponseCode() != 201 || receipt == null || !receipt.matches("[a-f0-9]{16}")) {
                throw new java.io.IOException("Report not accepted");
            }
            return receipt;
        } finally {
            connection.disconnect();
        }
    }

    private static void share(Activity activity, String report) {
        Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "DSHAN 启动诊断")
            .putExtra(Intent.EXTRA_TEXT, report);
        try { activity.startActivity(Intent.createChooser(intent, "分享启动日志")); }
        catch (RuntimeException unavailable) {
            Toast.makeText(activity, "无法打开系统分享", Toast.LENGTH_LONG).show();
        }
    }
}
