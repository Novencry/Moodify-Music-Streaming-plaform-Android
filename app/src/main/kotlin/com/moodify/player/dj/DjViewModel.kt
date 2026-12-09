/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.dj

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DjViewModel
@Inject
constructor(
    private val manager: DjManager,
) : ViewModel() {
    private val _events = MutableSharedFlow<DjSet>(extraBufferCapacity = 1)
    val events: SharedFlow<DjSet> = _events.asSharedFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    fun onDjPressed() {
        if (_loading.value) return
        _loading.value = true
        viewModelScope.launch {
            runCatching { manager.buildNextSet() }
                .onSuccess { _events.emit(it) }
                .onFailure { _loading.value = false }
                .also { _loading.value = false }
        }
    }
}
