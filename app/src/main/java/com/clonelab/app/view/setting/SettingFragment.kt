package com.clonelab.app.view.setting

import android.content.Intent
import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.afollestad.materialdialogs.MaterialDialog
import top.niunaijun.blackbox.BlackBoxCore
import com.clonelab.app.R
import com.clonelab.app.app.AppManager
import com.clonelab.app.util.AppRestart
import com.clonelab.app.util.toast
import com.clonelab.app.view.chook.LibcHookActivity
import com.clonelab.app.view.gms.GmsManagerActivity
import com.clonelab.app.view.xp.XpActivity

/**
 *
 * @Description:
 * @Author: wukaicheng
 * @CreateDate: 2021/5/6 22:13
 */
class SettingFragment : PreferenceFragmentCompat() {

    private lateinit var xpEnable: SwitchPreferenceCompat

    private lateinit var xpModule: Preference

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.setting, rootKey)

        xpEnable = findPreference("xp_enable")!!
        xpEnable.isChecked = BlackBoxCore.get().isXPEnable


        xpEnable.setOnPreferenceChangeListener { _, newValue ->
            BlackBoxCore.get().isXPEnable = (newValue == true)
            askRestart()
            true
        }
        //xp模块跳转
        xpModule = findPreference("xp_module")!!
        xpModule.setOnPreferenceClickListener {
            val intent = Intent(requireActivity(), XpActivity::class.java)
            requireContext().startActivity(intent)
            true
        }
        //按应用禁用 libc GOT hook（反作弊兼容）
        val libcHookPreference: Preference = findPreference("libc_hook_disable")!!
        libcHookPreference.setOnPreferenceClickListener {
            LibcHookActivity.start(requireContext())
            true
        }
        initGms()

        findPreference<Preference>("diagnostic_logs")?.setOnPreferenceClickListener {
            startActivity(Intent(requireActivity(), LogsActivity::class.java))
            true
        }

        bindHideState(
            "xp_hide",
            { AppManager.mBlackBoxLoader.hideXposed() },
            { hide -> AppManager.mBlackBoxLoader.invalidHideXposed(hide) }
        )

        bindHideState(
            "root_hide",
            { AppManager.mBlackBoxLoader.hideRoot() },
            { hide -> AppManager.mBlackBoxLoader.invalidHideRoot(hide) }
        )

        bindHideState(
            "daemon_enable",
            { AppManager.mBlackBoxLoader.daemonEnable() },
            { enabled -> AppManager.mBlackBoxLoader.invalidDaemonEnable(enabled) }
        )
    }

    /**
     * Shows the switch in the state the engine actually uses, not only the
     * preference default. The loader keeps its own stored value, so the
     * checked state is set from the loader on every open.
     */
    private fun bindHideState(
        key: String,
        readValue: () -> Boolean,
        writeValue: (Boolean) -> Unit
    ) {
        val preference: SwitchPreferenceCompat = findPreference(key)!!
        preference.isChecked = readValue()
        preference.setOnPreferenceChangeListener { _, newValue ->
            writeValue(newValue == true)
            askRestart()
            true
        }
    }

    private fun askRestart() {
        MaterialDialog(requireContext()).show {
            title(R.string.restart_to_apply_title)
            message(R.string.restart_to_apply_message)
            positiveButton(R.string.restart_now) {
                AppRestart.restart(requireContext())
            }
            negativeButton(R.string.restart_later) {
                toast(R.string.restart_module)
            }
        }
    }

    private fun initGms() {
        val gmsManagerPreference: Preference = (findPreference("gms_manager")!!)

        if (BlackBoxCore.get().isSupportGms) {

            gmsManagerPreference.setOnPreferenceClickListener {
                GmsManagerActivity.start(requireContext())
                true
            }
        } else {
            gmsManagerPreference.summary = getString(R.string.no_gms)
            gmsManagerPreference.setOnPreferenceClickListener {
                MaterialDialog(requireContext()).show {
                    title(R.string.gms_manager)
                    message(R.string.gms_not_available_hint)
                    positiveButton(R.string.done)
                }
                true
            }
        }
    }
}
