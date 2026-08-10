package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * ViewModel for the Splash screen.
 * Determines the navigation destination after the splash delay.
 */
class SplashViewModel : ViewModel() {

    sealed class NavigationDestination {
        object Idle : NavigationDestination()
        object Onboarding : NavigationDestination()
        object Home : NavigationDestination()
    }

    private val _destination = MutableStateFlow<NavigationDestination>(NavigationDestination.Idle)
    val destination: StateFlow<NavigationDestination> = _destination

    init {
        startSplashTimer()
    }

    private fun startSplashTimer() = viewModelScope.launch {
        delay(2000L) // 2-second splash
        _destination.value = if (PaperUtils.isOnboardingCompleted()) {
            NavigationDestination.Home
        } else {
            NavigationDestination.Onboarding
        }
    }
}
