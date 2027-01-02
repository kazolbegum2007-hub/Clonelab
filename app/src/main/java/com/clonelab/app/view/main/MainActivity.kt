package com.clonelab.app.view.main

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.viewpager2.widget.ViewPager2
import com.afollestad.materialdialogs.MaterialDialog
import com.afollestad.materialdialogs.input.input
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.fake.frameworks.BXposedManager
import com.clonelab.app.R
import com.clonelab.app.app.App
import com.clonelab.app.app.AppManager
import com.clonelab.app.data.profile.VirtualProfileStore
import com.clonelab.app.databinding.ActivityMainBinding
import com.clonelab.app.util.BlackWatchdog
import com.clonelab.app.util.Resolution
import com.clonelab.app.util.InjectionUtil
import com.clonelab.app.util.inflate
import com.clonelab.app.util.toast
import com.clonelab.app.view.apps.AppsFragment
import com.clonelab.app.view.apps.AppsViewModel
import com.clonelab.app.view.base.LoadingActivity
import com.clonelab.app.view.fake.FakeManagerActivity
import com.clonelab.app.view.list.ListActivity
import com.clonelab.app.view.profile.UserProfileActivity
import com.clonelab.app.view.setting.SettingActivity


class MainActivity : LoadingActivity() {

    private val viewBinding: ActivityMainBinding by inflate()

    private lateinit var mViewPagerAdapter: ViewPagerAdapter

    private val fragmentList = mutableListOf<AppsFragment>()

    private var currentUser = 0

    // AuditFix UI-11: FAB double-tap guard.
    private var lastFabClickMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(viewBinding.root)
        initToolbar(viewBinding.toolbarLayout.toolbar, R.string.app_name)
        initViewPager()
        initFab()
        initToolbarSubTitle()
    }

    // Patch 101: foreground re-check — if :black died while CloneLab
    // was in the background (pruner kill + missed AMS restart), the
    // watchdog restarts it the moment the user comes back, instead
    // of waiting for the next 30 s tick. Never throws (recheckNow
    // is fully guarded); no-op when the watchdog never started.
    override fun onResume() {
        super.onResume()
        BlackWatchdog.recheckNow()
    }

    private fun initToolbarSubTitle() {
        updateUserRemark(0)
        viewBinding.toolbarLayout.toolbar.setOnClickListener {
            openRemarkDialog()
        }
        viewBinding.toolbarLayout.toolbar.setOnLongClickListener {
            showProfileDialog()
            true
        }
    }

    private fun openRemarkDialog() {
        MaterialDialog(this).show {
            title(res = R.string.userRemark)
            input(
                hintRes = R.string.userRemark,
                prefill = viewBinding.toolbarLayout.toolbar.subtitle
            ) { _, input ->
                AppManager.mRemarkSharedPreferences.edit {
                    putString("Remark$currentUser", input.toString())
                    viewBinding.toolbarLayout.toolbar.subtitle = input
                }
            }
            positiveButton(res = R.string.done)
            negativeButton(res = R.string.cancel)
        }
    }

    private fun showProfileDialog() {
        val profile = VirtualProfileStore.getOrCreate(this, currentUser)
        val remark = AppManager.mRemarkSharedPreferences
            .getString("Remark$currentUser", "User $currentUser") ?: "User $currentUser"
        MaterialDialog(this).show {
            title(text = getString(R.string.virtual_profile_title, currentUser))
            message(text = getString(R.string.virtual_profile_message, profile.profileId, remark))
            neutralButton(R.string.user_profile_settings) {
                UserProfileActivity.start(this@MainActivity, currentUser)
            }
            positiveButton(R.string.done)
        }
    }

    private fun initViewPager() {

        val userList = BlackBoxCore.get().users
        userList.forEach {
            VirtualProfileStore.getOrCreate(this, it.id)
            fragmentList.add(AppsFragment.newInstance(it.id))
        }

        currentUser = userList.firstOrNull()?.id ?: 0
        VirtualProfileStore.getOrCreate(this, currentUser)
        VirtualProfileStore.getOrCreate(this, userList.size)
        fragmentList.add(AppsFragment.newInstance(userList.size))

        mViewPagerAdapter = ViewPagerAdapter(this)
        mViewPagerAdapter.replaceData(fragmentList)
        viewBinding.viewPager.adapter = mViewPagerAdapter
        viewBinding.dotsIndicator.setViewPager2(viewBinding.viewPager)
        viewBinding.viewPager.registerOnPageChangeCallback(object :
            ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                currentUser = fragmentList[position].userID
                VirtualProfileStore.getOrCreate(this@MainActivity, currentUser)
                updateUserRemark(currentUser)
                showFloatButton(true)
            }
        })

    }

    private fun initFab() {
        viewBinding.fab.setOnClickListener {
            // AuditFix UI-11: ignore repeat taps stacking duplicate pickers.
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastFabClickMs < 800) return@setOnClickListener
            lastFabClickMs = now
            val userId = viewBinding.viewPager.currentItem
            // The trailing page is a user that does not exist yet: cloning
            // into it creates it. Ask for this user's profile first, so
            // language / timezone / country / default location are set
            // before the first clone is installed into it.
            val isNewUserPage = userId >= BlackBoxCore.get().users.size
            if (isNewUserPage && !VirtualProfileStore.getSettings(this, userId).configured) {
                profileResult.launch(UserProfileActivity.newIntent(this, userId))
            } else {
                openAppPicker(userId)
            }
        }
    }

    private fun openAppPicker(userId: Int) {
        val intent = Intent(this, ListActivity::class.java)
        intent.putExtra("userID", userId)
        apkPathResult.launch(intent)
    }

    private val profileResult =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) {
                val userId = it.data?.getIntExtra(
                    UserProfileActivity.EXTRA_USER_ID,
                    viewBinding.viewPager.currentItem
                ) ?: viewBinding.viewPager.currentItem
                openAppPicker(userId)
            }
            // Back pressed on the profile screen: stay on the page and
            // install nothing. The prompt appears again next time.
        }

    fun showFloatButton(show: Boolean) {
        val tranY: Float = Resolution.convertDpToPixel(120F, App.getContext())
        val time = 200L
        if (show) {
            viewBinding.fab.animate().translationY(0f).alpha(1f).setDuration(time)
                .start()
        } else {
            viewBinding.fab.animate().translationY(tranY).alpha(0f).setDuration(time)
                .start()
        }
    }

    fun scanUser() {
        val userList = BlackBoxCore.get().users

        if (fragmentList.size == userList.size) {
            fragmentList.add(AppsFragment.newInstance(fragmentList.size))
        } else if (fragmentList.size > userList.size + 1) {
            fragmentList.removeLast()
        }

        mViewPagerAdapter.notifyDataSetChanged()

    }

    private fun updateUserRemark(userId: Int) {
        var remark = AppManager.mRemarkSharedPreferences.getString("Remark$userId", "User $userId")
        if (remark.isNullOrEmpty()) {
            remark = "User $userId"
        }

        viewBinding.toolbarLayout.toolbar.subtitle = remark
    }

    private val apkPathResult =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) {
                it.data?.let { data ->
                    val userId = data.getIntExtra("userID", 0)
                    val source = data.getStringExtra("source")
                    if (source != null) {
                        installApkForUser(userId, source)
                    }
                }

            }
        }

    // Patch 89: deliver the picked APK to the ATTACHED fragment for this
    // page (ViewPager2 tags it "f<position>") — never trust fragmentList:
    // it holds stale instances after a swipe-away (FragmentStateAdapter
    // destroys off-screen fragments) or an activity recreation (onCreate
    // rebuilds the list while the FragmentManager restores the old
    // fragments). A stale index could also install into the wrong user
    // (scanUser() can removeLast() between launch and result).
    private fun installApkForUser(userId: Int, source: String) {
        val attached = supportFragmentManager.findFragmentByTag("f$userId") as? AppsFragment
        if (attached != null && attached.isAdded) {
            attached.installApk(source)
            return
        }
        // No attached fragment for this user — run the install from the
        // Activity so the picked APK is not lost; the result toast comes
        // from the activity-scoped ViewModel below.
        installApkFallback(userId, source)
    }

    private val fallbackInstallVm: AppsViewModel by lazy {
        ViewModelProvider(this, InjectionUtil.getAppsFactory()).get(AppsViewModel::class.java)
    }

    private fun installApkFallback(userId: Int, source: String) {
        // Clear any stale result first so the one-shot observer below only
        // fires for THIS install (LiveData replays its last value to new
        // observers).
        fallbackInstallVm.resultLiveData.value = null
        val observer = object : Observer<String> {
            override fun onChanged(msg: String?) {
                if (msg.isNullOrEmpty()) {
                    return
                }
                fallbackInstallVm.resultLiveData.removeObserver(this)
                hideLoading()
                toast(msg)
            }
        }
        fallbackInstallVm.resultLiveData.observe(this, observer)
        try {
            // Best-effort spinner: the result callback can arrive while the
            // FragmentManager state is saved; the install must still run.
            showLoading()
        } catch (e: Exception) {
        }
        fallbackInstallVm.install(source, userId)
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem?): Boolean {
        when (item?.itemId) {
            R.id.main_setting -> {
                SettingActivity.start(this)
            }

            R.id.fake_location -> {
                val intent = Intent(this, FakeManagerActivity::class.java)
                intent.putExtra("userID", currentUser)
                startActivity(intent)
            }

            R.id.main_refresh_process -> {
                BXposedManager.get().killAllProcesses()
                toast(R.string.refresh_process_done)
            }
        }

        return true
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, MainActivity::class.java)
            context.startActivity(intent)
        }
    }

}
