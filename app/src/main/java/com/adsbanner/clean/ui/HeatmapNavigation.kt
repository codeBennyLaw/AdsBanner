package com.adsbanner.clean.ui

internal object HeatmapNavigation {
    fun adjacentIndex(size: Int, selectedIndex: Int, direction: Int): Int? {
        if (selectedIndex !in 0 until size || direction !in -1..1 || direction == 0) return null
        return (selectedIndex + direction).takeIf { it in 0 until size }
    }
}
