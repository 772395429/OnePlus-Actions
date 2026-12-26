package com.huakun.chatgpt.rootterminal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.system.Os;
import android.system.OsConstants;
import android.widget.CheckBox;
import java.io.File;
import java.io.FileDescriptor;
import java.util.Arrays;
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
    private final CheckBox autoEnabled;
    private final EditText localInput;
    private final Button localRun;
    private final TextView log;
    private final StringBuilder history = new StringBuilder();
    private final File workspace;
    private volatile boolean closed;
    private Task active;
    private String report = "";

    static void open(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed() || !activity.hasWindowFocus()) return;
        new RootTerminalPanel(activity).dialog.show();
    }

    private RootTerminalPanel(Activity a) {
        activity = a;
        workspace = new File(a.getNoBackupFilesDir(), "root-terminal-workspace");
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(8));

        TextView notice = new TextView(a);
        notice.setText("本地指令仅由此窗口输入，不读取聊天，不连接云端。固定查询可使用 Root；打开应用无需 Root。");
        notice.setTextSize(13);
        body.addView(notice);

        status = new TextView(a);
        status.setText("尚未检查 Root");
        status.setPadding(0, dp(8), 0, dp(4));
        body.addView(status);

        autoEnabled = new CheckBox(a);
        autoEnabled.setText("本次窗口允许白名单指令自动执行");
        autoEnabled.setFilterTouchesWhenObscured(true);
        body.addView(autoEnabled);

        localInput = new EditText(a);
        localInput.setSingleLine(true);
        localInput.setHint("打开QQ / 系统信息 / 查看工作目录");
        localInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});
        body.addView(localInput);

        localRun = button("执行本地指令");
        localRun.setEnabled(false);
        autoEnabled.setOnCheckedChangeListener((b, enabled) -> localRun.setEnabled(enabled && active == null));
        localRun.setOnClickListener(v -> runLocal());
        body.addView(localRun);

        log = new TextView(a);
        log.setTextSize(12);
        log.setText("本次执行记录：无");
        log.setMaxLines(5);
        body.addView(log);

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
        input.setHint("其他 Root 命令：输入后逐次确认");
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
                .setTitle("本地指令与 Root 终端")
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
            autoEnabled.setChecked(false);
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

    private void record(String action, String result) {
        history.append(new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
                .format(new java.util.Date())).append(" ").append(action)
                .append("：").append(result).append('\n');
        if (history.length() > 1800) history.delete(0, history.length() - 1800);
        String[] lines = history.toString().split("\n");
        log.setText("本次执行记录：\n" + String.join("\n",
                Arrays.copyOfRange(lines, Math.max(0, lines.length - 4), lines.length)));
    }

    private void runLocal() {
        if (closed || active != null || !dialog.isShowing() || !autoEnabled.isChecked()) return;
        LocalAction action = LocalAction.parse(localInput.getText().toString());
        switch (action.kind) {
            case QQ: launch("com.tencent.mobileqq", "QQ"); break;
            case WECHAT: launch("com.tencent.mm", "微信"); break;
            case SETTINGS:
                try {
                    activity.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));
                    record("打开设置", "已提交启动请求");
                    status.setText("已提交设置启动请求");
                } catch (RuntimeException e) {
                    record("打开设置", "失败");
                    status.setText("无法启动设置");
                }
                break;
            case SYSTEM: runPreset(Preset.SYSTEM); break;
            case CPU: runPreset(Preset.CPU); break;
            case PROCESSES: runPreset(Preset.PROCESSES); break;
            case ROOT: runPreset(Preset.ROOT); break;
            case LIST: workspaceRead(null); break;
            case READ: workspaceRead(action.file); break;
            default:
                status.setText("不支持此指令。其他命令请使用下方 Root 终端并确认。");
                record("未识别指令", "未执行");
        }
    }

    private void launch(String packageName, String name) {
        try {
            // Package names come only from the hard-coded switch, never from user input.
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.setPackage(packageName);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
            status.setText("已提交 " + name + " 启动请求");
            record("打开" + name, "已提交启动请求");
        } catch (RuntimeException e) {
            status.setText("无法启动 " + name + "；请确认已安装");
            record("打开" + name, "失败");
        }
    }

    private void workspaceRead(String filename) {
        // A dedicated, app-private directory; no arbitrary paths, symlinks or root.
        String title = filename == null ? "查看工作目录" : "读取工作目录文件";
        try {
            File parent = workspace.getParentFile();
            if (parent == null || !workspace.getCanonicalFile().equals(
                    new File(parent.getCanonicalFile(), workspace.getName())))
                throw new IOException("工作目录不可用");
            if (!workspace.isDirectory() && !workspace.mkdir())
                throw new IOException("无法创建工作目录");
            if (filename == null) {
                String[] names = workspace.list();
                if (names == null) throw new IOException("无法列出目录");
                Arrays.sort(names);
                StringBuilder body = new StringBuilder(workspace.getAbsolutePath()).append('\n');
                for (String name : names) {
                    if (body.length() >= 64000) break;
                    if (LocalAction.validFile(name)) body.append(name).append('\n');
                }
                report = body.toString();
            } else {
                if (!LocalAction.validFile(filename)) throw new IOException("文件名无效");
                File target = new File(workspace, filename);
                FileDescriptor fd = Os.open(target.getAbsolutePath(), OsConstants.O_RDONLY |
                        OsConstants.O_NOFOLLOW | OsConstants.O_NONBLOCK | OsConstants.O_CLOEXEC, 0);
                try {
                    if (!OsConstants.S_ISREG(Os.fstat(fd).st_mode))
                        throw new IOException("只允许普通文件");
                    BoundedOutput collector = new BoundedOutput();
                    // Read at most 64 KiB + 1 byte; no unbounded I/O on the UI thread.
                    byte[] buf = new byte[4096];
                    int remaining = MAX_OUTPUT_BYTES + 1;
                    while (remaining > 0) {
                        int count = Os.read(fd, buf, 0, Math.min(buf.length, remaining));
                        if (count <= 0) break;
                        collector.appendBytes(buf, count);
                        remaining -= count;
                    }
                    report = collector.text() + (collector.truncated() ? "\n[已截断]" : "");
                } finally {
                    Os.close(fd);
                }
            }
            output.setText(report);
            copy.setEnabled(!report.isEmpty());
            status.setText("本地工作目录操作完成");
            record(title, "完成");
        } catch (Exception e) {
            output.setText("无法读取：文件不存在、不可访问或不在授权目录内。");
            report = "";
            copy.setEnabled(false);
            status.setText("读取失败");
            record(title, "失败");
        }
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
        localRun.setEnabled(false);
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
                localRun.setEnabled(autoEnabled.isChecked());
                record(label, result.cancelled ? "停止" : result.timedOut ? "超时" : "exit=" + result.exit);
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
