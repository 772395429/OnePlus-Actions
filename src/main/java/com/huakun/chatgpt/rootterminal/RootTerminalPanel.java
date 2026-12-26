package com.huakun.chatgpt.rootterminal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Local user interface, in the target UID. No receiver, network endpoint, automation,
 * chat parsing, clipboard monitoring, or stored credentials. No su on activity start.
 */
final class RootTerminalPanel {
    private static final int MAX_COMMAND_CHARS = 4096;
    private static final int MAX_OUTPUT_BYTES = 65536;
    private static final long TIMEOUT_SECONDS = 45;

    // The only automatically executed presets, triggered by a foreground button press.
    private enum Preset {
        ROOT("检查 Root", "id -u"),
        SYSTEM("系统概况", "printf 'Android: '; getprop ro.build.version.release; printf 'Kernel: '; uname -r; printf 'Online CPUs: '; cat /sys/devices/system/cpu/online; head -n 8 /proc/meminfo"),
        CPU("CPU 频率", "for p in /sys/devices/system/cpu/cpufreq/policy*; do [ -d \"$p\" ] || continue; printf '\\n%s\\n' \"${p##*/}\"; for f in affected_cpus scaling_governor scaling_cur_freq scaling_min_freq scaling_max_freq; do [ -r \"$p/$f\" ] || continue; printf '%s: ' \"$f\"; cat \"$p/$f\"; done; done"),
        PROCESSES("进程名称", "ps -A -o PID,NAME");
        final String label;
        final String command;
        Preset(String label, String command) { this.label = label; this.command = command; }
    }

    private final Activity activity;
    private final AlertDialog dialog;
    private final TextView status;
    private final TextView output;
    private final EditText input;
    private final Button stop;
    private final Button copy;
    private final Button execute;
    private final Button[] presetButtons;
    private volatile boolean closed;
    private Task active;
    private String report = "";

    static void open(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed() || !activity.hasWindowFocus()) return;
        new RootTerminalPanel(activity).dialog.show();
    }

    private RootTerminalPanel(Activity a) {
        activity = a;
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(8));

        TextView notice = new TextView(a);
        notice.setText("本地 Root 命令终端 · 初次需要 APatch 授权。仅由你操作，不会自动发送到 AI。");
        notice.setTextSize(13);
        body.addView(notice);

        status = new TextView(a);
        status.setText("尚未检查 Root");
        status.setPadding(0, dp(8), 0, dp(4));
        body.addView(status);

        Preset[] presets = Preset.values();
        presetButtons = new Button[presets.length];
        for (int i = 0; i < presets.length; i += 2) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + 2, presets.length); j++) {
                Preset preset = presets[j];
                Button b = button(preset.label);
                b.setOnClickListener(v -> runPreset(preset));
                presetButtons[j] = b;
                row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
            body.addView(row);
        }

        input = new EditText(a);
        input.setHint("输入本地 Shell 命令，如 id");
        input.setContentDescription("手动输入 Root 命令");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(4);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_COMMAND_CHARS)});
        input.setTypeface(Typeface.MONOSPACE);
        body.addView(input);

        LinearLayout actions = new LinearLayout(a);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        execute = button("确认执行");
        execute.setOnClickListener(v -> confirmManual());
        stop = button("停止");
        stop.setEnabled(false);
        stop.setOnClickListener(v -> {
            if (active != null) {
                active.cancel();
                status.setText("正在停止本次命令…");
            }
        });
        actions.addView(execute, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        actions.addView(stop, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        body.addView(actions);

        output = new TextView(a);
        output.setTypeface(Typeface.MONOSPACE);
        output.setTextSize(12);
        output.setTextIsSelectable(true);
        output.setText("等待操作");
        ScrollView resultScroll = new ScrollView(a);
        resultScroll.addView(output, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(resultScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(180)));

        copy = button("复制输出（仅手动）");
        copy.setEnabled(false);
        copy.setOnClickListener(v -> {
            if (report.isEmpty()) return;
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("Root 终端输出", report));
            Toast.makeText(activity, "请检查输出后再分享", Toast.LENGTH_SHORT).show();
        });
        body.addView(copy);

        ScrollView whole = new ScrollView(a);
        whole.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog = new AlertDialog.Builder(a)
                .setTitle("Root 终端（本地）")
                .setView(whole)
                .setNegativeButton("关闭", null)
                .create();
        dialog.setOnShowListener(d -> {
            Window window = dialog.getWindow();
            if (window != null) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        });
        dialog.setOnDismissListener(d -> {
            closed = true;
            if (active != null) active.cancel();
            report = "";
            input.setText("");
            output.setText("");
        });
    }

    private Button button(String text) {
        Button b = new Button(activity);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setFilterTouchesWhenObscured(true);
        return b;
    }

    private void runPreset(Preset preset) {
        // No chat, clipboard, extras, or remote data can influence a preset.
        run(preset.command, preset == Preset.ROOT, preset.label);
    }

    private void confirmManual() {
        if (closed || active != null || !dialog.isShowing()) return;
        final String command = input.getText().toString().trim();
        if (command.isEmpty()) {
            status.setText("请输入命令");
            return;
        }
        if (command.length() > MAX_COMMAND_CHARS || command.indexOf(0) >= 0) {
            status.setText("命令格式或长度无效");
            return;
        }
        // A manually entered command is never run until the exact text is confirmed.
        AlertDialog approval = new AlertDialog.Builder(activity)
                .setTitle("确认执行 Root 命令")
                .setMessage("以下命令将使用 Root 权限执行，可能修改系统或删除数据。未知命令请勿执行。\n\n" + command)
                .setNegativeButton("取消", null)
                .setPositiveButton("执行", (d, which) -> run(command, false, "手动命令"))
                .create();
        approval.setOnShowListener(d -> {
            Window w = approval.getWindow();
            if (w != null) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            approval.getButton(DialogInterface.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
        });
        approval.show();
    }

    private void run(String command, boolean verifyRoot, String label) {
        if (closed || active != null || !dialog.isShowing() || activity.isFinishing()) return;
        report = "";
        copy.setEnabled(false);
        execute.setEnabled(false);
        for (Button b : presetButtons) b.setEnabled(false);
        stop.setEnabled(true);
        status.setText("正在执行：" + label + "；若 APatch 尚未授权，请在管理器中处理。");
        output.setText("等待本地命令输出…");
        final Task task = new Task(command);
        active = task;
        new Thread(() -> {
            Result result = task.call();
            activity.runOnUiThread(() -> {
                if (closed || active != task || activity.isDestroyed()) return;
                active = null;
                execute.setEnabled(true);
                for (Button b : presetButtons) b.setEnabled(true);
                stop.setEnabled(false);
                report = result.display();
                output.setText(report);
                copy.setEnabled(!report.isEmpty());
                if (verifyRoot) {
                    boolean ok = result.exit == 0 && !result.cancelled && !result.timedOut
                            && result.text.trim().equals("0");
                    status.setText(ok ? "已验证 Root Shell：UID 0" : "未能验证 Root；请检查 APatch 授权");
                } else {
                    status.setText(result.cancelled ? "已请求停止" :
                            result.timedOut ? "命令超时" : "执行结束 · exit=" + result.exit);
                }
            });
        }, "local-root-terminal").start();
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static final class Result {
        final String text;
        final int exit;
        final boolean timedOut, cancelled, truncated;
        Result(String text, int exit, boolean timedOut, boolean cancelled, boolean truncated) {
            this.text = text; this.exit = exit; this.timedOut = timedOut;
            this.cancelled = cancelled; this.truncated = truncated;
        }
        String display() {
            return text + (truncated ? "\n[输出超过 64 KiB，已截断]" : "") +
                    (timedOut ? "\n[45 秒超时，已请求终止]" : "") +
                    (cancelled ? "\n[用户请求停止]" : "") + "\n[exit=" + exit + "]";
        }
    }

    private static final class Task {
        private final String command;
        private volatile boolean cancelled;
        private volatile Process process;
        Task(String command) { this.command = command; }
        void cancel() {
            cancelled = true;
            Process p = process;
            if (p != null) p.destroyForcibly();
        }
        Result call() {
            BoundedOutput collector = new BoundedOutput();
            boolean timeout = false;
            int exit = -1;
            try {
                if (cancelled) return new Result("", -1, false, true, false);
                Process p;
                try {
                    p = new ProcessBuilder("/system/bin/su", "-c", command).redirectErrorStream(true).start();
                } catch (IOException unavailable) {
                    // Fallback only if the binary cannot be launched, not when a command fails.
                    p = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
                }
                process = p;
                if (cancelled) p.destroyForcibly();
                p.getOutputStream().close();
                final InputStream stream = p.getInputStream();
                Thread reader = new Thread(() -> collector.drain(stream), "local-root-output");
                reader.setDaemon(true);
                reader.start();
                if (!p.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    timeout = !cancelled;
                    p.destroyForcibly();
                }
                if (p.waitFor(2, TimeUnit.SECONDS)) exit = p.exitValue();
                // One caller-provided command may start descendants; killing su is not
                // a guarantee that every subprocess has been stopped.
                reader.join(1500);
                if (reader.isAlive()) {
                    try { stream.close(); } catch (IOException ignored) {}
                    reader.interrupt();
                }
            } catch (IOException error) {
                collector.append("\n无法启动 su；请在 APatch 模块中检查本应用的授权。\n");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                cancelled = true;
            } finally {
                Process p = process;
                if (p != null && p.isAlive()) p.destroyForcibly();
                process = null;
            }
            return new Result(collector.text(), exit, timeout, cancelled, collector.truncated());
        }
    }

    private static final class BoundedOutput {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private boolean truncated;
        void drain(InputStream stream) {
            try (InputStream in = stream) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) != -1) appendBytes(buffer, count);
            } catch (IOException ignored) {
                // May occur after cancellation or when a root process closes stdout.
            }
        }
        synchronized void append(String s) {
            byte[] buffer = s.getBytes(StandardCharsets.UTF_8);
            appendBytes(buffer, buffer.length);
        }
        private synchronized void appendBytes(byte[] buffer, int count) {
            int available = Math.max(0, MAX_OUTPUT_BYTES - bytes.size());
            int take = Math.min(count, available);
            if (take > 0) bytes.write(buffer, 0, take);
            if (take < count) truncated = true;
        }
        synchronized String text() { return new String(bytes.toByteArray(), StandardCharsets.UTF_8); }
        synchronized boolean truncated() { return truncated; }
    }
}
