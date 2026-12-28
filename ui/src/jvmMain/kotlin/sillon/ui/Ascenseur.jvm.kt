package sillon.ui

import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable private fun style() = MaterialTheme.colorScheme.outline.let { ScrollbarStyle(40.dp, 8.dp, CircleShape, 200, it.copy(alpha = 0.35f), it.copy(alpha = 0.8f)) }
@Composable internal actual fun Ascenseur(etat: LazyGridState, modifier: Modifier) { if (LocalFormat.current.large) VerticalScrollbar(rememberScrollbarAdapter(etat), modifier, style = style()) }
@Composable internal actual fun Ascenseur(etat: LazyListState, modifier: Modifier) { if (LocalFormat.current.large) VerticalScrollbar(rememberScrollbarAdapter(etat), modifier, style = style()) }
