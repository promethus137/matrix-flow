# Matrix Flow — 0.7.0

_Formerly "Matrix Studio". An app for the Nothing Phone (4a) Pro's Glyph Matrix: animations, imports, Glyph Museum, and Matrix Flow, a smart always-on display._

A clean Glyph Matrix app for the **Nothing Phone (4a) Pro** (13×13 matrix, always-on toys only).

- **Phase 0–1.1 (done):** AOD animations, imports (GIF, images, Glyph Matrix JSON), Matrix Flow.
- **Round A (done):** new UI and in-app Glyph Museum.
- **Round B (this build):** Matrix Flow modules engine.
- **Round C (next):** Create tab (pixel editor, scrolling text).

## 0.8.2: Do Not Disturb and game sounds

- **Do Not Disturb** now outranks charging, music and low battery, so your DND look shows even on
  the charger. Calls, notifications that get through DND and timers still come first; the AOD tab
  lists the modules in the new order.
- **Only music apps** now ignores any sound without a playing music-app session (games, videos,
  ringtones), so game sounds no longer start the music scene.

## 0.8.1: charging scene fix

The charging scene now follows the charger cable (AC, USB or wireless) instead of "battery is
filling", so it stays on when charging pauses (full, or 80% battery protection). **While charging**
is the default (saved settings were reset to it once; "10 s after plugging in" is still on the
Charging card), and if Matrix Flow starts while the phone is already plugged in it shows the
charging scene straight away. Nothing's own Flip to Glyph charging meter may cover it; turn that off
in Glyph settings if you prefer Matrix Flow's look.

## Text maker modes, and music from music apps only

**Normal times: Nothing.** Besides Clock and My animation, Matrix Flow's normal times can be
**Nothing**: the back stays dark until a call, notification, timer, charging, music, low battery or
DND scene comes in (Now tab and AOD › Normal times).

**Create › Text** has a **Show** choice: **Scrolling** (as before), **As it is** (still and centred;
longer text wraps onto two rows, then shows page by page) and **Word by word** (one word at a time in
the middle; long words scroll through). Still pages and words have their own "each page / each word"
time slider.

**Music only from music apps** (Music card, on by default): Android reports any playing sound as
"music", so videos in Instagram, YouTube or a browser used to switch Matrix Flow to the Music scene
(and Lyrics showed the reel's sound title). Now only music apps count: a known list (Spotify,
YouTube Music, JioSaavn, Wynk, Gaana …) plus any app Android marks as an audio app. Without
notification access the app can't tell, and any sound counts.

## Home-screen widget

Long-press the home screen › Widgets › **Matrix Flow** (4×2, resizable). It shows:

- a preview of the chosen animation (or the one playing on the back);
- what the back is doing: **Playing on the back** (until when), **Always-on** with Matrix Flow's
  current scene (Music, Charging, Notification …) or your animation / the clock, or **off**;
- **◀ ▶ ▶▶**: step through your favorites (the whole Library if you have fewer than two) and play the
  chosen one on the back; while something plays, ◀ / ▶▶ switch what's playing and ■ stops it;
- **AOD ON / OFF**: the always-on switch (turning it on stops whatever plays on the back).

Tap anywhere else to open the app. The widget redraws whenever any of this changes (`widget/MatrixWidget`).

## 0.7.0: full LED brightness

**Full LED brightness.** The Glyph service takes 0–4095 per LED (the SDK's own image converter
scales grey 0–255 to 0–4095), but the app sent its 0–255 values as they were, so everything on the
back ran at about 1/16 of the LEDs' brightness. `core/LedLevels` now maps 0–255 to 0–4095 with a
gamma curve (255 = full power, dim greys stay dim) in `GlyphBridge`, for toys and Play on the back
alike. Settings › Matrix › **Full LED brightness** switches back to the old output for comparison.
Matrix Flow's brightness slider still scales everything.

Lyric text, the title, the waiting dot and the progress bar are drawn at full brightness. (A
two-row lyrics style was tried in 0.7.0 and removed; a saved choice of it becomes Lyrics.)

## 0.6.0: Play on the back, any time

Tapping an animation (Library, or Favorites / Recently added on Now) opens one sheet with the two
choices side by side:

- **Play on the back now**: shows right away and keeps playing while you use the phone or other
  apps, until you stop it or for 5 min / 15 min / 1 hour. Runs as a foreground service
  (`toys/BackPlayerService`) with a "Playing on the back" notification and a **Stop** button; uses
  the app matrix, so the always-on toy is untouched underneath. Matrix Flow's brightness applies.
- **Set as always-on**: what Matrix Flow shows in normal times when the phone is face down / screen off.

The Now tab is split into **On the back now** (what's playing, Stop, or Play) and **Always-on**.

**Always-on display switch** (Now › Always-on, and the top of the AOD tab). It turns itself off while
an animation plays on the back; switching it on stops that and hands the back to the always-on toy,
which redraws at once. Switch it off yourself to keep the back dark. If the app is killed while
playing on the back, always-on comes back by itself (only when the back player was the reason it was off).
The old "Preview on the back while the app is open" switch is gone; module previews still work and
stop anything playing on the back first. Android asks once for notification permission (only for
the Stop notification).

## 0.5.0: Phone (4a) Pro-only Museum, and lyrics

**Museum shows Phone (4a) Pro designs only.** It opens on Glyph Museum's search with the site's own
`res=4a` filter; home and "See all" section pages are sent to the filtered search (same sort), and
the Phone (3) filter options are hidden. Pages the site can't filter (profiles, packs) are cleaned up
in the page: each preview is measured (13 or 25 dots across) and Phone (3) cards are hidden; a
Phone (3) post page shows a notice.

**Lyrics** (Matrix Flow › Music › Lyrics): the line being sung is fitted to the time it has. Up to
three letters just appear; longer lines start on screen and scroll only as far as needed, at a speed
that fits the line (about 7–22 LEDs a second); lines too long even for that (fast songs) are shown a
few words at a time, each group getting a share of the line's time by its length, with a thin song-progress bar at the bottom. Synced lyrics come from lrclib.net (free, no
account); only title, artist, album and length are sent, and each song's lyrics are cached on the
phone. Songs without synced lyrics, or with lyrics in a script the 3×5 font can't draw (Malayalam, Tamil, Hindi, Japanese…), show their title instead (accents like é are fine). Needs notification access (track and position)
and internet. The 3×5 font has Latin letters and digits only.

## 0.4.0: a choice of looks for every module

Each Matrix Flow card has a **LOOK** row: several built-in styles plus **From Library…** (play any
animation in your Library, such as a Glyph Museum download, for that module instead).

| Module | Built-in looks |
|---|---|
| Calls (ringing) | Ripples · Glow · Bounce · Voice wave (in a call: call time) |
| Notifications | Reveal · Flash · Halo · App name |
| Timer | **Nothing Glyph Timer** (default) · Digits · Ring · Sand · Dots |
| Charging | Liquid · Ring · Percent · Sparks |
| Music | Bars · Mirror · Ring · Wave · Now playing · Album cover |
| Low battery | Battery · Ring · Percent |
| Do Not Disturb | Moon · Sleepy Z's · Dim clock · Matrix off |
| Normal times | Clock (Digital · Ring · Analog · Minimal · Binary) or your animation |

**Nothing Glyph Timer.** The Timer card's **Open** button opens Nothing's own Glyph Timer
(`com.nothing.glyph`, the same as its Quick Settings tile). While it runs, it posts a silent
ongoing notification; Matrix Flow sees it (notification access needed) and stops drawing, so the
system's own timer animation has the matrix. When it ends, Matrix Flow takes over again.
Choosing Digits / Ring / Sand / Dots uses Matrix Flow's own timer instead.

## 0.3.0: Matrix Flow (renamed) and redesigned visuals

"Ultimate AOD" is now **Matrix Flow** (app, toy name in Nothing's Glyph Toys list, README).

Every scene was redrawn with anti-aliased shapes (`core/Draw.kt`: discs, rings, arcs, rays) and
real motion instead of brightness toggles. All drawing lives in `core/SceneRenderer.kt` and
`core/VisualizerRenderer.kt`; the toy and the app previews use the same code.

| Scene | New look |
|---|---|
| Call ringing | Classic receiver that buzzes, with ripples rolling out to the rim |
| In a call | Call time (mm over ss, hh over mm after an hour) and a light circling the rim |
| Notification | App icon (or its letter in a chat bubble) revealed by a growing circle, one comet lap round the rim, then a soft breathe |
| Timer | mm/ss inside a smoothly draining rim; the last 9 s become one big flashing digit. Ring style: thick draining ring with a heartbeat |
| Timer done | Rings bursting out of a flashing centre |
| Charging | The circle fills like liquid to the battery level, wavy surface, bright bolt on top |
| Low battery | Battery outline with a blinking last bar |
| Do Not Disturb | Crescent moon with three twinkling stars |
| Music | Bars with bright caps and falling peak dots; Mirror with bright tips; Ring = 12 spikes around a bass-driven core. Without audio access the same style runs on a gentle made-up rhythm (no more fixed placeholder) |
| Clocks | Digital (+ seconds dot on the rim), **Ring** (new: hour digits, minute arc, seconds dot), Analog (smooth hands, 12/3/6/9 marks), Binary |

**Use your own animation for a scene.** Calls, Charging, Low battery and Do Not Disturb have a
**Look: Built-in / From Library…** choice. Import any animation (for example a Glyph Museum
design you downloaded for personal use) and pick it there; the toy then plays it for that scene.
If the animation is later deleted, the scene falls back to the built-in look.

Review aid: `SceneSheetTest` writes `app/build/scene-sheet.png`, every scene over 8 frames as LED dots.

## Pre-release audit fixes (C1, H1–H4, M1–M3)

- **C1** Toy frames run inside `guardFrame` (GlyphToyService): a failing frame is skipped; 10 in a
  row blank the matrix; a scope exception handler blanks it instead of crashing the app.
- **H1** No more `setGlyphMatrixTimeout(false)`; on unbind the timeout is restored, then `turnOff()`.
- **H2** Release signing from git-ignored `keystore.properties` (see `keystore.properties.example`);
  release is `debuggable=false` (no WebView inspection). Without the file, release is unsigned.
- **H3/M2/M3** `GlyphConnection` re-runs every user's ready action after a reconnect, marks all
  bridges offline on disconnect, retries with back-off (2 s → 60 s), checks `register()`'s result,
  and never keeps a half-made connection.
- **H4** Each toy renders on its own thread (`glyph-<toy>`), not the app's main thread.
- **M1** A Visualizer that fails during setup is released, and a failed start isn't retried for 30 s.
- **M4** Battery % falls back to the sticky battery broadcast when the property is unsupported
  (no more permanent "Low battery" from `Int.MIN_VALUE`).
- **M5** Identical frames (clock, DND, night) aren't re-sent; a refresh still goes out every 30 s.
- **M6** Diagnostics log is opt-in (Settings › Diagnostics; on in debug, off in release). Errors are
  always kept; logcat only in debug builds; no notification app names or file names are logged.
- **M7** AOD screen: each preview animates itself instead of the whole list redrawing 12×/s.
- **M8** Import memory: GIF/Lottie frames sized to a 16 MB budget (400 frames → ~100 px);
  Lottie frames are decoded one at a time and freed.
- **M9** Glyph Museum bridge uses `WebViewCompat.addWebMessageListener`, limited to
  `https://app.glyphmuseum.com` main frame; old WebViews fall back to a host-checked bridge.

- **L1** "Open with" accepts content:// only (file:// can't be read on Android 13+) and no longer
  claims every .txt file.
- **L2/L3** "Active toy" comes from the running toy (in-memory) or a once-a-minute heartbeat that
  goes stale after 3 min, not from a saved name alone.
- **L4** Hardware test patterns (Orientation test, Pixel walk) only appear in Library while
  Settings › Record diagnostics is on (an active one keeps playing).
- **L5** Dead code removed; all sliders use one `AppSlider` on Material3's `SliderState` API
  (no deprecation warnings left).
- **L6** Library loads, saves, deletes and share files run off the main thread.
- **L7** R8 keep rules ready (SDK, toys, notification listener, `@JavascriptInterface`).
- **L8** done in 0.3.0: "Matrix Flow" (the name Dot Hub also uses) is now **Matrix Flow**.

Verified on the phone: toy connects, no keep-awake call, scenes run on the `glyph-UltimateAodToy`
thread; in-app Museum import works through the origin-locked bridge. Not exercised on the device:
a real Glyph-service disconnect, a frame failure, an unsupported battery property.

## Round B: Matrix Flow modules

Each frame the toy takes a snapshot of the phone, `UltimateEngine` picks the winning module, and
`SceneRenderer` draws it (same code the app uses for previews). Priority, highest first:

| # | Module | Shows | Options |
|---|---|---|---|
| 1 | Calls | pulsing / steady phone | on/off |
| 2 | Notifications | app's small icon as a silhouette (or first letter) + pulsing ring | 5 s / 10 s / 30 s / until dismissed; all apps or chosen apps. Skips silent, ongoing, grouped, media, system. Text never read. Needs **Notification access**. |
| 3 | Timer | mm/ss (or hh/mm) in a draining ring, then 10 s flash | 1–60 min presets, Stop; Digits / Ring |
| 4 | Charging | battery ring + running light + bolt | while charging / 10 s after plugging in |
| 5 | Music | Bars / Mirror / Ring (audio), **Now playing** (scrolling title – artist), **Album cover** (13×13) | track styles need Notification access |
| 6 | Low battery | blinking battery (not while charging) | below 10/15/20/30 % |
| 7 | Do Not Disturb | moon | off by default |
| 8 | Normal times | your animation, or Digital / Analog / Binary clock | |

Overall: **brightness** 10–100 %, **night schedule** (from/until in 30-min steps; matrix off or dim
to 25 %; calls can still show).

Verified on the phone: the toy runs on the engine; a 1-min timer went Timer → Timer done (exactly
60 s later) → back to the animation 10 s after. 53 unit tests (14 for the engine and renderers).
Not yet verified on the phone: notifications (needs access granted), now playing / cover, charging
plug-in, low battery, DND, night schedule.

## Round A: new UI

Bottom tabs, dot-matrix titles drawn in the app's own pixel font:

| Tab | What's there |
|---|---|
| **Now** | Live copy of what the back shows, active toy, normal-times switch, "Preview on the back now", setup checklist, Favorites, Recently added |
| **Library** | Glyph Museum + Import tiles, search, filters (All / Mine / Favorites / Built-in), ♡ on each card. Tap = put on AOD; long-press = menu (favorite, delete) |
| **AOD** | Matrix Flow modules in priority order (Calls › Music › Normal times), each with preview, settings, permission and **Preview on matrix** (5 s on the back) |
| **Settings** | Toy setup, permissions, matrix status, diagnostics (hidden by default), about |

**Glyph Museum inside the app:** Library › Glyph Museum › open a design › Download › JSON ›
Download → the import screen opens directly (nothing saved to Downloads). Links outside
glyphmuseum.com (sign-in, Discord) open in the phone's browser.
Tested on the phone with "Minecraft 4a" (15 frames): caught and opened in the import screen.

Fix found while testing: the in-app page's dialogs collapsed to 2 px because Compose sizes a
WebView as wrap-content (`100dvh` = 0); it is now MATCH_PARENT.

## Glyph Matrix JSON import (exact LED data)

Files that already contain LED frames are imported **exactly** (no picture conversion, no looks):

| Source | Format |
|---|---|
| **Glyph Matrix Editor** (glypheditor.pauwma.com) → Export → **Data → JSON** | `{"v":4,"frames":[{"d":ms,"p":[137 values 0–255]}]}` (`v:1` = Phone (3), 489 values) |
| Glyph Matrix Editor → **Pixel Data** / **JavaScript Array** | `0,255,…` / `const pixelData = [ …169 values… ];` (one frame) |
| Glyph Matrix Editor → **Lottie JSON** (Nothing Playground) | image-sequence Lottie; LEDs read back from its grid |
| Other tools | `[[…],[…]]` or `{"frames":[{"pixels"/"data"/"p":[…],"duration"/"delay"/"d":ms}]}` with 137/169 (4a Pro) or 489/625 (Phone (3)) values per frame; 0–1 and 0–4095 ranges are rescaled |
| Matrix Studio `.json` | our own format (now also exact) |

`p` lists the real LEDs row by row (row widths 5, 9, 11, 11, 13, 13, 13, 13, 13, 11, 11, 9, 5 on
the (4a) Pro). Phone (3) files are scaled down to 13×13. Vector Lottie files aren't supported yet.

The import screen for these files shows: preview, **Brightness**, **Speed**, **Smooth motion**
(Off / 2× / 4×: fades between frames so few-frame animations look fluid), name, save.
Smooth motion is also available for GIFs.

**Try it:** copy [`samples/ring_pulse_glyph_editor_v4.json`](samples/ring_pulse_glyph_editor_v4.json)
to the phone (e.g. Google Drive / USB), then **+ IMPORT** → pick it, or open it with Matrix Studio.

| # | Test | Tell me |
|---|---|---|
| J1 | Import the sample file. | Does it say "Glyph Matrix Editor · Phone (4a) Pro" and show 8 frames? |
| J2 | Turn **Smooth motion** to 2× and 4×, then **Save & play on AOD**. | Smoother on the real LEDs? Which setting looks best? |
| J3 | Make something in Glyph Matrix Editor (set it to Phone (4a) Pro), export **Data → JSON** and import it. | Same as in the editor? |
| J4 | (If you have one) a Lottie JSON from Nothing Playground / Glyph Matrix Editor. | Imported? If not, what error did it show? |

## Phase 1.1: what changed after your P1–P7 results

| Your result | Fix |
|---|---|
| P1/P2 muddy, blurry | **Background removal** (plain background colour → off), **Shape** mode (the logo lights fully), **auto-levels** + **mid-tone (gamma)** correction, **Bold** detail so thin lines survive |
| P2 options confusing | One row of **looks**: Auto · Logo · Line art · Pixel art · Photo. Auto picks one for you. Everything else is under **Advanced** (closed by default). |
| P2 can't frame the subject | **Pinch to zoom, drag to move** on the preview. **Reset frame** puts it back. |
| P3 only showed the clock | Matrix Flow now has **Normal times show: Clock / your animation**. Tapping an animation (or **Save & play on AOD**) puts it on the back **whichever of our toys is selected**. The home screen says what the back is showing. |

### Phase 1.1 retest

| # | Test | Tell me |
|---|---|---|
| R1 | Import a **logo** (on white or a plain colour). Leave the look on **Auto**. | Did Auto pick **Logo**? Is it crisp on the real LEDs? |
| R2 | Import a **thin-line** drawing or icon. Try **Line art**. | Are the lines visible now? |
| R3 | Import a GIF and **pinch / drag** the preview. | Easy to frame? Does the preview keep up? |
| R4 | Try each look on one GIF. | Which look was best for which kind of file? |
| R5 | With **Matrix Flow** selected as the toy: tap an animation on the home screen, lock, flip face down. | Does your animation play (not the clock)? Does music still switch to the bars? |
| R6 | On the Matrix Flow card choose **Clock** again. | Back to the clock? |

**Matrix Studio .json format** — unchanged. Imports saved before this build keep the old look;
re-import them to use the new looks.

## Phase 1: importing animations

**Three ways to import**
1. Home screen → **+ IMPORT** tile → pick a file.
2. Tap a downloaded GIF (Files / browser downloads) → **Open with Matrix Studio**.
3. In the gallery, browser or a chat app → **Share** → **Matrix Studio**.

**Import screen**: live 13×13 preview, name, and options:

| Option | What it does |
|---|---|
| Fit | **Fill** (crop to square), **Fit** (whole picture, corners cut by the circle), **Inside circle** (whole picture, nothing cut) |
| Style | **Smooth** (grey levels), **Sharp** (on/off), **Dither** (on/off with shading) |
| Brightness / Contrast | Tune for the LEDs |
| Speed | 0.25×–3× (animated files only) |
| Invert | For dark drawings on white. Turned on automatically when the picture has a light edge. |

**Save & play on AOD** saves it and makes it the animation for the *Matrix Studio · Animations* toy.
Long-press one of your imported animations to delete it.

Limits: 40 MB per file, first 400 frames, at least 40 ms per frame. Animated WebP imports only
its first frame for now.

**Matrix Studio .json format** (for sharing; stored in app storage `files/animations/`):
`{"format":"matrixstudio.animation","version":1,"name":…,"size":13,"delays":[ms…],"frames":["base64 of size×size brightness bytes",…]}`

### Phase 1 tests

| # | Test | Tell me |
|---|---|---|
| P1 | Download any animated GIF in your browser, then import it with **+ IMPORT**. | Did the preview look right? How long did it take to open? |
| P2 | Try **Fit / Style / Invert / Brightness**. | Which settings looked best on the real matrix? |
| P3 | **Save & play on AOD**, flip the phone face down. | Does it play at the right speed on the back? |
| P4 | Tap a downloaded GIF in Files → **Open with** → Matrix Studio. And **Share** a GIF from the gallery to Matrix Studio. | Did both open the import screen? |
| P5 | Import a PNG/JPG photo or logo. | Readable on 13×13? |
| P6 | Long-press an imported one → Delete. | Removed? If it was playing, did the AOD switch to Ring pulse? |
| P7 | With the toy playing, open the app, then close it (swipe it away). | Does the back keep animating? (checks the Phase 0 connection fix) |

## Phase 0 summary

## What's in it

| Part | What it does |
|---|---|
| **Home screen** | Black, minimal. Animated dot previews of 5 built-in animations. Tap one to make it the active AOD animation. "Live on matrix" switch sends it straight to the back. |
| **Toy: Matrix Studio · Animations** | Always-on Glyph Toy that plays whichever animation you tapped. |
| **Toy: Matrix Flow** | Always-on Glyph Toy: **incoming call → call icon**, **music → visualizer bars**, **otherwise → clock**. |
| **Diagnostics** | On-screen log of what the toys did, so you can test without a USB cable. |

Not in Phase 0 (coming next): importing animation files (GIF etc.), a real audio-reactive
visualizer, and a custom image for the normal state.

## 1. One-time setup on your PC

Already done: Android Studio 2026.2 is installed, Nothing's `glyph-matrix-sdk-2.0.aar` is in
`app/libs/`, and the project builds (AGP 9.5.3, Gradle 9.9.2, Kotlin 2.4.21, compileSdk 37.2,
minSdk 34).

1. Android Studio → **Open** → select the `MatrixStudio` folder. Let Gradle sync finish.
2. If Android Studio asks to install missing SDK parts (e.g. *Platform-Tools*), accept.

Build from a terminal instead: `gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`.

## 2. Put it on your phone

1. Phone: Settings › About phone → tap **Build number** 7 times (turns on Developer options).
2. Settings › System › Developer options → turn on **USB debugging** (or **Wireless debugging**).
3. Connect the phone, pick it in Android Studio's device list, press **Run ▶**.

## 3. Phase 0 tests (do them in order and tell me the results)

| # | Test | How | Tell me |
|---|---|---|---|
| T1 | App connects | Open the app. Header dot turns red, "matrix connected". | Yes/no. If no, copy the Diagnostics lines. |
| T2 | Live from the app | Turn on **Live on matrix**, tap different animations. | Does the back move smoothly? |
| T3 | Orientation | Pick **Orientation test** with Live on. | Which way does the arrow point, and which side is the dot on, looking at the back? |
| T4 | LED map | Pick **Pixel walk** with Live on. | Does the moving dot ever disappear (that would mean a missing LED in our map)? Does it reach the very edge? |
| T5 | **AOD animation (the key test)** | Turn Live **off**. Tap **Ring pulse**. Then Settings › Glyph Interface › Flip to Glyph › Always-on Glyph Toy → choose **Matrix Studio · Animations**. Lock the phone and flip it face down. | Is it **animating smoothly**, updating **once a minute**, or **blank**? |
| T5b | **AOD keep-awake (retest)** | Install the new build. Leave **Keep animation awake** on. Re-select **Matrix Studio · Animations** as the Always-on Glyph Toy (pick another toy, then this one again). Pick **Ring pulse**, lock, flip face down, and watch for **3+ minutes**. Then turn the switch off, re-select the toy, and repeat. | Does it keep animating with the switch on? Does it stop on a dot with it off? Screenshot Diagnostics. |
| T6 | Switch animation | While T5 is running, open the app, tap **Radar sweep**, lock and flip again. | Did it change? |
| T7 | Matrix Flow: clock | In the app tap **Allow** (phone permission). Set **Matrix Flow** as the Always-on Glyph Toy. Flip the phone. | Is the clock right and readable? |
| T8 | Matrix Flow: music | Play music, flip face down. | Do the bars appear, and how fast after the music starts? |
| T9 | Matrix Flow: call | Ask someone to call you while it's face down. | Does the call icon show, and does it go back to the clock after? |

After the tests, open the app and send me a screenshot of the **Diagnostics** section.

## Why T5 matters

Nothing's docs say Phone (4a) Pro toys are always-on toys that get an update signal **once a
minute**. If the toy can still push frames faster (T5 animates), we build the app exactly as
you described. If the matrix only refreshes once a minute, animations on the AOD will need a
different approach, and we'll decide that together.

## Code map

```
app/src/main/java/com/matrixstudio/
├─ core/      matrix shape + round mask, drawing, pixel font/icons, animations,
│             MatrixConverter (pixels → 13×13, unit-tested), Matrix Flow renderer
├─ importer/  SourceDecoder (GIF/PNG/JPG/WebP/.json), ClipRenderer (fit + convert each frame)
├─ glyph/     GlyphBridge + shared SDK connection, DeviceProfile, toy base class
├─ toys/      AnimationPlayerToy, UltimateAodToy
├─ data/      AnimationStore + .json codec, saved choices, diagnostics log
└─ ui/        home screen, import screen, on-screen matrix preview, theme
```

## License

MIT, see [LICENSE](LICENSE). This covers Matrix Flow's own code only: Nothing's Glyph Matrix SDK
(not included, see `app/libs/README.md`) and Glyph Museum designs belong to their owners.
