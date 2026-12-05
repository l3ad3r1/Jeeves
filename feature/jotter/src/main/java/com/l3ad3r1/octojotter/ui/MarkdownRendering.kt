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


@Composable
fun MarkdownPreview(
    markdown: String,
    modifier: Modifier = Modifier,
    onWikiLinkClick: ((String) -> Unit)? = null,
    onHashtagClick: ((String) -> Unit)? = null
) {
    val lines = markdown.lines()
    val status = MaterialTheme.octoStatus
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (markdown.isBlank()) {
            Text(
                text = "Nothing to preview yet. Start typing in the Editor!",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        } else {
            lines.forEach { line ->
                val imageMatch = Regex("""!\[([^]]*)]\(([^)]+)\)""").matchEntire(line.trim())
                when {
                    imageMatch != null -> {
                        val description = imageMatch.groupValues[1].ifBlank { "Note image" }
                        val imagePath = imageMatch.groupValues[2]
                        val bitmap = remember(imagePath) {
                            BitmapFactory.decodeFile(imagePath)
                        }
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = description,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 360.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                        } else {
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    line.startsWith("# ") -> {
                        Text(
                            text = line.substring(2),
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    line.startsWith("## ") -> {
                        Text(
                            text = line.substring(3),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    line.startsWith("### ") -> {
                        Text(
                            text = line.substring(4),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                    line.startsWith("> ") -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(IntrinsicSize.Min)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(vertical = 8.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            AutolinkText(
                                text = autoLinkUrls(parseInlineStyles(line.substring(2), status), MaterialTheme.colorScheme.primary),
                                style = MaterialTheme.typography.bodyLarge,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                onWikiLinkClick = onWikiLinkClick,
                                onHashtagClick = onHashtagClick
                            )
                        }
                    }
                    line.startsWith("- [ ] ") || line.startsWith("- [x] ") || line.startsWith("- [X] ") -> {
                        val checked = !line.startsWith("- [ ] ")
                        Row(
                            modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                contentDescription = if (checked) "Completed" else "Incomplete",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            AutolinkText(
                                text = autoLinkUrls(parseInlineStyles(line.substring(6), status), MaterialTheme.colorScheme.primary),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                onWikiLinkClick = onWikiLinkClick,
                                onHashtagClick = onHashtagClick
                            )
                        }
                    }
                    line.startsWith("- ") || line.startsWith("* ") -> {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "- ",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            AutolinkText(
                                text = autoLinkUrls(parseInlineStyles(line.substring(2), status), MaterialTheme.colorScheme.primary),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                onWikiLinkClick = onWikiLinkClick,
                                onHashtagClick = onHashtagClick
                            )
                        }
                    }
                    else -> {
                        if (line.isNotBlank()) {
                            AutolinkText(
                                text = autoLinkUrls(parseInlineStyles(line, status), MaterialTheme.colorScheme.primary),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(vertical = 2.dp),
                                onWikiLinkClick = onWikiLinkClick,
                                onHashtagClick = onHashtagClick
                            )
                        } else {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
    }
}

fun autoLinkUrls(annotatedString: AnnotatedString, linkColor: Color): AnnotatedString {
    val text = annotatedString.text
    val urlRegex = """https?://[a-zA-Z0-9\-._~:/?#\[\]@!$&'()*+,;=]+""".toRegex()
    val matches = urlRegex.findAll(text)
    if (matches.none()) return annotatedString

    return buildAnnotatedString {
        append(annotatedString)
        for (match in matches) {
            val start = match.range.first
            val end = match.range.last + 1
            val url = match.value
            addStyle(
                style = SpanStyle(
                    color = linkColor,
                    textDecoration = TextDecoration.Underline
                ),
                start = start,
                end = end
            )
            addStringAnnotation(
                tag = "URL",
                annotation = url,
                start = start,
                end = end
            )
        }
    }
}

@Composable
fun AutolinkText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
    fontStyle: FontStyle? = null,
    onWikiLinkClick: ((String) -> Unit)? = null,
    onHashtagClick: ((String) -> Unit)? = null
) {
    val uriHandler = LocalUriHandler.current
    val mergedStyle = style.copy(
        color = color,
        fontStyle = fontStyle ?: style.fontStyle
    )
    
    val hasAnnotations = remember(text) {
        text.getStringAnnotations(tag = "URL", start = 0, end = text.length).isNotEmpty() ||
        text.getStringAnnotations(tag = "WIKILINK", start = 0, end = text.length).isNotEmpty() ||
        text.getStringAnnotations(tag = "HASHTAG", start = 0, end = text.length).isNotEmpty()
    }
    
    if (hasAnnotations) {
        var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
        Text(
            text = text,
            style = mergedStyle,
            onTextLayout = { layoutResult = it },
            modifier = modifier.pointerInput(text) {
                detectTapGestures { position ->
                    val offset = layoutResult?.getOffsetForPosition(position) ?: return@detectTapGestures
                    text.getStringAnnotations(tag = "URL", start = offset, end = offset)
                        .firstOrNull()?.let { annotation ->
                            try {
                                uriHandler.openUri(annotation.item)
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    text.getStringAnnotations(tag = "WIKILINK", start = offset, end = offset)
                        .firstOrNull()?.let { annotation ->
                            onWikiLinkClick?.invoke(annotation.item)
                        }
                    text.getStringAnnotations(tag = "HASHTAG", start = offset, end = offset)
                        .firstOrNull()?.let { annotation ->
                            onHashtagClick?.invoke(annotation.item)
                        }
                }
            }
        )
    } else {
        Text(
            text = text,
            style = mergedStyle,
            modifier = modifier
        )
    }
}

fun parseInlineStyles(text: String, colors: OctoStatusColors): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            if (text.startsWith("**", i)) {
                val end = text.indexOf("**", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(parseInlineStyles(text.substring(i + 2, end), colors))
                    }
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            } else if (text.startsWith("~~", i)) {
                val end = text.indexOf("~~", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        append(parseInlineStyles(text.substring(i + 2, end), colors))
                    }
                    i = end + 2
                } else {
                    append("~~")
                    i += 2
                }
            } else if (text.startsWith("*", i)) {
                val end = text.indexOf("*", i + 1)
                if (end != -1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(parseInlineStyles(text.substring(i + 1, end), colors))
                    }
                    i = end + 1
                } else {
                    append("*")
                    i += 1
                }
            } else if (text.startsWith("`", i)) {
                val end = text.indexOf("`", i + 1)
                if (end != -1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = colors.codeBackground,
                            color = colors.code
                        )
                    ) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append("`")
                    i += 1
                }
            } else if (text.startsWith("[[", i)) {
                val end = text.indexOf("]]", i + 2)
                if (end != -1) {
                    val targetTitle = text.substring(i + 2, end)
                    pushStringAnnotation(tag = "WIKILINK", annotation = targetTitle)
                    withStyle(
                        SpanStyle(
                            color = colors.wikiLink,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Bold
                        )
                    ) {
                        append(targetTitle)
                    }
                    pop()
                    i = end + 2
                } else {
                    append("[[")
                    i += 2
                }
            } else if (text.startsWith("#", i) && (i == 0 || text[i - 1].isWhitespace())) {
                var end = i + 1
                while (end < text.length && (text[end].isLetterOrDigit() || text[end] == '_' || text[end] == '-')) {
                    end++
                }
                val tagName = text.substring(i + 1, end)
                if (tagName.isNotEmpty()) {
                    pushStringAnnotation(tag = "HASHTAG", annotation = tagName)
                    withStyle(
                        SpanStyle(
                            color = colors.hashtag,
                            fontWeight = FontWeight.Medium
                        )
                    ) {
                        append("#$tagName")
                    }
                    pop()
                    i = end
                } else {
                    append('#')
                    i += 1
                }
            } else {
                append(text[i])
                i += 1
            }
        }
    }
}

fun formatTimestamp(timestamp: Long): String {
    val sdf = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

// Compact, locale-aware relative time for list cards ("2 hours ago", "Yesterday").
fun formatRelativeTimestamp(timestamp: Long): String {
    val now = System.currentTimeMillis()
    if (timestamp <= 0L || timestamp > now) return formatTimestamp(timestamp)
    return android.text.format.DateUtils.getRelativeTimeSpanString(
        timestamp,
        now,
        android.text.format.DateUtils.MINUTE_IN_MILLIS,
        android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE
    ).toString()
}

@Composable
fun SyncStatusIndicator(syncState: SyncState) {
    val backgroundColor by animateColorAsState(
        targetValue = when (syncState) {
            SyncState.Synced -> Color(0xFF101010)
            SyncState.Syncing -> Color(0xFF1A1A1A)
            SyncState.Offline -> Color(0xFF242424)
        },
        label = "syncBgColor"
    )
    val contentColor by animateColorAsState(
        targetValue = when (syncState) {
            SyncState.Synced -> Color.White
            SyncState.Syncing -> Color(0xFFD0D0D0)
            SyncState.Offline -> Color(0xFFA0A0A0)
        },
        label = "syncContentColor"
    )
    val icon = when (syncState) {
        SyncState.Synced -> Icons.Default.CloudDone
        SyncState.Syncing -> Icons.Default.Sync
        SyncState.Offline -> Icons.Default.CloudOff
    }
    val text = when (syncState) {
        SyncState.Synced -> "Synced"
        SyncState.Syncing -> "Syncing..."
        SyncState.Offline -> "Offline"
    }

    Surface(
        color = backgroundColor,
        contentColor = contentColor,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("sync_status_indicator")
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (syncState == SyncState.Syncing) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(16.dp),
                    strokeWidth = 2.dp,
                    color = contentColor
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = text,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

class MarkdownVisualTransformation(private val isDarkTheme: Boolean) : VisualTransformation {
    // Cache the last highlight so cursor moves / recompositions that don't change
    // the text skip the regex passes (filter() is called on every keystroke).
    private var cachedInput: String? = null
    private var cachedOutput: AnnotatedString? = null

    override fun filter(text: AnnotatedString): TransformedText {
        val highlighted = if (text.text == cachedInput) {
            cachedOutput!!
        } else {
            highlightMarkdown(text.text, isDarkTheme).also {
                cachedInput = text.text
                cachedOutput = it
            }
        }
        return TransformedText(highlighted, OffsetMapping.Identity)
    }
}

fun highlightMarkdown(text: String, isDark: Boolean): AnnotatedString {
    val sc = if (isDark) DarkStatusColors else LightStatusColors
    return buildAnnotatedString {
        append(text)
        
        // 1. Headings (Lines starting with #)
        val lines = text.lines()
        var currentOffset = 0
        for (line in lines) {
            if (line.startsWith("# ")) {
                addStyle(
                    style = SpanStyle(
                        fontWeight = FontWeight.Bold,
                        color = sc.wikiLink,
                        fontSize = 20.sp
                    ),
                    start = currentOffset,
                    end = currentOffset + line.length
                )
            } else if (line.startsWith("## ")) {
                addStyle(
                    style = SpanStyle(
                        fontWeight = FontWeight.Bold,
                        color = sc.wikiLink,
                        fontSize = 18.sp
                    ),
                    start = currentOffset,
                    end = currentOffset + line.length
                )
            } else if (line.startsWith("### ")) {
                addStyle(
                    style = SpanStyle(
                        fontWeight = FontWeight.Bold,
                        color = sc.wikiLink,
                        fontSize = 16.sp
                    ),
                    start = currentOffset,
                    end = currentOffset + line.length
                )
            }
            currentOffset += line.length + 1 // +1 for the newline character
        }

        // 2. Bold (**text**)
        val boldRegex = """\*\*.*?\*\*""".toRegex()
        boldRegex.findAll(text).forEach { match ->
            addStyle(
                style = SpanStyle(fontWeight = FontWeight.Bold),
                start = match.range.first,
                end = match.range.last + 1
            )
        }

        // 3. Italic (*text*) - single asterisks only, so it doesn't match inside **bold**
        val italicRegex = """(?<!\*)\*(?!\*)([^*\n]+)\*(?!\*)""".toRegex()
        italicRegex.findAll(text).forEach { match ->
            addStyle(
                style = SpanStyle(fontStyle = FontStyle.Italic),
                start = match.range.first,
                end = match.range.last + 1
            )
        }

        // 4. Strikethrough (~~text~~)
        val strikeRegex = """~~.*?~~""".toRegex()
        strikeRegex.findAll(text).forEach { match ->
            addStyle(
                style = SpanStyle(textDecoration = TextDecoration.LineThrough),
                start = match.range.first,
                end = match.range.last + 1
            )
        }

        // 5. Code (`text`)
        val codeRegex = """`.*?`""".toRegex()
        codeRegex.findAll(text).forEach { match ->
            addStyle(
                style = SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    background = sc.codeBackground,
                    color = sc.code
                ),
                start = match.range.first,
                end = match.range.last + 1
            )
        }

        // 6. WikiLinks ([[Note Title]])
        val wikiRegex = """\[\[.*?\]\]""".toRegex()
        wikiRegex.findAll(text).forEach { match ->
            addStyle(
                style = SpanStyle(
                    color = sc.wikiLink,
                    textDecoration = TextDecoration.Underline,
                    fontWeight = FontWeight.Bold
                ),
                start = match.range.first,
                end = match.range.last + 1
            )
        }

        // 7. Hashtags (#tag)
        val tagRegex = """(?<=\s|^)#([a-zA-Z0-9_-]+)""".toRegex()
        tagRegex.findAll(text).forEach { match ->
            addStyle(
                style = SpanStyle(
                    color = sc.hashtag,
                    fontWeight = FontWeight.Medium
                ),
                start = match.range.first,
                end = match.range.last + 1
            )
        }
    }
}
