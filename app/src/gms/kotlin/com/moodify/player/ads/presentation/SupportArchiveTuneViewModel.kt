/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.ads.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import com.moodify.player.ads.domain.OpenSupportPageUseCase
import com.moodify.player.ads.domain.SupportPageOpenResult
import javax.inject.Inject

internal sealed interface SupportMoodifyScreenState {
    @Immutable
    data object Loading : SupportMoodifyScreenState

    @Immutable
    data object Success : SupportMoodifyScreenState

    @Immutable
    data object Empty : SupportMoodifyScreenState

    @Immutable
    data class Error(
        val reason: SupportMoodifyError,
    ) : SupportMoodifyScreenState
}

internal enum class SupportMoodifyError {
    PageUnavailable,
}

internal enum class SupportMoodifyUiEvent {
    OpenFailed,
}

@HiltViewModel
internal class SupportMoodifyViewModel
    @Inject
    constructor(
        private val openSupportPage: OpenSupportPageUseCase,
    ) : ViewModel() {
        private val _screenState =
            MutableStateFlow<SupportMoodifyScreenState>(SupportMoodifyScreenState.Success)
        val screenState: StateFlow<SupportMoodifyScreenState> = _screenState.asStateFlow()

        private val eventChannel = Channel<SupportMoodifyUiEvent>(Channel.BUFFERED)
        val events = eventChannel.receiveAsFlow()

        fun onSupportMoodifyClick() {
            if (_screenState.value is SupportMoodifyScreenState.Loading) return
            _screenState.value = SupportMoodifyScreenState.Loading
            when (openSupportPage()) {
                SupportPageOpenResult.Opened -> {
                    _screenState.value = SupportMoodifyScreenState.Success
                }

                SupportPageOpenResult.Unavailable -> {
                    _screenState.value =
                        SupportMoodifyScreenState.Error(SupportMoodifyError.PageUnavailable)
                    eventChannel.trySend(SupportMoodifyUiEvent.OpenFailed)
                }
            }
        }
    }
