// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** With a mouse, its other button does what holding does with a finger, instead of the same as the main one. */
internal fun Modifier.otherButton(onHold: (() -> Unit)?) = if (onHold == null) this else pointerInput(onHold) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type != PointerEventType.Press || !event.buttons.isSecondaryPressed) continue
            event.changes.forEach { it.consume() }
            onHold()
        }
    }
}

/** What goes at the right of a name if there is room: where it belongs or what is to be known, and in the last column its time. */
internal class AtRight(val what: String?, val time: String?)

/** In a wide window, touching an action opens it at the right, and only its circle marks it. */
internal class Opening(val isOpen: Boolean, val open: () -> Unit)

internal fun Ui.opening(id: String) = Route.EditAction(id).let { route -> Opening(nav.hasBeside(route)) { nav.open(route) } }

/**
 * One thing to do. Touching it completes it or undoes it; holding it shows the options. In a wide window, if it
 * can be opened, that is what touching it does, and completing it is for its circle.
 */
@Composable
internal fun ActionRow(
    name: String,
    note: String?,
    done: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String = t("Más opciones", "More options"),
    clickLabel: String = if (done) t("Deshacer", "Undo") else t("Marcar como hecho", "Mark as done"),
    /** A longer text, of which only the beginning is seen. */
    beginning: String? = null,
    /** Instead of [note], if there is room for it. */
    atRight: AtRight? = null,
    opening: Opening? = null,
) {
    val opens = opening.takeIf { isWide }
    val right = atRight.takeIf { LocalIsRoomy.current }
    val touch = if (opens == null) Modifier
        .combinedClickable(
            role = Role.Checkbox,
            onClickLabel = clickLabel,
            onLongClickLabel = onLongClick?.let { longClickLabel },
            onLongClick = onLongClick,
            onClick = onClick,
        )
        .semantics { toggleableState = ToggleableState(done) }
    else Modifier.here(opens.isOpen).combinedClickable(
        role = Role.Button,
        onClickLabel = t("Ver detalle", "See details"),
        onLongClickLabel = onLongClick?.let { longClickLabel },
        onLongClick = onLongClick,
        onClick = opens.open,
    ).semantics { selected = opens.isOpen }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .underlined()
            .otherButton(onLongClick)
            .then(touch)
            .heightIn(min = if (isWide) 44.dp else 52.dp)
            .padding(start = if (opens == null) 20.dp else 2.dp, end = if (opens == null) 20.dp else 12.dp, top = if (opens == null) 8.dp else 0.dp, bottom = if (opens == null) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (opens == null) 16.dp else 6.dp),
    ) {
        if (opens == null) CheckCircle(done)
        else Box(
            Modifier.size(44.dp).clip(CircleShape).toggleable(done, role = Role.Checkbox) { onClick() }.semantics { contentDescription = "$clickLabel: $name" },
            Alignment.Center,
        ) { CheckCircle(done) }
        Column(Modifier.weight(1f).padding(vertical = if (opens == null) 0.dp else 6.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = if (done) quiet else MaterialTheme.colorScheme.onSurface)
            if (note != null && right == null) Text(note, style = MaterialTheme.typography.bodySmall, color = quiet)
            if (beginning != null) Text(beginning, style = MaterialTheme.typography.bodySmall, color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (right?.what != null) Text(
            right.what, Modifier.padding(start = 10.dp).widthIn(max = 280.dp), color = quiet,
            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (right != null) Text(
            right.time.orEmpty(), Modifier.widthIn(min = with(LocalDensity.current) { 64.sp.toDp() }), color = quiet,
            style = MaterialTheme.typography.bodyMedium, maxLines = 1, textAlign = TextAlign.End,
        )
    }
}

/** Marks where one is, or what is open, and gives the row round corners also while it is touched. It leaves [HERE_MARGIN] at each side. */
@Composable
internal fun Modifier.here(isHere: Boolean) = padding(horizontal = HERE_MARGIN).clip(RoundedCornerShape(8.dp))
    .background(if (isHere) MaterialTheme.colorScheme.primary.copy(alpha = 0.13f) else Color.Transparent)

internal val HERE_MARGIN = 8.dp

/** The title of a group. With [onClick] it opens and closes. If it [isInside] another group, it is quieter than its title. */
@Composable
fun GroupHeader(title: String, count: String?, open: Boolean = true, isInside: Boolean = false, onClick: (() -> Unit)? = null) {
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(
        modifier = Modifier.blockTitle.fillMaxWidth().padding(top = if (isInside) 4.dp else 12.dp).then(click)
            .semantics {
                heading()
                if (onClick != null) stateDescription = if (open) t("abierto", "open") else t("cerrado", "closed")
            }
            .heightIn(min = 48.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title, if (isWide) Modifier.weight(1f, fill = false) else Modifier.weight(1f),
            style = if (isInside) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (isInside) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        )
        if (count != null) {
            Text(
                count,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onClick != null) ExpandIcon(open)
    }
}

@Composable
fun ScreenTitle(title: String) = Text(
    title,
    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp).semantics { heading() },
    style = MaterialTheme.typography.headlineMedium,
)

@Composable
fun Empty(title: String, help: String? = null) = Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    if (help != null) {
        Text(
            help,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** A choice within a list of choices. */
@Composable
fun OptionRow(text: String, help: String? = null, lines: Int = Int.MAX_VALUE, onClick: () -> Unit) =
    Column(
        Modifier.fillMaxWidth().underlined().clickable(role = Role.Button, onClick = onClick).heightIn(min = if (isWide) 44.dp else 52.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = lines, overflow = TextOverflow.Ellipsis)
        if (help != null) Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

/** Something to avoid. It has no circle to tick: leaving it alone is the good outcome. */
@Composable
fun AvoidRow(name: String, times: Int, onTakeBack: () -> Unit, onHold: () -> Unit, onClick: () -> Unit) = Row(
    modifier = Modifier.fillMaxWidth().underlined().otherButton(onHold)
        .combinedClickable(
            role = Role.Button, onClickLabel = t("Anotar que ha ocurrido", "Note that it happened"),
            onLongClickLabel = t("Ver detalle", "See details"), onLongClick = onHold, onClick = onClick,
        )
        .heightIn(min = 52.dp).padding(start = 20.dp, end = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        Text(
            when (times) {
                0 -> t("Toca solo si ocurre", "Touch only if it happens")
                1 -> t("Ha ocurrido 1 vez", "It has happened once")
                else -> t("Ha ocurrido $times veces", "It has happened $times times")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (times > 0) {
        IconButton(
            onTakeBack,
            Modifier.semantics { contentDescription = t("$name: quitar una vez", "$name: take one back") },
        ) { MinusIcon() }
    }
}

/** A row that does one thing when touched and another when held. */
@Composable
fun HoldRow(text: String, holdLabel: String, onClick: () -> Unit, onHold: () -> Unit) = Text(
    text,
    modifier = Modifier.fillMaxWidth()
        .combinedClickable(role = Role.Button, onLongClickLabel = holdLabel, onLongClick = onHold, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 16.dp),
    style = MaterialTheme.typography.bodyLarge,
)
