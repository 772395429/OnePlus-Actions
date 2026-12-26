# ChatGPT 本地指令与 Root 终端 Alpha 0.2

独立 LSPosed APK，仅作用于 com.openai.chatgpt 主进程；不连接 DroidBridge、Termux、MCP、云端 API。
打开 Root 按钮后，在本地窗口勾选“本次窗口允许白名单指令自动执行”，输入固定指令并按执行。
本次窗口内的授权在关闭后清除。不是大语言模型，也不读取、监听或执行聊天内容。

白名单：
- 打开QQ、打开微信、打开设置（Android Intent，无需 Root）
- 系统信息、CPU频率、查看进程、检查Root（固定只读命令，需要 APatch 授权）
- 查看工作目录、读取文件 示例.txt（仅限 ChatGPT 应用私有的 root-terminal-workspace 目录、普通 txt/log/json/csv 文件，最多输出 64 KiB，不跟随文件符号链接）
- 其他内容不会自动执行；手工 Shell 输入仍需逐次确认，可以进行设备所有者授权的读写操作。

本次窗口显示简短执行记录，关闭即清除。停止按钮尝试终止本次直接命令进程，
不能保证停止所有后代。该模块不是交互式 PTY。启动应用仅报告启动请求已经提交。
无外部服务、无远程 Root 端口、无自动剪贴板读取或上传。

安装：禁用旧模块、安装新 APK、LSPosed 只选择 ChatGPT、强停重开。
Debug 签名可能与旧版不一致；若安装器提示签名冲突，先卸载旧 Root 终端模块（不要卸载 ChatGPT）。
授予官方联网应用的 UID Root 权限会扩大风险，按需授权并用后撤销。
尚未实机验证。
