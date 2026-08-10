package com.image.resizer.pixconverter.pixcompressor.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.image.resizer.pixconverter.pixcompressor.app.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * ViewModel for the Onboarding screen.
 */
class OnboardingViewModel : ViewModel() {

    private val settingsRepository = SettingsRepository()

    private val _currentPage = MutableStateFlow(0)
    val currentPage: StateFlow<Int> = _currentPage

    private val _onboardingCompleted = MutableStateFlow(false)
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted

    val totalPages = 4

    fun onPageChanged(page: Int) {
        _currentPage.value = page
    }

    fun completeOnboarding() = viewModelScope.launch {
        settingsRepository.setOnboardingCompleted(true)
        _onboardingCompleted.value = true
    }

    fun skipOnboarding() = completeOnboarding()
}
