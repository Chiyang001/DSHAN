package app.dsh.android;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.Button;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;

final class StartupReport {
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

    Button shareButton(Activity activity) {
        Button button = new Button(activity);
        button.setText("分享日志");
        button.setOnClickListener(view -> {
            String report;
            try {
                report = snapshot(activity, NodeRuntime.startupOutput());
                NodeRuntime.discardStartupOutput();
            } catch (Exception | LinkageError ignored) {
                Toast.makeText(activity, "无法生成诊断日志，请重试", Toast.LENGTH_LONG).show();
                return;
            }
            share(activity, report);
        });
        return button;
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
