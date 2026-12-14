package com.matrixstudio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.matrixstudio.data.IdleMode
import com.matrixstudio.toys.BackPlayerService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.matrixstudio.core.EditorDoc
import com.matrixstudio.core.MatrixAnimation

enum class LibraryFilter(val label: String) { ALL("All"), MINE("Mine"), FAVORITES("Favorites"), BUILT_IN("Built-in") }

/** LIBRARY: every animation, with search, filters, favorites and the two ways to add more. */
@Composable
fun LibraryScreen(state: AppState, actions: AppActions) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var menuFor by remember { mutableStateOf<MatrixAnimation?>(null) }
    var confirmDelete by remember { mutableStateOf<MatrixAnimation?>(null) }

    val all = state.animations()
    val shown = all.filter { a ->
        (query.isBlank() || a.name.contains(query.trim(), ignoreCase = true)) &&
            when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.MINE -> a.isImported
                LibraryFilter.FAVORITES -> a.id in state.favorites
                LibraryFilter.BUILT_IN -> !a.isImported
            }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        full { ScreenTitle("LIBRARY", "${all.size} animations · tap one to play it on the back or set it as always-on") }
        full { BackPlayingBar(state) }
        item { ActionTile("Glyph Museum", "Browse & import", DotIcons.GLOBE, onClick = actions.openMuseum) }
        item { ActionTile("Import", "GIF · image · JSON", DotIcons.PLUS, onClick = actions.importFile) }
        full {
            Column {
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search", color = Palette.Muted) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Palette.White,
                        unfocusedBorderColor = Palette.Line,
                        cursorColor = Palette.Red,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                AppChips(LibraryFilter.entries, filter, { it.label }) { filter = it }
            }
        }
        if (shown.isEmpty()) {
            full {
                Text(
                    when (filter) {
                        LibraryFilter.FAVORITES -> "No favorites yet. Tap ♡ on an animation."
                        LibraryFilter.MINE -> "Nothing imported yet. Try Glyph Museum or Import."
                        else -> "Nothing matches “$query”."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Muted,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        items(shown, key = { it.id }) { anim ->
            LibraryCard(
                anim = anim,
                state = state,
                onClick = { menuFor = anim },
                onLongClick = { menuFor = anim },
            )
        }
    }

    menuFor?.let { anim ->
        AnimationSheet(state, actions, anim, onDelete = { confirmDelete = it }) { menuFor = null }
    }
    confirmDelete?.let { anim ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete “${anim.name}”?") },
            text = { Text("It will be removed from this phone. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { state.delete(anim); confirmDelete = null }) { Text("Delete", color = Palette.Red) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel", color = Palette.White) } },
            containerColor = Palette.Surface,
            titleContentColor = Palette.White,
            textContentColor = Palette.Muted,
        )
    }
}

private fun LazyGridScope.full(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryCard(anim: MatrixAnimation, state: AppState, onClick: () -> Unit, onLongClick: () -> Unit) {
    val playing by BackPlayerService.playing.collectAsState()
    val onBack = playing?.animationId == anim.id
    val active = onBack || (anim.id == state.activeId && state.idleMode == IdleMode.ANIMATION)
    val fav = anim.id in state.favorites
    Column(
        Modifier
            .clip(CardShape)
            .background(Palette.Surface)
            .border(BorderStroke(1.dp, if (active) Palette.Red else Palette.Line), CardShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(14.dp),
    ) {
        AnimatedMatrix(anim, state.shape, Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(anim.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        onBack -> "ON THE BACK"
                        active -> "ALWAYS-ON"
                        anim.isImported -> "MINE"
                        else -> "BUILT-IN"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) Palette.Red else Palette.Muted,
                )
            }
            Text(
                if (fav) "♥" else "♡",
                color = if (fav) Palette.Red else Palette.Muted,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.clip(CardShape).clickable { state.toggleFavorite(anim.id) }.padding(6.dp),
            )
        }
    }
}
