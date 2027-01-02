package com.northphoenix.hairdresserclientmanager

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.createFontFamilyResolver

/**
 * [content]'s text as a phone with Android's "Bold text" on draws it (Android 12 and later): Compose
 * reads the setting, `Configuration.fontWeightAdjustment` (300), where it makes its font resolver, so
 * a resolver made from a context with it draws every weight 300 heavier, up to the font's heaviest.
 */
@Composable
fun BoldText(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resolver = remember(context, configuration) {
        val bold = Configuration(configuration).apply { fontWeightAdjustment = 300 }

        createFontFamilyResolver(context.createConfigurationContext(bold))
    }

    CompositionLocalProvider(LocalFontFamilyResolver provides resolver, content = content)
}
