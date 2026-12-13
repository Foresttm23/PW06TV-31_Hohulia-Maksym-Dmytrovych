package com.example.mse.ui.screens.task23

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mse.data.source.MediaVault
import com.example.mse.logic.MediaQueries
import com.example.mse.model.Cascade
import com.example.mse.model.MediaGroup
import com.example.mse.model.MediaItem
import com.example.mse.model.MediaQuery
import com.example.mse.model.MediaRejectedException
import com.example.mse.model.MediaSort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream

data class PendingFile(val name: String, val open: () -> InputStream)

data class MediaUiState(
    val objectIndex: Int = 2,
    val items: List<MediaItem> = emptyList(),
    val query: MediaQuery = MediaQuery(),
    val visible: List<MediaItem> = emptyList(),
    val counts: Map<MediaGroup, Int> = emptyMap(),
    val totalBytes: Long = 0,
    val grid: Boolean = true,
    val importing: Pair<Int, Int>? = null,
    val rejected: List<String> = emptyList(),
    val preview: MediaItem? = null,
    val renaming: MediaItem? = null,
    val renameError: String? = null,
    val message: String? = null
) {
    val objectName: String get() = Cascade.stations[objectIndex].first
    val objectId: String get() = "obj$objectIndex"
}

class MediaLibraryViewModel(private val vault: MediaVault) : ViewModel() {
    private val _state = MutableStateFlow(MediaUiState())
    val uiState: StateFlow<MediaUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    private fun MediaUiState.recompute() = copy(
        visible = MediaQueries.apply(items, query), counts = MediaQueries.counts(items), totalBytes = items.sumOf { it.sizeBytes }
    )

    private fun refresh() = viewModelScope.launch {
        val items = vault.list(_state.value.objectId)
        _state.update { it.copy(items = items).recompute() }
    }

    fun selectObject(index: Int) {
        _state.update { it.copy(objectIndex = index, rejected = emptyList()) }
        refresh()
    }

    // Файли імпортуються послідовно з прогресом; невдалий файл не зупиняє решту, а потрапляє у список відхилених.
    fun importFiles(files: List<PendingFile>) = viewModelScope.launch {
        if (files.isEmpty()) return@launch
        val rejected = mutableListOf<String>()
        var added = 0
        files.forEachIndexed { i, f ->
            _state.update { it.copy(importing = i to files.size) }
            try {
                vault.import(_state.value.objectId, f.name, f.open)
                added++
            } catch (e: MediaRejectedException) {
                rejected += e.message ?: f.name
            } catch (e: IOException) {
                rejected += "«${f.name}»: помилка читання (${e.message})"
            } catch (e: SecurityException) {
                rejected += "«${f.name}»: доступ заборонено"
            }
        }
        val items = vault.list(_state.value.objectId)
        _state.update {
            it.copy(
                items = items, importing = null, rejected = rejected,
                message = "Додано $added" + if (rejected.isNotEmpty()) ", відхилено ${rejected.size}" else ""
            ).recompute()
        }
    }

    fun startRename(item: MediaItem?) = _state.update { it.copy(renaming = item, renameError = null) }

    fun rename(newBase: String) = viewModelScope.launch {
        val target = _state.value.renaming ?: return@launch
        try {
            val renamed = vault.rename(target.id, newBase)
            val items = vault.list(_state.value.objectId)
            _state.update {
                it.copy(items = items, renaming = null, renameError = null, preview = it.preview?.let { p -> if (p.id == renamed.id) renamed else p },
                    message = "Перейменовано на «${renamed.displayName}»").recompute()
            }
        } catch (e: MediaRejectedException) {
            _state.update { it.copy(renameError = e.message) }
        }
    }

    fun delete(item: MediaItem) = viewModelScope.launch {
        vault.delete(item.id)
        val items = vault.list(_state.value.objectId)
        _state.update { it.copy(items = items, preview = null, message = "«${item.displayName}» видалено").recompute() }
    }

    fun open(item: MediaItem?) = _state.update { it.copy(preview = item) }

    fun setGrid(grid: Boolean) = _state.update { it.copy(grid = grid) }

    fun toggleGroup(g: MediaGroup) = _state.update {
        val groups = if (g in it.query.groups) it.query.groups - g else it.query.groups + g
        it.copy(query = it.query.copy(groups = groups)).recompute()
    }

    fun setSort(sort: MediaSort) = _state.update {
        val q = if (it.query.sort == sort) it.query.copy(descending = !it.query.descending) else it.query.copy(sort = sort, descending = sort == MediaSort.DATE || sort == MediaSort.SIZE)
        it.copy(query = q).recompute()
    }

    fun setSearch(text: String) = _state.update { it.copy(query = it.query.copy(search = text)).recompute() }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun vaultFile(item: MediaItem) = vault.fileOf(item)
}
