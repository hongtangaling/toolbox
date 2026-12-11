package com.al.jmsearcher.tools.device.ble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * BLE 权限的版本差异全部收在这里。
 *
 * - Android 12（API 31）起改用 `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` 两个运行时权限，
 *   清单里给 SCAN 标了 `neverForLocation`，因此不需要再申请定位权限；
 * - Android 6–11 扫描 BLE 仍然强制要求定位权限（系统认为扫描结果能推断位置），
 *   `BLUETOOTH` / `BLUETOOTH_ADMIN` 则是安装时自动授予的普通权限。
 */
internal object BlePermissions {

    /** 当前系统版本下必须动态申请的权限。 */
    fun requiredPermissions(sdkInt: Int): List<String> = if (sdkInt >= Build.VERSION_CODES.S) {
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    /** 尚未授予的权限；为空表示可以开始扫描。 */
    fun missing(context: Context): List<String> =
        requiredPermissions(Build.VERSION.SDK_INT).filter { permission ->
            ContextCompat.checkSelfPermission(context, permission) !=
                PackageManager.PERMISSION_GRANTED
        }

    fun granted(context: Context): Boolean = missing(context).isEmpty()

    /** 权限被拒绝时的解释文案，按版本给出不同的申请理由。 */
    fun rationale(sdkInt: Int): String = if (sdkInt >= Build.VERSION_CODES.S) {
        "扫描和连接蓝牙设备需要「附近的设备」权限。本工具只用它发现周边设备并读取 GATT 数据，" +
            "不会用于定位，也不会记录设备位置。"
    } else {
        "Android 11 及以下扫描蓝牙设备时系统强制要求定位权限。本工具不会读取你的位置，" +
            "也不会保存扫描到的设备周围信息。"
    }
}
