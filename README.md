# Luma

A local Android gallery for Android 10 and later. The app uses Kotlin, Compose Material 3, AndroidX Navigation, Hilt, Room, DataStore, Coil 3, Paging 3 and Media3. No network permission, account, backend or sample library is required.

## Run on Windows

1. Open this folder in Android Studio with Android Gradle Plugin 9.1.1 support. Use the bundled runtime or a Gradle-compatible JDK 17 or later. Install Android SDK Platform 36, Build Tools and Platform Tools from SDK Manager.
2. Let Studio generate local.properties for your SDK. If moving the folder to another computer, replace the local sdk.dir entry. The Gradle 9.5 wrapper is included. The initial build needs an internet connection to resolve dependencies.
3. Select the app configuration and a phone or emulator running API 29 or newer. Press Run, or use PowerShell from the project root.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
.\gradlew.bat :app:installDebug
```

The debug APK is under app/build/outputs/apk/debug/app-debug.apk. For distribution, create a release signing key and use Android Studio's Generate Signed App Bundle or APK workflow. Keep keystores outside this project.

4. Open Luma and grant full or selected media access. Take a photo or record a video with the device camera if the library is empty. Manage selection from the limited-access banner or Settings. After a permanent denial, open Android app permissions.

## Library behavior

- MediaRepository queries the external MediaStore Files collection on an IO dispatcher and observes changes. The app keeps an in-memory metadata index proportional to accessible item count. TimelineSource pages the dated rows, and Coil decodes the thumbnails on demand. A refresh re-reads metadata. File contents are not copied into Room.
- GalleryModel combines Android results with Room tags and album membership, applies visibility and ordering, and exposes state to Compose. Preferences are kept in DataStore. Tags use volume-specific media URIs. Clearing app data removes local tags and albums.
- Long-press to select. Move assigns one local custom album per item or changes the device's relative folder on the same storage volume. Physical moves require permission and can be rejected by Android for incompatible folder types. Album removal never removes the original files.
- Tools and Settings open the same private vault. You can remove its Tools shortcut without deleting the vault.
- Open Tools → Color picker and select an image. Tap or drag on the photo to preview a color, then tap the HEX or RGB row to copy its value. The picker samples sRGB colors without alpha and scales images longer than 4096 pixels on either side to fit that limit.
- Android 11+ handles trash, restoration and permanent deletion via system requests in batches. Recently deleted is limited to rows exposed by the device's MediaStore. Some providers restrict access to other apps' trashed items or thumbnails. Expiration comes from Android. Android 10 only supports confirmed permanent removal here. Partial grants also limit scans and Empty trash to accessible media.
- Duplicate scans use equal byte size followed by SHA-256. They run on demand and may take time for large videos. Large files starts at 50 MiB. Device storage refers to the internal data volume. Visible media can span more than one volume.
- Photo edits save static lossless sRGB PNGs in Pictures/Luma. PNG exports do not carry over animation, original metadata, wide-gamut or Ultra HDR gain maps. Video edits save separate MP4 files in Movies/Luma.
- Video autoplay is muted in the viewer. Tap play or fullscreen for the dedicated player with sound and seek controls.

## Collages, conversion, compression and resizing

- Under Tools → Collage maker, choose 2–9 photos. Tap a photo to select it, pinch to zoom and drag to reframe it. Use Photo to fit, rotate, flip, move, replace or remove it. The add button brings in more photos. Layout sets the template and aspect ratio. Style sets spacing, corners and background. Export sets the format and longest edge from 1080 to 4096 px. Undo and redo cover photo and layout edits during the session.
- Under Tools → Image format converter, select up to 30 images. Tap a thumbnail to inspect it, then choose a format, quality and optional size limit for the batch. Smaller images are never enlarged. Preview image & file size encodes the selected photo in the app cache and removes the temporary file afterward.
- Under Tools → Image compressor, choose a maximum file size per photo in decimal KB or set the quality manually. Target mode checks the encoded JPEG or WebP size. Allow smaller dimensions lets Luma reduce resolution when quality alone cannot meet the target. Turn it off and leave Longest side on Original to keep the source dimensions. Only save smaller copies skips results that would not save space or whose original size is unavailable.
- Under Tools → Image resizer, enter a width, height, percentage or bounding box. Fit inside preserves proportions. Crop to fill and Add padding produce exact dimensions with a choice of alignment. Stretch changes the sides independently. Resized output is limited to 8192 pixels per side and 32 megapixels. Choose PNG or WebP to preserve transparent padding.
- The converter, compressor and resizer apply the same settings to up to 30 photos, one at a time. Tap a thumbnail and choose Preview image & file size to compare the original with the encoded result. The summary lists output dimensions and file sizes. Stopping a batch keeps the completed copies.
- All four tools save separate sRGB copies in Pictures/Luma. Copies omit original metadata and animation. Originals stay unchanged. JPEG uses a chosen background for transparent areas. The converter, resizer and collage maker also support PNG and, on Android 11 and newer, lossless WebP. Share saved copies from the result dialog.

## Private vault

1. Open Tools → Private vault, or choose Hide in the viewer or selection toolbar. Set a unique 6–12 digit PIN. Choose three questions and supply three different secret answers. Use private phrases that other people cannot guess. Never share these answers. If you prefer, disable the shortcut under Settings.
2. Confirm Move and remove originals. Keep Luma open until the files finish encrypting. Android may ask to delete the public files. This is expected. Each vault copy is checked before removal. Public originals bypass trash. Until Android confirms removal, other apps may still see the public files.
3. If interrupted, unlock and review any pending items. Retry verifies the public and vault copies again before asking for removal. Unhide keeps an accessible identical original or republishes a checked copy. Older Luma versions hid items with a local filter. Grant access to those files and use Move all in the vault to protect them.
4. Tap a private file to preview it or long-press for selection. Unhide restores it to shared storage, preferring its previous folder on primary storage. Unsupported paths fall back to Pictures/Luma or Movies/Luma. Names may change if another file has the same name. Android may redact original location metadata when granting read access.
5. The key button changes the PIN. Forgot PIN requires all three answers and a new PIN. Answer matching ignores case and extra spaces. After five failures, PIN and recovery checks share an escalating cooldown. Luma does not store plaintext PINs or answers. The vault locks on leaving the app and blocks normal screenshots.

**Important** The vault is device-local and excluded from backup. Uninstalling Luma, clearing its app data, losing access to its Android Keystore key, or losing both unlocking methods can permanently cost you the files. Unhide important items before any of these operations, including switching builds that require an uninstall. A debug build is for testing. Use a signed non-debuggable release and a separate protected backup for irreplaceable media.

Private file data, index records and thumbnails are protected with Tink streaming authenticated encryption. The keyset is wrapped separately for PIN and recovery using salted PBKDF2-HMAC-SHA256 and AES-GCM inside a device Keystore envelope. Private video playback uses a seekable decrypting channel. Hiding a file cannot remove other copies, cloud backups or thumbnails already cached by other apps.

## Photo editor

Open a photo and choose Edit. Swipe horizontally through the tools. Tap Done to return to the full canvas. The two arrows undo or redo up to 60 edits. Hold the comparison icon to see the untouched photo. Edits survive device rotation but are session-only. Save copy flattens visible layers.

- Drag crop corners or move the crop rectangle. Presets set a starting ratio for a free crop. Mirror includes both axes and quarter turns. Fit adds a transparent or colored canvas. Resize locks the output aspect ratio and sets the long edge in pixels.
- Filters provides live intensity control. Adjust changes exposure, contrast, saturation, warmth and tint. HDR uses single-image local tone mapping for highlight and shadow detail.
- Add text, emoji stickers or an image from Android's photo picker. Doodle creates a new layer per stroke. Select a layer in Layers, then drag or pinch and twist anywhere on the canvas. The layer panel also controls opacity, stacking order, visibility, tint, size, angle and removal.
- Cutout uses an offline connected-color wand. Tap a background region, tune tolerance, and refine edges with Erase and Restore. Clear the Fit background for a transparent export. Fine edges can vary between the sampled preview and full-size mask.
- The editor previews at up to 1440 pixels on the long edge. Export decodes the original and renders at native resolution unless cropped, fitted or explicitly resized. The renderer limits output to 100 megapixels. Extremely large images may exceed device memory and return an error instead of silently reducing resolution.

## Video player

Use the play icon on a grid thumbnail or the center play button in the viewer. The dedicated Media3 player opens in immersive landscape where the device allows it. Tap the picture to reveal or hide controls. Playback, zoom, speed and the selected clip stay in the player session during screen rotation.

- Swipe up or down on the left for window brightness and on the right for playback volume. These changes stay inside Luma. Hardware volume keys still control Android's media volume.
- Drag horizontally to preview a seek and release to commit. Double-tap the left or right side to jump ten seconds. Double-tap the center for play or pause.
- Pinch with two fingers for 1× to 5× zoom. Move two fingers to pan. Cycle Fit, Fill and Stretch with the frame icon. More options includes Reset zoom, Rotate video 90°, a gesture guide and video details.
- Rotate screen switches portrait and landscape. The fullscreen button toggles system bars. The lock disables player buttons, video gestures and back navigation. Tap once to reveal the unlock button. Android system navigation remains available.
- Tap the speed pill to choose 0.25× to 3×. Previous and next follow the videos in the active gallery collection. Repeat cycles through off, repeat one and continuous playback of the collection.

## Video editor

Open a video in the gallery viewer and tap Edit. Swipe along the bottom toolbar for more tools. Edits are kept in memory through rotation. Exiting the editor discards the session. The original media remains untouched.

- Tap a clip thumbnail to select it. Scrub the time slider, use Trim to move the endpoints, or choose Set in and Set out. Split creates two editable segments at the playhead, with at least 200 ms of source video on either side.
- Merge opens Android's video picker and appends the selected videos. Clips can move earlier or later, duplicate, or be removed. The clip strip shows one thumbnail per segment. The time slider represents the entire movie.
- Crop sets a common movie shape. Each clip has its own zoom and position. Speed ranges from 0.25× to 4×. Filters and captions apply per clip. Split around a caption to control its timing.
- Music adds a local audio file with its own starting point and level. The soundtrack repeats to fill the timeline. Adjust original sound separately on each clip with audio. Lower the two levels if the combined sound clips.
- For a transition select the outgoing clip, then choose Black, White, or Zoom. The effect straddles the join without changing the movie length. Very short clips limit its duration. Cut restores a direct join.
- Undo and redo keep up to 80 edits. Sliders commit on release. Media3 CompositionPlayer renders a reduced-size preview. Export uses Transformer to render an SDR H.264 MP4 with AAC when audio is present. Source resolution uses the largest clip's crop. Optional 1080p and 720p limits cap the short side. The encoder may adjust resolution and bitrate to fit device capabilities.
- Keep the editor open and allow free space for the temporary encode and the published copy. Cancel stops encoding. Only a finished file is made visible in MediaStore.

## Verification checklist

Run the JVM tests above for filters, duration and paging. Before release, test on Android 10, 11–12, 13 and 14+ with user-approved disposable media.

- Deny permissions, grant partial access, reselect and revoke. Confirm inaccessible media disappears on resume.
- Scroll a large mixed library in both sort orders. Rotate the device, change grid settings and restart.
- Select across dates, create and rename a custom album, move into it, then remove the album. Check the original folder.
- Check zoom and pan, swipe, favorite, hide, unhide, share, export, play and seek. Verify saved copies separately.
- Cancel a trash prompt, then trash a test file and restore it. Only test permanent removal with disposable files. Verify the expiration labels and provider-specific access.
- Compare two byte-identical copies with a same-size different file. Check export failure when storage is constrained.



echo "# luma-v1" >> README.md
git init
git add .
git commit -m "Luma Version 1"
git branch -M main
git remote add origin https://github.com/Fazalkhan987/luma-v1.git
git push -u origin main
