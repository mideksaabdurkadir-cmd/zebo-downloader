# ZEBO DOWNLOADER 0.1 (core)
Status: NOT compiled or tested.

Build: push these files (including .github) to a GitHub repo, open Actions > Build APK, download the zebo-debug-apk artifact.
Or open in Android Studio and run assembleDebug (Gradle 8.9, JDK 17).

First run: tap "Update extractor".

Not built yet: Room history, pause/resume/retry, playlists and batch, duplicate detection,
Library, Browser, Settings, five-tab navigation, tests.
The queue runs one download at a time and is lost if the app process is killed.
On Android 8-9, files are saved in the app's own Downloads folder.
