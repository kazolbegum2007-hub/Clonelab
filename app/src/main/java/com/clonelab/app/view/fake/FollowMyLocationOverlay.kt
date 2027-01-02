package com.clonelab.app.view.fake


import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import top.niunaijun.blackbox.entity.location.BLocation
import com.clonelab.app.databinding.ActivityOsmdroidBinding
import com.clonelab.app.util.inflate
import com.clonelab.app.util.toast


/**
 *
 * @Author: BlackBoxing
 * @CreateDate: 2022/3/14
 */
class FollowMyLocationOverlay : AppCompatActivity() {
    val TAG: String = "FollowMyLocationOverlay"

    private val REQUEST_PERMISSIONS_REQUEST_CODE = 1

    private val binding: ActivityOsmdroidBinding by inflate()

    private var startPoint: GeoPoint? = null

    private var hasPickedLocation = false

    private lateinit var startMarker: Marker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Configuration.getInstance().load(this, PreferenceManager.getDefaultSharedPreferences(this))
        requestTileCachePermissionIfNeeded()

        setContentView(binding.root)

        val location: BLocation? = intent.getParcelableExtra("location")

        startMarker = Marker(binding.map)
        startMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)

        val mapController = binding.map.controller
        if (location != null) {
            // AuditFix UI-01: preload is display only, not a user pick;
            // Back must cancel unless the user actually taps the map.
            pickLocation(GeoPoint(location.latitude, location.longitude), showToast = false)
            hasPickedLocation = false
            mapController.setZoom(12.5)
            mapController.setCenter(startPoint)
        } else {
            // No fake location set yet: show the world map with no marker
            // and no invented default city. Nothing is picked until the
            // user taps the map, so pressing back cancels instead of
            // silently saving a location the user never chose.
            mapController.setZoom(3.0)
            mapController.setCenter(GeoPoint(0.0, 0.0))
        }

        val mReceive: MapEventsReceiver = object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                pickLocation(p, showToast = true)
                return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                pickLocation(p, showToast = true)
                return true
            }
        }
        binding.map.overlays.add(MapEventsOverlay(mReceive))
        binding.map.setTileSource(TileSourceFactory.MAPNIK)
    }

    private fun pickLocation(point: GeoPoint, showToast: Boolean) {
        startPoint = point
        hasPickedLocation = true
        startMarker.position = point
        if (!binding.map.overlays.contains(startMarker)) {
            binding.map.overlays.add(startMarker)
        }
        binding.map.invalidate()
        if (showToast) {
            toast(point.latitude.toString() + " - " + point.longitude)
        }
    }

    override fun onBackPressed() {
        val point = startPoint
        if (hasPickedLocation && point != null) {
            finishWithResult(point)
        } else {
            setResult(Activity.RESULT_CANCELED)
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        binding.map.onResume()
    }

    override fun onPause() {
        super.onPause()
        binding.map.onPause()
    }

    private fun requestTileCachePermissionIfNeeded() {
        // The map itself needs no location permission: it only shows tiles.
        // Only Android 9 and older need storage permission for the osmdroid
        // tile cache. On Android 10+ the cache lives in app-private storage.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQUEST_PERMISSIONS_REQUEST_CODE
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_PERMISSIONS_REQUEST_CODE) {
            return
        }
        val denied = grantResults.isEmpty() ||
            grantResults.any { it != PackageManager.PERMISSION_GRANTED }
        if (denied) {
            toast(com.clonelab.app.R.string.storage_permission_denied)
        }
    }

    private fun finishWithResult(geoPoint: GeoPoint) {
        intent.putExtra("latitude", geoPoint.latitude)
        intent.putExtra("longitude", geoPoint.longitude)
        setResult(Activity.RESULT_OK, intent)
        val imm: InputMethodManager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        window.peekDecorView()?.run {
            imm.hideSoftInputFromWindow(windowToken, 0)
        }
        finish()
    }

}
