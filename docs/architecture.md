# Устройство SONIQ

Код приложения расположен в [studio/pureblack](../app/src/main/java/studio/pureblack). Пакет Android — `studio.pureblack`.

- [library](../app/src/main/java/studio/pureblack/library) читает каталог Android и метаданные файлов, сопоставляет перемещённые записи и группирует альбомы. Схемы базы Room хранятся в [app/schemas](../app/schemas).
- [playback](../app/src/main/java/studio/pureblack/playback) управляет воспроизведением через Media3 и отслеживает маршрут звука.
- [StudioModel](../app/src/main/java/studio/pureblack/StudioModel.kt) связывает состояние библиотеки и медиасессии с [экранами Compose](../app/src/main/java/studio/pureblack/ui).
