package studio.pureblack

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object Language {
    var russian by mutableStateOf(false)
        private set

    private fun preferences(context: Context) =
        context.getSharedPreferences("interface", Context.MODE_PRIVATE)

    fun load(context: Context) {
        russian = preferences(context).getBoolean("russian", false)
    }

    fun select(context: Context, useRussian: Boolean) {
        preferences(context).edit().putBoolean("russian", useRussian).apply()
        russian = useRussian
    }
}

fun localized(english: String, russian: String) = if (Language.russian) russian else english

// Library keys and route diagnostics stay stable across language changes.
fun displayLabel(value: String): String {
    if (Language.russian) return value
    return when (value) {
        "Android сохранил параметры микшера. Поток на ЦАПе не измерен." -> "Android saved the mixer settings. The DAC signal has not been measured."
        "PCM на входе AudioTrack отличается от файла" -> "AudioTrack input PCM differs from the file"
        "Альбомы" -> "Albums"
        "Альтернатива" -> "Alternative"
        "Альтернатива и инди" -> "Alternative & Indie"
        "Аудиофайл" -> "Audio file"
        "Без альбома" -> "Unknown album"
        "Без жанра" -> "Unknown genre"
        "Встроенное" -> "Built-in"
        "Дата добавления" -> "Date added"
        "Джаз" -> "Jazz"
        "Динамик устройства" -> "Device speaker"
        "Для USB bit-perfect нужен Android 14 или новее" -> "USB bit-perfect requires Android 14 or later"
        "Жанры" -> "Genres"
        "Запрошен USB bit-perfect" -> "USB bit-perfect requested"
        "Инди" -> "Indie"
        "Исполнители" -> "Artists"
        "Исполнитель" -> "Artist"
        "Маска каналов не проверена" -> "Channel mask unverified"
        "Название" -> "Title"
        "Неизвестный исполнитель" -> "Unknown artist"
        "Обычный USB-вывод" -> "Standard USB output"
        "Панк" -> "Punk"
        "Поп" -> "Pop"
        "Поп-рок" -> "Pop rock"
        "Предпочтение микшера не сохранилось" -> "Mixer preference was not saved"
        "Проводное" -> "Wired"
        "Проводные наушники" -> "Wired headphones"
        "Разные исполнители" -> "Various artists"
        "Разрядность не поддерживается" -> "Unsupported bit depth"
        "Рок" -> "Rock"
        "Система отклонила запрос" -> "The system rejected the request"
        "Система отклонила настройку микшера" -> "The system rejected the mixer settings"
        "Системный вывод" -> "System output"
        "Смешанный формат" -> "Mixed formats"
        "Треки" -> "Tracks"
        "Формат файла неизвестен" -> "Unknown file format"
        "Хип-хоп" -> "Hip-hop"
        "ЦАП не предлагает bit-perfect для этого PCM-формата" -> "The DAC does not offer bit-perfect playback for this PCM format"
        else -> value
    }
}
