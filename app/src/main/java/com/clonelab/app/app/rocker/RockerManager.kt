package com.clonelab.app.app.rocker

import android.app.Application
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.RelativeLayout
import com.imuxuan.floatingview.FloatingMagnetView
import com.imuxuan.floatingview.FloatingView
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import com.clonelab.app.app.App
import com.clonelab.app.widget.EnFloatView
import kotlin.math.cos
import kotlin.math.sin

/**
 *
 * @Description:
 * @Author: kotlinMiku
 * @CreateDate: 2022/3/19 19:37
 */
object RockerManager {

    private const val TAG = "RockerManager"


    private const val Ea = 6378137     //   赤道半径  

    private const val Eb = 6356725     //   极半径 

    fun init(application: Application?, userId: Int) {
        // Patch 108: the location joystick is removed. The fake
        // location is set from the profile screen instead, so no
        // float view is created and no activity callbacks are
        // registered. BLocationManager is untouched. The float
        // view code below (initFloatView) is kept unused so the
        // feature can return later.
        return
    }

    private fun initFloatView(): FloatingMagnetView? {

        val params = FrameLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT,
            RelativeLayout.LayoutParams.WRAP_CONTENT
        )

        params.gravity = Gravity.START or Gravity.CENTER
        val view = EnFloatView(App.getContext())
        view.layoutParams = params

        FloatingView.get().customView(view)

        return FloatingView.get().view
    }

    private fun changeLocation(distance: Float, angle: Float, packageName: String, userId: Int) {
        val location = BLocationManager.get().getLocation(userId, packageName)

        val dx = distance  * sin(angle * Math.PI / 180.0)
        val dy = distance  * cos(angle * Math.PI / 180.0)


        val ec = Eb + (Ea - Eb) * (90.0 - location.latitude) / 90.0
        val ed = ec * cos(location.latitude * Math.PI / 180)

        val newLng = (dx / ed + location.longitude * Math.PI / 180.0) * 180.0 / Math.PI

        val newLat = (dy / ec + location.latitude * Math.PI / 180.0) * 180.0 / Math.PI
        val newLocation = BLocation(newLat, newLng)

        BLocationManager.get().setLocation(userId, packageName, newLocation)
    }


}