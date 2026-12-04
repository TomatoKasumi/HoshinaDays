package com.hoshina.days

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

internal val petImages = listOf(R.drawable.nana_cheer, R.drawable.nana_happy, R.drawable.nana_shy, R.drawable.gemini)
internal const val petDescription = "宠物哈基米，可拖动，点击互动"
internal val petReplies = listOf("我是哈基米，今天也一起加油呀！", "完成一项就很了不起啦！", "被夸会害羞哦。", "歇一会儿也很好哦。")
internal const val petEffect = "♥"
@Composable internal fun PetOptions() = Unit

internal val petArtworkSize = 80.dp
internal val petContentScale = ContentScale.Crop
internal val petArtworkAlignment = Alignment.TopCenter
