package com.campus.assistant.ui.qzxy

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** 蓝牙搜索到的附近设备（只保留名称、地址和信号强度，不保存、不上传）。 */
data class NearbyBleDevice(val name: String, val mac: String, val rssi: Int)

/** 蓝牙扫描的纯规则（便于单元测试）。 */
object BleScanRules {
    /** 参考项目 B 的蓝牙扫描规则：设备名包含 KLCXKJ-Water（不区分大小写）。 */
    const val NAME_KEYWORD = "KLCXKJ-Water"

    fun matches(name: String?): Boolean = name?.contains(NAME_KEYWORD, ignoreCase = true) == true

    /**
     * 当前系统版本扫描 BLE 真正需要的权限（参考项目 B 的 ScanPermission）：
     * Android 12+ 只需“附近的设备”，Android 11 及以下强制要求定位权限。
     */
    val requiredPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasPermissions(context: Context): Boolean = requiredPermissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun deniedMessage(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        "未授予“附近的设备”权限，无法搜索附近设备"
    } else {
        "未授予定位权限，无法搜索附近设备（Android 11 及以下系统要求）"
    }
}

/**
 * 基于 Android 原生 BLE 扫描的附近趣智校园设备搜索（不依赖第三方库，不连接 GATT）。
 * 扫描到设备后由界面把设备 MAC 交给服务端设备信息接口换取序列号，与参考项目 B 的流程一致。
 */
class NearbyBleScanner(context: Context) {
    private val manager = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = manager?.adapter
    private var scanning = false
    private var callback: ScanCallback? = null

    val isSupported: Boolean get() = adapter != null
    val isBluetoothEnabled: Boolean get() = adapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun start(onFound: (NearbyBleDevice) -> Unit, onError: (String) -> Unit): Boolean {
        if (scanning) return true
        if (adapter == null) {
            onError("此手机不支持蓝牙")
            return false
        }
        if (!adapter.isEnabled) {
            onError("请先开启手机蓝牙后再搜索")
            return false
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            onError("蓝牙尚未就绪，请稍后重试")
            return false
        }
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device
                val name = device.name?.takeIf { it.isNotBlank() } ?: result.scanRecord?.deviceName
                if (BleScanRules.matches(name)) {
                    onFound(NearbyBleDevice(name = name ?: BleScanRules.NAME_KEYWORD, mac = device.address, rssi = result.rssi))
                }
            }

            override fun onScanFailed(errorCode: Int) {
                scanning = false
                callback = null
                onError("蓝牙扫描失败（错误码 $errorCode），请关闭蓝牙再重新开启后重试")
            }
        }
        callback = cb
        scanning = true
        return try {
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            scanner.startScan(null, settings, cb)
            true
        } catch (e: SecurityException) {
            scanning = false
            callback = null
            onError("未授予蓝牙扫描权限")
            false
        } catch (e: IllegalStateException) {
            scanning = false
            callback = null
            onError("蓝牙尚未就绪，请稍后重试")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (!scanning) return
        scanning = false
        val cb = callback ?: return
        callback = null
        runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
    }
}
