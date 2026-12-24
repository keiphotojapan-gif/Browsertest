package com.example

import com.example.data.START_PAGE_URL
import com.example.data.reconcileWebHistory
import org.junit.Assert.assertEquals
import org.junit.Test

class WebHistoryTest {
    private val first = "https://example.com/a"
    private val second = "https://example.com/b"
    private val previous = listOf(START_PAGE_URL, first, second)

    @Test fun backKeepsForwardHistory() {
        assertEquals(previous to 1, reconcileWebHistory(previous, 2, listOf(first, second), 0, first))
    }

    @Test fun forwardKeepsBackHistory() {
        assertEquals(previous to 2, reconcileWebHistory(previous, 1, listOf(first, second), 1, second))
    }

    @Test fun coldViewKeepsRestoredHistory() {
        assertEquals(previous to 2, reconcileWebHistory(previous, 2, listOf(second), 0, second))
    }

    @Test fun redirectUsesActualAddress() {
        assertEquals(listOf(START_PAGE_URL, first, second) to 2,
            reconcileWebHistory(listOf(START_PAGE_URL, first), 1, listOf(first, second), 1, second))
    }
}
