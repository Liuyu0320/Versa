package com.versa.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Aspect
import com.versa.mobile.ui.theme.VersaColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: MobileViewModel) {
    val state = vm.search
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    fun triggerSearch(word: String, all: Boolean = state.allSources) {
        if (word.isBlank()) return
        vm.submitSearch(word, all)
        keyboard?.hide()
        focus.clearFocus()
    }

    Column(Modifier.fillMaxSize()) {
        // Compact search overlay header with Back button
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = vm::popOverlay) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = VersaColors.text)
            }
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(VersaColors.surfaceCard)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = VersaColors.textDim, modifier = Modifier.size(19.dp))
                BasicTextField(
                    value = state.text,
                    onValueChange = vm::setSearchText,
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp).padding(horizontal = 8.dp),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = VersaColors.text),
                    cursorBrush = SolidColor(VersaColors.systemBlue),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { triggerSearch(state.text) }),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (state.text.isEmpty()) {
                                Text("搜索影片、剧集、小说、主播…", style = MaterialTheme.typography.bodyMedium, color = VersaColors.textFaint)
                            }
                            field()
                        }
                    },
                )
                if (state.text.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(VersaColors.textFaint)
                            .clickable { vm.setSearchText("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Clear, contentDescription = "清空", tint = Color.Black, modifier = Modifier.size(13.dp))
                    }
                }
            }
            if (state.text.isNotBlank()) {
                Text(
                    "搜索",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = VersaColors.systemBlue,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { triggerSearch(state.text) }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
        }

        // Authentic Apple iOS Segmented Control
        CupertinoSegmentedControl(
            options = listOf("仅搜 ${vm.modeInfo().label}", "全平台聚合"),
            selectedIndex = if (state.allSources) 1 else 0,
            onSelect = { idx -> vm.setSearchAllSources(idx == 1) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (state.text.isNotBlank() && state.suggest.suggestions.isNotEmpty() && state.submission?.query != state.text.trim()) {
                item("suggestions") {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("建议", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.suggest.suggestions.distinct().take(12).forEach { w ->
                                CupertinoTagPill(w) { triggerSearch(w) }
                            }
                        }
                    }
                }
            }

            val submission = state.submission
            if (submission == null) {
                if (state.suggest.recent.isNotEmpty()) {
                    item("recent") {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("最近搜索", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                                Text(
                                    "清空",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VersaColors.systemBlue,
                                    modifier = Modifier.clickable { vm.deleteRecent("") }.padding(4.dp),
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.suggest.recent.distinct().take(16).forEach { w ->
                                    CupertinoTagPill(w) { triggerSearch(w) }
                                }
                            }
                        }
                    }
                }
                if (state.suggest.hot.isNotEmpty()) {
                    item("hot") {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("热门探索", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.suggest.hot.distinct().take(16).forEach { w ->
                                    CupertinoTagPill(w) { triggerSearch(w) }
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
                                                    width = if (aspect == Aspect.LANDSCAPE) 192.dp else 116.dp,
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
            item("bottom-spacer") { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun CupertinoTagPill(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = VersaColors.surfaceCard,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = VersaColors.text,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}
