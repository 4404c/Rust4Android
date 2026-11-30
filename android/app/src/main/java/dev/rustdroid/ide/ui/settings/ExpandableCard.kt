package dev.rustdroid.ide.ui.settings

import androidx.compose.animation.AnimatedVisibility
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * R4A: tarjeta de Opciones que muestra solo el título; al tocarla se
 * despliega el resto. Arranca plegada y recuerda su estado al rotar.
 *
 * Al desplegarse (o crecer porque se prendió algo adentro) la lista se mueve
 * sola para que se vea lo nuevo: antes, "Acerca de" se abría abajo del borde
 * y había que ir a buscarlo. Durante la animación se sigue cada cuadro.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExpandableCard(
    title: String,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, label = "arrow")
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    // hasta cuándo se muestra la tarjeta entera (justo después de tocarla)
    var followWholeUntil by remember { mutableLongStateOf(0L) }
    var lastHeight by remember { mutableIntStateOf(0) }
    Card(
        Modifier
            .bringIntoViewRequester(requester)
            .onSizeChanged { size ->
                val old = lastHeight
                lastHeight = size.height
                if (!expanded || old == 0 || size.height <= old) return@onSizeChanged
                val whole = SystemClock.uptimeMillis() < followWholeUntil
                // tarjeta entera al abrirla; si crece después, solo lo agregado
                val area = if (whole) null
                else Rect(0f, old.toFloat(), size.width.toFloat(), size.height.toFloat())
                scope.launch { requester.bringIntoView(area) }
            },
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        expanded = !expanded
                        if (expanded) followWholeUntil = SystemClock.uptimeMillis() + FOLLOW_MS
                    }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.rotate(arrow),
                )
            }
            AnimatedVisibility(visible = expanded) {
                content()
            }
        }
    }
}

/** Un poco más que la animación de AnimatedVisibility, por si el celu va lento. */
private const val FOLLOW_MS = 900L
