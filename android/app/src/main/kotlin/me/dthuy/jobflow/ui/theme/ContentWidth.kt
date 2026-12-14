package me.dthuy.jobflow.ui.theme

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Widest a screen's content gets; beyond it lines get hard to read on tablets, foldables and desktop windows. */
val MaxContentWidth = 720.dp

/** Centres the content and caps its width at [MaxContentWidth], so layouts do not stretch on large screens. */
fun Modifier.adaptiveContentWidth(): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = MaxContentWidth)
