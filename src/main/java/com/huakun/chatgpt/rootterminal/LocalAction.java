package com.huakun.chatgpt.rootterminal;

import java.util.Locale;

/** Pure, exact-match local intent router. No text is interpreted as shell. */
final class LocalAction {
    enum Kind { QQ, WECHAT, SETTINGS, SYSTEM, CPU, PROCESSES, ROOT, LIST, READ, UNKNOWN }
    final Kind kind;
    final String file;
    private LocalAction(Kind kind, String file) { this.kind = kind; this.file = file; }
    private static LocalAction of(Kind kind) { return new LocalAction(kind, null); }

    static LocalAction parse(String input) {
        if (input == null || input.length() > 128) return of(Kind.UNKNOWN);
        String raw = input.trim();
        switch (raw.toLowerCase(Locale.ROOT)) {
            case "打开qq": case "打开 qq": case "启动qq": case "启动 qq":
                return of(Kind.QQ);
            case "打开微信": case "启动微信": return of(Kind.WECHAT);
            case "打开设置": case "打开系统设置": return of(Kind.SETTINGS);
            case "系统信息": case "系统概况": case "查看系统信息": return of(Kind.SYSTEM);
            case "cpu频率": case "cpu 频率": case "查看cpu频率": return of(Kind.CPU);
            case "进程名称": case "查看进程": return of(Kind.PROCESSES);
            case "检查root": case "检查 root": return of(Kind.ROOT);
            case "查看工作目录": case "列出工作目录": return of(Kind.LIST);
        }
        if (raw.startsWith("读取文件 ")) {
            String file = raw.substring("读取文件 ".length()).trim();
            if (validFile(file)) return new LocalAction(Kind.READ, file);
        }
        return of(Kind.UNKNOWN);
    }

    static boolean validFile(String name) {
        return name != null && name.length() <= 80 &&
                name.matches("[\\p{L}\\p{N}_-][\\p{L}\\p{N}_.-]*\\.(txt|log|json|csv)")
                && !name.contains("..");
    }
}
