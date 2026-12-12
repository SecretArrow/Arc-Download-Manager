package com.arc.downloadmanager

import com.arc.downloadmanager.domain.model.TaskWifiPolicy
import com.arc.downloadmanager.engine.TaskWifiPolicyResolver
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for the pure per-task Wi-Fi policy resolution. */
class TaskWifiPolicyResolverTest {
    @Test
    fun `INHERIT follows the global setting`() {
        assertFalse(TaskWifiPolicyResolver.requiresWifi(null, legacyWifiOnly = false, globalWifiOnly = false))
        assertTrue(TaskWifiPolicyResolver.requiresWifi(null, legacyWifiOnly = false, globalWifiOnly = true))
        assertTrue(TaskWifiPolicyResolver.requiresWifi(TaskWifiPolicy.INHERIT, legacyWifiOnly = false, globalWifiOnly = true))
    }

    @Test
    fun `INHERIT keeps the legacy per-task flag's OR meaning`() {
        assertTrue(TaskWifiPolicyResolver.requiresWifi(null, legacyWifiOnly = true, globalWifiOnly = false))
        assertTrue(TaskWifiPolicyResolver.requiresWifi(null, legacyWifiOnly = true, globalWifiOnly = true))
    }

    @Test
    fun `WIFI_ONLY forces Wi-Fi regardless of everything else`() {
        assertTrue(TaskWifiPolicyResolver.requiresWifi(TaskWifiPolicy.WIFI_ONLY, legacyWifiOnly = false, globalWifiOnly = false))
    }

    @Test
    fun `ANY_NETWORK overrides a global Wi-Fi-only setting`() {
        assertFalse(TaskWifiPolicyResolver.requiresWifi(TaskWifiPolicy.ANY_NETWORK, legacyWifiOnly = true, globalWifiOnly = true))
    }
}
