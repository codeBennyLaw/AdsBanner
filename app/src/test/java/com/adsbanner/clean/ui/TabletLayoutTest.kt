package com.adsbanner.clean.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class TabletLayoutTest {
    @Test fun phonesAndFoldedCoverScreensStaySinglePaneEvenWhenVeryWide() {
        for ((width, height) in listOf(412f to 915f, 915f to 412f, 1200f to 500f, 360f to 840f))
            assertFalse(TabletLayout.supportsSplit(width, height))
    }

    @Test fun expandedFoldablesTabletsAndDesktopWindowsUseTheirCurrentBounds() {
        assertTrue(TabletLayout.supportsSplit(1200f, 800f))
        assertTrue(TabletLayout.supportsSplit(1000f, 600f))
        assertFalse(TabletLayout.supportsSplit(999f, 600f))
        assertFalse(TabletLayout.supportsSplit(1000f, 599f))
        assertFalse(TabletLayout.supportsSplit(800f, 1200f))
        assertFalse(TabletLayout.supportsSplit(1000f, 1000f))
        assertFalse(TabletLayout.supportsSplit(0f, 0f))
    }

    @Test fun largeTextUsesTheSameMinimumWidthForNavigationAndSplitRules() {
        assertEquals(1000, TabletLayout.minimumSplitWidth(0.85f))
        assertEquals(1500, TabletLayout.minimumSplitWidth(1.5f))
        assertEquals(1200, TabletLayout.minimumSplitWidth(1.2f))
        assertFalse(TabletLayout.supportsSplit(1200f, 800f, 1.5f))
        assertTrue(TabletLayout.supportsSplit(1500f, 800f, 1.5f))
    }

    @Test fun tabletClassificationUsesSmallestWidth() {
        assertTrue(TabletLayout.isTabletWidth(600))
        assertFalse(TabletLayout.isTabletWidth(599))
    }
}
