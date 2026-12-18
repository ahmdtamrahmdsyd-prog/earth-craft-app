# Earth Craft — Android app

The game page (index.html and its files) lives inside the APK and is served to the
WebView from `https://appassets.androidplatform.net`, so the app opens instantly and
works with no connection. There is no loading from a website.

Updates: on every launch the app reads `version.json` from the game hosting
(`https://ahmdtamrahmdsyd-prog.github.io/MADO/version.json`) in the background.
If the version there is different from the copy in use, it downloads the files
into internal storage and switches to them at the **next** launch. So the flow is:
edit the game -> close the app -> open it -> the edit is there.

If `version.json` is missing it compares the SHA-256 of the hosted `index.html`
with the local one, so it still updates.

## Files

- `app/src/main/assets/` — the game that ships inside the APK (`version.txt` is
  regenerated at build time from `index.html`).
- `app/src/main/java/com/mohmed/earthcraft/MainActivity.java` — WebView, fullscreen
  landscape, asset loader.
- `app/src/main/java/com/mohmed/earthcraft/Updater.java` — the version check and
  the download/swap.
- `.github/workflows/build.yml` — builds the APK on every push and runs it on an
  emulator at 720x1612 (the Infinix Smart 9 size), including the update round trip.
- `tools/` — the emulator test and the fake "new version" hosting it uses.

## Install

The newest APK is always on the `latest` release:

https://github.com/ahmdtamrahmdsyd-prog/earthcraft-app/releases/download/latest/EARTH-CRAFT.apk

## Notes

- `app/earthcraft.keystore` signs every build, so a new APK installs over the old
  one without uninstalling. Keep it in the repo; losing it means every update needs
  an uninstall (which wipes the device's local world and login).
- No native code is shipped, so the APK runs on 32-bit and 64-bit phones alike.
- `adb shell am start -n com.mohmed.earthcraft/.MainActivity -e ec_base http://<host>/`
  points the updater at another hosting, used only by the emulator test.
