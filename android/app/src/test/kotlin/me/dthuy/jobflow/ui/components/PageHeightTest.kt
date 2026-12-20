package me.dthuy.jobflow.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class PageHeightTest {
    @Test
    fun `a phone in portrait is tall`() {
        assertEquals(PageHeight.Tall, PageHeight.of(915.dp))
        assertEquals(PageHeight.Tall, PageHeight.of(700.dp))
    }

    @Test
    fun `a small phone is short`() {
        assertEquals(PageHeight.Short, PageHeight.of(640.dp))
        assertEquals(PageHeight.Short, PageHeight.of(480.dp))
    }

    @Test
    fun `a phone in landscape is very short`() {
        assertEquals(PageHeight.VeryShort, PageHeight.of(360.dp))
    }

    @Test
    fun `a window not measured yet is tall`() {
        assertEquals(PageHeight.Tall, PageHeight.of(0.dp))
    }
}
