package com.example.realtimelocation

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback

    // 原生显示控件
    private lateinit var tvGpsLat: TextView
    private lateinit var tvGpsLng: TextView
    private lateinit var tvGpsAccuracy: TextView
    private lateinit var tvGpsSpeed: TextView
    private lateinit var tvProvider: TextView
    private lateinit var tvStatus: TextView

    private val LOCATION_PERMISSION_REQUEST = 100

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // 初始化原生显示控件
        initNativeViews()

        // 初始化 WebView
        webView = findViewById(R.id.webView)
        setupWebView()

        // 初始化 Fused Location Provider
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        // 设置位置回调
        setupLocationCallback()

        // 检查并请求权限
        checkAndRequestPermissions()
    }

    private fun initNativeViews() {
        tvGpsLat = findViewById(R.id.tvGpsLat)
        tvGpsLng = findViewById(R.id.tvGpsLng)
        tvGpsAccuracy = findViewById(R.id.tvGpsAccuracy)
        tvGpsSpeed = findViewById(R.id.tvGpsSpeed)
        tvProvider = findViewById(R.id.tvProvider)
        tvStatus = findViewById(R.id.tvStatus)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
        }

        // 注入 JSBridge
        webView.addJavascriptInterface(LocationBridge(), "AndroidBridge")

        // 加载本地 HTML
        webView.loadUrl("file:///android_asset/h5/index.html")
    }

    private fun setupLocationCallback() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                locationResult.lastLocation?.let { location ->
                    updateNativeUI(location)
                    sendLocationToWeb(location)
                }
            }
        }
    }

    private fun checkAndRequestPermissions() {
        val permissions = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )

        val permissionsToRequest = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (permissionsToRequest.isNotEmpty()) {
            ActivityCompat.requestPermissions(
                this,
                permissionsToRequest.toTypedArray(),
                LOCATION_PERMISSION_REQUEST
            )
        } else {
            startLocationUpdates()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == LOCATION_PERMISSION_REQUEST) {
            if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                startLocationUpdates()
            } else {
                tvStatus.text = "❌ 权限被拒绝"
                Toast.makeText(this, "需要位置权限才能使用定位功能", Toast.LENGTH_LONG).show()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        // 配置定位请求
        val locationRequest = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            1000L // 每 1 秒更新
        ).apply {

            // 关键：步行时防止卡住
            setMinUpdateDistanceMeters(1f)   // 每走 1 米更新一次

            // 关键：尽量返回 GPS 高精度
            setWaitForAccurateLocation(true)

            // 建议保留快速更新能力
            setMinUpdateIntervalMillis(500L)
            setMaxUpdateDelayMillis(1500L)
        }.build()

        // 开始请求位置更新
        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )

        tvStatus.text = "✅ 定位中..."

        // 获取最后一次位置（快速响应）
        fusedLocationClient.lastLocation.addOnSuccessListener { location ->
            location?.let {
                updateNativeUI(it)
                sendLocationToWeb(it)
            }
        }
    }

    // 更新原生 UI
    private fun updateNativeUI(location: Location) {
        runOnUiThread {
            tvGpsLat.text = "纬度: ${String.format("%f", location.latitude)}"
            tvGpsLng.text = "经度: ${String.format("%f", location.longitude)}"
            tvGpsAccuracy.text = "精度: ${String.format("%f", location.accuracy)} 米"
            tvGpsSpeed.text = "速度: ${String.format("%f", location.speed * 3.6)} km/h"
            tvProvider.text = "来源: ${location.provider ?: "unknown"}"
            tvStatus.text = "✅ 实时定位中"
        }
    }

    // 发送位置到 WebView
    private fun sendLocationToWeb(location: Location) {
        val json = JSONObject().apply {
            put("latitude", location.latitude)
            put("longitude", location.longitude)
            put("accuracy", location.accuracy)
            put("altitude", location.altitude)
            put("speed", location.speed)
            put("bearing", location.bearing)
            put("provider", location.provider ?: "fused")
            put("timestamp", location.time)
        }

        runOnUiThread {
            webView.evaluateJavascript(
                "window.updateLocation && window.updateLocation($json);",
                null
            )
        }
    }

    override fun onPause() {
        super.onPause()
        // 暂停时停止定位更新（省电）
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    override fun onResume() {
        super.onResume()
        // 恢复时重新开始定位
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            startLocationUpdates()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    // JSBridge 类
    inner class LocationBridge {

        @JavascriptInterface
        fun requestLocation() {
            runOnUiThread {
                checkAndRequestPermissions()
            }
        }

        @JavascriptInterface
        fun showToast(message: String) {
            runOnUiThread {
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun getCurrentLocation(): String {
            // 同步获取当前位置（用于 H5 主动查询）
            return ""
        }
    }
}