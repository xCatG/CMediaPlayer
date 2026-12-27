package com.cattailsw.mediaplayer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cattailsw.mediaplayer.ui.theme.*

internal data class BrowserEntry(val title: String, val folder: Boolean)

// Retained only by the current directory and its in-memory navigation trail.
internal class BrowserFilters {
    var query by mutableStateOf("")
    var filter by mutableStateOf(BrowserFilter.All)
}

internal enum class BrowserFilter(val title: String) {
    All("All"), Folders("Folders"), Media("Media")
}

@Composable
internal fun MediaBrowser(
    title: String, source: String, entries: List<BrowserEntry>, selected: Int, busy: Boolean,
    status: String?, isError: Boolean, reloadLabel: String?, reload: () -> Unit, back: () -> Unit,
    disconnect: (() -> Unit)? = null, filters: BrowserFilters = remember { BrowserFilters() },
    hasMore: Boolean = false, open: (Int) -> Unit
) {
    val tv = isTelevision()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by filters::query
    var filter by filters::filter
    var typing by remember { mutableStateOf(false) }
    val backFocus = remember { FocusRequester() }
    val footerFocus = remember { FocusRequester() }
    BoxWithConstraints(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = if (tv) 36.dp else 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        val wide = maxWidth >= 680.dp
        val compact = !tv && maxHeight < 340.dp && WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val term = query.trim()
        val activeFilter = if (wide) BrowserFilter.All else filter
        val rows = remember(entries, activeFilter, term) {
            entries.withIndex().filter { (_, row) ->
                row.title.contains(term, ignoreCase = true) && when (activeFilter) {
                    BrowserFilter.All -> true
                    BrowserFilter.Folders -> row.folder
                    BrowserFilter.Media -> !row.folder
                }
            }
        }
        val narrowed = term.isNotEmpty() || activeFilter != BrowserFilter.All
        val folders = remember(rows) { rows.filter { it.value.folder } }
        val media = remember(rows) { rows.filterNot { it.value.folder } }
        val split = wide && folders.isNotEmpty() && media.isNotEmpty()
        val entryFocus = if (tv && !typing && !busy && rows.any { it.index == selected }) selected else null

        Column(Modifier.widthIn(max = 1120.dp).fillMaxSize().padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!compact) NetworkHeading(title, back, backModifier = Modifier.focusRequester(backFocus)) {
                if (disconnect != null) TextButton(disconnect, Modifier.focusRing()) { Text("Disconnect") }
            }
            if (entries.isNotEmpty()) {
                if (!compact) Text(source, color = Mist, style = Typography.labelMedium)
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().focusRing()
                    .onFocusChanged { typing = it.isFocused }, singleLine = true,
                    label = { Text("Search this folder") }, shape = Shapes.medium,
                    leadingIcon = { Symbol(Glyph.Search, Mist, Modifier.size(20.dp)) },
                    trailingIcon = if (query.isEmpty()) null else {
                        {
                            IconButton({ query = "" }, Modifier.focusRing().semantics {
                                contentDescription = "Clear search"
                            }) {
                                Symbol(Glyph.Close, Mist, Modifier.size(20.dp))
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }))
                if (!wide && !compact) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (option in BrowserFilter.entries) {
                            FilterChip(selected = filter == option, onClick = { filter = option },
                                label = { Text(option.title) }, modifier = Modifier.weight(1f).focusRing(),
                                leadingIcon = if (filter == option) {
                                    { Symbol(Glyph.Done, Mint, Modifier.size(16.dp)) }
                                } else null)
                        }
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val footer: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!busy) {
                        if (status != null) NetworkStatus(status, isError)
                        else if (rows.isEmpty() && narrowed) {
                            Text(if (hasMore) "No matches in the items loaded so far." else "No matches in this folder.",
                                color = Mist, style = Typography.bodyMedium)
                        }
                        if (reloadLabel != null) {
                            OutlinedButton(reload, Modifier.fillMaxWidth().focusRequester(footerFocus).focusRing()) {
                                Text(reloadLabel)
                            }
                        }
                    }
                }
            }
            if (split) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Folders", color = Mist, style = Typography.titleSmall)
                        BrowserList(folders, selected, entryFocus, busy, open, Modifier.weight(1f))
                    }
                    Column(Modifier.weight(2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Media", color = Mist, style = Typography.titleSmall)
                        BrowserList(media, selected, entryFocus, busy, open, Modifier.weight(1f), footer)
                    }
                }
            } else {
                BrowserList(rows, selected, entryFocus, busy, open, Modifier.weight(1f), footer)
            }
        }
        if (tv && !busy && rows.isEmpty() && !narrowed) {
            TvFocus(if (reloadLabel != null) footerFocus else backFocus)
        }
    }
}

@Composable
private fun BrowserList(
    rows: List<IndexedValue<BrowserEntry>>, selected: Int, focusIndex: Int?, busy: Boolean,
    open: (Int) -> Unit, modifier: Modifier, footer: (@Composable () -> Unit)? = null
) {
    val selectedPosition = rows.indexOfFirst { it.index == selected }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selectedPosition.coerceAtLeast(0))
    val target = remember { FocusRequester() }
    val targetVisible by remember(state, selectedPosition) {
        derivedStateOf { state.layoutInfo.visibleItemsInfo.any { it.index == selectedPosition } }
    }
    // Scroll before requesting focus so TV can also restore a row outside the current viewport.
    LaunchedEffect(focusIndex, selectedPosition) {
        if (focusIndex != null && selectedPosition >= 0 && !targetVisible) state.scrollToItem(selectedPosition)
    }
    var restoreFocus by remember(focusIndex, busy) { mutableStateOf(focusIndex != null) }
    LazyColumn(modifier.fillMaxWidth(), state = state, verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 8.dp)) {
        items(rows, key = { it.index }) { (index, row) ->
            val rowModifier = if (focusIndex == index) Modifier.focusRequester(target) else Modifier
            MediaRow(row.title, if (row.folder) Glyph.Folder else Glyph.Play, { open(index) },
                rowModifier, detail = if (row.folder) "Folder" else null, selected = index == selected,
                enabled = !busy)
            if (restoreFocus && focusIndex == index && targetVisible) TvFocus(target) { restoreFocus = false }
        }
        if (footer != null) item { footer() }
    }
}

@Composable
internal fun MediaRow(
    title: String, icon: Glyph, action: () -> Unit, modifier: Modifier = Modifier,
    detail: String? = null, selected: Boolean = false, enabled: Boolean = true
) {
    Row(modifier.fillMaxWidth().focusRing().clip(Shapes.medium)
        .background(if (selected) SelectedRow else Panel)
        .semantics { if (selected) this.selected = true }
        .clickable(enabled = enabled, role = Role.Button, onClick = action)
        .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(34.dp).background(Ink, CircleShape), contentAlignment = Alignment.Center) {
            Symbol(icon, if (enabled) Mint else Mist, Modifier.size(19.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = Mist, style = Typography.bodySmall)
        }
        Symbol(if (selected) Glyph.Done else Glyph.Next, if (selected) Mint else Mist, Modifier.size(18.dp))
    }
}
