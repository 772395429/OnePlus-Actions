package com.huakun.chatgpt.rootterminal;

public class LocalActionTest {
    private static void expect(String input, LocalAction.Kind kind) {
        if (LocalAction.parse(input).kind != kind) throw new AssertionError(input);
    }
    public static void main(String[] args) {
        expect("打开QQ", LocalAction.Kind.QQ);
        expect(" 打开 qq ", LocalAction.Kind.QQ);
        expect("打开微信", LocalAction.Kind.WECHAT);
        expect("系统信息", LocalAction.Kind.SYSTEM);
        expect("查看工作目录", LocalAction.Kind.LIST);
        expect("读取文件 测试.txt", LocalAction.Kind.READ);
        if (!"测试.txt".equals(LocalAction.parse("读取文件 测试.txt").file)) throw new AssertionError();
        for (String bad : new String[]{"打开QQ; id", "打开QQ\nid", "am start", "su", "读取文件 ../secret.txt", "读取文件 /proc/meminfo", "读取文件 x;id.txt", "读取文件 x$(id).txt", "读取文件 .hidden.txt", "读取文件 a..txt", "读取文件 a.apk", "读取文件 a/b.txt", "帮我打开QQ并删除所有文件"})
            expect(bad, LocalAction.Kind.UNKNOWN);
        System.out.println("LocalAction allowlist tests passed.");
    }
}
