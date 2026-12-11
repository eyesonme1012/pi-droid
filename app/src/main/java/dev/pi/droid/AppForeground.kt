package dev.pi.droid

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * 「任务完成后自动切回 App」的执行层。
 *
 * Android 10 起系统禁止后台直接 startActivity，唯一稳定的豁免是
 * 「显示在其他应用上层」（SYSTEM_ALERT_WINDOW）。没有这个权限时退回
 * 通知的 fullScreenIntent：锁屏/亮屏时系统仍可能直接把 Activity 弹起来。
 */
object AppForeground {

    /** App 是否有自己的 Activity 处于 resumed 状态。由 PiDroidApp 维护。 */
    @Volatile
    var visible: Boolean = false

    /** 后台 startActivity 是否被系统允许（Q 之前都允许）。 */
    fun canStartFromBackground(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(context)

    /** API 34 起 fullScreenIntent 需要单独授权，其余版本直接可用。 */
    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.canUseFullScreenIntent()
    }

    /**
     * 把 App 拉到前台并打开指定会话。返回是否真的发起了跳转。
     * 已经在前台时什么都不做，避免抢用户当前页面。
     */
    fun bringToFront(context: Context, sessionId: String?): Boolean {
        if (visible) return false
        if (!canStartFromBackground(context)) return false
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (!sessionId.isNullOrBlank()) {
            intent.putExtra(PiNotifier.EXTRA_SESSION_ID, sessionId)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching { context.startActivity(intent) }.isSuccess
        }
        // 轮询在 IO 线程，跳转放回主线程，行为与通知点击一致。
        Handler(Looper.getMainLooper()).post {
            runCatching { context.startActivity(intent) }
        }
        return true
    }
}
