# ChatGPT 本地 Root 终端 Alpha 0.1

这是独立 LSPosed APK，仅作用于 com.openai.chatgpt 主进程。它不依赖 DroidBridge、Termux 或上个诊断模块。
在 APatch 中由设备所有者授权 ChatGPT 的 UID 后，点击 Root 按钮可打开本地 Shell 面板。
点击固定只读预设即可执行检查；手动输入命令时，必须逐次确认后才通过 su -c 执行。
本版本支持手动 Root Shell 的读写操作，但不会监听聊天、自动执行模型回复、获取 API 密钥、
上传输出、自动获取剪贴板、注册外部服务或开放远程 Root 端口。非交互式单条命令，
不是完整 PTY/Linux 环境；超时或停止会尝试结束直接进程，不能保证结束所有后代进程。

安全提示：授予官方联网应用的 UID Root 权限会扩大风险。只在需要时授权，
完成后在 APatch 中撤销权限。请勿执行来历不明的 Root 命令，尤其不要随意修改系统文件。
停用旧的诊断模块，安装此 APK，在 LSPosed 启用并只选择 ChatGPT。强停/重新启动 ChatGPT。
本版本未经真实设备验证。若出现异常，禁用 LSPosed 模块并撤销 ChatGPT Root 权限。
