package com.rewardadguard.app.service

import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceHealthTest {

    @Test
    fun evaluatesAllBindingHealthStates() {
        assertEquals(ServiceHealth.CONNECTED, ServiceAccess.evaluateHealth(enabled = true, connected = true))
        assertEquals(ServiceHealth.CONNECTED, ServiceAccess.evaluateHealth(enabled = false, connected = true))
        assertEquals(
            ServiceHealth.ENABLED_BUT_DISCONNECTED,
            ServiceAccess.evaluateHealth(enabled = true, connected = false)
        )
        assertEquals(ServiceHealth.DISABLED, ServiceAccess.evaluateHealth(enabled = false, connected = false))
    }
}
