package icu.nd4y.dosette.ui

import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import icu.nd4y.dosette.R
import icu.nd4y.dosette.ui.designsystem.DosetteIcons

internal enum class DosetteTab(
    @StringRes val label: Int,
    val icon: ImageVector,
) {
    Cabinet(R.string.tab_cabinet, DosetteIcons.Pill),
    Today(R.string.tab_today, DosetteIcons.Today),
    More(R.string.tab_more, DosetteIcons.More),
}

@Composable
internal fun DosetteNavigationBar(
    selected: DosetteTab,
    onSelect: (DosetteTab) -> Unit,
) {
    NavigationBar {
        DosetteTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}
