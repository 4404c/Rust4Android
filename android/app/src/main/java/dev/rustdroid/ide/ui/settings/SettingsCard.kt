package dev.rustdroid.ide.ui.settings

import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * R4A: tarjeta de Opciones: título y contenido, siempre a la vista (antes
 * había que tocar el título para desplegarla).
 *
 * Si crece por algo que tocaste adentro (p. ej. el tema Personalizado
 * muestra sus colores) la lista se mueve sola para que se vea lo nuevo.
 * Lo que crece solo (datos que terminan de cargar) no mueve nada.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var touchedAt by remember { mutableLongStateOf(0L) }
    var lastHeight by remember { mutableIntStateOf(0) }
    Card(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester)
            // mira los toques de adentro sin quitárselos a los botones
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        touchedAt = SystemClock.uptimeMillis()
                    }
                }
            }
            .onSizeChanged { size ->
                val old = lastHeight
                lastHeight = size.height
                if (old == 0 || size.height <= old) return@onSizeChanged
                if (SystemClock.uptimeMillis() - touchedAt > FOLLOW_MS) return@onSizeChanged
                val added = Rect(0f, old.toFloat(), size.width.toFloat(), size.height.toFloat())
                scope.launch { requester.bringIntoView(added) }
            },
    ) {
        Column {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            )
            content()
        }
    }
}

/** Ventana después de un toque en la que crecer cuenta como "lo tocaste vos". */
private const val FOLLOW_MS = 900L
