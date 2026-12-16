package com.adsbanner.clean.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabletLayoutTest {
    @Test fun landscapeTabletLayoutUsesTheCurrentWindowWidth() {
        assertTrue(TabletLayout.isLandscapeTablet(800, 900, true))
        assertFalse(TabletLayout.isLandscapeTablet(800, 500, true))
        assertFalse(TabletLayout.isLandscapeTablet(800, 900, false))
        assertFalse(TabletLayout.isLandscapeTablet(500, 900, true))
    }

    @Test fun tabletClassificationUsesSmallestWidth() {
        assertTrue(TabletLayout.isTabletWidth(600))
        assertFalse(TabletLayout.isTabletWidth(599))
    }
}
