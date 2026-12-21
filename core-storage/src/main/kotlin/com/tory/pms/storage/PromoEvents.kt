package com.tory.pms.storage

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SyncStatus(
    val syncing: Boolean = false,
    val scanned: Int = 0,
    val total: Int = 0,
    val added: Int = 0
)

/**
 * In-process reactive signal so live SMS arrivals and background batch syncs
 * automatically refresh the foreground promo feed with zero manual button taps.
 */
object PromoEvents {
    private val _syncStatus = MutableStateFlow(SyncStatus())
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private val _dataRevision = MutableStateFlow(0L)
    val dataRevision: StateFlow<Long> = _dataRevision.asStateFlow()

    fun updateSync(status: SyncStatus) {
        _syncStatus.value = status
    }

    fun notifyDataChanged() {
        _dataRevision.value = _dataRevision.value + 1L
    }
}
