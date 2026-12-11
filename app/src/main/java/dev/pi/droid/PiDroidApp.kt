package dev.pi.droid

import android.app.Activity
import android.app.Application
import android.os.Bundle

class PiDroidApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PiNotifier.createChannels(this)
        registerActivityLifecycleCallbacks(AppVisibilityTracker())
    }

    /**
     * 维护 [AppForeground.visible]，用于判断「任务完成时用户是不是已经在看
     * Pi Droid」。用计数而不是布尔值，避免 Activity 切换时被短暂判成后台。
     */
    private class AppVisibilityTracker : ActivityLifecycleCallbacks {
        private var resumed = 0

        override fun onActivityResumed(activity: Activity) {
            resumed++
            AppForeground.visible = true
        }

        override fun onActivityPaused(activity: Activity) {
            resumed = (resumed - 1).coerceAtLeast(0)
            AppForeground.visible = resumed > 0
        }

        override fun onActivityDestroyed(activity: Activity) {
            // 兜底：异常路径下没收到 pause 也不要让计数卡住。
            if (resumed <= 0) AppForeground.visible = false
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }
}
