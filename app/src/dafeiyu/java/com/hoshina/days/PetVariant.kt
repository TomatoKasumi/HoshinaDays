package com.hoshina.days

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

internal val petImages = listOf(R.drawable.fish_happy, R.drawable.fish_surprised, R.drawable.fish_sleepy, R.drawable.fish_idle)
internal const val petDescription = "宠物大肥鱼，可拖动，点击互动"
internal val petReplies = listOf("咕噜！今天一起加油吧！", "咦，一颗新泡泡！", "鱼鱼想打个盹。", "要一起吹泡泡吗？")
internal const val petEffect = "○"
@Composable internal fun PetOptions() = OverlayOptions()

internal val petArtworkSize = 68.dp
internal val petContentScale = ContentScale.Fit
internal val petArtworkAlignment = Alignment.Center
