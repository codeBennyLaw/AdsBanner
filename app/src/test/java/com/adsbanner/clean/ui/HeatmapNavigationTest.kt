package com.adsbanner.clean.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeatmapNavigationTest {
    @Test
    fun movesToAdjacentDateWithinRange() {
        assertEquals(0, HeatmapNavigation.adjacentIndex(3, 1, -1))
        assertEquals(2, HeatmapNavigation.adjacentIndex(3, 1, 1))
    }

    @Test
    fun doesNotMovePastEitherEnd() {
        assertNull(HeatmapNavigation.adjacentIndex(3, 0, -1))
        assertNull(HeatmapNavigation.adjacentIndex(3, 2, 1))
    }

    @Test
    fun ignoresMissingSelectionAndUnsupportedDirection() {
        assertNull(HeatmapNavigation.adjacentIndex(3, -1, 1))
        assertNull(HeatmapNavigation.adjacentIndex(3, 1, 0))
        assertNull(HeatmapNavigation.adjacentIndex(0, 0, 1))
    }
}
