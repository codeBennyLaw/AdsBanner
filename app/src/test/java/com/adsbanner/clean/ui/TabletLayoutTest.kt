package com.adsbanner.clean.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabletLayoutTest {
    @Test fun landscapeTabletLayoutUsesTheCurrentWindowWidth() {
        assertTrue(TabletLayout.isLandscapeTablet(800, 1200, true))
        assertTrue(TabletLayout.isLandscapeTablet(600, 1000, true))
        assertFalse(TabletLayout.isLandscapeTablet(800, 999, true))
        assertFalse(TabletLayout.isLandscapeTablet(800, 900, true))
        assertFalse(TabletLayout.isLandscapeTablet(800, 500, true))
        assertFalse(TabletLayout.isLandscapeTablet(800, 1200, false))
        assertFalse(TabletLayout.isLandscapeTablet(500, 1200, true))
    }

    @Test fun tabletClassificationUsesSmallestWidth() {
        assertTrue(TabletLayout.isTabletWidth(600))
        assertFalse(TabletLayout.isTabletWidth(599))
    }
}
