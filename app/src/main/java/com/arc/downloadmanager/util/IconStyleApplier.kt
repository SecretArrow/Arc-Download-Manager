package com.arc.downloadmanager.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.arc.downloadmanager.data.settings.AppIconStyle
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val APP_PACKAGE = "com.arc.downloadmanager"

/**
 * Full manifest activity-alias class name for a launcher-icon style (see the
 * `activity-alias` entries in AndroidManifest.xml). Pure so it can be unit tested
 * against the manifest's expected names.
 */
fun iconStyleAliasName(style: AppIconStyle): String {
    val styledName = style.name.lowercase().replaceFirstChar { it.uppercase() }
    return "$APP_PACKAGE.alias.Icon$styledName"
}

/**
 * Switches the launcher icon by enabling exactly one manifest activity-alias per
 * [AppIconStyle]. The chosen alias is enabled BEFORE the previous one is disabled,
 * so the launcher entry point never disappears mid-switch.
 */
@Singleton
class IconStyleApplier
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        /** Full component name of the manifest alias that carries this style's launcher filter. */
        fun componentFor(style: AppIconStyle): ComponentName = ComponentName(context, iconStyleAliasName(style))

        /** Enables [style]'s alias and disables every other one (safe no-op when unchanged). */
        fun apply(style: AppIconStyle) {
            val pm = context.packageManager
            // Enable first, disable after: the reverse order would leave a window with no
            // launcher entry at all (some launchers drop the app entirely while that lasts).
            pm.setComponentEnabledSetting(
                componentFor(style),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            AppIconStyle.entries
                .filter { it != style }
                .forEach { other ->
                    pm.setComponentEnabledSetting(
                        componentFor(other),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP,
                    )
                }
        }
    }
