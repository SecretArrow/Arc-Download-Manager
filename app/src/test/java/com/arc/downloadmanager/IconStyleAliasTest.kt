package com.arc.downloadmanager

import com.arc.downloadmanager.data.settings.AppIconStyle
import com.arc.downloadmanager.util.iconStyleAliasName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the mapping between [AppIconStyle] and the manifest activity-alias names:
 * every style must resolve to the exact component the manifest declares (a typo here
 * would silently disable the launcher entry), and names must stay unique.
 */
class IconStyleAliasTest {
    @Test
    fun `alias names match the manifest declarations`() {
        assertEquals("com.arc.downloadmanager.alias.IconOrbit", iconStyleAliasName(AppIconStyle.ORBIT))
        assertEquals("com.arc.downloadmanager.alias.IconNebula", iconStyleAliasName(AppIconStyle.NEBULA))
        assertEquals("com.arc.downloadmanager.alias.IconOcean", iconStyleAliasName(AppIconStyle.OCEAN))
        assertEquals("com.arc.downloadmanager.alias.IconSunset", iconStyleAliasName(AppIconStyle.SUNSET))
        assertEquals("com.arc.downloadmanager.alias.IconEmerald", iconStyleAliasName(AppIconStyle.EMERALD))
        assertEquals("com.arc.downloadmanager.alias.IconGraphite", iconStyleAliasName(AppIconStyle.GRAPHITE))
    }

    @Test
    fun `alias names are unique across all styles`() {
        val names = AppIconStyle.entries.map { iconStyleAliasName(it) }
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.all { it.startsWith("com.arc.downloadmanager.alias.Icon") })
    }
}
