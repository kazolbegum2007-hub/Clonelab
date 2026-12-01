package com.clonelab.app.app

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import com.clonelab.app.util.AppLogger

/**
 *
 * @Description:
 * @Author: wukaicheng
 * @CreateDate: 2021/4/29 21:21
 */
class App : Application() {

    companion object {

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var mContext: Context? = null

        @JvmStatic
        fun getContext(): Context {
            return mContext
                ?: throw IllegalStateException("App.getContext() called before attachBaseContext()")
        }

        @JvmStatic
        fun isAttached(): Boolean {
            return mContext != null
        }
    }

    override fun attachBaseContext(base: Context?) {
        if (base == null) {
            super.attachBaseContext(null)
            return
        }
        super.attachBaseContext(base)
        mContext = base
        AppLogger.initialize(base)
        AppLogger.info("LIFECYCLE", "attachBaseContext completed")
        AppManager.doAttachBaseContext(base)

    }

    override fun onCreate() {
        super.onCreate()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            AppLogger.failure("UNCAUGHT_EXCEPTION", "Uncaught exception on thread ${thread.name}", throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
        try {
            AppManager.doOnCreate(getContext())
            AppLogger.success("STARTUP", "AppManager initialization completed")
        } catch (error: Throwable) {
            AppLogger.failure("STARTUP", "AppManager initialization failed", error)
            throw error
        }
    }
}
