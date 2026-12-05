package com.smartfilemaster.pro.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartfilemaster.pro.data.SearchEvent
import com.smartfilemaster.pro.data.SearchFilters
import com.smartfilemaster.pro.data.SearchHit
import com.smartfilemaster.pro.data.StorageSearchEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class StorageSearchState(
    val query: String = "",
    val filters: SearchFilters = SearchFilters(),
    val results: List<SearchHit> = emptyList(),
    val running: Boolean = false,
    val scannedFolders: Int = 0,
    val finished: Boolean = false,
    val limitReached: Boolean = false,
)

class StorageSearchViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = StorageSearchEngine(application)
    private val _state = MutableStateFlow(StorageSearchState())
    val state: StateFlow<StorageSearchState> = _state.asStateFlow()
    private var job: Job? = null

    fun updateQuery(query: String) = _state.update { it.copy(query = query) }

    fun updateFilters(filters: SearchFilters, roots: List<File>) {
        _state.update { it.copy(filters = filters) }
        if (_state.value.query.isNotBlank() || _state.value.finished) start(roots)
    }

    fun start(roots: List<File>) {
        job?.cancel()
        val s = _state.value
        if (s.query.isBlank() && s.filters == SearchFilters()) {
            _state.update { it.copy(results = emptyList(), running = false, finished = false) }
            return
        }
        _state.update { it.copy(results = emptyList(), running = true, finished = false, scannedFolders = 0, limitReached = false) }
        job = viewModelScope.launch {
            try {
                engine.search(roots, s.query, s.filters).collect { event ->
                    when (event) {
                        is SearchEvent.Hits -> _state.update { it.copy(results = it.results + event.hits) }
                        is SearchEvent.Progress -> _state.update { it.copy(scannedFolders = event.scannedFolders) }
                        is SearchEvent.Done -> _state.update {
                            it.copy(running = false, finished = true, scannedFolders = event.scannedFolders, limitReached = event.limitReached)
                        }
                    }
                }
            } finally {
                _state.update { if (it.running) it.copy(running = false, finished = true) else it }
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    fun removeResult(path: String) = _state.update { s -> s.copy(results = s.results.filterNot { it.path == path }) }
}
