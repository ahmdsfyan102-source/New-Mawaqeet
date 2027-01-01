package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.LocalMawaqeetTokens

/** Lightweight DSL mirroring the subset of LazyListScope used by Settings subsections. */
internal class SettingsSectionScope {
    val entries = mutableListOf<Pair<Any?, @Composable () -> Unit>>()

    fun item(key: Any? = null, content: @Composable () -> Unit) {
        entries.add(key to content)
    }

    fun <T> items(
        items: List<T>,
        key: ((T) -> Any)? = null,
        itemContent: @Composable (T) -> Unit
    ) {
        items.forEachIndexed { index, element ->
            val resolvedKey = key?.invoke(element) ?: "${element.hashCode()}_$index"
            entries.add(resolvedKey to { itemContent(element) })
        }
    }
}

/**
 * Renders a Settings subsection inside a normal scrolling [LazyColumn] when standalone,
 * or inside a non-scrolling [Column] when embedded inline under a non-collapsed category view
 * (avoiding Compose nested LazyColumn infinite-constraint crashes).
 */
@Composable
internal fun SettingsSectionList(
    modifier: Modifier = Modifier,
    content: SettingsSectionScope.() -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val embedded = LocalEmbeddedSettingsSection.current
    val scope = SettingsSectionScope().apply(content)

    if (embedded) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            scope.entries.forEach { (_, slot) -> slot() }
        }
    } else {
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 4.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            scope.entries.forEach { (key, slot) ->
                item(key = key) { slot() }
            }
        }
    }
}
