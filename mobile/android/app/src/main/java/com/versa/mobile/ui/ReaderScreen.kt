package com.versa.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.versa.mobile.core.ReadChapter
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(vm: MobileViewModel) {
    val r = vm.reader ?: return
    val theme = vm.readerTheme
    val bgColor = Color(theme.bgHex)
    val inkColor = Color(theme.inkHex)
    val dimColor = Color(theme.dimHex)
    var menuVisible by remember { mutableStateOf(false) }
    var styleSheetOpen by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(bgColor)
            .pointerInput(Unit) {
                detectTapGestures { at ->
                    when {
                        menuVisible -> menuVisible = false
                        at.x < size.width * 0.28f -> vm.turnPage(-1)
                        at.x > size.width * 0.72f -> vm.turnPage(+1)
                        else -> menuVisible = true
                    }
                }
            },
    ) {
        when (val load = r.chapter) {
            Load.Loading -> Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
                Text("正在打开 ${r.book.title}…", style = MaterialTheme.typography.bodyLarge, color = dimColor)
            }
            is Load.Failed -> Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("章节加载失败：${load.error.message}", style = MaterialTheme.typography.bodyMedium, color = dimColor)
                    Button(
                        onClick = { vm.turnPage(0) },
                        colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                    ) { Text("重试") }
                }
            }
            is Load.Ready -> ChapterReaderBody(vm, r, load.value, inkColor, dimColor)
        }

        // Top overlay bar
        AnimatedVisibility(
            visible = menuVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(color = VersaColors.surface.copy(alpha = 0.96f), modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = vm::popOverlay) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = VersaColors.text)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(r.book.title, style = MaterialTheme.typography.titleSmall, color = VersaColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        r.chapter.valueOrNull?.let { ch ->
                            Text(ch.title, style = MaterialTheme.typography.labelSmall, color = VersaColors.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = {
                        menuVisible = false
                        if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker(fromReader = true)
                    }) {
                        Icon(
                            if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                            contentDescription = if (vm.cast.active) "投屏控制" else "投屏到电视",
                            tint = if (vm.cast.active) LocalAccent.current else VersaColors.text,
                        )
                    }
                }
            }
        }

        // Bottom overlay bar
        AnimatedVisibility(
            visible = menuVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val ch = r.chapter.valueOrNull
            Surface(color = VersaColors.surface.copy(alpha = 0.96f), modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { menuVisible = false; vm.turnChapter(-1, atEnd = false) },
                        enabled = !ch?.prevId.isNullOrEmpty(),
                    ) {
                        Icon(Icons.Outlined.SkipPrevious, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("上一章")
                    }
                    IconButton(onClick = { menuVisible = false; vm.readerContents() }) {
                        Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, contentDescription = "目录", tint = VersaColors.text)
                    }
                    IconButton(onClick = { styleSheetOpen = true }) {
                        Icon(Icons.Outlined.TextFields, contentDescription = "排版与主题", tint = VersaColors.text)
                    }
                    IconButton(onClick = {
                        menuVisible = false
                        if (vm.cast.active) vm.openCastRemote() else vm.openCastPicker(fromReader = true)
                    }) {
                        Icon(
                            if (vm.cast.active) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                            contentDescription = "投屏",
                            tint = if (vm.cast.active) LocalAccent.current else VersaColors.text,
                        )
                    }
                    TextButton(
                        onClick = { menuVisible = false; vm.turnChapter(+1) },
                        enabled = !ch?.nextId.isNullOrEmpty(),
                    ) {
                        Text("下一章")
                        Icon(Icons.Outlined.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    if (styleSheetOpen) {
        ModalBottomSheet(
            onDismissRequest = { styleSheetOpen = false },
            containerColor = VersaColors.surface,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("阅读排版与主题", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("字号", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                        Text("${vm.readerFontSp} sp", style = MaterialTheme.typography.labelLarge, color = VersaColors.text)
                    }
                    Slider(
                        value = vm.readerFontSp.toFloat(),
                        onValueChange = { vm.setReaderFont(it.toInt()) },
                        valueRange = READER_FONT_MIN.toFloat()..READER_FONT_MAX.toFloat(),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("行距", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1.5f to "紧凑", 1.8f to "舒适", 2.1f to "宽松").forEach { (lh, label) ->
                            FilterChip(
                                selected = kotlin.math.abs(vm.readerLineHeight - lh) < 0.05f,
                                onClick = { vm.updateReaderLineHeight(lh) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("护眼背景", style = MaterialTheme.typography.labelLarge, color = VersaColors.textDim)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ReaderTheme.entries.forEach { t ->
                            val selected = t == vm.readerTheme
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f).clickable { vm.updateReaderTheme(t) },
                            ) {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(Color(t.bgHex))
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) LocalAccent.current else VersaColors.outline,
                                            shape = CircleShape,
                                        ),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(t.label, style = MaterialTheme.typography.labelSmall, color = if (selected) LocalAccent.current else VersaColors.textDim)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterReaderBody(
    vm: MobileViewModel,
    r: ReaderUi,
    ch: ReadChapter,
    inkColor: Color,
    dimColor: Color,
) {
    val list = rememberLazyListState()
    val fontSp = vm.readerFontSp
    val lineHeight = vm.readerLineHeight
    val linePx = with(LocalDensity.current) { (fontSp * lineHeight).sp.toPx() }
    val bodyStyle = TextStyle(fontSize = fontSp.sp, lineHeight = lineHeight.em, color = inkColor)

    LaunchedEffect(r.gen) {
        if (r.top == READER_AT_END) {
            list.scrollToItem(ch.paragraphs.size + 1)
        } else {
            list.scrollToItem(if (r.top <= 0) 0 else r.top + 1)
        }
        snapshotFlow { list.firstVisibleItemIndex }.distinctUntilChanged().collect {
            vm.onReaderAt((it - 1).coerceIn(0, ch.paragraphs.lastIndex.coerceAtLeast(0)))
        }
    }
    LaunchedEffect(r.gen, linePx) {
        vm.readerPages.collect { delta ->
            val page = (list.layoutInfo.viewportSize.height - linePx).coerceAtLeast(200f)
            when {
                delta > 0 && list.canScrollForward -> list.scrollBy(page)
                delta < 0 && list.canScrollBackward -> list.scrollBy(-page)
                else -> vm.turnChapter(delta)
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(
            listOf(r.book.title.ifEmpty { ch.bookTitle }, ch.title).filter { it.isNotEmpty() }.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = dimColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item("title") {
                Column(Modifier.padding(top = 8.dp, bottom = 18.dp)) {
                    Text(
                        ch.title,
                        style = TextStyle(fontSize = (fontSp + 4).sp, lineHeight = 1.4.em, fontWeight = FontWeight.Bold, color = inkColor),
                    )
                    if (ch.notice.isNotEmpty()) {
                        Text(ch.notice, style = MaterialTheme.typography.bodySmall, color = Color(0xFFE0A050), modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            items(ch.paragraphs) { p ->
                Text(
                    "\u3000\u3000" + p.trim(),
                    style = bodyStyle,
                    modifier = Modifier.padding(bottom = (fontSp * 0.65f).dp),
                )
            }
            item("chapter-footer") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (ch.prevId.isNotEmpty()) {
                        Surface(
                            onClick = { vm.turnChapter(-1, atEnd = false) },
                            shape = RoundedCornerShape(12.dp),
                            color = dimColor.copy(alpha = 0.14f),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                                Text("上一章", style = MaterialTheme.typography.labelLarge, color = inkColor)
                            }
                        }
                    }
                    if (ch.nextId.isNotEmpty()) {
                        Surface(
                            onClick = { vm.turnChapter(+1) },
                            shape = RoundedCornerShape(12.dp),
                            color = LocalAccent.current,
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                                Text("下一章", style = MaterialTheme.typography.labelLarge, color = Color.White)
                            }
                        }
                    } else {
                        Text("全书完", style = MaterialTheme.typography.bodyMedium, color = dimColor)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("第 ${ch.index + 1} / ${ch.total} 章", style = MaterialTheme.typography.labelSmall, color = dimColor)
            Text("点两侧翻页 · 点中间呼出菜单", style = MaterialTheme.typography.labelSmall, color = dimColor)
        }
    }
}
