package com.clonelab.app.view.apps

import android.graphics.Point
import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import cbfg.rvadapter.RVAdapter
import com.afollestad.materialdialogs.MaterialDialog
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.env.BEnvironment
import top.niunaijun.blackbox.fake.frameworks.BActivityManager
import com.clonelab.app.R
import com.clonelab.app.bean.AppInfo
import com.clonelab.app.data.Patch119AutoClean
import com.clonelab.app.databinding.FragmentAppsBinding
import com.clonelab.app.util.InjectionUtil
import com.clonelab.app.util.ShortcutUtil
import com.clonelab.app.util.inflate
import com.clonelab.app.util.toast
import com.clonelab.app.view.base.LoadingActivity
import com.clonelab.app.view.main.MainActivity
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs


/**
 *
 * @Description:
 * @Author: wukaicheng
 * @CreateDate: 2021/4/29 22:21
 */
class AppsFragment : Fragment() {

    var userID: Int = 0

    private lateinit var viewModel: AppsViewModel

    private lateinit var mAdapter: RVAdapter<AppInfo>

    private val viewBinding: FragmentAppsBinding by inflate()

    private var popupMenu: PopupMenu? = null

    private var hotfixPackage: String? = null

    // Patch 114 item 8: packages (this user) with a live clone process,
    // driving the red stop button on each tile. Mutated on the UI
    // thread only; refreshed one-shot on resume / list load / launch
    // result / stop — never polled.
    private val runningPackages = HashSet<String>()

    @Volatile
    private var runningRefreshGen = 0



    private val patchPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val pkg = hotfixPackage
            if (uri != null && pkg != null) {
                // 结果在 onStart 事务分发期间回调，这里不能同步操作 FragmentManager（showLoading），
                // 拷贝完成后由 resultLiveData 弹 toast
                viewModel.saveHotfixPatch(userID, pkg, uri)
            }
        }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel =
            ViewModelProvider(this, InjectionUtil.getAppsFactory()).get(AppsViewModel::class.java)
        userID = requireArguments().getInt("userID", 0)
        // AuditFix UI-08: restore the hotfix target across rotation /
        // process death while the document picker is open.
        hotfixPackage = savedInstanceState?.getString("hotfixPackage")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("hotfixPackage", hotfixPackage)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        viewBinding.stateView.showEmpty()

        mAdapter =
            RVAdapter<AppInfo>(requireContext(), AppsAdapter(runningPackages, { info ->
                stopApkNow(info)
            }) { info ->
                confirmManualClean(info)
            }).bind(viewBinding.recyclerView)

        viewBinding.recyclerView.adapter = mAdapter
        viewBinding.recyclerView.layoutManager = GridLayoutManager(requireContext(), 4)
        // Patch 123: tiles must not jump/move on clean/stop
        // refresh. No item animator (notifyDataSetChanged change
        // animations moved tiles), fixed size (grid size never
        // depends on content). The call-mode bar that pushed the
        // grid down/up is removed below (layout + code).
        viewBinding.recyclerView.itemAnimator = null
        viewBinding.recyclerView.setHasFixedSize(true)

        val touchCallBack = AppsTouchCallBack { from, to ->
            onItemMove(from, to)
            viewModel.updateSortLiveData.postValue(true)
        }

        val itemTouchHelper = ItemTouchHelper(touchCallBack)
        itemTouchHelper.attachToRecyclerView(viewBinding.recyclerView)

        mAdapter.setItemClickListener { _, data, _ ->
            showLoading()
            viewModel.launchApk(data.packageName, userID)
        }



        interceptTouch()
        setOnLongClick()
        return viewBinding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initData()
    }

    override fun onStart() {
        super.onStart()
        viewModel.getInstalledApps(userID)
    }

    override fun onResume() {
        super.onResume()
        // Patch 114 item 8: covers returning from a launched clone —
        // its tile must now show the stop button (and a clone that
        // died while we were away must lose it).
        refreshRunningState()
    }

    /**
     * 拖拽优化
     */
    private fun interceptTouch() {
        val point = Point()
        viewBinding.recyclerView.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_UP -> {
                    if (!isMove(point, e)) {
                        popupMenu?.show()
                    }
                    popupMenu = null
                    point.set(0, 0)
                }

                MotionEvent.ACTION_MOVE -> {
                    if (point.x == 0 && point.y == 0) {
                        point.x = e.rawX.toInt()
                        point.y = e.rawY.toInt()
                    }
                    isDownAndUp(point, e)

                    if (isMove(point, e)) {
                        popupMenu?.dismiss()
                    }
                }
            }
            return@setOnTouchListener false
        }
    }

    private fun isMove(point: Point, e: MotionEvent): Boolean {
        val max = 40

        val x = point.x
        val y = point.y

        val xU = abs(x - e.rawX)
        val yU = abs(y - e.rawY)
        return xU > max || yU > max
    }

    private fun isDownAndUp(point: Point, e: MotionEvent) {
        val min = 10
        val y = point.y
        val yU = y - e.rawY

        if (abs(yU) > min) {
            (requireActivity() as MainActivity).showFloatButton(yU < 0)
        }
    }

    private fun onItemMove(fromPosition:Int, toPosition:Int){
        if (fromPosition < toPosition) {
            for (i in fromPosition until toPosition) {
                Collections.swap(mAdapter.getItems(), i, i + 1)
            }
        } else {
            for (i in fromPosition downTo toPosition + 1) {
                Collections.swap(mAdapter.getItems(), i, i - 1)
            }
        }
        mAdapter.notifyItemMoved(fromPosition, toPosition)
    }

    private fun setOnLongClick() {
        mAdapter.setItemLongClickListener { view, data, _ ->
            popupMenu = PopupMenu(requireContext(),view).also {
                it.inflate(R.menu.app_menu)
                it.setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        R.id.app_remove -> {
                            if (data.isXpModule) {
                                toast(R.string.uninstall_module_toast)
                            } else {
                                unInstallApk(data)
                            }
                        }

                        R.id.app_clear -> {
                            clearApk(data)
                        }

                        R.id.app_stop -> {
                            stopApk(data)
                        }

                        R.id.app_hotfix -> {
                            showHotfixDialog(data)
                        }

                        R.id.app_shortcut -> {
                            ShortcutUtil.createShortcut(requireContext(), userID, data)
                        }
                    }
                    return@setOnMenuItemClickListener true
                }
                it.show()
            }
        }
    }
    private fun initData() {
        viewBinding.stateView.showLoading()
        viewModel.getInstalledApps(userID)
        viewModel.appsLiveData.observe(viewLifecycleOwner) {

            if (it != null) {
                mAdapter.setItems(it)
                // Patch 114 item 8: fresh list, fresh running snapshot.
                refreshRunningState()
                if (it.isEmpty()) {
                    viewBinding.stateView.showEmpty()
                } else {
                    viewBinding.stateView.showContent()
                }
            }
        }

        viewModel.resultLiveData.observe(viewLifecycleOwner) {
            if (!TextUtils.isEmpty(it)) {
                hideLoading()
                requireContext().toast(it)
                viewModel.getInstalledApps(userID)
                scanUser()
            }

        }

        viewModel.launchLiveData.observe(viewLifecycleOwner) {
            it?.run {
                hideLoading()
                if (!it) {
                    toast(R.string.start_fail)
                }
                // Patch 114 item 8: launch settled; if we stayed on
                // this screen the new process should show its button
                // (returning from the clone is covered by onResume).
                refreshRunningState()
            }
        }

        viewModel.updateSortLiveData.observe(viewLifecycleOwner) {
            if (this::mAdapter.isInitialized) {
                viewModel.updateApkOrder(userID, mAdapter.getItems())
            }
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.resultLiveData.value = null
        viewModel.launchLiveData.value = null
    }

    private fun unInstallApk(info: AppInfo) {
        MaterialDialog(requireContext()).show {
            title(text = getString(R.string.uninstall_app))
            message(text = getString(R.string.uninstall_profile_choice, info.name))
            positiveButton(text = getString(R.string.keep_profile_data)) {
                showLoading()
                viewModel.unInstall(info.packageName, userID, true)
            }
            neutralButton(text = getString(R.string.fresh_profile_next_install)) {
                MaterialDialog(requireContext()).show {
                    title(text = getString(R.string.fresh_profile_confirm_title))
                    message(text = getString(R.string.fresh_profile_confirm_message))
                    positiveButton(R.string.done) {
                        showLoading()
                        viewModel.unInstall(info.packageName, userID, false)
                    }
                    negativeButton(R.string.cancel)
                }
            }
            negativeButton(R.string.cancel)
        }
    }

    /**
     * 强行停止软件
     * @param info AppInfo
     */
    private fun stopApk(info: AppInfo) {
        MaterialDialog(requireContext()).show {
            title(R.string.app_stop)
            message(text = getString(R.string.app_stop_hint,info.name))
            positiveButton(R.string.done) {
                BlackBoxCore.get().stopPackage(info.packageName, userID)
                toast(getString(R.string.is_stop,info.name))
            }
            negativeButton(R.string.cancel)
        }
    }

    /**
     * Patch 114 item 8: one-tap stop from the tile's red button.
     * Same stop as the long-press menu's stopApk dialog (stopPackage
     * + toast) but with NO confirmation, per the approved demo.
     * Fail-open: a stop failure never breaks the tile/launch path.
     */
    private fun stopApkNow(info: AppInfo) {
        try {
            BlackBoxCore.get().stopPackage(info.packageName, userID)
            toast(getString(R.string.is_stop, info.name))
        } catch (e: Throwable) {
            e.printStackTrace()
        }
        // killPackageAsUser removes the process record synchronously
        // in :black, so hiding the button now is truthful; the
        // refresh below re-checks against the server snapshot.
        if (runningPackages.remove(info.packageName) && this::mAdapter.isInitialized) {
            mAdapter.notifyDataSetChanged()
        }
        refreshRunningState()
    }

    /**
     * Patch 121: big blue Manual Clean button on every tile
     * (approved demo 2026-12-20). Patch 122 (user note
     * 2026-12-20): if THIS clone is running, the popup offers
     * Force Stop first and clean then proceeds automatically
     * (Patch119AutoClean.forceStopThenManualClean, aborting if
     * the clone is still running after the stop). If it is not
     * running — or the running state is unknown, fail-open —
     * the existing confirm flow runs. The running check is a
     * binder call, so it runs on a background thread and the
     * dialog is posted back; data rules inside
     * Patch119AutoClean still apply (never login/chat, old
     * .bak deleted permanently as the dialog says).
     * Fail-open: any failure toasts and never breaks launch.
     */
    private fun confirmManualClean(info: AppInfo) {
        try {
            val pkg = info.packageName
            val uid = userID
            val name = info.name
            Thread {
                val running = try {
                    Patch119AutoClean.isTargetRunning(pkg, uid)
                } catch (e: Throwable) {
                    null
                }
                try {
                    viewBinding.recyclerView.post {
                        if (!isAdded) return@post
                        try {
                            if (running == true) {
                                android.app.AlertDialog.Builder(requireContext())
                                    .setTitle(R.string.patch121_manual_clean_title)
                                    .setMessage(
                                        getString(
                                            R.string.patch122_manual_clean_running,
                                            name, uid
                                        )
                                    )
                                    .setPositiveButton(
                                        R.string.patch122_manual_clean_force_stop_do
                                    ) { _, _ ->
                                        runManualClean(pkg, uid, forceStopFirst = true)
                                    }
                                    .setNegativeButton(R.string.cancel, null)
                                    .show()
                            } else {
                                android.app.AlertDialog.Builder(requireContext())
                                    .setTitle(R.string.patch121_manual_clean_title)
                                    .setMessage(
                                        getString(
                                            R.string.patch121_manual_clean_confirm,
                                            name, uid
                                        )
                                    )
                                    .setPositiveButton(R.string.patch121_manual_clean_do) { _, _ ->
                                        runManualClean(pkg, uid, forceStopFirst = false)
                                    }
                                    .setNegativeButton(R.string.cancel, null)
                                    .show()
                            }
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                } catch (ignored: Throwable) {
                }
            }.start()
        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    /** Patch 122: run Manual Clean (optionally force-stop first) off-thread, toast, refresh tiles. */
    private fun runManualClean(pkg: String, uid: Int, forceStopFirst: Boolean) {
        Thread {
            val result = try {
                if (forceStopFirst) {
                    Patch119AutoClean.forceStopThenManualClean(pkg, uid)
                } else {
                    Patch119AutoClean.manualClean(pkg, uid)
                }
            } catch (e: Throwable) {
                "ব্যর্থ: ${e.message}"
            }
            try {
                viewBinding.recyclerView.post {
                    try {
                        requireContext().toast(result)
                    } catch (ignored: Throwable) {
                    }
                    if (forceStopFirst) {
                        if (runningPackages.remove(pkg) && this::mAdapter.isInitialized) {
                            mAdapter.notifyDataSetChanged()
                        }
                    }
                    refreshRunningState()
                }
            } catch (ignored: Throwable) {
            }
        }.start()
    }

    /**
     * Patch 114 item 8: one-shot running-state snapshot, no polling.
     * Source of truth: BActivityManager.getRunningAppProcesses(pkg,
     * userID), served by the :black process from
     * BProcessManagerService's process map joined against the system
     * running-process list by pid — a package counts as running only
     * if a recorded clone process is actually alive. (The map itself
     * cannot be read here: it lives in :black, this UI process would
     * see an empty copy.) One binder call per tile, off the UI
     * thread; result applied on the UI thread. Fail-open: a failed
     * query keeps that package's previous state (unknown is not
     * "stopped"), and any failure leaves launching untouched.
     */
    private fun refreshRunningState() {
        try {
            if (!this::mAdapter.isInitialized) return
            val packages = ArrayList<String>()
            for (item in mAdapter.getItems()) {
                packages.add(item.packageName)
            }
            if (packages.isEmpty()) return
            val previous = HashSet(runningPackages)
            val gen = ++runningRefreshGen
            val uid = userID
            val recyclerView = viewBinding.recyclerView
            Thread {
                val nowRunning = HashSet<String>()
                for (pkg in packages) {
                    try {
                        val info = BActivityManager.get()
                            .getRunningAppProcesses(pkg, uid)
                        val list = info?.mAppProcessInfoList
                        if (list != null && !list.isEmpty()) {
                            nowRunning.add(pkg)
                        }
                    } catch (e: Throwable) {
                        if (previous.contains(pkg)) {
                            nowRunning.add(pkg)
                        }
                    }
                }
                try {
                    recyclerView.post {
                        // Drop stale snapshots (a newer refresh, e.g.
                        // the one after a stop, supersedes this one).
                        if (gen != runningRefreshGen || !isAdded) {
                            return@post
                        }
                        if (runningPackages != nowRunning) {
                            runningPackages.clear()
                            runningPackages.addAll(nowRunning)
                            if (this::mAdapter.isInitialized) {
                                mAdapter.notifyDataSetChanged()
                            }
                        }
                    }
                } catch (e: Throwable) {
                    e.printStackTrace()
                }
            }.start()
        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    /**
     * 清除软件数据
     * @param info AppInfo
     */
    private fun clearApk(info: AppInfo) {
        MaterialDialog(requireContext()).show {
            title(R.string.app_clear)
            message(text = getString(R.string.app_clear_hint,info.name))
            positiveButton(R.string.done) {
                showLoading()
                viewModel.clearApkData(info.packageName, userID)
            }
            negativeButton(R.string.cancel)
        }
    }

    /**
     * 热修复配置：选择补丁 dex/apk/jar，重启分身后生效
     * @param info AppInfo
     */
    private fun showHotfixDialog(info: AppInfo) {
        hotfixPackage = info.packageName
        val patch = BEnvironment.getHotfixPatchFile(userID, info.packageName)
        val message = if (patch.isFile) {
            val time =
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(patch.lastModified()))
            getString(R.string.hotfix_dialog_hint_exist, patch.name, "${patch.length() / 1024} KB", time)
        } else {
            getString(R.string.hotfix_dialog_hint_none)
        }
        MaterialDialog(requireContext()).show {
            title(R.string.hotfix_dialog_title)
            message(text = message)
            positiveButton(R.string.hotfix_pick) { pickHotfixPatch() }
            negativeButton(R.string.hotfix_clear) {
                viewModel.clearHotfixPatch(userID, info.packageName)
            }
        }
    }

    private fun pickHotfixPatch() {
        if (hotfixPackage == null) return
        try {
            patchPicker.launch(arrayOf("*/*"))
        } catch (e: Exception) {
            toast(R.string.hotfix_pick_fail)
        }
    }


    fun installApk(source: String) {
        // Patch 89: the spinner is UI-only — it must never throw when the
        // fragment is detached (the picker result can arrive after the
        // fragment was destroyed / the activity was recreated). The install
        // itself runs unconditionally: the ViewModel survives detachment.
        // (A never-attached instance has no ViewModel yet — MainActivity
        // routes here only when attached, so this just guards against a
        // different crash class.)
        if (!::viewModel.isInitialized) {
            return
        }
        if (isAdded) {
            showLoading()
        }
        viewModel.install(source, userID)
    }


    private fun scanUser() {
        (requireActivity() as MainActivity).scanUser()
    }

    private fun showLoading() {
        // Patch 89: requireActivity() throws IllegalStateException when
        // the fragment is detached (the #22 crash: installApk -> showLoading
        // on a detached fragment). Read the activity null-safely instead.
        (activity as? LoadingActivity)?.showLoading()
    }


    private fun hideLoading() {
        // Patch 89: same detached-fragment guard as showLoading().
        (activity as? LoadingActivity)?.hideLoading()
    }


    companion object{
        fun newInstance(userID:Int): AppsFragment {
            val fragment = AppsFragment()
            val bundle = bundleOf("userID" to userID)
            fragment.arguments = bundle
            return fragment
        }
    }



}
