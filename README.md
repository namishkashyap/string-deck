# String Deck

**Your Android phone, a live deck for your Windows PC.**

Stand an Android phone or tablet next to your PC, sideways or upright, and it becomes a deck for it: live stats, your apps with
their real icons, media and power controls, a voice assistant, the PC's own screen, and a timer that tracks
your hours. There is a native Android app, a small Python agent on the PC, and a Windows app to set it all up.

It's made for people who work at a desk: designers, 3D artists, developers and freelancers. It works over
Wi-Fi, the USB cable or [Tailscale](https://tailscale.com). The phone pairs with a 6-digit code, and nothing
leaves your network.

## Download

You need both parts: the app for your PC and the app for your phone, in the same version.

| | Windows PC (10 or 11) | Android phone or tablet (8 or later) | |
|---|---|---|---|
| **Stable 0.7.1**<br>finished and tested | **[Download for Windows (.exe)](https://github.com/namishkashyap/string-deck/releases/download/v0.7.1/StringDeck-Setup-0.7.1.exe)** | **[Download for Android (.apk)](https://github.com/namishkashyap/string-deck/releases/download/v0.7.1/string-deck-0.7.1.apk)** | [Notes](https://github.com/namishkashyap/string-deck/releases/tag/v0.7.1) |
| **Beta 0.8.0 beta 2**<br>newest features first, may have bugs | [Download for Windows (.exe)](https://github.com/namishkashyap/string-deck/releases/download/v0.8.0-beta.2/StringDeck-Setup-0.8.0-beta.2.exe) | [Download for Android (.apk)](https://github.com/namishkashyap/string-deck/releases/download/v0.8.0-beta.2/string-deck-0.8.0-beta.2.apk) | [Notes](https://github.com/namishkashyap/string-deck/releases/tag/v0.8.0-beta.2) |

1. Run the `.exe` on the PC. It isn't signed, so Windows may show "Windows protected your PC": choose *More info > Run anyway*.
2. Open the `.apk` on the phone. Android asks once to allow installs from your browser.
3. Open String Deck on both, on the same Wi-Fi. The phone finds the PC: tap it and choose *Yes* on the PC.

After that the phone tells you about new versions. Choose Stable or Beta there, under **More > Updates**.

![Home: PC stats, sound, the call, music and your apps](docs/screenshots/home.png)

## Screenshots

<table>
<tr>
<td width="50%"><img src="docs/screenshots/apps.png" alt="Apps page with a folder, sliders and a lit key"><br><sub>Apps: open apps and press your own keys. Sliders, folders and keys that light up sit among them</sub></td>
<td width="50%"><img src="docs/screenshots/folder.png" alt="A folder of render keys"><br><sub>A folder: a key that opens more keys</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/key-editor.png" alt="Key editor with an If step"><br><sub>The key editor: one tap can run many steps, and decide with <i>If</i></sub></td>
<td width="50%"><img src="docs/screenshots/packs.png" alt="Ready-made key pages for apps"><br><sub>Ready-made pages that show up with their app</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/claude.png" alt="Claude Code asking to run a command"><br><sub>Claude Code asks, you answer on the phone</sub></td>
<td width="50%"><img src="docs/screenshots/widgets.png" alt="Two home screen widgets: PC stats and keys"><br><sub>Widgets for the phone's home screen</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/stream-live.png" alt="Stream page: the live picture, scenes and buttons"><br><sub>Stream: what viewers see, your scenes and the live buttons</sub></td>
<td width="50%"><img src="docs/screenshots/stream-graphics.png" alt="Stream graphics: cards, panels and effects"><br><sub>Graphics: cards, panels and effects on the picture</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/focus.png" alt="Focus timer beside the week's hours and earnings"><br><sub>Focus: a block running beside the last 7 days' hours and earnings</sub></td>
<td width="50%"><img src="docs/screenshots/focus-screen.png" alt="Full-screen focus view"><br><sub>The focus view: the time across the whole phone</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/invoice.png" alt="Making an invoice from tracked hours"><br><sub>Focus turns the hours into an invoice</sub></td>
<td width="50%"><img src="docs/screenshots/history.png" alt="History page with graphs of the last hour"><br><sub>History: the last hour or day, and alerts when it stays too high</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/mixer.png" alt="Mixer with a slider for each app"><br><sub>Mixer: the volume of each app, and where the sound plays</sub></td>
<td width="50%"><img src="docs/screenshots/rules.png" alt="Rules page"><br><sub>Rules: when this happens, do that</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/ambient.png" alt="The page under Home with flowing strings"><br><sub>Under Home: a big clock over slow strings, with PC stats</sub></td>
<td width="50%"><img src="docs/screenshots/strings.png" alt="String wallpaper settings"><br><sub>Shuffle for a new string pattern, then pick its colours</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/upright.png" alt="Home, Apps and History upright"><br><sub>Upright: the same deck in one hand</sub></td>
<td width="50%"><img src="docs/screenshots/windows-layout.png" alt="Windows app: Layout designer"><br><sub>The Windows app: drag the phone's Home tiles around a live preview</sub></td>
</tr>
</table>

## What's new

- **Folders:** a key that opens more keys. *Add key > Folder*, then add keys inside it or move them in from their menu. A folder shares as one QR code.
- **Your own sliders:** *Add key > Slider* puts the PC's volume, the screen's brightness, one app's volume, or a Home Assistant light, blind, fan or speaker among your keys, two keys wide or two tall. Drag anywhere on it; its icon mutes or switches.
- **If and variables:** a key or a rule can decide. "If a call is on, mute it, otherwise pause the music" is one step, *If*. A *Variable* step remembers a value or counts, and `{name}` puts it in a key's name, a text or a web address. A key can also light up while something is so: a call, an app in front, music playing, the PC muted.
- **Answer Claude Code from the phone:** switch it on in the Windows app, Extras > *Claude Code*. When Claude Code asks for permission, the phone wakes and shows all of what it wants to do, with Allow and Deny, and it says when Claude is done. No answer in a minute, and Claude Code asks on the PC as always. Every paired phone can answer, so switch it on only if you trust them all.
- **Widgets for the phone's home screen:** a page of your keys, and the PC's stats. A tap on a key does it on the PC without opening the app. They refresh while the app is open, when you tap them, and about every half hour.
- **Pages that follow your app:** tie a page of keys to a program, and the phone shows it while that program is in front on the PC. *Add key > Pages for your apps* has ready-made ones for Blender, Photoshop and more.
- **Mixer:** the volume of each app on the PC, and which speakers or headphones play.
- **History and alerts:** the last hour or day of heat, load and memory, and an alert on the phone when something stays too high. It can also tell you when a **render or export** has finished, in Blender, After Effects, Resolve, Substance and others.
- **PC notifications on the phone:** off until you turn them on, and you choose which apps.
- **Rules:** "when this happens, do that", for example mute the PC when a call starts. Built from the same steps as your own keys.
- **Soundboard:** put sounds in a folder on the PC and play them from the phone or from a key.
- **Focus for real invoices:** add or correct time by hand, set your own block lengths, a long break and a daily goal, take out time you were away from the PC, and make the invoice as a PDF.
- **Files from the PC to the phone:** drop them on the Windows app's **Extras** page, or right-click a file > Send to > String Deck.
- **Upright and tablets:** More > **Direction** sets sideways, upright or turning with the phone. Every page fits both.
- **In a browser, so on an iPhone too:** open `http://<your PC's address>:8765` and type the pairing code. It has the stats, sound, what's playing and all your keys.
- **Twitch chat:** read any channel's chat on the phone, with subs, raids and bits standing out. No sign-in.
- **Smart home and more in your keys:** switch lights and scenes of Home Assistant, call a web address, or run an [add-on](#add-ons) you wrote.
- **Frames per second:** Home shows the game's FPS while MSI Afterburner (RTSS) runs.
- **Stream:** a page for live streams, a slide beside Home. Switch OBS scenes by their live pictures, go live (hold), record, save clips, mute the mic, mix the sound and show or hide what's in the scene. Put graphics on the picture: a Starting soon card with a countdown, Be right back, your name, a message, the song, PC stats, a score, and effects such as confetti and GG. More > **Stream only** turns the whole phone into a stream deck. See [Streaming](#streaming).
- **Studio:** record yourself and your screen, and get a wide (16:9) and a vertical (9:16) video from the same take. Switch between Camera, Present (screen and you) and Screen while you talk, pause, and send the finished video to the phone. See [Studio](#studio).
- **Voice typing:** a keyboard for any app on the phone. Speak, and the PC writes a clean sentence in the language you spoke, without "um" and with your corrections applied. The speech recognition runs on your PC. See [Voice typing](#voice-typing).
- **Speak on the PC's screen:** on the Screen page, **Speak** listens with the phone and types your words where the cursor is on the PC, so you can write to a chat or a document from another room.
- **Your own keys:** Add key > *Make your own key*. A key can press any shortcut (tap it together, or press it once on the PC's keyboard), type text, open an app, file, folder or link, wait, and do PC actions like mute or lock, up to 20 steps in a row. Give it a name, one of 72 icons or your own picture or GIF, and a colour. Besides the tap it can have a double tap, a hold and on/off steps (the next tap does something else). Sort keys into pages and swipe between them.
- **Share keys by QR code:** hold a key to arrange, then share the page or one key. Another phone scans it (Add key > *Scan keys*), reads what the keys open and type, and adds them beside its own. Pictures don't travel in the code; a saved layout file carries them.
- **USB cable in one switch:** in the Windows app, Extras > *Connect the phone by USB cable*. The phone asks once, and after that it connects whenever you plug it in.
- **Save and share your keys:** all keys and pages go into one file in *Downloads\String Deck\Layouts*. Before you use a file someone sent you, the phone lists everything its keys open or type, and your current keys are saved first. Keys are stored as plain text, so keep passwords out of them.
- **Calls:** String Deck finds the call on your PC in any app or browser tab (Google Meet, Teams, Zoom, Discord, Slack, Webex and others). A chip in the top bar shows it, red when you're muted, and opens the call's own buttons: mic, camera, share, raise hand and leave (hold to confirm), each showing the call's real state. The phone presses the call's own buttons, so only that call is muted, never the PC's mic. It also shows which apps are using the mic or camera, and has a shortcut to the PC's screen.
- **Updates on the phone:** when a new version is on this GitHub page, the phone asks **Update now** or **Later**. It downloads the app, checks it against GitHub's checksum and opens Android's installer. The first time, Android asks you to allow String Deck to install apps. More > Updates shows what's new and turns the automatic check off.
- **Stable or Beta:** on More > Updates, pick **Stable** for finished versions only, or **Beta** to get new features first (they can have bugs). Betas are the pre-releases on the [Releases](../../releases) page, made from the `dev` branch; stable versions come from `main`. On the PC, run the installer of the same version.
- **Stays connected:** closing the Windows app leaves the agent running in the background (about 50 MB of memory, next to no CPU, and it rests while no phone is connected), so the phone keeps its connection. Turn that off in the app's settings to stop the agent with the window.
- **Bigger focus screen:** the time fills the phone from edge to edge, with small Pause, End (hold) and Leave buttons in the corner.
- **Focus:** a timer for your work, by client or project. See your hours and earnings, and send a CSV to the PC for invoices.
- **Home with controls:** the PC's readings share one slim strip, so there's room for sound, brightness and the call's mic, camera and leave buttons. Slide the sound card (or tap its tabs) to switch between the **PC's** volume and brightness and the **phone's** own. PC brightness sets the laptop's screen and external monitors that allow it (DDC/CI) together. The bigger readings are still there: Add tile > Ready-made.
- **Zoom inside the PC's apps:** on Screen, pinch zooms the canvas of the app under your fingers (Photoshop, Blender, Figma, a browser), one finger scrolls, and a three-finger pinch zooms the picture itself. *Gestures* swaps them.
- **Power saver:** after 10 minutes without a touch the phone goes black, with just the time, the temperatures and the mute and pause buttons. More > Power saver sets the time.
- **Your own wallpaper layout:** move and resize the clock, date, music and PC stats anywhere on the page under Home: Customise > Move on the screen.
- **The page under Home:** swipe up for a big clock over a wallpaper you pick, with what's playing and the PC's stats.
- **Clock and timer fonts:** the big clock under Home and the Focus timer each pick their own font: Digital (an LCD, its unlit segments glowing faintly), Pixel or Clean. Under Home it's in Customise; on Focus, the Aa button. Every other screen stays in the clean font.
- **Redesigned page under Home and Focus:** a big LCD clock with ticking seconds and LED gauges for the PC; a Focus timer as big as the card, an LED progress bar and the week in LED columns.
- **String wallpapers:** shuffle for a new pattern of glowing strings (one orb, two, or long waves), in seven colour sets on eight backgrounds.
- **Voice assistant:** talk or type to control the PC. It runs offline, answers out loud and can undo. No cloud, no API key.
- **The PC's screen on the phone (test build):** live, about 50 ms behind, with touch, trackpad and keyboard.


## Focus: time tracking for freelancers

Keep track of the work you do and what to bill for it. Focus puts a timer on the phone beside your PC,
logs every session and turns the hours into a CSV you can invoice from.

- Add clients or projects, each with an hourly rate and a currency.
- Count up, or pick a block with a progress ring. Set your own lengths, breaks, a long break and a daily goal. Pause or stop any time.
- Forgot to start it? Add the time by hand, or correct a session.
- Left the PC while the clock ran? Focus notices and offers to take that time out. A call counts as work.
- Go full screen: black, with the time as big as the phone allows. Pause, End (hold) and Leave are small buttons in the corner. It can turn on the phone's Do Not Disturb
  while you work (Android asks you once to allow it).
- The running timer shows in the top bar on every page, and keeps going if the app is closed.
- See today's time, a 7-day bar chart, and hours and earnings per project.
- Delete a session you didn't mean to log, with Undo.
- Make an invoice from the hours: pick the client and the dates, one line per day, per task or in total, with tax. It becomes a PDF on the phone or the PC.
- Send the whole log to the PC as a CSV (Project, Date, Start, End, Hours, Rate, Amount). It lands in
  `Downloads\String Deck`. Everything else stays on the phone.

## Studio

More > **Studio** makes the phone the remote for recordings on the PC. It needs [ffmpeg](https://ffmpeg.org) there
(`winget install Gyan.FFmpeg`), nothing else.

1. **Camera on** shows both videos as they will look. **Set up** picks the camera, the microphone, a screen or one window,
   which videos to make, the countdown, the background and where you sit in the camera's picture.
2. **Record**, and switch between **Camera**, **Present** and **Screen** while you talk. **Pause** leaves a part out.
3. **Stop**: the PC makes the videos by itself. **Takes** plays them on the PC, sends one to the phone, renames or deletes it.

Everything is in the PC's Videos folder, under String Deck. The camera, the screen and the microphone are kept as separate files
beside the videos (in `parts`), so **Make again** can use another background or place of the face later. Expect roughly 10 to 20 GB an hour.
The camera and the microphone are on only during the preview and a take; the preview ends 20 seconds after the phone leaves the page.
The sound of the PC itself isn't recorded, only the microphone.

## Voice typing

**String Deck voice** is a keyboard for the phone with one big microphone. It works in every app, while the PC is on and in reach.

On the PC, once (it needs [Python](https://www.python.org/downloads/); the second line downloads the speech model, about 480 MB):

```powershell
py -m pip install faster-whisper
py -c "from faster_whisper import WhisperModel; WhisperModel('small')"
```

On the phone, open More > **Voice typing**: allow the microphone, switch the keyboard on in Android's settings, and pick the languages you
speak. The PC only chooses among those. In a text box, change to it with your keyboard's globe or keyboard key.

- **Clean sentences:** "um" and doubled words go, "by Friday, no wait, by Monday" becomes "by Monday", and "First… Second… Third…" becomes a list.
  These are rules, not an AI that rewrites what you said. Say "new line", "new paragraph" or "scratch that" to do so.
- **In English** writes English whatever you speak. **Your words** are spelled your way, and **Shortcuts** turn a few words into a whole text.
- Password boxes refuse the microphone. The sound goes from the phone to your PC and nowhere else, and isn't kept.
- With the model `large-v3-turbo` on the PC (about 1.6 GB, download it the same way) languages other than English come out better, but slower.

**On the PC's screen:** open **Screen**, tap a text box on the PC, then **Speak**. The words are typed at the cursor, in any program. The PC's own
microphone isn't used. A new line is typed as Shift+Enter, so a chat message isn't sent by accident; press the Enter key in the bar to send it, or
switch on **Then press Enter** to send each message by itself. It needs the speech model above on the PC, but not the keyboard.

## Streaming

1. Install [OBS Studio](https://obsproject.com) (28 or newer) on the PC and set up your scenes and account there.
2. Open **Stream** on the phone: a swipe beside Home, or More > Stream only. The first time, tap **Turn it on and open OBS**
   (with OBS closed), or in OBS choose Tools > WebSocket Server Settings > Enable WebSocket server. String Deck reads the port
   and password from OBS's own settings on the PC, so there's nothing to type.
3. On **Graphics**, tap a graphic or an effect. The first tap in a scene adds the graphics to it in OBS, as a transparent source on top.

The graphics are a transparent web page that only this PC can open (`http://127.0.0.1:8767/`), so they also work in any
streaming app with a browser source. **Clips** uses OBS's replay buffer: turn it on in OBS under Settings > Output.
More > **Twitch chat** shows a channel's chat to read. Changing the title, stream markers, Twitch's own clips and YouTube chat
need a sign-in and aren't here yet.

## What's in it

- **Native Android app** (Kotlin, Jetpack Compose). Full screen, sideways or upright, always on, built for OLED.
  Home is a bento grid of tiles: hold one and drag it somewhere else, or drag its corner to make it bigger.
- **Windows app** (WinUI 3, Fluent 2) to set everything up and style the deck: theme, colours, background,
  corners, type, the menu style, your apps, pages and screen behaviour. Arrange the phone's Home by dragging its
  tiles around a live preview, and your phone changes as you drag.
- **Small PC agent** (Python) that reads the sensors and runs the controls.
- Open any app on the PC with one tap, like a Stream Deck. Copy text between phone and PC, send files from the
  phone and back, see the other PCs on your network and wake them. Lock, sleep, change the volume, control what's
  playing, dim the screen or end processes.
- Nothing leaves your network. The phone has to be paired with a 6-digit code before it can do anything,
  and only the app on the PC itself can change settings.

## Quick start

### 1. On the PC (Windows 10 version 2004 or later, 64-bit)

Download `StringDeck-Setup-<version>.exe` from [Download](#download) above and run it. It installs for your user
only (no admin prompt) and brings the agent with its own Python, so nothing else is needed. String Deck then runs
the agent in the background, and its **Overview** shows the pairing code and the PC's address.
When Windows Firewall asks, allow **private networks** so the phone can reach the PC over Wi-Fi.
Remote screen also needs [ffmpeg](https://ffmpeg.org) on the PATH (`winget install Gyan.FFmpeg`).

Without the Windows app, you can run just the agent:

```powershell
git clone https://github.com/namishkashyap/string-deck
cd string-deck\agent
.\start-agent.bat
```

**CPU temperature:** Windows doesn't give CPU temperature to normal programs. Install and run
[LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor) (as administrator, it can
start with Windows) and String Deck picks up the real CPU package temperature, clocks and GPU readings from it.
Without it, the dock shows CPU load instead, plus GPU temperature on NVIDIA cards.

### 2. On the phone

Install the APK from [Download](#download) (or build it, below), open **String Deck**, pick your PC from the
list and choose **Yes** in the question that appears on the PC, or enter the pairing code.

**Over USB instead of Wi-Fi:** switch on USB debugging on the phone, then in the Windows app go to Extras and switch on
*Connect the phone by USB cable*. It uses the adb you have, or offers to download Google's. By hand: `adb reverse tcp:8765 tcp:8765`,
then "Use the USB cable instead" in the app.

**Keep the phone on:** Developer options → *Stay awake* (screen stays on while charging), or
`adb shell settings put global stay_on_while_plugged_in 7`.

## The Windows app

| Page | What you set |
|---|---|
| Overview | Agent status, pairing code (copy or make a new one), addresses, connected phones, live readings, preview |
| Appearance | Theme (Bento, Fluent, Phosphor, Ice, Amber, Midnight, Paper), match the Windows accent, every colour including a second accent, solid, gradient or aurora background, corner roundness, font, fixed-width numbers, text size |
| Layout | A drag-and-drop designer for Home: drag tiles to move them, drag a corner to resize, × to remove, add tiles (big reading, CPU, GPU, memory, disk, network, battery, volume, up time, this PC, a slim strip of every reading, sound and brightness for the PC and the phone, meeting buttons, clock, apps, buttons, now playing), grid size. Also what the big reading shows, number or dial, history graph, the buttons tile, keys in a row, pages, menu style (side bar, slim side bar, floating pill, tabs along the top), menu side, clock, spacing |
| Apps | The phone's app keys as a grid: drag a key to reorder, click it to rename it or change what it opens, × to remove. Search the apps installed on this PC (Store apps too), add shortcut keys (screen record, snip, screenshot, task view, Game Bar, emoji…) or any file, folder or link. Keys you made on the phone show here too, to move, rename or remove |
| Screen and connection | Update speed (up to 4 a second), °C or °F, warm and hot limits, dim timeout, burn-in protection, clipboard to the phone, start the agent with Windows |
| Extras | Send files to the phone (or drop them on the page), Explorer's "Send to", the browser version's address, Home Assistant, Claude Code's questions on the phone, the Twitch channel, add-ons |

Every change is saved and reaches the phone at once. There is no Save button.

## What the phone shows

| Screen | Shows | Controls |
|---|---|---|
| Home | Tiles you arrange yourself (up to 6 × 4): a big reading with a 90-second graph, the other readings, this PC and your first apps; now playing, the assistant, quick keys and a clock can be added | Hold a tile to arrange: drag to move, drag the corner to resize, × to remove, Add tile |
| Page under Home | Swipe up from Home: a big clock and date over a wallpaper you pick (a glow, slow strings you can shuffle and colour, a photo from the phone or the PC's own desktop picture), with what's playing and one line of PC stats | Customise: wallpaper, string pattern, string colours and background, dim, blur, thin or bold clock, what shows. Kept on the phone |
| Assistant | Tap the string orb (top bar or Home) and talk, or type: "mute for an hour", "open VS Code and Chrome", "what's using the CPU?", "how hot is the GPU?", "set volume to 30", "take a screenshot", "play lo-fi", "lock the PC" | Says the answer aloud (turn it off in the overlay); Undo for volume, brightness, mute and restart. Runs offline on the PC: no account, no cloud, no API key |
| Apps | Your apps and keys with their real icons, plus the latest clipboard | Tap to open on the PC; hold and drag to reorder; tap a key while arranging to edit it; add any installed app, or a key you made yourself, from the phone; swipe between pages of keys; keys with a second job do it when held or tapped twice; open folders, drag your own sliders |
| Controls | Now playing: what any app on the PC is playing (Spotify, YouTube in a browser, VLC…) with album art and a live scrubber; volume, brightness | Play, pause, skip, ±10 s, drag to seek, switch between apps; open apps, lock, sleep, restart and shut down (hold to confirm, 10 s to cancel) |
| Focus | A timer and time log for your work: today, the last 7 days, hours and earnings per project | Pick a project and a length, start, pause, stop, break, full screen with Do Not Disturb, delete with Undo, send the log to the PC as a CSV |
| Stream | The picture viewers get with time, bitrate and dropped frames; your OBS scenes as live pictures; the sound sources and what's in the scene | Switch scenes, go live and end (hold), record, clips, OBS's virtual camera, mute, volume, show and hide sources, graphics and effects, edit their text |
| Studio | Both videos live, how loud the microphone is, the length of the take, your takes | Camera on and off, record, stop, pause, discard (hold), switch the view, set up, play, send to the phone, rename, make again, delete (hold) |
| Screen (test build) | A PC monitor, live (about 50 ms behind, ~50 fps on Wi-Fi) | Tap or trackpad mouse, one-finger scroll, pinch to zoom in the PC's app, three fingers to zoom the picture, hold for right-click, hold and move to drag, typing, shortcut keys; needs ffmpeg 7.1+ on the PC. See [docs/SCREEN-TEST.md](docs/SCREEN-TEST.md) |
| Clipboard | What you copied on the PC, newest first | Copy it to the phone, send the phone's clipboard or typed text to the PC (and paste it there), send files and photos |
| More › Mixer, Sounds | Every app that makes sound with its volume; the speakers; your sound files | Volume and mute per app, choose the speakers, play and stop sounds |
| More › History, Notifications, Rules | The last hour or day of the readings; the PC's notifications from the apps you chose; your rules | Set alerts, dismiss, make and try rules |
| More › Files | Files sent from the PC | Save to the phone, open, share |
| More › Smart home, Twitch chat | Home Assistant's lights, switches, blinds and scenes; a channel's chat | Tap to switch; pick the channel |
| More › Processes | Busiest processes | End task (hold to confirm) |
| Phone's media controls | The PC's track in the notification shade and on the lock screen, with art | Play, pause, skip and seek from there or with headphone buttons |
| More › PCs | This PC's model, Windows version, processor, graphics, memory, address, latency; other PCs on the network | Switch PC, pair a new one, Wake-on-LAN |

**Send to PC from any app:** share a file, photo or link to **String Deck** in Android's share sheet. Files land in
`Downloads\String Deck` on the PC; links open in the PC's browser.

**Clipboard and privacy:** the agent keeps the last 20 texts you copied, in memory only, and sends them to your
paired phone and nowhere else. Copies that password managers mark as private are never sent. Turn it off,
or let the phone copy each one straight away, under *Screen and connection*.

**Browser version:** the page comes from your PC over plain `http`, like everything on your home network, so use it only on a
network you trust.

## Add-ons

An add-on is one Python file that gives your keys something new to do. In the Windows app open **Extras > Open folder**, save a file
there, tap **Look again** and switch it on:

```python
NAME = "Studio lights"

def warm():
    ...                      # anything Python can do
    return "Warm light on"   # shows on the phone

ACTIONS = {"Warm light": warm}
```

Then pick **Add-on** as a step in the key editor. An add-on can do anything you can do on your PC, so none runs until you switch it on
there, and a file that changes is off again until you switch it back on.

## Build it yourself

**Android** (JDK 17, Android SDK platform 35):

```powershell
cd android
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

To send an update to phones: raise `versionCode` and `versionName` in `android/app/build.gradle.kts`, then publish a
GitHub release tagged `v<versionName>` with the APK attached. Sign it with the same key as the last release, or Android
won't install it over the old app. Pre-releases are offered only to phones set to Beta, drafts to none. Then change the versions in
[Download](#download).

**Windows app** (.NET 10 SDK; no Visual Studio needed):

```powershell
cd windows\StringDeck
dotnet build -c Debug -p:Platform=x64
.\bin\x64\Debug\net10.0-windows10.0.22621.0\win-x64\StringDeck.exe
```

Run from the repository, it finds `agent\` by itself. `StringDeck.exe --page appearance` opens straight on a page.

**Installer:** `powershell -ExecutionPolicy Bypass -File windows\tools\make-installer.ps1` publishes the app, adds
the agent with the embeddable Python and its packages, and packs `windows\publish\StringDeck-Setup-<version>.exe`
with Inno Setup (both downloaded on the first run; needs Python 3.13 and the .NET SDK).

## Design

Both apps follow Microsoft's Fluent 2 design system: neutral surfaces, the accent only for selection and
switched-on states, 1 px strokes instead of shadows, a 4 px grid and the Fluent type ramp. The tokens and the
rules are in [docs/DESIGN.md](docs/DESIGN.md).

## Protocol

The apps and the agent speak JSON over a WebSocket on port 8765; see the top of
[agent/stringdeck/server.py](agent/stringdeck/server.py). Discovery is a UDP broadcast of `STRINGDECK_DISCOVER` on
port 8766. The dock's look and layout travel as `{"type":"dock","config":{...}}`, defined in
[agent/stringdeck/dockconfig.py](agent/stringdeck/dockconfig.py). Anything that speaks this protocol can be a client
(a tablet, an e-ink display, a web page). The assistant is the `assistant` action (`{"text": "..."}`); its
commands are matched by [agent/stringdeck/assistant.py](agent/stringdeck/assistant.py), so adding one is a few lines of Python.

## Roadmap

- Twitch title, markers and clips, and YouTube chat (they need a sign-in)
- "Play on PC" for links and phone videos, and watching PC videos on the phone
- Linux and macOS agents

## License

MIT. The bundled fonts are under the SIL Open Font License: IBM Plex, DSEG7 (keshikan) and Departure Mono (Helena
Zhang); QR codes are drawn and read with ZXing (Apache
License 2.0). The licences are in [docs/licenses](docs/licenses).
