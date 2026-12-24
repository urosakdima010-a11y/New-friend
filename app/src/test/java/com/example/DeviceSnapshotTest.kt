package com.example

import com.example.system.DeviceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceSnapshotTest {

    @Test
    fun usedRatio_handlesNormalAndBrokenValues() {
        assertEquals(0.75f, DeviceSnapshot.usedRatio(total = 100, free = 25), 0.0001f)
        assertEquals(0f, DeviceSnapshot.usedRatio(total = 0, free = 10), 0.0001f)
        assertEquals(0f, DeviceSnapshot.usedRatio(total = 100, free = 500), 0.0001f)
        assertEquals(1f, DeviceSnapshot.usedRatio(total = 100, free = -5), 0.0001f)
    }

    @Test
    fun formatBytes_usesRussianUnits() {
        assertEquals("512 Б", DeviceSnapshot.formatBytes(512))
        assertEquals("2 КБ", DeviceSnapshot.formatBytes(2048))
        assertEquals("820 МБ", DeviceSnapshot.formatBytes(820L * 1024 * 1024))
        assertEquals("1,5 ГБ", DeviceSnapshot.formatBytes(1536L * 1024 * 1024))
    }

    @Test
    fun snapshotRatios_comeFromFields() {
        val s = DeviceSnapshot(ramTotalBytes = 8, ramAvailableBytes = 2, storageTotalBytes = 10, storageFreeBytes = 5)
        assertEquals(0.75f, s.ramUsedRatio, 0.0001f)
        assertEquals(0.5f, s.storageUsedRatio, 0.0001f)
    }
}
