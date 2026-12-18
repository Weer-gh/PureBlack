@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package studio.pureblack.ui
import studio.pureblack.displayLabel
import studio.pureblack.localized

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import studio.pureblack.library.Track
import studio.pureblack.library.artistDisplay
import studio.pureblack.library.formatLine
import studio.pureblack.playback.OutputState
import studio.pureblack.playback.rateKhz

@Composable internal fun TrackDetails(track: Track, output: OutputState, close: () -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xff101010), contentColor = Paper, dragHandle = null) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(localized("Track details", "Сведения о треке"), Modifier.weight(1f).semantics { heading() }, color = Soft, fontSize = 14.sp)
                Glyph(Icons.Rounded.Close, localized("Close details", "Закрыть сведения"), click = close)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Cover(track, Modifier.size(60.dp), 10)
                Column(Modifier.weight(1f)) {
                    Text(track.title, color = Paper, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
                    Text(displayLabel(artistDisplay(track.artist)), color = Soft, fontSize = 14.sp)
                }
            }
            DetailsSection(localized("Audio file", "Аудиофайл")) {
                DetailLine(localized("Album", "Альбом"), displayLabel(track.album))
                DetailLine(localized("Format", "Формат"), formatLine(track.bits, track.rate, track.codec))
                val layout = when (track.channels) { 1 -> localized("Mono", "Моно"); 2 -> localized("Stereo", "Стерео"); else -> track.channels?.let { localized("$it ch.", "$it кан.") } }
                val duration = track.ms?.let(::time)
                if (layout != null || duration != null) DetailLine(localized("Recording", "Запись"), listOfNotNull(layout, duration).joinToString(" · "))
            }
            DetailsSection(localized("Current audio stream", "Текущий аудиопоток")) {
                DetailLine(localized("Player output", "Вывод плеера"), output.stream?.replace("кан.", localized("ch.", "кан.")) ?: localized("No active stream", "Нет активного потока"))
                DetailLine(localized("Audio route", "Маршрут"), displayLabel(output.route))
                if (output.detail.isNotEmpty()) {
                    DetailLine(localized("USB mode", "Режим USB"), displayLabel(output.status))
                    Text(displayLabel(output.detail), color = Soft, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
            DetailsSection(localized("Output device", "Устройство вывода")) {
                val device = output.device
                if (device == null) {
                    Text(localized("Start playback to see the audio route", "Маршрут появится при воспроизведении"), color = Soft, fontSize = 14.sp)
                } else {
                    DetailLine(if (output.currentDevice) localized("Device", "Устройство") else localized("Last output", "Последний вывод"), displayLabel(device.name))
                    device.connection?.let { DetailLine(localized("Connection", "Подключение"), displayLabel(it)) }
                    if (device.rates.isNotEmpty()) DetailLine(localized("Sample rates", "Частоты"), device.rates.joinToString(" / ") { rateKhz(it) } + " kHz")
                    if (device.pcm.isNotEmpty()) DetailLine(localized("PCM formats", "Форматы PCM"), device.pcm.joinToString(" / "))
                    if (device.channels.isNotEmpty()) DetailLine(localized("Channels", "Каналы"), device.channels.joinToString(" / "))
                    if (device.rates.isEmpty() && device.pcm.isEmpty() && device.channels.isEmpty())
                        Text(localized("Android did not report supported formats", "Android не перечислил поддерживаемые форматы"), color = Soft, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable private fun DetailsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        content()
    }
}

@Composable private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(.40f), color = Soft, fontSize = 13.sp, lineHeight = 18.sp)
        Text(value, Modifier.weight(.60f), color = Paper, fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.End)
    }
}
