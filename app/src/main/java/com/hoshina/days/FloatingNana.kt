package com.hoshina.days

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
internal fun FloatingNana(complete: Boolean) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("nana", Context.MODE_PRIVATE) }
    var x by remember { mutableFloatStateOf(prefs.getFloat("x", 1f)) }
    var y by remember { mutableFloatStateOf(prefs.getFloat("y", .96f)) }
    var interaction by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf(false) }
    val scale = remember { Animatable(1f) }
    val images = petImages
    LaunchedEffect(interaction) {
        if (interaction == 0) return@LaunchedEffect
        active = true
        scale.snapTo(1.16f)
        scale.animateTo(1f, spring())
        delay(1350)
        active = false
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val limitX = with(density) { (maxWidth - 80.dp).toPx().coerceAtLeast(0f) }
        val limitY = with(density) { (maxHeight - 66.dp).toPx().coerceAtLeast(0f) }
        val bubbleLimit = with(density) { (maxWidth - 152.dp).toPx().coerceAtLeast(0f) }
        val bubbleGap = with(density) { 66.dp.toPx() }
        val left = x * limitX
        val top = y * limitY
        val index = (interaction - 1).coerceAtLeast(0) % images.size
        Box(Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }
            .size(80.dp, 66.dp).testTag("floating-nana")
            .pointerInput(limitX, limitY) {
                detectDragGestures(onDragEnd = {
                    prefs.edit().putFloat("x", x).putFloat("y", y).apply()
                }) { change, delta ->
                    change.consume()
                    if (limitX > 0) x = (x + delta.x / limitX).coerceIn(0f, 1f)
                    if (limitY > 0) y = (y + delta.y / limitY).coerceIn(0f, 1f)
                }
            }.clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null
            ) { interaction++ }.clipToBounds()) {
            Image(painterResource(if (active) images[index] else images.last()),
                petDescription,
                Modifier.wrapContentSize(petArtworkAlignment, unbounded = true).size(petArtworkSize)
                    .graphicsLayer { scaleX = scale.value; scaleY = scale.value },
                alignment = petArtworkAlignment, contentScale = petContentScale)
            if (active) Text(petEffect, Modifier.align(Alignment.TopEnd), color = Ink)
        }
        Box(Modifier.align(Alignment.TopEnd).padding(end = 16.dp, top = 8.dp)) { PetOptions() }
        if (active) {
            val bubbleY = if (top >= bubbleGap) top - bubbleGap else top + bubbleGap
            Text(if (complete) "哇，今天的计划都完成啦！" else petReplies[index],
                Modifier.offset { IntOffset(left.coerceIn(0f, bubbleLimit).roundToInt(), bubbleY.roundToInt()) }
                    .widthIn(max = 152.dp).background(LilacPaper, RoundedCornerShape(12.dp)).padding(8.dp),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
