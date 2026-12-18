package com.mytv.net

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Sets the TV's Private DNS to AdGuard DNS, which blocks ads and trackers for every app on the TV.
 * Android only lets an app change this after a one-time permission grant over adb:
 *   adb shell pm grant com.mytv android.permission.WRITE_SECURE_SETTINGS
 */
object AdGuard {
    const val HOST = "dns.adguard-dns.com"
    const val GRANT = "adb shell pm grant com.mytv android.permission.WRITE_SECURE_SETTINGS"

    fun canWrite(c: Context) = c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    fun isOn(c: Context): Boolean = try {
        Settings.Global.getString(c.contentResolver, "private_dns_mode") == "hostname" &&
            Settings.Global.getString(c.contentResolver, "private_dns_specifier") == HOST
    } catch (e: Exception) { false }

    /** Returns true when the DNS is now AdGuard's (or now off, for [on] = false). */
    fun set(c: Context, on: Boolean): Boolean {
        if (!canWrite(c)) return false
        return try {
            if (on) {
                Settings.Global.putString(c.contentResolver, "private_dns_specifier", HOST)
                Settings.Global.putString(c.contentResolver, "private_dns_mode", "hostname")
            } else {
                Settings.Global.putString(c.contentResolver, "private_dns_mode", "opportunistic")
            }
            isOn(c) == on
        } catch (e: Exception) { false }
    }
}
