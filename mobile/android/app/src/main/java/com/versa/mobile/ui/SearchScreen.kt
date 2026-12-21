package com.versa.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Aspect
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: MobileViewModel) {
    val state = vm.search
    val accent = LocalAccent.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    fun triggerSearch(word: String, all: Boolean = state.allSources) {
        if (word.isBlank()) return
        vm.submitSearch(word, all)
        keyboard?.hide()
        focus.clearFocus()
    }

    Column(Modifier.fillMaxSize().padding(top = 10.dp)) {
        // Search bar
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .background(VersaColors.surfaceCard, RoundedCornerShape(24.dp))
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = VersaColors.textDim, modifier = Modifier.size(20.dp))
            BasicTextField(
                value = state.text,
                onValueChange = vm::setSearchText,
                modifier = Modifier.weight(1f).heightIn(min = 46.dp).padding(horizontal = 10.dp),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = VersaColors.text),
                cursorBrush = SolidColor(accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { triggerSearch(state.text) }),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (state.text.isEmpty()) {
                            Text("搜索视频、剧集、小说、主播或作者…", style = MaterialTheme.typography.bodyMedium, color = VersaColors.textFaint)
                        }
                        field()
                    }
                },
            )
            if (state.text.isNotEmpty()) {
                IconButton(onClick = { vm.setSearchText("") }) {
                    Icon(Icons.Outlined.Clear, contentDescription = "清空", tint = VersaColors.textDim, modifier = Modifier.size(18.dp))
                }
            }
            Surface(
                onClick = { triggerSearch(state.text) },
                shape = RoundedCornerShape(18.dp),
                color = accent,
                modifier = Modifier.padding(end = 4.dp),
            ) {
                Text("搜索", style = MaterialTheme.typography.labelLarge, color = Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
            }
        }

        // Scope selector chips
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = !state.allSources,
                onClick = { vm.setSearchAllSources(false) },
                label = { Text("仅搜 ${vm.modeInfo().label}") },
            )
            FilterChip(
                selected = state.allSources,
                onClick = { vm.setSearchAllSources(true) },
                label = { Text("跨平台全源聚合") },
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.text.isNotBlank() && state.suggest.suggestions.isNotEmpty() && state.submission?.query != state.text.trim()) {
                item("suggestions") {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("猜你想搜", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.suggest.suggestions.distinct().take(12).forEach { w ->
                                AssistChip(onClick = { triggerSearch(w) }, label = { Text(w) })
                            }
                        }
                    }
                }
            }

            val submission = state.submission
            if (submission == null) {
                if (state.suggest.recent.isNotEmpty()) {
                    item("recent") {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("最近搜索", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim)
                                IconButton(onClick = { vm.deleteRecent("") }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "清空搜索历史", tint = VersaColors.textFaint, modifier = Modifier.size(18.dp))
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                state.suggest.recent.distinct().take(16).forEach { w ->
                                    AssistChip(onClick = { triggerSearch(w) }, label = { Text(w) })
                                }
                            }
                        }
                    }
                }
                if (state.suggest.hot.isNotEmpty()) {
                    item("hot") {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("热门搜索", style = MaterialTheme.typography.titleSmall, color = VersaColors.textDim)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                state.suggest.hot.distinct().take(16).forEach { w ->
                                    AssistChip(onClick = { triggerSearch(w) }, label = { Text(w) })
                                }
                            }
                        }
                    }
                }
            } else {
                when (val res = submission.load) {
                    Load.Loading -> item("loading") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 48.dp)) {
                            LoadingView("正在搜索「${submission.query}」…")
                        }
                    }
                    is Load.Failed -> item("failed") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 32.dp)) {
                            ErrorView(vm, res.error, retry = vm::retrySearch)
                        }
                    }
                    is Load.Ready -> {
                        val nonEmpty = res.value.sections.filter { it.items.isNotEmpty() || it.error.isNotEmpty() }
                        if (nonEmpty.isEmpty()) {
                            item("empty") {
                                StatusView("没有找到与「${submission.query}」相关的内容", Modifier.padding(vertical = 48.dp))
                            }
                        } else {
                            items(nonEmpty, key = { it.source.id }) { sec ->
                                Column {
                                    SectionHeader("${sec.label} · ${sec.items.size}")
                                    if (sec.error.isNotEmpty()) {
                                        Text(
                                            sec.error,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = VersaColors.textFaint,
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    } else {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            items(sec.items, key = { "${it.source.id}:${it.id}" }) { card ->
                                                val aspect = if (card.source.vertical || card.isVertical) Aspect.VERTICAL else card.aspect
                                                MediaPosterCard(
                                                    card = card,
                                                    aspect = aspect,
                                                    width = if (aspect == Aspect.LANDSCAPE) 186.dp else 112.dp,
                                                    onClick = { vm.openCard(card, sec.items) },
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
            item("bottom-spacer") { Spacer(Modifier.size(8.dp)) }
        }
    }
}
