package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.LibraryNoteEntity
import com.example.data.local.MemoryFactEntity
import com.example.di.FluxContainer
import com.example.fx.tools.WorkspaceFileItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

enum class LibraryTab {
    NOTES,
    FILES,
    MEMORY
}

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.NOTES,
    val searchQuery: String = "",
    val notes: List<LibraryNoteEntity> = emptyList(),
    val files: List<WorkspaceFileItem> = emptyList(),
    val memories: List<MemoryFactEntity> = emptyList(),
    val openedFileName: String? = null,
    val openedFileContent: String? = null,
    val openedNoteForEdit: LibraryNoteEntity? = null,
    val snackbarMessage: String? = null
)

class LibraryViewModel(private val container: FluxContainer) : ViewModel() {

    private val dao = container.dao
    private val fileManager = container.fileManager

    private val _selectedTab = MutableStateFlow(LibraryTab.NOTES)
    private val _searchQuery = MutableStateFlow("")
    private val _openedFile = MutableStateFlow<Pair<String, String>?>(null)
    private val _openedNote = MutableStateFlow<LibraryNoteEntity?>(null)
    private val _snackbar = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LibraryUiState> = combine(
        combine(_selectedTab, _searchQuery, _openedFile, _openedNote, _snackbar) { tab, query, file, note, snack ->
            Quint(tab, query, file, note, snack)
        },
        combine(dao.observeNotes(), fileManager.files, dao.observeMemoryFacts()) { notes, files, mems ->
            Triple(notes, files, mems)
        }
    ) { left, right ->
        val (tab, query, openedFile, openedNote, snackbar) = left
        val (notes, files, memories) = right
        val q = query.trim().lowercase()

        LibraryUiState(
            selectedTab = tab,
            searchQuery = query,
            notes = if (q.isEmpty()) notes else notes.filter {
                it.title.lowercase().contains(q) ||
                    it.content.lowercase().contains(q) ||
                    it.tags.lowercase().contains(q)
            },
            files = if (q.isEmpty()) files else files.filter { it.name.lowercase().contains(q) },
            memories = if (q.isEmpty()) memories else memories.filter {
                it.factKey.lowercase().contains(q) ||
                    it.factValue.lowercase().contains(q) ||
                    it.category.lowercase().contains(q)
            },
            openedFileName = openedFile?.first,
            openedFileContent = openedFile?.second,
            openedNoteForEdit = openedNote,
            snackbarMessage = snackbar
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LibraryUiState()
    )

    fun selectTab(tab: LibraryTab) {
        _selectedTab.value = tab
    }

    fun openNoteById(noteId: String) {
        _selectedTab.value = LibraryTab.NOTES
        viewModelScope.launch {
            val note = dao.getNote(noteId)
            if (note != null) {
                _openedNote.value = note
            }
        }
    }

    fun clearOpenedNote() {
        _openedNote.value = null
    }

    fun openFileFromDeepLink(fileName: String) {
        _selectedTab.value = LibraryTab.FILES
        openFile(fileName)
    }

    fun openMemoryTab() {
        _selectedTab.value = LibraryTab.MEMORY
    }

    fun updateSearch(query: String) {
        _searchQuery.value = query
    }

    fun saveNote(existingId: String?, title: String, content: String, tags: String) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val id = existingId ?: "note_${UUID.randomUUID().toString().take(10)}"
            val existing = existingId?.let { dao.getNote(it) }
            dao.upsertNote(
                LibraryNoteEntity(
                    id = id,
                    title = title.trim().ifBlank { "Untitled Note" },
                    content = content.trim(),
                    tags = tags.trim(),
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
            )
            _snackbar.value = "Saved note to Library."
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            dao.deleteNote(noteId)
            _snackbar.value = "Note removed."
        }
    }

    fun openFile(fileName: String) {
        viewModelScope.launch {
            val content = fileManager.readFile(fileName)
            if (content != null) {
                _openedFile.value = fileName to content
            } else {
                _snackbar.value = "Couldn't open '$fileName'."
            }
        }
    }

    fun closeOpenedFile() {
        _openedFile.value = null
    }

    fun saveFile(fileName: String, content: String) {
        viewModelScope.launch {
            fileManager.writeFile(fileName, content)
            _openedFile.value = null
            _snackbar.value = "Saved '$fileName'."
        }
    }

    fun deleteFile(fileName: String) {
        viewModelScope.launch {
            fileManager.deleteFile(fileName)
            if (_openedFile.value?.first == fileName) {
                _openedFile.value = null
            }
            _snackbar.value = "Removed '$fileName'."
        }
    }

    fun importDocument(uri: Uri) {
        viewModelScope.launch {
            fileManager.importDocumentFromUri(uri)
                .onSuccess { doc -> _snackbar.value = "Imported '${doc.fileName}'." }
                .onFailure { err -> _snackbar.value = err.localizedMessage ?: "Couldn't import file." }
        }
    }

    fun exportFile(fileName: String, destinationUri: Uri) {
        viewModelScope.launch {
            fileManager.exportFileToUri(fileName, destinationUri)
                .onSuccess { _snackbar.value = "Exported '$fileName'." }
                .onFailure { err -> _snackbar.value = err.localizedMessage ?: "Export failed." }
        }
    }

    fun saveMemory(existingId: String?, key: String, value: String, category: String) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val id = existingId ?: "mem_${UUID.randomUUID().toString().take(10)}"
            dao.upsertMemoryFact(
                MemoryFactEntity(
                    id = id,
                    factKey = key.trim().ifBlank { "Preference" },
                    factValue = value.trim(),
                    category = category.trim().ifBlank { "Personal" },
                    createdAt = now,
                    updatedAt = now
                )
            )
            _snackbar.value = "Saved to Memory."
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch {
            dao.deleteMemoryFact(id)
            _snackbar.value = "Forgotten."
        }
    }

    fun clearSnackbar() {
        _snackbar.value = null
    }

    private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    companion object {
        fun factory(container: FluxContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    LibraryViewModel(container) as T
            }
    }
}
