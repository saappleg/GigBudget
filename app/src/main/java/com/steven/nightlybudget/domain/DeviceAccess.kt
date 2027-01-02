package com.steven.nightlybudget.domain

/** Imported budgets never replace the access or privacy choices of this installation. */
fun AppState.withDeviceAccessFrom(current: AppState): AppState = copy(
    settings = settings.copy(
        tier = current.settings.tier,
        unlockedFeatures = current.settings.unlockedFeatures,
        trialEndsAtMillis = current.settings.trialEndsAtMillis,
        securityLockEnabled = current.settings.securityLockEnabled,
        autoLockMinutes = current.settings.autoLockMinutes,
    ),
)
