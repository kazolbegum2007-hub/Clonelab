package com.clonelab.app.view.main

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import top.niunaijun.blackbox.BlackBoxCore
import com.clonelab.app.R
import com.clonelab.app.data.Patch119AutoClean
import com.clonelab.app.util.toast

/**
 *
 * @Description: 快捷方式跳转activity
 * @Author: wukaicheng
 * @CreateDate: 2022/2/11 23:13
 */
class ShortcutActivity:AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pkg = intent.getStringExtra("pkg")
        val userID = intent.getIntExtra("userId",0)

        if (pkg.isNullOrEmpty()) {
            toast(R.string.start_fail)
            finish()
            return
        }
        if (!BlackBoxCore.get().isInstalled(pkg, userID)) {
            toast(R.string.start_fail)
            finish()
            return
        }

        lifecycleScope.launch {
            Patch119AutoClean.runBeforeLaunch(pkg, userID)
            val launched = BlackBoxCore.get().launchApk(pkg, userID)
            if (!launched) {
                toast(R.string.start_fail)
            }
            finish()
        }
    }
}
