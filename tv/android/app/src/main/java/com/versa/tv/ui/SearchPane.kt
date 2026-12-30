package com.versa.tv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.versa.tv.core.Aspect
import com.versa.tv.core.Mode
import com.versa.tv.core.SearchResponse
import com.versa.tv.ui.theme.LocalAccent
import com.versa.tv.ui.theme.LocalTvDisplay
import com.versa.tv.ui.theme.horizontalFadingEdge

// ------------------------------------------------------------------ search

private val LETTER_KEYS = ("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789").map { it.toString() }

/** Remote keyboard (T9 pinyin initials or A–Z), live recent/guess-you-want suggestions, and current/other platform results. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchPane(vm: AppViewModel) {
    if (!LocalIsTv.current) {
        TouchSearchPane(vm)
        return
    }
    val s = vm.search
    val display = LocalTvDisplay.current
    Row(Modifier.fillMaxSize().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        // Left: letter & number keypad (input text is displayed directly in the top search bar, which also supports Chinese IME)
        Column(Modifier.width(264.dp).focusRestorer(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (s.layout == KeyboardLayout.T9) T9Keypad(vm, s.picking) else LetterKeypad(vm)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("⌫", vm::backspace)
                PillButton("清空", vm::clearInput)
                PillButton(if (s.layout == KeyboardLayout.T9) "A–Z" else "T9", vm::toggleKeyboard)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("搜索", { vm.submitSearch(s.text) }, selected = true)
                PillButton("手机输入", vm::openPhoneRemote, leading = "📱")
            }
        }
        // Center (below top search bar): Recent searches when empty, live "猜你想搜" suggestions when typing
        val candidates = if (s.text.isBlank()) {
            s.suggest.recent.ifEmpty { s.suggest.hot }
        } else {
            s.candidates()
        }
        LazyColumn(
            Modifier.width(204.dp).fillMaxHeight().focusRestorer(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp),
        ) {
            item("cand-title") {
                val heading = when {
                    s.text.isNotBlank() -> "猜你想搜"
                    s.suggest.recent.isNotEmpty() -> "最近搜索"
                    else -> "热搜推荐"
                }
                SettingsHeader(heading)
            }
            items(candidates.distinct(), key = { it }) { word ->
                val recent = word in s.suggest.recent
                PillButton(
                    word,
                    {
                        vm.setSearchText(word)
                        vm.submitSearch(word)
                    },
                    Modifier.fillMaxWidth(),
                    leading = if (recent) "↺" else if (word in s.suggest.hot) "🔥" else null,
                )
            }
            if (s.text.isBlank() && s.suggest.recent.isNotEmpty()) {
                item("clear-recent") { PillButton("清空最近搜索", { vm.deleteRecent("") }) }
            }
        }
        // Right: Current platform results on top, other platforms below (empty groups are hidden)
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val submission = s.submission
            SearchScopeBar(vm)
            if (submission == null) {
                StatusMessage("输入关键词全局搜索", applyOpticalOffset = false)
            } else when (val r = submission.load) {
                Load.Loading -> StatusMessage("正在搜索「${submission.query}」…", applyOpticalOffset = false)
                is Load.Failed -> ErrorPane(vm, r.error, retry = vm::retrySearch)
                is Load.Ready -> CompositionLocalProvider(LocalBringIntoViewSpec provides PivotSpec(0.4f)) {
                    LazyColumn(
                        Modifier.fillMaxSize().focusRestorer(),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 120.dp),
                    ) {
                        searchResultItems(vm, submission, r.value)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchScopeBar(vm: AppViewModel) {
    val activeScope = vm.search.scopeMode
    val visibleModes = ModeGroup.visibleModes(vm.hiddenModes)
    val display = LocalTvDisplay.current
    val accent = LocalAccent.current
    val scopeState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyRow(
        state = scopeState,
        modifier = Modifier.fillMaxWidth().focusRestorer().horizontalFadingEdge(scopeState, 22.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(vertical = 2.dp, horizontal = 10.dp),
    ) {
        item("scope-all") {
            val selected = activeScope == null
            TvSurface(
                onClick = { vm.selectSearchScope(null) },
                modifier = Modifier.height(28.dp),
                shape = RoundedCornerShape(50),
                container = if (selected) accent.copy(alpha = if (display.isLight) 0.18f else 0.30f) else display.surfaceColor,
                focusedContainer = if (selected) accent.copy(alpha = 0.34f) else display.focusFillColor,
            ) {
                Box(Modifier.fillMaxHeight().padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                    Text("✦ 全部平台", style = MaterialTheme.typography.labelMedium, color = if (selected) accent else display.textColor, maxLines = 1)
                }
            }
        }
        items(visibleModes, key = { "scope-${it.id}" }) { m ->
            val selected = activeScope == m
            TvSurface(
                onClick = { vm.selectSearchScope(m) },
                modifier = Modifier.height(28.dp),
                shape = RoundedCornerShape(50),
                container = if (selected) accent.copy(alpha = if (display.isLight) 0.18f else 0.30f) else display.surfaceColor,
                focusedContainer = if (selected) accent.copy(alpha = 0.34f) else display.focusFillColor,
            ) {
                Box(Modifier.fillMaxHeight().padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                    Text(vm.modeInfo(m).label, style = MaterialTheme.typography.labelMedium, color = if (selected) accent else display.textColor, maxLines = 1)
                }
            }
        }
    }
}

private fun LazyListScope.searchResultItems(vm: AppViewModel, submission: SearchSubmission, result: SearchResponse) {
    val nonEmpty = result.sections.filter { it.items.isNotEmpty() }
    val ranked = rankSearchSections(submission.query, vm.mode, nonEmpty)
    if (ranked.isEmpty()) {
        item("search-empty") { StatusMessage("未找到「${submission.query}」相关内容", applyOpticalOffset = false) }
        return
    }
    val currentSections = ranked.filter { it.source == vm.mode }
    val otherSections = ranked.filter { it.source != vm.mode }

    if (currentSections.isNotEmpty()) {
        item("search-cur-header") { SettingsHeader("当前平台") }
        items(currentSections, key = { "cur-${it.source.id}" }) { section ->
            val platformName = desktopModeName(section.source, section.label)
            Column {
                SectionTitle("$platformName · ${section.items.size}")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp), modifier = Modifier.focusRestorer()) {
                    items(section.items, key = { "${it.source.id}:${it.id}" }) { card ->
                        val aspect = if (card.source.vertical || card.isVertical) Aspect.VERTICAL else card.aspect
                        MediaCardView(card, aspect, onClick = { vm.openCard(card, section.items) }, width = if (aspect == Aspect.LANDSCAPE) 160.dp else 104.dp)
                    }
                }
            }
        }
    }

    if (otherSections.isNotEmpty()) {
        item("search-other-header") { SettingsHeader("其他平台") }
        items(otherSections, key = { "oth-${it.source.id}" }) { section ->
            val platformName = desktopModeName(section.source, section.label)
            Column {
                SectionTitle("$platformName · ${section.items.size}")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp), modifier = Modifier.focusRestorer()) {
                    items(section.items, key = { "${it.source.id}:${it.id}" }) { card ->
                        val aspect = if (card.source.vertical || card.isVertical) Aspect.VERTICAL else card.aspect
                        MediaCardView(card, aspect, onClick = { vm.openCard(card, section.items) }, width = if (aspect == Aspect.LANDSCAPE) 160.dp else 104.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LetterKeypad(vm: AppViewModel) {
    val display = LocalTvDisplay.current
    LETTER_KEYS.chunked(6).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { k ->
                TvSurface(onClick = { vm.pressKey(k) }, modifier = Modifier.size(37.dp), shape = RoundedCornerShape(8.dp)) {
                    Text(k, style = MaterialTheme.typography.titleSmall, color = display.textColor, modifier = Modifier.align(Alignment.Center))
                }
            }
        }
    }
}

/**
 * Nine-key pad. A lettered key opens a picker over the pad with its letters and digit; OK types the
 * focused one, Back cancels ([AppViewModel.backInsidePage]), and focus goes back to the key either way.
 */
@Composable
private fun T9Keypad(vm: AppViewModel, picking: String?) {
    val display = LocalTvDisplay.current
    val keyFocus = remember { T9.KEYS.keys.associateWith { FocusRequester() } }
    val firstOption = remember { FocusRequester() }
    var returnTo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(picking) {
        if (picking != null) {
            returnTo = picking
            runCatching { firstOption.requestFocus() }
        } else {
            returnTo?.let { runCatching { keyFocus.getValue(it).requestFocus() } }
            returnTo = null
        }
    }
    Box {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T9.KEYS.keys.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { k ->
                        TvSurface(
                            onClick = { vm.pressKey(k) },
                            modifier = Modifier.size(width = 82.dp, height = 54.dp).focusRequester(keyFocus.getValue(k))
                                .focusProperties { canFocus = picking == null },
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(k, style = MaterialTheme.typography.titleSmall, color = display.textColor)
                                Text(T9.KEYS[k].orEmpty(), style = MaterialTheme.typography.labelSmall, color = display.dimTextColor)
                            }
                        }
                    }
                }
            }
        }
        if (picking != null) {
            Column(
                Modifier.matchParentSize().background(display.groundColor.copy(alpha = 0.94f), RoundedCornerShape(12.dp)),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("按键 $picking · 选一个字符", style = MaterialTheme.typography.labelMedium, color = display.dimTextColor)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val options = T9.options(picking)
                    options.forEachIndexed { i, option ->
                        TvSurface(
                            onClick = { vm.pickLetter(option) },
                            // The D-pad stays in the picker until a pick or Back.
                            modifier = Modifier.size(width = 46.dp, height = 60.dp)
                                .focusProperties {
                                    up = FocusRequester.Cancel
                                    down = FocusRequester.Cancel
                                    if (i == 0) left = FocusRequester.Cancel
                                    if (i == options.lastIndex) right = FocusRequester.Cancel
                                }
                                .then(if (i == 0) Modifier.focusRequester(firstOption) else Modifier),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(option, style = MaterialTheme.typography.headlineSmall, color = display.textColor, modifier = Modifier.align(Alignment.Center))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                KeyHint("返回", "取消")
            }
        }
    }
}

@Composable
private fun TouchSearchPane(vm: AppViewModel) {
    val state = vm.search
    val display = LocalTvDisplay.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val accent = LocalAccent.current
    fun submit(word: String) {
        if (word.isBlank()) return
        if (word != state.text) vm.setSearchText(word)
        vm.submitSearch(word)
        keyboard?.hide()
        focus.clearFocus()
    }
    Column(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().background(display.surfaceColor, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = state.text,
                onValueChange = vm::setSearchText,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = display.textColor),
                cursorBrush = SolidColor(accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit(state.text) }),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (state.text.isEmpty()) Text("搜索视频、剧集或作者", color = display.dimTextColor, style = MaterialTheme.typography.bodyLarge)
                        field()
                    }
                },
            )
            if (state.text.isNotEmpty()) PillButton("清空", vm::clearInput)
            PillButton("搜索", { submit(state.text) }, selected = true)
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            if (state.text.isBlank()) {
                if (state.suggest.recent.isNotEmpty()) item {
                    SearchWords("最近搜索", state.suggest.recent, ::submit)
                    PillButton("清空最近搜索", { vm.deleteRecent("") })
                }
                if (state.suggest.hot.isNotEmpty()) item { SearchWords("热搜", state.suggest.hot, ::submit) }
            } else if (state.suggest.suggestions.isNotEmpty()) {
                item { SearchWords("猜你想搜", state.suggest.suggestions, ::submit) }
            }
            val submission = state.submission
            item("touch-scope") { SearchScopeBar(vm) }
            if (submission != null) when (val result = submission.load) {
                Load.Loading -> item { StatusMessage("正在搜索「${submission.query}」…") }
                is Load.Failed -> item { ErrorPane(vm, result.error, retry = vm::retrySearch) }
                is Load.Ready -> searchResultItems(vm, submission, result.value)
            }
        }
    }
}

@Composable
private fun SearchWords(title: String, words: List<String>, search: (String) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = LocalTvDisplay.current.dimTextColor)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(words.distinct(), key = { it }) { word -> PillButton(word, { search(word) }) }
    }
}

