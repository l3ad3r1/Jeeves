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


@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NotesListScreen(
    viewModel: NoteViewModel,
    onNavigateToEditor: (Int) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToTrash: () -> Unit,
    onNavigateToTaskBoard: () -> Unit
) {
    val notes by viewModel.filteredNotes.collectAsState()
    val selectedTag by viewModel.selectedTag.collectAsState()
    val availableTags by viewModel.availableTags.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val sortBy by viewModel.sortBy.collectAsState()
    val syncState by viewModel.syncState.collectAsState()
    val selectedFolder by viewModel.selectedFolder.collectAsState()
    val allFolders by viewModel.allFolders.collectAsState()
    val allNotesForFolders by viewModel.allNotesForFolders.collectAsState()
    val customFolders by viewModel.customFolders.collectAsState()
    val syncHealth by viewModel.syncHealth.collectAsState()
    val drawerFolderExpanded = remember { mutableStateMapOf<String, Boolean>() }

    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var notePendingDelete by remember { mutableStateOf<NoteEntity?>(null) }
    var noteMenuTarget by remember { mutableStateOf<NoteEntity?>(null) }
    var noteToRename by remember { mutableStateOf<NoteEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var noteToMove by remember { mutableStateOf<NoteEntity?>(null) }

    // On the home list: back closes an open drawer; otherwise require a second
    // back press within 2s to exit, with a toast confirming the first press.
    // Opened from inside Jeeves (EXTRA_EMBEDDED), Notes is one screen of the app,
    // so a single back returns to Jeeves instead of asking to "exit".
    val context = LocalContext.current
    var lastBackPressTime by remember { mutableStateOf(0L) }
    BackHandler {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else if ((context as? Activity)?.intent?.getBooleanExtra("EXTRA_EMBEDDED", false) == true) {
            (context as? Activity)?.finish()
        } else {
            val now = System.currentTimeMillis()
            if (now - lastBackPressTime < 2000L) {
                (context as? Activity)?.finish()
            } else {
                lastBackPressTime = now
                Toast.makeText(context, "Press back again to exit", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Swipe-to-delete with a non-destructive Undo window: the note is hidden
    // immediately and only permanently deleted if the Snackbar times out.
    val requestDelete: (NoteEntity) -> Unit = { note ->
        viewModel.markPendingDeletion(note.id)
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "Note moved to Trash",
                actionLabel = "Undo",
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoPendingDeletion(note.id)
            } else {
                viewModel.commitPendingDeletion(note)
            }
        }
    }

    // The hamburger button opens this drawer; the drawer wrapper was lost in the
    // Notesnook-style redesign, leaving drawerState attached to nothing.
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Notebook Folders",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    IconButton(
                        onClick = { showCreateFolderDialog = true },
                        modifier = Modifier.testTag("drawer_add_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CreateNewFolder,
                            contentDescription = "Create folder",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                NavigationDrawerItem(
                    icon = { Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null) },
                    label = { Text("All Notes") },
                    selected = selectedFolder == null,
                    onClick = {
                        viewModel.selectFolder(null)
                        scope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("folder_item_all")
                )

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                    label = { Text("Uncategorized") },
                    selected = selectedFolder == "Uncategorized",
                    onClick = {
                        viewModel.selectFolder("Uncategorized")
                        scope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("folder_item_uncategorized")
                )

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Delete, contentDescription = null) },
                    label = { Text("Trash (${syncHealth.trash})") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToTrash()
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("folder_item_trash")
                )

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.CheckBox, contentDescription = null) },
                    label = { Text("Task Board") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onNavigateToTaskBoard()
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("folder_item_task_board")
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                // Nested folder tree - repos nest into their folders. Built from
                // all notes' locationPath, plus any empty custom folders.
                val drawerTree = remember(allNotesForFolders, customFolders) {
                    buildFolderTree(allNotesForFolders).also { root ->
                        customFolders.forEach { name ->
                            root.children.getOrPut(name) { FolderTreeNode(name, name) }
                        }
                    }
                }
                val drawerRows = remember(drawerTree, drawerFolderExpanded.toMap()) {
                    mutableListOf<FolderTreeRow>().also {
                        flattenFolderTree(drawerTree, 0, drawerFolderExpanded, it)
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(
                        drawerRows.filterIsInstance<FolderRow>(),
                        key = { "drawer_${it.node.path}" }
                    ) { row ->
                        val hasChildren = row.node.children.isNotEmpty()
                        val isSelected = selectedFolder == row.node.path
                        val isCustomTop = row.depth == 0 && row.node.path in customFolders
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = (12 + row.depth * 16).dp, end = 12.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                                    else Color.Transparent
                                )
                                .clickable {
                                    viewModel.selectFolder(row.node.path)
                                    scope.launch { drawerState.close() }
                                }
                                .padding(vertical = 8.dp, horizontal = 8.dp)
                                .testTag("folder_item_${row.node.path}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasChildren) {
                                IconButton(
                                    onClick = { drawerFolderExpanded[row.node.path] = !row.expanded },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = if (row.expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (row.expanded) "Collapse" else "Expand"
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.width(28.dp))
                            }
                            Icon(
                                imageVector = if (row.expanded && hasChildren) Icons.Default.FolderOpen else Icons.Default.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = row.node.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (row.node.noteCount > 0) {
                                Text(
                                    text = "${row.node.noteCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isCustomTop && row.node.noteCount == 0) {
                                IconButton(
                                    onClick = { viewModel.deleteFolder(row.node.name) },
                                    modifier = Modifier.size(28.dp).testTag("delete_folder_${row.node.name}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete Folder",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text(selectedFolder ?: "Notes", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                scope.launch { drawerState.open() }
                            },
                            modifier = Modifier.testTag("hamburger_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = "Open folders menu"
                            )
                        }
                    },
                    actions = {
                    IconButton(
                        onClick = { viewModel.syncNow() },
                        modifier = Modifier.testTag("sync_action_button")
                    ) {
                        when (syncState) {
                            SyncState.Syncing -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            SyncState.Synced -> {
                                Icon(
                                    imageVector = Icons.Default.CloudDone,
                                    contentDescription = "Synced",
                                    tint = MaterialTheme.octoStatus.syncOk
                                )
                            }
                            SyncState.Offline -> {
                                // Offline is a normal state for an offline-first app,
                                // so use a neutral tint rather than alarming error red.
                                Icon(
                                    imageVector = Icons.Default.CloudOff,
                                    contentDescription = "Offline",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onNavigateToSettings,
                        modifier = Modifier.testTag("settings_action_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    viewModel.createNewNote { newId ->
                        onNavigateToEditor(newId)
                    }
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_note_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Note")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Search Bar Component
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { viewModel.updateSearchQuery(it) },
                placeholder = { Text("Search notes by title or content...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search Notes"
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("search_bar_input")
            )

            // Sort + view controls in one horizontally scrollable row so they never
            // overflow or crush each other on narrow screens.
            val isFolderTreeView by viewModel.isFolderTreeView.collectAsState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = sortBy == "LAST_MODIFIED",
                    onClick = { viewModel.updateSortBy("LAST_MODIFIED") },
                    label = { Text("Recent") },
                    leadingIcon = if (sortBy == "LAST_MODIFIED") {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null,
                    modifier = Modifier.testTag("sort_by_modified_chip")
                )
                FilterChip(
                    selected = sortBy == "TITLE",
                    onClick = { viewModel.updateSortBy("TITLE") },
                    label = { Text("Title") },
                    leadingIcon = if (sortBy == "TITLE") {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null,
                    modifier = Modifier.testTag("sort_by_title_chip")
                )
                FilterChip(
                    selected = isFolderTreeView,
                    onClick = { viewModel.toggleFolderTreeView() },
                    label = { Text(if (isFolderTreeView) "Grouped" else "List") },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isFolderTreeView) Icons.Default.Folder else Icons.AutoMirrored.Filled.List,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("folder_tree_view_toggle")
                )
            }

            AnimatedVisibility(visible = availableTags.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Filter by tag:",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item {
                            FilterChip(
                                selected = selectedTag == null,
                                onClick = { viewModel.selectTag(null) },
                                label = { Text("All") },
                                modifier = Modifier.testTag("tag_filter_all_chip")
                            )
                        }
                        items(availableTags) { tag ->
                            FilterChip(
                                selected = selectedTag == tag,
                                onClick = { viewModel.selectTag(tag) },
                                label = { Text(tag) },
                                leadingIcon = if (selectedTag == tag) {
                                    {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.testTag("tag_filter_${tag}_chip")
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
            ) {
                if (notes.isEmpty()) {
                    if (searchQuery.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "No results",
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                                modifier = Modifier.size(96.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "No matching notes found",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Try typing a different keyword or check for spelling errors.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Notes,
                                contentDescription = "No notes",
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                                modifier = Modifier.size(96.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "No notes saved locally",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Jot your first markdown note, or connect GitHub to import your Gists.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = {
                                    viewModel.createNewNote { newId -> onNavigateToEditor(newId) }
                                },
                                modifier = Modifier.testTag("create_first_note_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Create your first note")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(
                                onClick = onNavigateToSettings,
                                modifier = Modifier.testTag("go_to_settings_button")
                            ) {
                                Text("Connect GitHub")
                            }
                        }
                    }
                } else {
                    val renderNoteCard: @Composable (NoteEntity) -> Unit = { note ->
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { dismissValue ->
                                if (dismissValue == SwipeToDismissBoxValue.EndToStart) {
                                    notePendingDelete = note
                                    false
                                } else {
                                    false
                                }
                            }
                        )

                        SwipeToDismissBox(
                            state = dismissState,
                            backgroundContent = {
                                val color = if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    Color.Transparent
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(color, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 20.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete Note",
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            },
                            enableDismissFromStartToEnd = false,
                            enableDismissFromEndToStart = true
                        ) {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = { onNavigateToEditor(note.id) },
                                        onLongClick = { noteMenuTarget = note }
                                    )
                                    .testTag("note_item_card_${note.id}"),
                                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = note.displayTitle.ifBlank { "Untitled Note" },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (note.title.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        IconButton(
                                            onClick = { viewModel.togglePinNote(note) },
                                            modifier = Modifier
                                                .testTag("pin_button_${note.id}")
                                        ) {
                                            Icon(
                                                imageVector = if (note.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                                contentDescription = if (note.pinned) "Unpin Note" else "Pin Note",
                                                tint = if (note.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                            )
                                        }
                                        if (note.locked) {
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = "Locked note",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        SyncStatusBadge(note = note)
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = if (note.locked) "Locked note" else note.content.ifBlank { "No content..." },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (note.tags.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Label,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            note.tags.take(3).forEach { tag ->
                                                SuggestionChip(
                                                    onClick = { viewModel.selectTag(tag) },
                                                    label = { Text(tag, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)) },
                                                    modifier = Modifier.height(24.dp).testTag("note_card_tag_${note.id}_$tag")
                                                )
                                            }
                                            if (note.tags.size > 3) {
                                                Text(
                                                    text = "+${note.tags.size - 3}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = formatRelativeTimestamp(note.lastModifiedLocally),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                            )
                                            val foldersDisplay = note.folderPath
                                            if (foldersDisplay.isNotEmpty()) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    modifier = Modifier
                                                        .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Folder,
                                                        contentDescription = "Folder",
                                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                    Text(
                                                        text = foldersDisplay.joinToString(" / "),
                                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val isFolderTreeView by viewModel.isFolderTreeView.collectAsState()

                    if (isFolderTreeView) {
                        // True nested folder tree: build a hierarchy from each
                        // note's folderPath, then flatten to rows that respect the
                        // per-folder expand/collapse state.
                        val folderTree = remember(notes) { buildFolderTree(notes) }
                        val expandedStates = remember { mutableStateMapOf<String, Boolean>() }
                        val treeRows = remember(folderTree, expandedStates.toMap()) {
                            mutableListOf<FolderTreeRow>().also {
                                flattenFolderTree(folderTree, 0, expandedStates, it)
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(
                                treeRows,
                                key = { row ->
                                    when (row) {
                                        is FolderRow -> "folder_${row.node.path}"
                                        is NoteRow -> "note_${row.note.id}"
                                    }
                                }
                            ) { row ->
                                when (row) {
                                    is FolderRow -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = (row.depth * 16).dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f))
                                                .clickable { expandedStates[row.node.path] = !row.expanded }
                                                .padding(12.dp)
                                                .testTag("folder_node_${row.node.path}"),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (row.expanded) Icons.Default.FolderOpen else Icons.Default.Folder,
                                                    contentDescription = "Folder",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    text = row.node.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                                SquareBadge(
                                                    containerColor = MaterialTheme.colorScheme.primary,
                                                ) {
                                                    Text("${row.node.noteCount}")
                                                }
                                            }
                                            Icon(
                                                imageVector = if (row.expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = if (row.expanded) "Collapse" else "Expand"
                                            )
                                        }
                                    }
                                    is NoteRow -> {
                                        Box(modifier = Modifier.padding(start = (row.depth * 16).dp)) {
                                            renderNoteCard(row.note)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(notes, key = { note -> note.id }) { note ->
                                renderNoteCard(note)
                            }
                        }
                    }
                }
            }
        }
    }
    }

    notePendingDelete?.let { note ->
        AlertDialog(
            onDismissRequest = { notePendingDelete = null },
            title = { Text("Move to Trash?") },
            text = { Text("This note will leave your main list, but you can undo right after or restore it later from Trash.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        notePendingDelete = null
                        requestDelete(note)
                    },
                    modifier = Modifier.testTag("confirm_swipe_delete_button")
                ) {
                    Text("Move to Trash", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { notePendingDelete = null },
                    modifier = Modifier.testTag("cancel_swipe_delete_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    noteMenuTarget?.let { note ->
        AlertDialog(
            onDismissRequest = { noteMenuTarget = null },
            title = { Text(note.displayTitle.ifBlank { "Untitled Note" }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(note.content))
                            noteMenuTarget = null
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    message = "Copied note content",
                                    duration = SnackbarDuration.Short
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("note_action_copy_${note.id}")
                    ) {
                        Text("Copy content")
                    }
                    TextButton(
                        onClick = {
                            viewModel.duplicateNote(note)
                            noteMenuTarget = null
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    message = "Duplicated note",
                                    duration = SnackbarDuration.Short
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("note_action_duplicate_${note.id}")
                    ) {
                        Text("Duplicate note")
                    }
                    TextButton(
                        onClick = {
                            renameText = note.displayTitle.ifBlank { "Untitled Note" }
                            noteToRename = note
                            noteMenuTarget = null
                        },
                        modifier = Modifier.fillMaxWidth().testTag("note_action_rename_${note.id}")
                    ) {
                        Text("Rename")
                    }
                    TextButton(
                        onClick = {
                            noteToMove = note
                            noteMenuTarget = null
                        },
                        modifier = Modifier.fillMaxWidth().testTag("note_action_move_${note.id}")
                    ) {
                        Text("Move to folder")
                    }
                    TextButton(
                        onClick = {
                            viewModel.togglePinNote(note)
                            noteMenuTarget = null
                        },
                        modifier = Modifier.fillMaxWidth().testTag("note_action_pin_${note.id}")
                    ) {
                        Text(if (note.pinned) "Unpin note" else "Pin note")
                    }
                    TextButton(
                        onClick = {
                            viewModel.toggleLockNote(note)
                            noteMenuTarget = null
                        },
                        modifier = Modifier.fillMaxWidth().testTag("note_action_lock_${note.id}")
                    ) {
                        Text(if (note.locked) "Unlock note" else "Lock note")
                    }
                    TextButton(
                        onClick = {
                            noteMenuTarget = null
                            notePendingDelete = note
                        },
                        modifier = Modifier.fillMaxWidth().testTag("note_action_delete_${note.id}")
                    ) {
                        Text("Move to Trash", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { noteMenuTarget = null }) {
                    Text("Close")
                }
            }
        )
    }

    noteToRename?.let { note ->
        AlertDialog(
            onDismissRequest = { noteToRename = null },
            title = { Text("Rename note") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("rename_note_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameNote(note, renameText)
                        noteToRename = null
                    },
                    modifier = Modifier.testTag("rename_note_confirm_button")
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { noteToRename = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    noteToMove?.let { note ->
        val moveFolders = remember(allFolders) {
            (listOf("Uncategorized") + allFolders).distinct()
        }
        AlertDialog(
            onDismissRequest = { noteToMove = null },
            title = { Text("Move note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    moveFolders.forEach { folder ->
                        TextButton(
                            onClick = {
                                viewModel.setNoteFolder(note, folder)
                                noteToMove = null
                            },
                            modifier = Modifier.fillMaxWidth().testTag("move_note_to_$folder")
                        ) {
                            Text(folder)
                        }
                    }
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = { newFolderName = it },
                        label = { Text("New folder") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("move_note_new_folder_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val folder = newFolderName.trim()
                        if (folder.isNotEmpty()) {
                            viewModel.addFolder(folder)
                            viewModel.setNoteFolder(note, folder)
                            newFolderName = ""
                            noteToMove = null
                        }
                    },
                    modifier = Modifier.testTag("move_note_new_folder_confirm_button")
                ) {
                    Text("Move")
                }
            },
            dismissButton = {
                TextButton(onClick = { noteToMove = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("Create New Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_folder_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newFolderName.isNotBlank()) {
                            viewModel.addFolder(newFolderName)
                            viewModel.selectFolder(newFolderName)
                            newFolderName = ""
                            showCreateFolderDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_create_folder_button")
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        newFolderName = ""
                        showCreateFolderDialog = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

// ---- Nested folder tree model (drives the "Grouped" view) ----

// A node in the notes folder hierarchy, built from each note's folderPath.
private class FolderTreeNode(val name: String, val path: String) {
    val children = LinkedHashMap<String, FolderTreeNode>()
    val notes = mutableListOf<NoteEntity>()
    var noteCount: Int = 0   // recursive count, including descendant folders
}

// Flattened rows for rendering the tree in a LazyColumn.
private sealed interface FolderTreeRow { val depth: Int }
private data class FolderRow(val node: FolderTreeNode, override val depth: Int, val expanded: Boolean) : FolderTreeRow
private data class NoteRow(val note: NoteEntity, override val depth: Int) : FolderTreeRow

private fun buildFolderTree(notes: List<NoteEntity>): FolderTreeNode {
    val root = FolderTreeNode("", "")
    for (note in notes) {
        var cur = root
        val acc = StringBuilder()
        for (seg in note.locationPath) {
            if (acc.isNotEmpty()) acc.append("/")
            acc.append(seg)
            cur = cur.children.getOrPut(seg) { FolderTreeNode(seg, acc.toString()) }
        }
        cur.notes.add(note)
    }
    fun count(node: FolderTreeNode): Int {
        var c = node.notes.size
        for (child in node.children.values) c += count(child)
        node.noteCount = c
        return c
    }
    count(root)
    return root
}

// Depth-first flatten: child folders (alphabetical) first, then this node's notes.
private fun flattenFolderTree(
    node: FolderTreeNode,
    depth: Int,
    expanded: Map<String, Boolean>,
    out: MutableList<FolderTreeRow>
) {
    for (child in node.children.values.sortedBy { it.name.lowercase() }) {
        val isExpanded = expanded[child.path] ?: false
        out.add(FolderRow(child, depth, isExpanded))
        if (isExpanded) flattenFolderTree(child, depth + 1, expanded, out)
    }
    for (note in node.notes) out.add(NoteRow(note, depth))
}
