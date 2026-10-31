package com.hermes.agent.ui.files

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.hermes.agent.data.tools.WorkspaceRoots
import com.hermes.agent.domain.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

/** What the Files screen shows: the folder being listed, its entries, or why it cannot be opened. */
data class FilesState(
    val root: File? = null,
    val dir: File? = null,
    val entries: List<File> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class FilesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(FilesState())
    val state: StateFlow<FilesState> = _state.asStateFlow()

    fun load(dir: File? = null) {
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                runCatching {
                    val root = WorkspaceRoots.resolve(context, settings)
                    val target = dir?.takeIf { FilesLogic.isInside(root, it) } ?: root
                    FilesState(root = root, dir = target, entries = FilesLogic.list(target))
                }.getOrElse { FilesState(error = it.message ?: "The workspace folder cannot be opened.") }
            }
        }
    }

    /** Copies a picked document into the folder being shown; a clashing name gets " (2)". */
    fun import(uri: Uri) {
        val dir = _state.value.dir ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                        ?: "imported"
                    val target = FilesLogic.freeName(dir, FilesLogic.safeName(name))
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    }
                }.isSuccess
            }
            if (!ok) Toast.makeText(context, "Could not add that file.", Toast.LENGTH_SHORT).show()
            load(dir)
        }
    }
}

/**
 * Library → Files: the folder the agent's file tools read and write (Settings → Advanced →
 * Workspace, or the app's own workspace). Browse it, open or share a file, add one (PDFs in and out).
 * Nothing is deleted here; the agent's own tools keep checkpoints of what they change.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(
    onBack: () -> Unit,
    viewModel: FilesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.load() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::import)
    }
    val atRoot = state.dir == null || state.dir == state.root

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (atRoot) "Files" else state.dir?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        state.dir?.let {
                            Text(
                                it.path,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (atRoot) onBack() else viewModel.load(state.dir?.parentFile) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Navigate back")
                    }
                },
                actions = {
                    if (state.dir != null) {
                        IconButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                            Icon(Icons.Outlined.UploadFile, contentDescription = "Add a file")
                        }
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.error != null -> Text(
                state.error!!,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(padding).padding(24.dp),
            )
            state.entries.isEmpty() && state.dir != null -> Text(
                "Nothing here yet. Files Jeeves writes appear here; use the add button to give it one.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(padding).padding(24.dp),
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(state.entries, key = { it.path }) { f ->
                    FileRow(
                        file = f,
                        onOpen = { if (f.isDirectory) viewModel.load(f) else openFile(context, f, Intent.ACTION_VIEW) },
                        onShare = if (f.isFile) ({ openFile(context, f, Intent.ACTION_SEND) }) else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun FileRow(file: File, onOpen: () -> Unit, onShare: (() -> Unit)?) {
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(if (file.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (file.isDirectory) "Folder" else "${FilesLogic.size(file.length())} · ${date.format(Date(file.lastModified()))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (onShare != null) {
                IconButton(onClick = onShare) { Icon(Icons.Outlined.Share, contentDescription = "Share ${file.name}") }
            }
        }
    }
}

/** View or share through the app's FileProvider; only the app's own workspace folder is served. */
private fun openFile(context: Context, file: File, action: String) {
    val uri = runCatching { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file) }.getOrNull()
    if (uri == null) {
        Toast.makeText(context, "Files outside Jeeves' own folder can be opened from your file manager.", Toast.LENGTH_LONG).show()
        return
    }
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
    val intent = Intent(action).apply {
        if (action == Intent.ACTION_SEND) {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
        } else {
            setDataAndType(uri, mime)
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(if (action == Intent.ACTION_SEND) Intent.createChooser(intent, file.name) else intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No app on this phone opens ${file.extension.ifEmpty { "this" }} files.", Toast.LENGTH_SHORT).show()
    }
}

/** Pure file helpers for [FilesScreen], testable on the JVM. */
object FilesLogic {
    /** Folders first, then by name, case-insensitive; hidden files left out. */
    fun list(dir: File): List<File> =
        dir.listFiles().orEmpty()
            .filterNot { it.name.startsWith(".") }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })

    /** True when [child] is [root] or under it, so navigation never leaves the workspace. */
    fun isInside(root: File, child: File): Boolean {
        val r = root.canonicalFile
        var c: File? = child.canonicalFile
        while (c != null) {
            if (c == r) return true
            c = c.parentFile
        }
        return false
    }

    /** A picked name as a plain file name: no path separators, no leading dots. */
    fun safeName(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\').trimStart('.').ifBlank { "imported" }

    /** [name] in [dir], or "name (2).ext", "name (3).ext"… when taken. */
    fun freeName(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || it == name) "" else ".$it" }
        var n = 2
        while (candidate.exists()) {
            candidate = File(dir, "$base ($n)$ext")
            n++
        }
        return candidate
    }

    fun size(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}
