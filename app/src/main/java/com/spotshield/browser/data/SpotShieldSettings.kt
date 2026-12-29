package com.spotshield.browser.data

data class SpotShieldSettings(
    val shieldsEnabled: Boolean = true,
    val backgroundPlaybackEnabled: Boolean = true,
    val watchdogEnabled: Boolean = true,
    val autoRecoveryEnabled: Boolean = true,
    val stallDetectionSeconds: Int = 10,
    val transitionGraceSeconds: Int = 5,
    val recoveryDelaySeconds: Int = 2,
    val maxRecoveryAttempts: Int = 3,
    val recoveryCooldownSeconds: Int = 30
)
