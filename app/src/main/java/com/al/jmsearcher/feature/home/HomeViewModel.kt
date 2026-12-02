package com.al.jmsearcher.feature.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.al.jmsearcher.data.ToolPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val preferences = ToolPreferences(application)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val favoriteIds: StateFlow<Set<String>> = preferences.favoriteIds.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptySet(),
    )

    val recentIds: StateFlow<List<String>> = preferences.recentIds.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    fun setQuery(value: String) {
        _query.value = value
    }

    fun toggleFavorite(toolId: String) {
        viewModelScope.launch { preferences.toggleFavorite(toolId) }
    }

    fun markOpened(toolId: String) {
        viewModelScope.launch { preferences.markOpened(toolId) }
    }
}