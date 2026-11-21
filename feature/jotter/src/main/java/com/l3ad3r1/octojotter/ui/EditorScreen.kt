package com.l3ad3r1.octojotter.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.Surface
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.InsertLink
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Tab
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import com.l3ad3r1.octojotter.data.local.NoteEntity
import com.l3ad3r1.octojotter.ui.theme.MonoFontFamily
import com.l3ad3r1.octojotter.ui.theme.OctoStatusColors
import com.l3ad3r1.octojotter.ui.theme.LightStatusColors
import com.l3ad3r1.octojotter.ui.theme.DarkStatusColors
import com.l3ad3r1.octojotter.ui.theme.octoStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.io.File


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    noteId: Int,
    viewModel: NoteViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToEditor: (Int) -> Unit,
    onNavigateToHistory: () -> Unit
) {
    LaunchedEffect(noteId) {
        viewModel.loadNote(noteId)
    }

    val note by viewModel.editingNote.collectAsState()
    val editorTitle by viewModel.editorTitle.collectAsState()
    val editorContent by viewModel.editorContent.collectAsState()
    val saveStatus by viewModel.saveStatus.collectAsState()
    val pendingDraft by viewModel.pendingDraft.collectAsState()
    val availableFolders by viewModel.allFolders.collectAsState()
    val pluginCommands by viewModel.pluginCommands.collectAsState()
    val pluginSnippets by viewModel.pluginSnippets.collectAsState()
    var showPluginMenu by remember { mutableStateOf(false) }

    val handleExit = {
        viewModel.clearDraftForCurrentNote()
        onNavigateBack()
    }

    BackHandler(onBack = handleExit)

    pendingDraft?.let { draft ->
        AlertDialog(
            onDismissRequest = { /* Force explicit user choice */ },
            title = {
                Text(
                    text = "Recover Unsaved Draft?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "We found an unsaved draft from a previous session. Would you like to recover your unsaved changes or discard them?",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.recoverDraft(draft) },
                    modifier = Modifier.testTag("recover_draft_button")
                ) {
                    Text("Recover")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.discardDraft(draft) },
                    modifier = Modifier.testTag("discard_draft_button")
                ) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }

    val context = LocalContext.current
    var isEditing by remember { mutableStateOf(false) }
    var showDrawingDialog by remember { mutableStateOf(false) }

    var showAiActions by remember { mutableStateOf(false) }
    var showDocumentChat by remember { mutableStateOf(false) }

    var textFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = editorContent,
                selection = androidx.compose.ui.text.TextRange(editorContent.length)
            )
        )
    }

    // Each entry is a full-text snapshot (one per keystroke), so an uncapped
    // stack grows O(n²) with note length over a long editing session.
    val MAX_UNDO_STEPS = 100
    var undoStack by remember { mutableStateOf(listOf<Pair<String, TextFieldValue>>()) }
    var redoStack by remember { mutableStateOf(listOf<Pair<String, TextFieldValue>>()) }

    fun performUndo() {
        if (undoStack.isNotEmpty()) {
            val last = undoStack.last()
            undoStack = undoStack.dropLast(1)
            redoStack = redoStack + Pair(editorTitle, textFieldValue)
            textFieldValue = last.second
            viewModel.onNoteTextChanged(last.first, last.second.text)
        }
    }

    fun performRedo() {
        if (redoStack.isNotEmpty()) {
            val last = redoStack.last()
            redoStack = redoStack.dropLast(1)
            undoStack = undoStack + Pair(editorTitle, textFieldValue)
            textFieldValue = last.second
            viewModel.onNoteTextChanged(last.first, last.second.text)
        }
    }

    LaunchedEffect(editorContent) {
        // The effect runs a frame after its key changed. While typing fast the view
        // model has already moved on, and writing the stale key back dropped letters.
        if (editorContent != viewModel.editorContent.value) return@LaunchedEffect
        if (textFieldValue.text != editorContent) {
            textFieldValue = textFieldValue.copy(
                text = editorContent,
                selection = if (textFieldValue.selection.start <= editorContent.length && textFieldValue.selection.end <= editorContent.length) {
                    textFieldValue.selection
                } else {
                    androidx.compose.ui.text.TextRange(editorContent.length)
                }
            )
        }
    }

    fun insertMarkdown(syntax: String, suffix: String = "") {
        val text = textFieldValue.text
        val selection = textFieldValue.selection
        val start = selection.start
        val end = selection.end

        val selectedText = text.substring(start, end)
        // A trailing space marks a line prefix (headings, lists, quotes, tasks) -
        // those get no closing token. Wrap tokens (**, *, ~~, `) mirror themselves.
        val isLinePrefix = syntax.endsWith(" ")
        val actualSuffix = when {
            suffix.isNotEmpty() -> suffix
            isLinePrefix -> ""
            else -> syntax
        }
        val newText = text.substring(0, start) + syntax + selectedText + actualSuffix + text.substring(end)
        
        val newSelectionStart = if (start == end) {
            start + syntax.length
        } else {
            start + syntax.length + selectedText.length + actualSuffix.length
        }
        
        val newSelectionEnd = if (start == end) {
            start + syntax.length
        } else {
            newSelectionStart
        }
        
        undoStack = (undoStack + Pair(editorTitle, textFieldValue)).takeLast(MAX_UNDO_STEPS)
        redoStack = emptyList()
        
        textFieldValue = TextFieldValue(
            text = newText,
            selection = androidx.compose.ui.text.TextRange(newSelectionStart, newSelectionEnd)
        )
        viewModel.onNoteTextChanged(editorTitle, newText)
    }

    fun insertTextAtCursor(insertedText: String) {
        val text = textFieldValue.text
        val selection = textFieldValue.selection
        val start = selection.start
        val end = selection.end
        val newText = text.substring(0, start) + insertedText + text.substring(end)
        val cursor = start + insertedText.length
        undoStack = (undoStack + Pair(editorTitle, textFieldValue)).takeLast(MAX_UNDO_STEPS)
        redoStack = emptyList()
        
        textFieldValue = TextFieldValue(
            text = newText,
            selection = TextRange(cursor)
        )
        viewModel.onNoteTextChanged(editorTitle, newText)
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val imagePath = copyImageToNoteAttachment(context, uri, noteId)
        if (imagePath != null) {
            insertTextAtCursor("\n![Image]($imagePath)\n")
        } else {
            Toast.makeText(context, "Couldn't add that image.", Toast.LENGTH_SHORT).show()
        }
    }

    val scope = rememberCoroutineScope()
    var showCreateWikiNoteDialog by remember { mutableStateOf(false) }
    var wikiLinkToCreate by remember { mutableStateOf("") }

    val onWikiLinkClick: (String) -> Unit = { targetTitle ->
        scope.launch {
            val existingNote = viewModel.getNoteByTitle(targetTitle)
            if (existingNote != null) {
                onNavigateToEditor(existingNote.id)
            } else {
                wikiLinkToCreate = targetTitle
                showCreateWikiNoteDialog = true
            }
        }
    }

    if (showCreateWikiNoteDialog) {
        AlertDialog(
            onDismissRequest = { showCreateWikiNoteDialog = false },
            title = { Text("Create Note") },
            text = { Text("The note \"$wikiLinkToCreate\" does not exist. Would you like to create it?") },
            confirmButton = {
                Button(
                    onClick = {
                        showCreateWikiNoteDialog = false
                        viewModel.createNewNoteWithTitle(wikiLinkToCreate) { newId ->
                            onNavigateToEditor(newId)
                        }
                    },
                    modifier = Modifier.testTag("create_wiki_note_confirm_button")
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCreateWikiNoteDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    val backlinksFlow = remember(editorTitle, noteId) {
        viewModel.getBacklinksForNote(editorTitle, noteId)
    }
    val backlinksList by backlinksFlow.collectAsState(initial = emptyList())

    val backlinksSection: @Composable () -> Unit = {
        if (backlinksList.isNotEmpty()) {
            var showBacklinks by remember { mutableStateOf(false) }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .testTag("backlinks_section"),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showBacklinks = !showBacklinks }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = "Backlinks",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Backlinks",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            SquareBadge(
                                containerColor = MaterialTheme.colorScheme.primary,
                            ) {
                                Text("${backlinksList.size}")
                            }
                        }
                        Icon(
                            imageVector = if (showBacklinks) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (showBacklinks) "Collapse Backlinks" else "Expand Backlinks"
                        )
                    }
                    
                    AnimatedVisibility(visible = showBacklinks) {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(backlinksList) { backlinkNote ->
                                Card(
                                    modifier = Modifier
                                        .width(180.dp)
                                        .clickable { onNavigateToEditor(backlinkNote.id) }
                                        .testTag("backlink_item_${backlinkNote.id}"),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surface
                                    )
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = backlinkNote.displayTitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = backlinkNote.content,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDrawingDialog) {
        DrawingDialog(
            onDismiss = { showDrawingDialog = false },
            onSave = { strokes, canvasSize ->
                val drawingPath = saveDrawingToNoteAttachment(context, noteId, strokes, canvasSize)
                if (drawingPath != null) {
                    insertTextAtCursor("\n![Drawing]($drawingPath)\n")
                } else {
                    Toast.makeText(context, "Couldn't save that drawing.", Toast.LENGTH_SHORT).show()
                }
                showDrawingDialog = false
            }
        )
    }

    val editorToolbar: @Composable () -> Unit = {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Formatting tools
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { insertMarkdown("**") }) {
                        Icon(Icons.Default.FormatBold, contentDescription = "Format Bold", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { insertMarkdown("*") }) {
                        Icon(Icons.Default.FormatItalic, contentDescription = "Format Italic", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { insertMarkdown("<u>", "</u>") }) {
                        Icon(Icons.Default.FormatUnderlined, contentDescription = "Format Underlined", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { insertMarkdown("~~") }) {
                        Icon(Icons.Default.FormatStrikethrough, contentDescription = "Format Strikethrough", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { insertMarkdown("`") }) {
                        Icon(Icons.Default.Code, contentDescription = "Code", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { insertMarkdown("> ") }) {
                        Icon(Icons.Default.FormatQuote, contentDescription = "Format Quote", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { insertMarkdown("# ") }) {
                        Icon(Icons.Default.Title, contentDescription = "Heading", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { insertMarkdown("- ") }) {
                        Icon(Icons.Default.FormatListBulleted, contentDescription = "Bullet List", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { insertMarkdown("1. ") }) {
                        Icon(Icons.Default.FormatListNumbered, contentDescription = "Numbered List", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = {
                    IconButton(onClick = handleExit) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
                    }
                },
                actions = {
                    // Preview is read-only (MarkdownPreview has no text input), so this
                    // toggle is the only way into edit mode - it must always be visible.
                    IconButton(
                        onClick = { isEditing = !isEditing },
                        modifier = Modifier.testTag("editor_edit_preview_toggle")
                    ) {
                        Icon(
                            imageVector = if (isEditing) Icons.Default.Visibility else Icons.Default.Edit,
                            contentDescription = if (isEditing) "Preview note" else "Edit note",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = { performUndo() }) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { performRedo() }) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { insertTextAtCursor("#") }) {
                        Icon(Icons.Default.LocalOffer, contentDescription = "Tag", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = { showAiActions = true }) {
                        Icon(androidx.compose.material.icons.Icons.Default.AutoAwesome, contentDescription = "AI Actions", tint = MaterialTheme.colorScheme.primary)
                    }
                    if (showAiActions) {
                        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showAiActions = false }) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("Note AI Actions", style = MaterialTheme.typography.titleLarge)
                                Spacer(modifier = Modifier.height(16.dp))
                                androidx.compose.material3.ListItem(
                                    headlineContent = { Text("Document Chat") },
                                    leadingContent = { Icon(androidx.compose.material.icons.Icons.Default.Chat, contentDescription = null) },
                                    modifier = Modifier.clickable { 
                                        showAiActions = false
                                        showDocumentChat = true
                                    }
                                )
                                androidx.compose.material3.ListItem(
                                    headlineContent = { Text("Generate Summary") },
                                    leadingContent = { Icon(androidx.compose.material.icons.Icons.Default.MenuBook, contentDescription = null) },
                                    modifier = Modifier.clickable { 
                                        showAiActions = false
                                        viewModel.generateSummary(textFieldValue.text)
                                    }
                                )
                                androidx.compose.material3.ListItem(
                                    headlineContent = { Text("Generate Flashcards") },
                                    leadingContent = { Icon(androidx.compose.material.icons.Icons.Default.Style, contentDescription = null) },
                                    modifier = Modifier.clickable { 
                                        showAiActions = false
                                        viewModel.generateFlashcards(textFieldValue.text)
                                    }
                                )
                                androidx.compose.material3.ListItem(
                                    headlineContent = { Text("Audio Overview") },
                                    leadingContent = { Icon(androidx.compose.material.icons.Icons.Default.GraphicEq, contentDescription = null) },
                                    modifier = Modifier.clickable { 
                                        showAiActions = false
                                        viewModel.generateAudioOverview(textFieldValue.text)
                                    }
                                )
                                Spacer(modifier = Modifier.height(32.dp))
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                )
            )
        },
        bottomBar = {
            if (isEditing) {
                editorToolbar()
            }
        }
    ) { innerPadding ->
        note?.let {
            if (isEditing) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp)
                ) {
                    EditorInputs(
                        title = editorTitle,
                        textFieldValue = textFieldValue,
                        onTitleChanged = { newValue ->
                            if (editorTitle != newValue) {
                                undoStack = (undoStack + Pair(editorTitle, textFieldValue)).takeLast(MAX_UNDO_STEPS)
                                redoStack = emptyList()
                            }
                            viewModel.onNoteTextChanged(newValue, textFieldValue.text)
                        },
                        onContentChanged = { newValue ->
                            if (textFieldValue.text != newValue.text) {
                                undoStack = (undoStack + Pair(editorTitle, textFieldValue)).takeLast(MAX_UNDO_STEPS)
                                redoStack = emptyList()
                            }
                            textFieldValue = newValue
                            viewModel.onNoteTextChanged(editorTitle, newValue.text)
                        },
                        backlinksSection = backlinksSection
                    )
                }
            } else {
                MarkdownPreview(
                    markdown = editorContent,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(MaterialTheme.colorScheme.background),
                    onWikiLinkClick = onWikiLinkClick,
                    onHashtagClick = { hashtag ->
                        viewModel.selectTag(hashtag)
                        handleExit()
                    }
                )
            }
        } ?: Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }

        val isGeneratingAi by viewModel.isGeneratingAi.collectAsState()
        val aiResult by viewModel.aiResult.collectAsState()

        if (aiResult != null) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { viewModel.clearAiResult() },
                title = { Text("Note AI") },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(aiResult ?: "", style = MaterialTheme.typography.bodyMedium)
                    }
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        textFieldValue = androidx.compose.ui.text.input.TextFieldValue(textFieldValue.text + "\n\n" + aiResult)
                        viewModel.clearAiResult()
                    }) {
                        Text("Append to Note")
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { viewModel.clearAiResult() }) {
                        Text("Close")
                    }
                }
            )
        }

        if (showDocumentChat) {
            androidx.compose.material3.ModalBottomSheet(
                onDismissRequest = { showDocumentChat = false },
                modifier = Modifier.fillMaxHeight(0.8f)
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Text("Chat with Note", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            if (isGeneratingAi) {
                                androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            Text(aiResult ?: "Ask a question about this note...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    
                    var chatInput by remember { mutableStateOf("") }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.material3.OutlinedTextField(
                            value = chatInput,
                            onValueChange = { chatInput = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Ask Jeeves...") }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                if (chatInput.isNotBlank()) {
                                    viewModel.chatWithNote(textFieldValue.text, chatInput)
                                    chatInput = ""
                                }
                            }
                        ) {
                            Icon(Icons.Default.ArrowForward, contentDescription = "Send")
                        }
                    }
                }
            }
        }
    }
}

private fun copyImageToNoteAttachment(context: Context, uri: Uri, noteId: Int): String? = runCatching {
    val extension = when (context.contentResolver.getType(uri)) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> "png"
    }
    val file = File(noteAttachmentDir(context, noteId), "image_${System.currentTimeMillis()}.$extension")
    val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
    input.use { source ->
        file.outputStream().use { target ->
            source.copyTo(target)
        }
    }
    file.absolutePath.replace("\\", "/")
}.getOrNull()

private fun saveDrawingToNoteAttachment(
    context: Context,
    noteId: Int,
    strokes: List<List<Offset>>,
    canvasSize: IntSize
): String? = runCatching {
    val width = 1200
    val height = 800
    val sourceWidth = canvasSize.width.takeIf { it > 0 } ?: width
    val sourceHeight = canvasSize.height.takeIf { it > 0 } ?: height
    val scaleX = width / sourceWidth.toFloat()
    val scaleY = height / sourceHeight.toFloat()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        strokeWidth = 8f
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }

    canvas.drawColor(android.graphics.Color.WHITE)
    strokes.forEach { stroke ->
        stroke.zipWithNext { from, to ->
            canvas.drawLine(from.x * scaleX, from.y * scaleY, to.x * scaleX, to.y * scaleY, paint)
        }
    }

    val file = File(noteAttachmentDir(context, noteId), "drawing_${System.currentTimeMillis()}.png")
    file.outputStream().use { output ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
    }
    file.absolutePath.replace("\\", "/")
}.getOrNull()

private fun noteAttachmentDir(context: Context, noteId: Int): File {
    return File(context.filesDir, "attachments/$noteId").apply { mkdirs() }
}

@Composable
fun DrawingDialog(
    onDismiss: () -> Unit,
    onSave: (List<List<Offset>>, IntSize) -> Unit
) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var currentStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Drawing") },
        text = {
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(8.dp),
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                        .semantics { contentDescription = "Drawing canvas. Draw using your finger or stylus." }
                        .onSizeChanged { canvasSize = it }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset -> currentStroke = listOf(offset) },
                                onDrag = { change, _ ->
                                    currentStroke = currentStroke + change.position
                                    change.consume()
                                },
                                onDragEnd = {
                                    if (currentStroke.size > 1) strokes.add(currentStroke)
                                    currentStroke = emptyList()
                                },
                                onDragCancel = { currentStroke = emptyList() }
                            )
                        }
                ) {
                    val visibleStrokes = strokes + listOf(currentStroke).filter { it.isNotEmpty() }
                    visibleStrokes.forEach { stroke ->
                        if (stroke.size == 1) {
                            drawCircle(Color.Black, radius = 4.dp.toPx(), center = stroke.first())
                        } else {
                            val path = Path().apply {
                                moveTo(stroke.first().x, stroke.first().y)
                                stroke.drop(1).forEach { point -> lineTo(point.x, point.y) }
                            }
                            drawPath(
                                path = path,
                                color = Color.Black,
                                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val allStrokes = strokes + listOf(currentStroke).filter { it.isNotEmpty() }
                    if (allStrokes.isNotEmpty()) onSave(allStrokes, canvasSize) else onDismiss()
                },
                modifier = Modifier.testTag("drawing_insert_button")
            ) {
                Text("Insert")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { strokes.clear() }, modifier = Modifier.testTag("drawing_clear_button")) {
                    Text("Clear")
                }
                TextButton(onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }, modifier = Modifier.testTag("drawing_undo_button")) {
                    Text("Undo")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("drawing_cancel_button")) {
                    Text("Cancel")
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorInputs(
    title: String,
    textFieldValue: TextFieldValue,
    onTitleChanged: (String) -> Unit,
    onContentChanged: (TextFieldValue) -> Unit,
    backlinksSection: @Composable (() -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TextField(
            value = title,
            onValueChange = onTitleChanged,
            placeholder = { Text("Note title", style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("note_title_input")
        )
        Spacer(modifier = Modifier.height(4.dp))



        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        Spacer(modifier = Modifier.height(8.dp))
        val isDark = isSystemInDarkTheme()
        val markdownTransformation = remember(isDark) { MarkdownVisualTransformation(isDark) }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            TextField(
                value = textFieldValue,
                onValueChange = onContentChanged,
                placeholder = { Text("Start writing your note...", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily, color = MaterialTheme.colorScheme.onBackground),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                visualTransformation = markdownTransformation,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("note_content_input")
            )
        }
        if (backlinksSection != null) {
            backlinksSection()
        }
    }
}

@Composable
fun SaveStatusIndicator(saveStatus: SaveStatus) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .background(
                color = when (saveStatus) {
                    SaveStatus.Saving -> MaterialTheme.colorScheme.secondaryContainer
                    SaveStatus.Saved -> MaterialTheme.colorScheme.primaryContainer
                    SaveStatus.Idle -> Color.Transparent
                },
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        when (saveStatus) {
            SaveStatus.Saving -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.5.dp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = "Saving...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            SaveStatus.Saved -> {
                Icon(
                    imageVector = Icons.Default.CloudDone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Saved locally",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            SaveStatus.Idle -> {
                // Keep it clean and show nothing
            }
        }
    }
}
