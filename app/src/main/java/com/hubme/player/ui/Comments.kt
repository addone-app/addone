package com.hubme.player.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.Heart
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.ThumbsUp
import com.composables.icons.lucide.X
import com.hubme.player.Graph
import com.hubme.player.data.Comment
import kotlinx.coroutines.launch
import com.hubme.player.data.tr

/** всё, что нужно списку комментариев: страница ролика, загруженное, есть ли вход */
class CommentsView(val pg: com.hubme.player.data.VideoPage?, val cs: com.hubme.player.data.CommentsState?, val logged: Boolean)

/** комментарии текущего ролика; следующая порция подгружается сама, когда список долистан почти до конца */
@Composable
fun rememberComments(list: LazyListState): CommentsView? {
    val repo = Graph.repo
    val page by repo.page.collectAsState()
    val c by repo.comments.collectAsState()
    val logged = Graph.account.state.collectAsState().value.loggedIn
    val t = sel { it.track } ?: return null
    val pg = page?.takeIf { it.id == t.id }
    LaunchedEffect(pg?.id) { if (pg != null) repo.loadComments() }
    val cs = c?.takeIf { it.videoId == t.id }
    val atEnd by remember(list) { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 3 } == true } }
    LaunchedEffect(atEnd, cs?.next) { if (atEnd && cs?.next != null && !cs.loading) repo.moreComments() }
    return CommentsView(pg, cs, logged)
}

/** Комментарии отдельной панелью (узкий экран, Flex): сверху — написать свой, ниже — «Популярные» или «Новые». */
@Composable
fun CommentsPanel(onClose: (() -> Unit)?) {
    val list = rememberLazyListState()
    val v = rememberComments(list) ?: return
    Column(Modifier.fillMaxSize().imePadding()) {
        CommentsHead(v, onClose)
        SortChips(v)
        if (v.logged) Composer()
        LazyColumn(Modifier.weight(1f), state = list) { commentRows(v) }
    }
}

/**
 * Комментарии строками общего списка — под видео и описанием на широком экране, как в YouTube на планшете.
 */
fun LazyListScope.commentsInline(v: CommentsView) {
    item(key = "c-head") {
        Column(Modifier.padding(top = 10.dp)) {
            Divider(Modifier.padding(horizontal = 16.dp))
            CommentsHead(v, null, Modifier.padding(top = 8.dp))
            SortChips(v)
        }
    }
    if (v.logged) item(key = "c-composer") { Composer() }
    commentRows(v)
    item(key = "c-end") { Spacer(Modifier.height(24.dp)) }
}

@Composable
private fun CommentsHead(v: CommentsView, onClose: (() -> Unit)?, modifier: Modifier = Modifier) {
    val h = hx
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Комментарии"), style = T.h2, color = h.ink)
        v.pg?.commentsCount?.let { Text("  $it", style = T.meta, color = h.faint) }
        Spacer(Modifier.weight(1f))
        if (onClose != null) IconBtn(Lucide.X, tr("Закрыть"), onClose)
    }
}

@Composable
private fun SortChips(v: CommentsView) {
    val pg = v.pg ?: return
    if (pg.sortTokens.size <= 1) return
    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        pg.sortTokens.forEachIndexed { i, (title, _) ->
            Chip(if (i == 0) tr("Популярные") else if (i == 1) tr("Новые") else title, (v.cs?.sort ?: 0) == i) { Graph.repo.loadComments(i, force = true) }
        }
    }
}

/** сами комментарии: заглушка, пока грузятся, ошибка, пусто или список с ответами */
fun LazyListScope.commentRows(v: CommentsView) {
    val cs = v.cs
    when {
        cs == null || (cs.loading && cs.items.isEmpty()) -> item(key = "c-wait") { Box(Modifier.padding(16.dp)) { CardSkeleton(4, compact = true) } }
        cs.err != null && cs.items.isEmpty() -> item(key = "c-err") { Empty(cs.err, null, tr("Повторить"), { Graph.repo.loadComments(cs.sort, force = true) }) }
        cs.items.isEmpty() -> item(key = "c-none") { Empty(tr("Комментариев пока нет"), if (v.logged) tr("Напишите первым.") else null) }
        else -> {
            items(cs.items, key = { it.id }) { cm -> CommentThread(cm, cs.replies[cm.id], v.logged, Modifier.animateItem()) }
            if (cs.loading) item(key = "c-more") { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Spinner() } }
        }
    }
}

/** комментарий и его ответы — раскрываются плавно */
@Composable
private fun CommentThread(cm: Comment, r: com.hubme.player.data.Replies?, logged: Boolean, modifier: Modifier = Modifier) {
    val h = hx
    Column(modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))) {
        CommentItem(cm, logged)
        if (r != null && r.open) Column(Modifier.padding(start = 52.dp)) {
            r.items.forEach { CommentItem(it, logged, reply = true) }
            if (r.loading) Box(Modifier.padding(12.dp)) { Spinner(size = 18.dp) }
            else if (r.next != null) Text(tr("Ещё ответы"), style = T.label, color = h.link, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Graph.repo.moreReplies(cm) }.padding(12.dp))
        }
    }
}

@Composable
private fun Composer() {
    val h = hx
    val acting by Graph.repo.acting.collectAsState()
    val me = Graph.account.state.collectAsState().value.info
    var text by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val to = Ui.replyTo
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (to != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
            Icon(Lucide.CornerDownRight, null, Modifier.size(14.dp), tint = h.faint)
            Text(tr("Ответ {0}", to.author), style = T.meta, color = h.faint, modifier = Modifier.padding(start = 6.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tr("Отмена"), style = T.label, color = h.link, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { Ui.replyTo = null }.padding(6.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(me?.avatar, me?.name, 30.dp)
            val tv = rememberTvField()
            Box(Modifier.weight(1f).padding(start = 10.dp).clip(RoundedCornerShape(12.dp)).background(h.field).then(tv.box()).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (text.isEmpty()) Text(if (to != null) tr("Ваш ответ…") else tr("Добавьте комментарий…"), style = T.body, color = h.placeholder)
                BasicTextField(text, { text = it }, textStyle = T.body.copy(color = h.ink), cursorBrush = SolidColor(h.accent), maxLines = 6, modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp).then(tv.text()))
            }
            val busy = acting == "comment" || acting == "reply"
            Box(Modifier.padding(start = 6.dp)) {
                if (busy) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Spinner(size = 18.dp) }
                else IconBtn(Lucide.Send, tr("Отправить"), {
                    val msg = text
                    scope.launch {
                        val ok = if (to != null) Graph.repo.postReply(to, msg) else Graph.repo.postComment(msg)
                        if (ok) { text = ""; Ui.replyTo = null }
                    }
                }, enabled = text.isNotBlank(), active = text.isNotBlank())
            }
        }
    }
}

@Composable
private fun CommentItem(cm: Comment, logged: Boolean, reply: Boolean = false) {
    val h = hx
    var more by remember(cm.id) { mutableStateOf(false) }
    val repliesOpen = Graph.repo.comments.collectAsState().value?.replies?.get(cm.id)?.open == true
    // тот, из-за которого пришло уведомление, — на подложке
    Row(Modifier.fillMaxWidth().then(if (cm.linked) Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp)).background(h.accent.copy(alpha = .12f)) else Modifier).animateContentSize().padding(horizontal = if (cm.linked) 10.dp else 16.dp, vertical = 10.dp)) {
        Box(Modifier.clip(CircleShape).clickable(enabled = cm.authorId != null) { Ui.channel(cm.authorId) }) { Avatar(cm.avatar, cm.author, if (reply) 26.dp else 32.dp) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            if (cm.linked) Text(tr("Из уведомления"), style = T.small, color = h.link, modifier = Modifier.padding(bottom = 2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (cm.pinned) { Icon(Lucide.Pin, null, Modifier.size(12.dp), tint = h.faint); Spacer(Modifier.width(4.dp)) }
                Text(
                    cm.author, style = T.small, color = if (cm.byCreator) h.ink else h.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).then(if (cm.byCreator) Modifier.clip(CircleShape).background(h.segOn).padding(horizontal = 6.dp, vertical = 1.dp) else Modifier),
                )
                cm.ago?.let { Text("  $it", style = T.small, color = h.faint, maxLines = 1) }
            }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            Text(
                linkify(cm.text, h.link, { sec -> Graph.engine.seekTo((sec * 1000).toLong()) }, ctx), style = T.body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = h.ink,
                maxLines = if (more) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp).clickable { more = !more },
            )
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                val pop = rememberBounce()
                val likeTint by animateColorAsState(if (cm.liked) h.link else h.faint, label = "like")
                Row(Modifier.clip(CircleShape).clickable(enabled = logged && (cm.likeAction != null || cm.unlikeAction != null)) { pop.fire(); Graph.repo.likeComment(cm) }.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.ThumbsUp, tr("Нравится"), Modifier.size(15.dp).bounce(pop), tint = likeTint)
                    Text(cm.likes ?: "", style = T.small, color = h.faint, modifier = Modifier.padding(start = 5.dp).width(46.dp), maxLines = 1)
                }
                if (cm.hearted) Icon(Lucide.Heart, tr("Нравится автору"), Modifier.size(14.dp), tint = h.dangerInk)
                if (logged && cm.replyParams != null) Text(tr("Ответить"), style = T.small, color = h.ink2, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { Ui.replyTo = cm }.padding(horizontal = 8.dp, vertical = 6.dp))
            }
            if (!reply && cm.replyCount > 0 && cm.repliesToken != null) {
                Text(
                    if (repliesOpen) tr("Скрыть ответы") else com.hubme.player.data.Fmt.count(cm.replyCount.toLong(), com.hubme.player.data.Fmt.plural(cm.replyCount.toLong(), "ответ", "ответа", "ответов")),
                    style = T.label, color = h.link,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Graph.repo.toggleReplies(cm) }.padding(vertical = 6.dp, horizontal = 6.dp),
                )
            }
        }
    }
}
