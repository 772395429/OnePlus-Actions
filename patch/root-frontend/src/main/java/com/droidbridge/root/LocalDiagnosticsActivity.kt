package com.droidbridge.root

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.droidbridge.ui.product.runtime.PublicCalls
import com.droidbridge.ui.product.runtime.PublicResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Cross-app launch only; this activity never consumes Intent extras or returns data.
 * Only a foreground user can confirm the two immutable, bundled read-only diagnostic scripts.
 * Root executes through the already authenticated frontend/daemon link, never ChatGPT's process.
 */
class LocalDiagnosticsActivity : Activity() {
    private enum class Diagnostic(val title: String, val asset: String) {
        CPU("CPU / 系统状态", "local-diagnostics/cpu.sh"),
        GAME("王者荣耀线程快照", "local-diagnostics/game_threads.sh"),
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var cpu: Button
    private lateinit var game: Button
    private lateinit var copy: Button
    private var busy = false
    private var report: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Prevent another app from retrieving the diagnostics via Android's result mechanism or
        // a task-preview screenshot; the user can still choose to copy the report.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        container.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(dp(20) + bars.left, dp(20) + bars.top, dp(20) + bars.right, dp(20) + bars.bottom)
            insets
        }
        val title = TextView(this).apply {
            text = "本地 Root 诊断"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
        }
        container.addView(title)
        container.addView(TextView(this).apply {
            text = "DroidBridge 独立诊断页 · 每次读取均需你确认。不会自动发送给 ChatGPT，不会修改系统参数。"
            textSize = 15f
            setPadding(0, dp(8), 0, dp(12))
        })
        cpu = Button(this).apply {
            text = "读取 CPU 与系统状态"
            filterTouchesWhenObscured = true
            setOnClickListener { confirm(Diagnostic.CPU) }
        }
        game = Button(this).apply {
            text = "读取王者荣耀线程"
            filterTouchesWhenObscured = true
            setOnClickListener { confirm(Diagnostic.GAME) }
        }
        copy = Button(this).apply {
            text = "复制报告（手动粘贴）"
            filterTouchesWhenObscured = true
            isEnabled = false
            setOnClickListener {
                val text = report ?: return@setOnClickListener
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("DroidBridge 本地诊断", text))
                Toast.makeText(this@LocalDiagnosticsActivity, "已复制，请检查内容后再分享", Toast.LENGTH_SHORT).show()
            }
        }
        container.addView(cpu)
        container.addView(game)
        container.addView(copy)
        status = TextView(this).apply {
            text = "等待选择诊断项"
            textSize = 14f
            setPadding(0, dp(12), 0, dp(8))
        }
        container.addView(status)
        output = TextView(this).apply {
            text = "未执行"
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(output, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        container.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(container)
    }

    private fun confirm(diagnostic: Diagnostic) {
        if (busy || isFinishing || !hasWindowFocus()) return
        val dialog = AlertDialog.Builder(this)
            .setTitle("授权本次只读操作")
            .setMessage("读取：${diagnostic.title}\n使用 DroidBridge 已取得的 Root 权限。仅返回本地报告，不执行任意命令，不修改设置。")
            .setNegativeButton("取消", null)
            .setPositiveButton("同意并读取") { _, _ -> runDiagnostic(diagnostic) }
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true
    }

    private fun runDiagnostic(diagnostic: Diagnostic) {
        if (busy || isFinishing) return
        busy = true
        cpu.isEnabled = false
        game.isEnabled = false
        copy.isEnabled = false
        report = null
        output.text = "读取中…"
        status.text = "连接 DroidBridge 后端…"
        scope.launch {
            try {
                val connection = (application as RootApplication).graph.connection
                val ready = withTimeoutOrNull(8_000) {
                    connection.daemon.first { it?.started == true }
                }
                if (ready == null) {
                    status.text = "DroidBridge Root 后端未就绪"
                    output.text = "请确认 APatch 模块已启用、重启手机并打开 DroidBridge Root。"
                    return@launch
                }
                // Only the two fixed packaged assets above are accepted; no caller-supplied command,
                // package name, filesystem path, MCP URL, or token can cross this boundary.
                val script = assets.open(diagnostic.asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val calls = PublicCalls({ envelope -> connection.submit(envelope) })
                status.text = "正在执行只读诊断…"
                Log.i(TAG, "confirmed read: ${diagnostic.name}")
                val result = withTimeoutOrNull(25_000) {
                    calls.call("command", "run", buildJsonObject {
                        put("command", script)
                        put("run_as", "root")
                        put("timeout_ms", 15_000)
                        put("max_output_bytes", 32_768)
                        put("as_task", false)
                    })
                }
                when (result) {
                    null -> {
                        status.text = "读取超时"
                        output.text = "操作超时，后端的读取命令有独立的执行时限。"
                    }
                    is PublicResult.Failure -> {
                        status.text = "读取失败：${result.error.code}"
                        output.text = "DroidBridge 未授予或未能完成此操作。请检查本地模块状态。"
                    }
                    is PublicResult.Success -> showResult(diagnostic, result.value)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status.text = "无法读取"
                output.text = "本地诊断连接或资源不可用。"
            } finally {
                Log.i(TAG, "read completed or stopped: ${diagnostic.name}")
                busy = false
                cpu.isEnabled = true
                game.isEnabled = true
                copy.isEnabled = report != null
            }
        }
    }

    private fun showResult(diagnostic: Diagnostic, result: JsonObject) {
        fun text(key: String) = (result[key] as? JsonPrimitive)?.contentOrNull
        val exitCode = (result["exit_code"] as? JsonPrimitive)?.intOrNull
        val truncated = (result["stdout_truncated"] as? JsonPrimitive)?.booleanOrNull == true
        val stdout = text("stdout")
        if (text("state") != "completed" || exitCode != 0 || text("actual_run_as") != "root") {
            status.text = "诊断未成功（状态：${text("state") ?: "未知"}，退出码：${exitCode ?: "未知"}）"
            output.text = "未生成有效 Root 诊断报告。"
            return
        }
        if (stdout == null) {
            status.text = "报告不可用或超过内联限制"
            output.text = "本页不自动读取后端的引用文件；请在 DroidBridge 中检查任务。"
            return
        }
        val body = buildString {
            appendLine(diagnostic.title)
            appendLine("Root 读取成功；频率单位通常为 kHz，线程为单次采样。")
            if (truncated) appendLine("注意：后端输出已截断。")
            append(stdout)
        }
        status.text = if (truncated) "读取完成（报告截断）" else "读取完成（仅本地显示）"
        output.text = body
        report = body
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val TAG = "DBLocalDiagnostics"
    }
}
