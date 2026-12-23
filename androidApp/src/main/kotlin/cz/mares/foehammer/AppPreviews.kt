package cz.mares.foehammer

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

@Preview(
    name = "FoE Hammer PM Light",
    widthDp = 412,
    heightDp = 915,
    showBackground = true
)
@Composable
fun FoeHammerLightPreview() {
    App()
}

@Preview(
    name = "FoE Hammer PM Dark",
    widthDp = 412,
    heightDp = 915,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
fun FoeHammerDarkPreview() {
    App()
}
