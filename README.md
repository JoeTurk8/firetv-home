# TV App

A custom, ad-free home screen for the Fire TV Stick 4K Plus (Fire OS 7 and newer).

- One row of tiles you choose: NFL link, Prime Video, Netflix, Paramount+, YouTube, Apple TV to start.
- **Extra** page with every other app, most used first, and a **System Apps** button.
- A **Settings** page on the TV, and a full editor on your computer or phone at the address shown at the bottom of the TV.
- The Home button brings you back to TV App.
- No ads, no suggestions, no sponsored rows.

## 1. Get the APK

Every push to `main` is built by GitHub Actions. Download **TV-App.apk** from the
[latest release](../../releases/tag/latest). If you'd rather build it yourself: install Android Studio, open this folder, then Build → Build APK(s), or run `gradlew assembleRelease`.

## 2. Prepare the Fire TV (once)

1. Settings → My Fire TV → About: click **Fire TV Stick** 7 times until it says you're a developer.
2. Settings → My Fire TV → **Developer options**: turn on **ADB debugging** and **Apps from Unknown Sources** (on newer versions: *Install unknown apps* → allow Downloader).
3. Settings → Network → your Wi-Fi network: note the TV's **IP address** (like `192.168.1.50`).

## 3. Install it

### Option A: with the free Downloader app (no computer)
1. On the TV, search for **Downloader** (by AFTVnews) and install it.
2. Open Downloader, type the APK link or code you were given, and choose **Install**.
3. When it finishes, choose **Done** (and **Delete** the APK file to save space).

### Option B: from a Windows PC
1. Download Google's [SDK Platform Tools for Windows](https://developer.android.com/tools/releases/platform-tools) and unzip it, for example to `C:\platform-tools`.
2. Put `TV-App.apk` in that folder.
3. In that folder, click the address bar, type `cmd` and press Enter. Then run:
   ```
   adb connect 192.168.1.50
   adb install -r TV-App.apk
   ```
   The first time, the TV asks *Allow USB debugging?* Tick **Always allow** and choose **OK**, then run the install line again.

## 4. Turn on the Home button (once)

Open TV App on the TV (Settings → Applications → Manage installed applications → TV App → Launch, or from Amazon's app list), then:

1. Go to **Settings** (the button under your tiles).
2. Choose **Set up the Home button on this TV**.
3. When the TV asks *Allow USB debugging?*, tick **Always allow** and choose **OK**.

That's it. TV App switches its own Home button service on and keeps it on after updates. It also
gets permission to see which apps you use most, for sorting Extra.

If that doesn't work, run these from the PC instead (Option B setup):
```
adb shell pm grant com.joe.tvhome android.permission.WRITE_SECURE_SETTINGS
adb shell appops set com.joe.tvhome GET_USAGE_STATS allow
adb shell settings put secure enabled_accessibility_services com.joe.tvhome/com.joe.tvhome.HomeButtonService
adb shell settings put secure accessibility_enabled 1
```

Fire TV doesn't let any app fully replace the Home button, so TV App watches for Amazon's home screen and
switches to itself straight away. You may see Amazon's screen flash for a moment.

## 5. Customize it

**On the TV:**
- Hold **OK** or press **☰** on a tile: move it left or right, move it to another row, or remove it.
- In **Extra**, hold OK or press ☰ on an app to add it to a row, hide it, or open its app info.
- **Settings** changes the title, clock, colours, tile size, corners, names, font, sort order, PIN and remote buttons, and can add web links and rows.

**On your computer or phone:** open the address at the bottom of the TV (like `http://192.168.1.50:8642`) and enter the PIN.
- Drag tiles to reorder them or move them between rows; add, rename and reorder rows.
- Add any installed app (with search and icons), any web link (opens in Amazon's Internet browser, or any app you pick), any TV App screen, or an advanced Android intent.
- Give a tile its own colour, text colour or picture (pictures are shrunk before upload).
- Change the background colour or picture, dimming, accent colour, text colour, fonts, sizes and clock.
- **▶ Open on TV** tests a tile from your desk.
- Learn remote buttons (☰ and the playback buttons usually work) and point them at any tile, app or screen.
- Export your layout (with pictures) to a file, and import it again.

Changes appear on the TV in about a second.

## Updating

Install the new APK the same way (Downloader, or `adb install -r TV-App.apk`). Your layout, pictures, PIN and
button shortcuts are kept, because every build is signed with the same key in `keystore/`.

## Troubleshooting

- **Home goes to Amazon's screen:** open TV App → Settings and check *Home button service*. If it says *Not set up*, run the setup again. Check *Home button opens TV App* is On.
- **A tile is dimmed and says Not installed:** install that app from the Amazon Appstore, or edit the tile to pick another app.
- **The NFL link changed address:** edit the tile in the editor (✎) or on the TV editor and paste the new link.
- **The editor address doesn't load:** your computer must be on the same Wi-Fi as the TV. The TV app must have been opened at least once since the TV started.
- **Forgot the PIN:** it's shown at the bottom of the TV, and in TV App → Settings → Editor PIN.
- **Getting Amazon's home screen back once:** TV App → Settings → *Amazon home screen*. TV App takes over again when you open another app.
- **Stop using TV App:** Settings → *Home button opens TV App* → Off, or uninstall it.
