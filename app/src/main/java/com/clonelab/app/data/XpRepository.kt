package com.clonelab.app.data

import android.net.Uri
import android.webkit.URLUtil
import androidx.lifecycle.MutableLiveData
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.BlackBoxCore.getPackageManager
import com.clonelab.app.R
import com.clonelab.app.bean.XpModuleInfo
import com.clonelab.app.util.getString

/**
 *
 * @Description:
 * @Author: wukaicheng
 * @CreateDate: 2021/5/2 20:55
 */
class XpRepository {
    fun getInstallModules(modulesLiveData: MutableLiveData<List<XpModuleInfo>>) {
        // AuditFix UI-07: versionName is optional in a manifest and icon
        // load can throw; either used to kill the whole list and leave the
        // Xposed screen on its spinner forever.
        val result = mutableListOf<XpModuleInfo>()
        try {
            val moduleList = BlackBoxCore.get().installedXPModules
            moduleList.forEach {
                val icon = try {
                    it.application.loadIcon(getPackageManager())
                } catch (e: Exception) {
                    getPackageManager().defaultActivityIcon
                }
                val info = XpModuleInfo(
                        it.name ?: "",
                        it.desc ?: "",
                        it.packageName ?: "",
                        it.packageInfo?.versionName ?: "",
                        it.enable,
                        icon
                )
                result.add(info)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        modulesLiveData.postValue(result)
    }

    fun installModule(source: String, resultLiveData: MutableLiveData<String>) {
        val blackBoxCore = BlackBoxCore.get()
        try {
            val installResult = if (URLUtil.isValidUrl(source)) {
                val uri = Uri.parse(source)
                blackBoxCore.installXPModule(uri)
            } else {
                //source == packageName
                blackBoxCore.installXPModule(source)
            }

            if (installResult.success) {
                resultLiveData.postValue(getString(R.string.install_success))
            } else {
                resultLiveData.postValue(getString(R.string.install_fail, installResult.msg))
            }
        } catch (e: Exception) {
            resultLiveData.postValue(getString(R.string.install_fail, e.message ?: e.javaClass.simpleName))
        }
    }

    fun unInstallModule(packageName: String, resultLiveData: MutableLiveData<String>) {
        try {
            BlackBoxCore.get().uninstallXPModule(packageName)
            resultLiveData.postValue(getString(R.string.remove_success))
        } catch (e: Exception) {
            resultLiveData.postValue(getString(R.string.uninstall_fail))
        }
    }
}