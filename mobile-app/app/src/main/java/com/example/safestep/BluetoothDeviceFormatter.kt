package com.example.safestep

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice

object BluetoothDeviceFormatter {
    private val blockedNames = setOf(
        "unknown", "unnamed", "null", "n/a", "na", "none", "bluetooth", "misc",
        "unknown device", "noname", "no name", "isimsiz", "adsız", "generic"
    )
    private val addressLike = Regex("^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$")
    private val mostlyHex = Regex("^[0-9A-Fa-f:_ -]{8,}$")
    private val hasLetter = Regex(".*[A-Za-zÇĞİÖŞÜçğıöşü].*")
    private val manySymbols = Regex(".*[?*#@{}\\[\\]<>|\\\\/]{2,}.*")

    @SuppressLint("MissingPermission")
    fun visiblePairedDevices(devices: Collection<BluetoothDevice>): List<BluetoothDevice> {
        return devices
            .filter { it.bondState == BluetoothDevice.BOND_BONDED }
            .filter { isUsefulName(it.name) }
            .distinctBy { it.address }
            .sortedBy { it.name.trim().lowercase() }
    }

    private fun isUsefulName(rawName: String?): Boolean {
        val name = rawName?.trim().orEmpty()
        if (name.length < 3) return false
        if (!hasLetter.matches(name)) return false
        if (name.count { it.isLetterOrDigit() } < 3) return false
        if (manySymbols.matches(name)) return false

        val lowered = name.lowercase()
        if (lowered in blockedNames) return false
        if (lowered.startsWith("unknown")) return false
        if (lowered.startsWith("unnamed")) return false
        if (lowered.startsWith("le-")) return false
        if (lowered.startsWith("ble")) return false
        if (lowered.contains("unknown")) return false
        if (lowered.contains("unnamed")) return false
        if (addressLike.matches(name)) return false
        if (mostlyHex.matches(name)) return false
        return true
    }

    @SuppressLint("MissingPermission")
    fun label(device: BluetoothDevice): String = device.name.trim()
}
