package com.arc.downloadmanager.engine

import com.arc.downloadmanager.domain.model.TaskWifiPolicy

/**
 * Pure resolution of a task's effective Wi-Fi requirement from the per-task policy,
 * the legacy per-task flag and the global setting. Side-effect free so it can be
 * unit tested on the JVM and shared by the scheduler gates and the running-task checks.
 */
object TaskWifiPolicyResolver {
    /**
     * @param wifiPolicy explicit per-task policy; null (or [TaskWifiPolicy.INHERIT]) follows
     *   the other two inputs
     * @param legacyWifiOnly pre-3.1 per-task flag (kept for rows created before the policy
     *   column existed); OR-ed with the global setting, exactly as it always was
     * @param globalWifiOnly the Settings "Wi-Fi only" switch
     */
    fun requiresWifi(
        wifiPolicy: TaskWifiPolicy?,
        legacyWifiOnly: Boolean,
        globalWifiOnly: Boolean,
    ): Boolean =
        when (wifiPolicy) {
            TaskWifiPolicy.WIFI_ONLY -> true
            TaskWifiPolicy.ANY_NETWORK -> false
            null, TaskWifiPolicy.INHERIT -> legacyWifiOnly || globalWifiOnly
        }
}
