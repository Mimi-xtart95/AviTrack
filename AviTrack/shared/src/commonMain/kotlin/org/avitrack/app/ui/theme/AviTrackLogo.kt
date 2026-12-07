package org.avitrack.app.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import avitrack.shared.generated.resources.Res
import avitrack.shared.generated.resources.avitrack_mark
import org.jetbrains.compose.resources.painterResource

private val LogoBackground = Color(0xFF963F2A)
private val LogoShape = RoundedCornerShape(percent = 24)

@Composable
internal fun AviTrackLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(Res.drawable.avitrack_mark),
        contentDescription = null,
        modifier = modifier.background(LogoBackground, LogoShape),
    )
}
