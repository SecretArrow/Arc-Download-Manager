package com.arc.downloadmanager.ui.files

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arc.downloadmanager.R
import com.arc.downloadmanager.data.repository.FileCategory
import com.arc.downloadmanager.data.repository.FileItem
import com.arc.downloadmanager.data.repository.FileRepository
import com.arc.downloadmanager.data.vault.VaultRepository
import com.arc.downloadmanager.util.FileIntents
import com.arc.downloadmanager.util.ShareUris
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FilesViewModel
    @Inject
    constructor(
        @ApplicationContext private val appContext: Context,
        private val fileRepository: FileRepository,
        private val vaultRepository: VaultRepository,
    ) : ViewModel() {
        private val _files = MutableStateFlow<List<FileItem>>(emptyList())
        val files: StateFlow<List<FileItem>> = _files.asStateFlow()

        private val _category = MutableStateFlow<FileCategory?>(null)
        val category: StateFlow<FileCategory?> = _category.asStateFlow()

        private val _query = MutableStateFlow("")
        val query: StateFlow<String> = _query.asStateFlow()

        init {
            refresh()
        }

        fun refresh() {
            viewModelScope.launch {
                _files.value = runCatching { fileRepository.listAll() }.getOrDefault(emptyList())
            }
        }

        fun selectCategory(category: FileCategory?) {
            _category.value = category
        }

        fun search(query: String) {
            _query.value = query
        }

        fun visibleFiles(): List<FileItem> =
            _files.value
                .filter { _category.value == null || it.category == _category.value }
                .filter { _query.value.isBlank() || it.name.contains(_query.value, ignoreCase = true) }

        fun delete(item: FileItem) {
            viewModelScope.launch {
                fileRepository.delete(item.uri)
                refresh()
            }
        }

        fun rename(
            item: FileItem,
            newName: String,
            onDone: (Boolean) -> Unit,
        ) {
            viewModelScope.launch {
                val ok = fileRepository.rename(item.uri, newName)
                refresh()
                onDone(ok)
            }
        }

        fun open(
            item: FileItem,
            onResult: (FileIntents.LaunchResult) -> Unit,
        ) {
            val uri = ShareUris.accessibleOrNull(appContext, Uri.parse(item.uri))
            if (uri == null) {
                onResult(FileIntents.LaunchResult.Failed)
                return
            }
            onResult(FileIntents.launch(appContext, FileIntents.viewIntent(uri, item.name, item.mime)))
        }

        fun share(
            item: FileItem,
            onResult: (FileIntents.LaunchResult) -> Unit,
        ) {
            val uri = ShareUris.accessibleOrNull(appContext, Uri.parse(item.uri))
            if (uri == null) {
                onResult(FileIntents.LaunchResult.Failed)
                return
            }
            onResult(FileIntents.launch(appContext, FileIntents.shareIntent(listOf(uri), listOf(item.name), item.mime)))
        }

        /** "Save to Vault": encrypt a downloaded file into the private vault. */
        fun saveToVault(
            item: FileItem,
            onNavigate: () -> Unit,
        ) {
            viewModelScope.launch {
                when (
                    val r = vaultRepository.saveFromExternal(Uri.parse(item.uri), item.name, item.mime)
                ) {
                    is VaultRepository.ExternalSaveResult.Done ->
                        Toast.makeText(appContext, appContext.getString(R.string.vault_saved_to_vault, r.name), Toast.LENGTH_LONG).show()
                    VaultRepository.ExternalSaveResult.Failed ->
                        Toast.makeText(appContext, R.string.vault_import_failed, Toast.LENGTH_LONG).show()
                    VaultRepository.ExternalSaveResult.NeedsSetup,
                    VaultRepository.ExternalSaveResult.NeedsUnlock,
                    -> onNavigate()
                }
            }
        }
    }
