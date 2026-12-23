// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Something to avoid. It has no circle to tick: leaving it alone is the good outcome. */
@Composable
fun AvoidRow(name: String, times: Int, onClick: () -> Unit) = Column(
    modifier = Modifier.fillMaxWidth()
        .clickable(role = Role.Button, onClickLabel = "Anotar que ha ocurrido", onClick = onClick)
        .heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.Center,
) {
    Text(name, style = MaterialTheme.typography.bodyLarge)
    Text(
        if (times == 0) "Toca solo si ocurre" else Texts.happened(times),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
