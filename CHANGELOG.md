# Changelog

What changed in each version of Field of Streams. The app is for Android 8.0 or newer.

## 1.57.0 — 2026-12-28

### Changed
- **The Watch list alerts card uses less space.** **Free titles** and **Price drops** now sit side by side on one row with dark buttons. Only the main **Turn on alerts** button is white.

### Note
- Version 1.57.0 (versionCode 67). APK output is `dist/FieldOfStreams-1.57.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.56.0 — 2026-12-27

### Added
- **The Plex player remembers your audio and subtitle tracks.** When you tap an audio track or a subtitle in **Tracks**, the app saves that choice on the phone for the show (or for the movie). The next episode of the show starts with the same subtitle and the same audio track. For a movie, the choice applies the next time you play it. Subtitles **Off** is saved too. When the next file has no matching track, the player uses the Plex default.
- **Watch next widget: Plex shows.** When your History has a watched episode of a Plex show, the **Field of Streams: Watch next** widget shows the show, the next episode code and title, and **On your Plex**. It uses the episodes saved on the phone the last time you opened that show in the Plex screen.

### Note
- Saved track choices stay on the phone.
- The widget shows a Plex show after you open its episodes in the Plex screen on this phone, so the episode list is saved.
- Version 1.56.0 (versionCode 66). APK output is `dist/FieldOfStreams-1.56.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.55.0 — 2026-12-27

### Changed
- **The Plex chip in the Search filter row now filters a search.** With an empty search field, the chip still opens your Plex library. When you type a movie or show name and tap **Plex**, the app shows only matches from your Plex library. Each movie and episode has a **Play** button that starts the video in the app player. Each TV show has an **Episodes** button that opens the show in the Plex screen. If your Plex server is not connected, the chip still opens the Plex screen. If nothing matches, the app says so and offers **Open Plex library**. When you clear the search field and tap **Plex**, the Search tab goes back to **All** and the Plex library opens.

### Note
- Version 1.55.0 (versionCode 65). APK output is `dist/FieldOfStreams-1.55.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.54.0 — 2026-12-27

### Changed
- **Plex chip in the Search filter row.** The Search filter row now has a **Plex** chip after **Watch list**. Tap it to open your Plex library. The Plex chip in the Watch list still narrows the Watch list to Plex items.

### Note
- Version 1.54.0 (versionCode 64). APK output is `dist/FieldOfStreams-1.54.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.53.0 — 2026-12-26

### Changed
- **Tap a game row on the My Sports widget to open that team's games.** Before, every tap opened **Sports > Team > My teams**. Now a tap on the live, final, or upcoming row opens that team's games. A tap on the header or footer still opens **My teams**.
- **Final scores stay on the My Sports widget for 3 hours.** When a game ends, the row shows the score and `FINAL · NFL · NFL Net` (the league and TV channel) for 3 hours. Final scores show after live games and before upcoming games.
- **Countdown for games that start soon.** A game that starts within 6 hours shows a countdown, for example `in 45 min · 8:15 PM · NFL · ESPN`. The countdown updates every 15 minutes while the game is within 6 hours.

### Note
- Version 1.53.0 (versionCode 63). APK output is `dist/FieldOfStreams-1.53.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.52.0 — 2026-12-26

### Changed
- **My Sports updates live scores more often.** While a live game is shown, the widget checks ESPN again every 90 seconds and shows the new score and game clock. When no game is live, the widget sets one check for one minute after the next game's start time instead of checking all the time. It also still updates every 30 minutes, when you tap **↻**, and when the Sports tab loads **My teams**. If Android does not allow exact alarms for the app, Android can delay the check by a few minutes.
- **TV channel on live games.** The live line now shows the TV channel after the league, for example "LIVE · 5:24 - 3rd · NFL · NFL Net".

### Note
- Version 1.52.0 (versionCode 62). APK output is `dist/FieldOfStreams-1.52.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.51.0 — 2026-12-26

### Fixed
- **Live scores in My Sports.** Live games for NFL, NBA, NHL, MLB, and college teams were missing from the My Sports widget and from Sports > Team > My teams. The app read the team schedule, which has no scores and keeps the game state in a different place. The app now reads live games from the league scoreboard, so live games show first with scores and game status.

### Changed
- **Watch next widget: Watch list view.** When History has no tracked show, the widget now shows up to three titles from your Watch list instead of one title. It uses the same order as your Watch list (newest first, or A to Z / Z to A when that sort is saved), includes Plex items, and shows the type and year for each title. When the Watch list has more than three titles, the bottom line shows the total count and tapping the widget opens the full Watch list.

### Note
- Version 1.51.0 (versionCode 61). APK output is `dist/FieldOfStreams-1.51.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.50.0 — 2026-12-26

### Added
- **Update from GitHub.** The **i** (About) dialog now has **Check for updates**. It reads the latest release from the Field of Streams page on GitHub and shows the version you have. If a newer version is out, the dialog shows the new version number and release notes. Tap **Update** to download the APK from GitHub and open the phone's install screen. Tap **GitHub page** to open the release page in the browser. If you already have the latest version, the app says it is up to date.
- On Android 8.0 and newer, the first update asks you to allow installs from Field of Streams in phone settings. The download starts when you return to the app. Your picks and settings stay when you install the update.

### Note
- Check for updates and the update download need an internet connection. The update APK comes from the GitHub releases page of Field of Streams.
- Version 1.50.0 (versionCode 60). APK output is `dist/FieldOfStreams-1.50.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.49.0 — 2026-12-26

### Added
- **Two home-screen widgets.** The old widget is now **Field of Streams: Watch next**. It shows the show title, episode code and episode title for the next episode from History, plus the air date (for example "Airs tomorrow"). When every episode is watched, it says **All caught up**. With no tracked show it shows a title from your Watch list. Tap it to open Favorites > History (or the Watch list).
- **Field of Streams: My Sports** widget shows live scores and upcoming games for your favorite teams. Live games show first with scores and game status. Upcoming games show the time, league, and TV channel. It shows up to three games when the widget has room. Tap a game to open Sports > Team > My teams. A **↻** refresh button checks ESPN again. The widget checks every 30 minutes, when the Sports tab loads My teams, and when favorite teams change.
- The Watch next widget now also updates when the Watch list changes and when you mark an item watched or unwatched on Plex.

### Changed
- The old widget's Watch list count and next game line are gone. Watch next shows a Watch list title when History has no tracked show. The next game is now in the My Sports widget.

### Note
- My Sports uses the ESPN games from the Sports tab. Live scores and upcoming games need an internet connection. Saved games show when the phone is offline.
- Version 1.49.0 (versionCode 58). APK output is `dist/FieldOfStreams-1.49.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.48.0 — 2026-12-26

### Added
- **Track TV show episodes.** TV show title screens now have a **Your Episodes** card with the next episode to watch, the last episode you marked, and the air date, plus a **Mark S01E01 as watched** button. Episode titles and air dates come from TVmaze. Marked episodes go in History. The **History** view on Favorites now has a **Next up** section for shows in your history, with a **Mark SxxEyy as watched** button on each card. Tap the card to open the show page. When every episode is watched, the card says **All caught up**.
- **New episode alerts for favorite shows.** On Favorites, in **Movies & shows**, a **New episode alerts** card turns on phone alerts for favorite TV shows. The app checks favorite shows with TVmaze and sends one alert per episode that airs today or in the next two days, for example "Animal Control: S05E12 airs tomorrow". The alert opens Favorites. Alerts check when you turn them on, when the Favorites tab opens (at most once an hour), and every 12 hours in the background. The card shows a **Last checked** line when alerts are on. Alerts are off by default. **Back up my picks** now includes this setting.
- **Home-screen widget.** The Field of Streams widget shows the next episode to watch from your History, the count of titles on your Watch list, and the next favorite team game when a team game alert check has saved one. The game line hides after the game starts. Tap it to open the app. Widgets draw again when the app opens, when a team game alert check runs, and every 30 minutes.
- **More like this on title screens.** Title screens now show a **More like this** row of similar movies and shows from JustWatch. Tap a card to open it.
- **Share into Field of Streams.** Share a link or a name from another app and pick Field of Streams to open Search with that title. JustWatch title links can also open with Field of Streams from a browser, and the app searches for the title in the link. Shared text and video files already opened in the app; the JustWatch link opening and the README notes are new.

### Note
- TV show episode lists and air dates come from TVmaze (tvmaze.com), a free public service. If TVmaze does not list a show, episode tracking and episode alerts do not show for it. Episode alerts need an internet connection. TVmaze data can change.
- Version 1.48.0 (versionCode 57). APK output is `dist/FieldOfStreams-1.48.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.47.0 — 2026-12-26

### Added
- **Watched history on the Favorites tab.** A new **History** view lists the movies and episodes you marked as watched, newest first, with the date and time you watched them, for example "Watched Today, 7:30 PM". Tap a title to open it again, or **Remove** to take it off the list. History keeps the last 100 titles on the phone.
- **Mark movies as watched on title screens.** Movie title screens now have a **Mark as watched** button. Tap it to add the movie to your History; the button then says **✓ Watched**. Tap it again to remove the movie from History.
- **Plex movies and episodes go in History too.** The **Mark as watched** and **Mark as unwatched** buttons on Plex movie and episode screens now also add the item to History or remove it. A Plex movie or episode that finishes in the player is added to History.
- **Back up my picks** now includes your watched history.

### Note
- History stays on the phone. It is kept when you remove a title from your Watch list or favorites.
- Version 1.47.0 (versionCode 56). APK output is `dist/FieldOfStreams-1.47.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.46.0 — 2026-12-26

### Added
- **Team game alerts on the Sports tab.** On the Sports tab, in **Team** > **My teams**, a **Team game alerts** card sends a phone alert when a favorite team has a game in the next 24 hours. For example: title "Celtics at Lakers", with "Today, 7:30 PM · NBA · TNT". Each game alerts once. The alert opens Field of Streams on the Sports tab, and its **Open** button opens the first service app or website for the game. The app checks when you turn alerts on, when you add a favorite team, when you open the Sports tab (at most once an hour), and every 12 hours in the background. Alerts stay on the phone and are set again after a phone restart or an app update.
- A **Game alerts: On/Off** button on the **Team game alerts** card turns these alerts on or off. Team game alerts are off by default. The card shows a **Last checked** line when alerts are on, for example "Last checked: Today, 3:42 PM".
- **Back up my picks** now includes the team game alert setting.

### Note
- Team game alerts need an internet connection. They come from the ESPN schedules that the Sports tab uses. A game that ESPN does not list cannot alert.
- Version 1.46.0 (versionCode 55). APK output is `dist/FieldOfStreams-1.46.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.45.0 — 2026-12-25

### Added
- **Price drop alerts on the Watch list.** Watch list alerts now tell you when a rent or buy price goes down for a title on your list, on any service. The alert says the title, the service, the new price, and the old price, for example "Dune (2021): rent on Apple TV is now 2.99 (was 5.99)." Prices show as JustWatch sends them, the same as on title screens. Its **Open** button opens the first service app or website. The app remembers the last rent and buy price for each service on the phone. The first price it sees is the starting point and does not alert, so you only hear about a real drop. The saved prices start again when alerts are turned back on or the region changes.
- A **Price drops: On/Off** button on the **Watch list alerts** card turns these alerts on or off. Price drop alerts are on by default and work with no marked services. **Back up my picks** now includes the price drop setting.
- A **Last checked** line on the **Watch list alerts** card shows when the last check finished, for example "Last checked: Today, 3:42 PM". It says "Last checked: Not yet." before the first check. A failed check does not update the time.

### Changed
- The **Watch list alerts** card text now names all three alert types: your marked services, free titles, and rent or buy price drops. The alerts card shows **Open Services** only when no alert type can show.
- README fixes for 1.44.0: the Plex section now says to open your Plex library from the Services tab (**Plex** tile, then **Plex library**), not from a Plex chip in Search. The Services tab Plex note and the Plex search note in Search now match this too.

### Note
- Price drop alerts need an internet connection. They come from the rent and buy prices that JustWatch sends. A price that JustWatch does not send cannot be checked.
- Version 1.45.0 (versionCode 54). APK output is `dist/FieldOfStreams-1.45.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.44.0 — 2026-12-25

### Added
- **Home-screen shortcuts.** Long-press the Field of Streams icon on the home screen to see **Watch list** and **Sports**. Tap one to open that screen.
- **Share a title.** Title screens have a **Share** button in the top bar. It opens the Android share sheet with the title name, year, and its JustWatch page link.
- **Open a title inside the service app.** When the service app is on your phone, the offer button on a title screen says **Open in app**. It sends the title link to the app, so the title opens inside the app. When the app does not take the link, the app's start screen opens. Watch list service buttons and the **Where to watch** buttons on Plex screens also open inside the installed service app. When the app is not installed, the buttons open the link as before.

### Changed
- The title screen top bar now has **Back** on the left and **Share** on the right.
- The Search filter row no longer has a **Plex** chip. The Plex library is a full screen, not a search filter. Open it from the Services tab: tap the **Plex** tile, then **Plex library**.
- The Watch list screen is simpler. The extra intro paragraph and the list heading are gone, and the **Watch list alerts** card sits below your titles instead of above them. The selected Search filter chip scrolls into view.

### Note
- Version 1.44.0 (versionCode 53). APK output is `dist/FieldOfStreams-1.44.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.43.0 — 2026-12-25

### Added
- **Watch list alerts for free titles.** When Watch list alerts are on, the app also sends a phone alert when a title on your Watch list becomes free on any service, even a service you did not mark. The alert names the free services, for example "Dune is free on Tubi, Pluto TV". When the free alert is the only one, the alert says **Free on** and the **Open** button opens the free service app or website. A new **Free titles: On/Off** button on the Watch list alerts card turns these alerts on or off. Free title alerts are on by default.
- Free title alerts work with no marked services. The Watch list alerts card still turns alerts on and off, and its text now says what alerts cover: your marked services and free titles.

### Changed
- An alert now names only the services that are new for a title. When a title gains a service, the alert shows that service. An alert that already showed does not show again when you change the free title setting or your marked services. A title that leaves the Watch list, or has no offers left, can alert again later.
- **Back up my picks** now includes the free title alert setting.

### Note
- Version 1.43.0 (versionCode 52). APK output is `dist/FieldOfStreams-1.43.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.42.0 — 2026-12-25

### Added
- **Next episode plays by itself.** When a Plex episode ends and another episode follows, the player shows "Playing next episode in 5 seconds…" and counts down. A **Cancel** button stops the countdown, and **Next episode** still starts it by hand. The countdown stops when you leave the player or enter the small video window.
- **Seasons for Plex shows.** A show with more than one season gets season chips (**All**, **Season 1**, and so on) on its episodes screen. **Next episode** still continues into the next season.
- **Recently added** sort on Plex libraries. The library screen has **A to Z** and **Recently added** chips. The choice stays on the phone. Offline saved items keep the sort they were saved with.
- **Plex server watched state.** Movies and episodes that are watched on your Plex server show a **Watched** label. The movie and episode screens get **Mark as watched** and **Mark as unwatched**. While a video plays, the player sends your position to the Plex server, and marks the video watched when it ends. **Continue watching** also shows movies and episodes in progress on the server (for example from Plex on a TV) and resumes them at that position.
- **Now playing at your theaters.** On Favorites > **Theaters**, a **Now playing at your theaters** section lists the movies with showtimes that JustWatch lists for each favorite theater. Tap a movie for details. A theater with no listings shows a note, and a theater with its own showtimes link gets an **Open showtimes** button.
- **Saved data for Search when offline.** Search keeps the last popular rows, the **In theaters** list, and recent search results on the phone. When JustWatch is unreachable, they show with an **Offline · Saved data from your last visit** note.
- **Saved data for Sports when offline.** Sports keeps the last scoreboard, **My teams** games, and team schedules on the phone. When ESPN is unreachable, they show with an **Offline · Saved scores from your last check** note. The **My services** filter works on the saved games.
- **Android backup** now saves your picks (the same list as **Back up my picks**). Plex sign-in, Plex playback positions, and saved Plex library data stay on the phone.

### Changed
- Plex sign-in data moved to its own settings file so Android backup copies your picks and leaves Plex sign-in out. Existing sign-in on the phone moves over on its own.
- At very large text (200%), short labels shrink or move to their own row instead of ending in an ellipsis: bottom tab labels, buttons and chips (League and Team, Remind me, calendar, watch buttons), Sports team names, section headings, hints, badges, service tile names, and list and poster titles. Sports game cards put the watch buttons under the game at large text.

### Note
- Version 1.42.0 (versionCode 51). APK output is `dist/FieldOfStreams-1.42.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.41.0 — 2026-12-25

### Added
- **For you uses your marked services.** Each suggestion shows **Free** or **On my services** under the title, the same labels as the Watch list. A new **Watchable now** chip hides suggestions you cannot watch now.
- **Not interested** on each suggestion hides it for good. **Show hidden titles** at the bottom of the tab brings hidden titles back.
- For you also suggests titles from your **Watch list**, not only from your favorites. A card says why it is there, for example "Because Dune is on your Watch list". Suggestions skip titles that are already favorites, on your Watch list, or hidden.
- **Back up and restore your picks.** The info (**i**) button now opens a dialog with **Region**, **Back up my picks**, and **Restore my picks**. Back up saves your teams, favorites and theaters, Watch list, marked services, region, list sorts, and reminders to one JSON file. Restore replaces them on this phone from that file. Plex sign-in, Plex progress, and alert history stay on the phone.
- **First-run setup.** On the first start, the app asks you to pick your region and offers to mark the service apps on your phone. You can change both later.
- **Use installed apps** on the Services tab marks every service whose app is on the phone in one tap.
- **My services** chip on the Sports tab. It shows only games with a watch button for a service you marked. With no marked services, the chip does not show.

### Note
- For you hides a title after you add it to your Watch list on the next reload, because Watch list titles are now suggestions sources and are not suggested again.
- The About and first-run dialogs scroll when the phone uses large text.
- Version 1.41.0 (versionCode 50). APK output is `dist/FieldOfStreams-1.41.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.40.0 — 2026-12-25

### Added
- **Watch now labels on the Watch list.** A card gets a small **On my services** label when the title is on a subscription service you marked on the Services tab, or a **Free** label when a service offers it free. Rent, buy, and in-theater offers do not get a label. Plex items keep **On your Plex**.
- **Watch now first** sort chip on the Watch list. It puts the labeled titles first, with the newest first in each group. The sort stays on the phone.
- The labels follow your marked services. Change them on the Services tab, then return to the Watch list.
- **For you tab.** The bottom bar now has a fifth tab, **For you**. It shows **Suggested for you**: titles that JustWatch marks as similar to your favorite movies and shows, with the reason (for example "Because you like Dune") and where to watch each one. Tap a suggestion for details, or **Add to Watch list** to save it. **Refresh** reloads the suggestions. **Suggested for you** is no longer in Favorites > Movies & shows.

### Note
- Labels need the loaded offers, so a card shows its label after the where-to-watch check finishes.
- Suggestions need an internet connection. The region (**i** > Region) sets the country for them.
- Version 1.40.0 (versionCode 49). APK output is `dist/FieldOfStreams-1.40.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.39.0 — 2026-12-25

### Added
- **Watch list alerts.** The Watch list has a new **Watch list alerts** card with a **Turn on alerts** button. When alerts are on, the phone shows a notification if a title on your Watch list is on one of the services you marked on the Services tab. The notification names the title and the services, and its **Open** button starts the service app (or the service website when the app is not installed). Tap the notification to open your Watch list.
- The app checks the Watch list when the list opens and every 12 hours in the background. It tells you again only when the services for a title change, for example when a title is new on one of your services.
- Alerts use only your marked services. With no services marked, the card shows an **Open Services** button. Allow notifications when Android asks.
- The **Watch list alerts** card says when alerts are on and which services it uses. Tap **Turn off alerts** to stop the 12-hour check and remove any Watch list alert that is still in the notification shade.

### Note
- Version 1.39.0 (versionCode 48). APK output is `dist/FieldOfStreams-1.39.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.38.0 — 2026-12-25

### Changed
- **Watch list cards**: the **Remove** button now sits at the right end of the card title row, not under the service buttons. The card no longer has empty space on the right, and the watch buttons use the full width below the title.
- **Service buttons on the Watch list** all use the same gray style. Before, the first service button was white and the rest were gray. **Open** on Plex items stays white because it is the main action. **Remove** is now a plain text button.
- Ticket buttons on the Watch list show the seller name, for example **Fandango**, in place of **Tickets** on two buttons.
- The **Remove** button on favorite movie and show cards now sits at the right edge of the card, in the same text style.
- Dark buttons and chips are a lighter gray. Before, they were close to the card color and hard to tell apart from the card.
- Small muted text is a little lighter.

### Note
- Version 1.38.0 (versionCode 47). APK output is `dist/FieldOfStreams-1.38.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.37.0 — 2026-12-25

### Changed
- **New look.** The app now uses a near-black background, flat cards with no outlines, and flat white buttons with normal-case text. Before, cards and buttons had borders, gradients, and amber uppercase labels.
- Section headings are bold white text in normal case, for example **Popular Movies · The United States** and **Recent Searches**. The small amber labels above sections are gone.
- Filter chips are flat pills. The selected chip is white with dark text. The other chips are dark gray.
- The bottom bar has a thin top line, and the selected tab is white with no box around it.
- The search box is a dark pill. Recent searches show in pill chips with normal-case text.
- Title detail, Plex item, and team picker screens no longer show small uppercase labels (**TITLE DETAILS**, **PLEX ITEM**, **ADD TEAMS**) in the top bar.
- Dialogs use the same dark rounded style as the rest of the app.
- Services tab: tiles in your plan have a lighter background in place of an amber edge.
- The title detail page has a larger title, and the header image fades into the new background color.

### Note
- Version 1.37.0 (versionCode 46). APK output is `dist/FieldOfStreams-1.37.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- No features changed in this version.

## 1.36.0 — 2026-12-24

### Added
- **Live score auto-refresh on the Sports tab**. While a list on screen has a live game, the app reloads the scores from ESPN every 30 seconds. This covers **All sports**, a league, **My teams**, and a team schedule. The list stays where you scrolled, with no loading card.
- A note above the list says **Live scores refresh every 30 seconds.** The note and the timer show only when a live game is on screen.
- The timer stops when you leave the Sports tab, open Plex, or put the app in the background. It starts again when you return.
- **Refresh** still reloads at once. When an automatic refresh fails, the scores on screen stay and the app tries again 30 seconds later.

### Note
- Automatic refresh needs an internet connection. Scores come from ESPN and can lag a few seconds behind the game.
- Version 1.36.0 (versionCode 45). APK output is `dist/FieldOfStreams-1.36.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.35.0 — 2026-12-24

### Added
- **Audio and subtitle tracks in the Plex player**. A new **Tracks** button in the player's top bar opens an **Audio and subtitles** panel. It lists the audio tracks in the Plex file and the subtitle tracks Plex lists for it. Tap a track to use it.
- **Audio**: tap an audio track to switch the player to it. The player picks the audio track Plex marks as selected. When the phone cannot switch tracks, the app keeps the old track and says so.
- **Subtitles**: the app downloads text subtitles (SRT and WebVTT) from your Plex server and draws them at the bottom of the video. Pick **Off** to hide them. The subtitle Plex marks as selected turns on by itself when it is a text subtitle.
- The choice applies while the player stays open. Each next episode loads its own tracks.

### Note
- Tracks come from your Plex server, so the Plex server must be reachable. The **Tracks** button shows for Plex videos only.
- Image subtitles such as PGS cannot be drawn as text. They are listed with **image, not supported** and do not turn on.
- Version 1.35.0 (versionCode 44). APK output is `dist/FieldOfStreams-1.35.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.34.1 — 2026-12-24

### Fixed
- **Team records on Sports game cards** now stay on one line. Before, longer records such as **19-17-1** wrapped to two lines. The record column now sizes to the text, and team names make room for it.

### Note
- Version 1.34.1 (versionCode 43). APK output is `dist/FieldOfStreams-1.34.1.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.34.0 — 2026-12-24

### Added
- **Watch list filter chips**: **All**, **Movies**, **TV shows**, **Episodes**, and **Plex**. The heading shows how many titles show, for example **YOUR WATCH LIST · 4 OF 7**. A filter with no matches says so and has a **Show all titles** button.
- **Watch list sort chips**: **Recently added** (newest first, the default), **A to Z**, and **Z to A**. Sort and filter stay on the phone.
- **Where to watch on Plex items in the Watch list**. Plex movies, shows, and episodes on the list now show the streaming services from JustWatch for your region, with up to two service buttons that open the official app or website. An episode uses its show title for the lookup. **Open** still opens the item in Plex.

### Note
- Offers on the Watch list, including Plex items, need an internet connection. The region (**i** > Region) sets the country for these offers. **Refresh** in the Search top bar checks them again.
- Version 1.34.0 (versionCode 42). APK output is `dist/FieldOfStreams-1.34.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.33.0 — 2026-12-24

### Added
- **Discovery rows on the empty Search screen**. Before you type, the Search screen now shows **Popular movies** and **Popular TV shows** for your region, from JustWatch. Each row scrolls sideways and holds up to 12 posters. Tap a poster for details and where to watch it.
- **Refresh** on the Search tab reloads these rows. They also reload when the region changes.
- When the lookup fails, the screen shows **Couldn't load popular titles** with a **Try again** button. Text search still works.

### Note
- Discovery rows need an internet connection. The **How it works** card and the **Try a search** chips stay below the rows.
- Version 1.33.0 (versionCode 41). APK output is `dist/FieldOfStreams-1.33.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.32.0 — 2026-12-24

### Added
- **Where to watch on Plex items**. A Plex movie or episode screen now has a **Where to watch** section. It lists the streaming services from JustWatch for your region, with the offer type (Free, Subscription, Rent, Buy, or In theaters), the price when there is one, and an **Open** button that starts the official app or website.
- A Plex show screen shows up to two streaming buttons under **Where to watch**, plus a **+N** note for the other services.
- **More options on JustWatch** opens the JustWatch page for the title when JustWatch lists one.
- The availability region (**i** > Region) sets the country for these offers. Offers are looked up again when the region changes.

### Note
- Offers come from JustWatch and need an internet connection. Your Plex library stays on your Plex server. When JustWatch has no match, the section says so. When the lookup fails, it shows **Try again**.
- Version 1.32.0 (versionCode 40). APK output is `dist/FieldOfStreams-1.32.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.31.0 — 2026-12-24

### Added
- **Offline Plex cache**. The Plex screen saves the library list, the first page of each library, and the episodes of the last shows you opened on the phone.
- When the Plex server cannot be reached, the Plex screen shows the saved library list with an **Offline · Saved items** note and a banner. It shows the saved items or saved episodes instead of an error card.
- Posters are now saved in a disk cache on the phone, so saved Plex items show their posters when the server is offline. The cache keeps up to 400 images.

### Note
- Saved Plex data is removed from the phone when you sign out of Plex. Library saved lists hold up to 120 items per library and up to 12 libraries. Episode lists hold up to 400 episodes for each of the 8 most recent shows.
- Playing a video still needs the Plex server. Offline browsing shows saved lists only.
- Version 1.31.0 (versionCode 39). APK output is `dist/FieldOfStreams-1.31.0.apk`, with a copy at `dist/FieldOfStreams.apk`.

## 1.30.0 — 2026-12-23

### Added
- **Continue watching** at the top of the Plex screen. It lists the movies and episodes on the connected server that have a saved playback position, newest first, with the saved time, a percent, and a progress bar.
- Tap **Resume** on a card to start that video at the saved point. The player does not ask **Resume from ...?** again.
- An episode started with **Resume** keeps the episodes after it, so **Next episode** still appears when it ends. The queue is saved with the card, and its play links are rebuilt for the current server address.
- **Resume** moves an item to the front of the row. The row holds up to 10 items and hides an item when its progress is cleared (finished, started over, or near the start or end).

### Note
- Version 1.30.0 (versionCode 38). APK output is `dist/FieldOfStreams-1.30.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.30.0, including the download and build output links that still named 1.29.0.

## 1.29.0 — 2026-12-23

### Changed
- **Services**: the service list is now a grid of small tiles at the top of the Services tab, 4 to a row. Each tile has the service icon and name, and shows **Installed**, **In plan**, or **Not installed**. Tiles in your plan have an amber edge.
- Tap a tile to open a card with the service description and the **Open app** (or **Install**), **Website**, and **Add to my plan** (or **✓ In my plan**) buttons.
- The sign-in note and the **Plex** setup moved below the service grid.

### Note
- Version 1.29.0 (versionCode 37). APK output is `dist/FieldOfStreams-1.29.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.29.0.

## 1.28.0 — 2026-12-23

### Changed
- **Four tabs**: the bottom bar now has **Search**, **Sports**, **Favorites**, and **Services**. The Plex tab is gone.
- **Plex setup** (sign in with Plex, choose a server, server URL and token, change server, sign out) is now on the **Services** tab, in a **Plex** section above the service list. With a server connected, the card has an **Open Plex** button.
- **Plex in Search**: the Search filter row has a **Plex** chip that opens your Plex library screen (poster grid, library chips, Plex search). That screen has a **Back** button. Plex search matches still show under **On your Plex** in normal results.
- **Watch list is in Search**: the **Watch list** chip in Search shows your Watch list. It holds streaming titles and Plex items. Streaming titles have buttons for the services where you can watch them; a button opens that service app or site. Plex items have **On your Plex** and an **Open** button. Every row has **Remove**, and the Watch list has its own search field to add titles.
- **Favorites** no longer holds the Watch list. Its chip is **Movies & shows** again, and it lists the movies and shows you mark as favorites.
- Title detail screens now have two buttons: **Add to Watch list** and **Add to favorites**.

### Added
- **Suggested for you** in Favorites > Movies & shows. It lists titles that JustWatch marks as similar to your favorite movies and shows, with a "Because you like ..." line, where to watch each one, and an **Add to Watch list** button. Suggestions come from JustWatch similar titles.

### Note
- Existing saved titles stay on the Watch list, which is now in Search. Favorites start empty.
- Version 1.28.0 (versionCode 36). APK output is `dist/FieldOfStreams-1.28.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.28.0.

## 1.27.0 — 2026-12-23

### Added
- **Watch list**: the **Movies & shows** chip in Favorites is now **Watch list**. It holds the movies and shows you want to watch.
- **Plex items** can now go on the Watch list. Open a movie, show, or episode in the Plex tab and tap **Add to Watch list**. The button then changes to **★ In Watch list**. Tap it again to remove the item.
- Plex items on the Watch list show an **On your Plex** line. Tap one to open it in the Plex tab.
- Every row on the Watch list has a **Remove** button.

### Changed
- The **Add to favorites** button on a title detail screen (Search, Sports, and Favorites results) is now **Add to Watch list**. It shows **★ In Watch list** when the title is on the list.
- The Watch list no longer asks JustWatch where a Plex item can be watched.

### Note
- Version 1.27.0 (versionCode 35). APK output is `dist/FieldOfStreams-1.27.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.27.0.

## 1.26.0 — 2026-12-23

### Changed
- **Top bar on every tab**: each tab now has the same top bar. The title is the tab name (Search, Sports, Favorites, Plex, Services) at 25 sp. On the right are **Refresh** and the **i** (About) button, at the same size on every tab.
- **Region** moved into the **About** dialog. Tap **i** on any tab, then **Region (US)** (or your region), to change the availability region.
- **Search**: the large "Find it. Then watch it." heading is gone. Search now starts with the same short intro line as the other tabs.
- **Buttons** now use two sizes only: 38 dp for normal buttons, and 34 dp for small buttons inside a list row. Text fields and their search buttons are 48 dp tall on every screen.
- **Chips** (Search filters, Favorites tabs, Services sort, Sports League and Team, Plex libraries, recent searches) are all 38 dp tall with the same 8 dp gap.
- **Section labels** (for example "HOW IT WORKS", "RECENT SEARCHES", "ON YOUR PLEX", and Sports headings) all use one style: amber, 11 sp, letter spacing 0.12.
- **Favorites > Add teams** now opens as a full-screen view with the same top bar as the title details and Plex item screens: **Back** on the left and a small label on the right.
- **Empty and error cards** now use one text size: 16 sp for the title and 13 sp for the body.

### Note
- Version 1.26.0 (versionCode 34). APK output is `dist/FieldOfStreams-1.26.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.26.0.

## 1.25.0 — 2026-12-23

### Changed
- **Services** sort: **Installed first** and **My plan first** can no longer both be on. Turning one on turns the other off. If both were on from 1.23.0, the app keeps **Installed first** and turns off **My plan first**.

### Note
- Version 1.25.0 (versionCode 32). APK output is `dist/FieldOfStreams-1.25.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.25.0.

## 1.24.0 — 2026-12-23

### Changed
- The app now uses one set of corner shapes: **16** for cards, list rows, and menus, **12** for buttons, chips, search boxes, and small tiles, and **8** for small tags. Before, buttons had square corners while cards had round corners.
- **Search boxes and text fields** have a darker, recessed fill and a thin outline, so they no longer look like the result cards below them. This applies to the Search tab, the Favorites team picker, the Favorites theater form, and the Plex server form.
- The **Sports** League and Team menu panel uses the same card shape as other cards.

### Note
- Version 1.24.0 (versionCode 31). APK output is `dist/FieldOfStreams-1.24.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.24.0.

## 1.23.0 — 2026-12-23

### Changed
- **Services** sort: the **Default** chip is gone. Pick **A to Z** or **Z to A**, then switch **Installed first** and **My plan first** on or off as modifiers. With both on, services that are installed and in your plan show first, then the other installed or plan services, then the rest. Each group stays in letter order, A to Z or Z to A. Your sort choice from 1.22.0 carries over.
- **Favorites > Teams**: the **My teams** and **Add teams** buttons above the list are gone. The **Add teams** button in the list still opens the team picker.
- **Sports**: the **All sports** and **My teams** buttons above the list are gone. **My teams** is now at the top of the **Team** menu. The **League** menu shows **All leagues**.

### Note
- Version 1.23.0 (versionCode 30). APK output is `dist/FieldOfStreams-1.23.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.23.0.

## 1.22.0 — 2026-12-23

### Added
- A **website fallback** for service buttons. When a service app is not installed on the phone, or it is not offered in your region (for example Sky Sports outside the UK and Ireland), the app asks: **Open website**, **Google Play**, or **Cancel**. The website opens in the browser so you can sign in there.
- Android can now see the **beIN Sports** and **Sky Sports** apps when they are installed, so their buttons open the apps directly.
- Sort chips on the **Services** tab: **Default**, **A to Z**, **Installed first**, and **My plan first**. The sort stays on the phone.

### Changed
- The Plex server card now has two matching buttons, **Change server** and **Sign out**, in one row under the server name and status. Before, the two buttons used different styles and looked odd.
- README lists 23 services and the new sort options.

### Note
- Sky Sports is only offered in the United Kingdom and Ireland. The website can also ask for a Sky subscription and may be limited to that region.
- Version 1.22.0 (versionCode 29). APK output is `dist/FieldOfStreams-1.22.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.22.0.

## 1.21.0 — 2026-12-23

### Added
- **Remind me** on an upcoming game card sets a phone notification before the game starts. Pick 5 minutes, 15 minutes, 30 minutes, or 1 hour before. Tap **Reminder on** to change or remove it.
- The reminder notification opens Field of Streams on the Sports tab when you tap it. Its **Open** button starts the service app directly (for example **Open ESPN**), or the service website when the app is not installed. Reminders stay on the phone and are set again after a reboot.
- When the phone does not allow exact alarms, the app asks once to open the **Alarms & reminders** setting. After you allow it, reminders arrive at the chosen time.
- **Calendar** on an upcoming game card adds the game to the phone's calendar app. When no calendar app is found, it opens Google Calendar in the browser with the details filled in.
- The calendar note shows the game time, the league, the TV channels, and a link to the service. On the phone, that link opens the service app when the app is installed and supports app links, or the service website when it does not.

### Note
- With **Alarms & reminders** off, Android may delay a reminder by up to an hour when the phone is in deep sleep.
- Android 13 and newer asks for notification permission the first time you set a reminder. Reminders do not show when notifications are off.
- Field of Streams does not set an alert inside the calendar event. Set a calendar alert in the calendar app if you want one.
- Version 1.21.0 (versionCode 28). APK output is `dist/FieldOfStreams-1.21.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.21.0.

## 1.20.0 — 2026-12-22

### Added
- The **Theaters** list in Favorites now includes **Big Rapids Theater**. It opens the theater's own showtimes page at bigrapidsmovies.com/movies.
- **Add your own theater** in Favorites for a small local theater that is not in the list. Enter a name and a showtimes link.
- A **Your theaters** card on movie detail screens lists favorite theaters that have a showtimes link, each with a **Showtimes** button.

### Note
- Local theaters such as Big Rapids Theater are not in JustWatch, so they do not sort the JustWatch theater offers. Their own showtimes page opens instead.
- Version 1.20.0 (versionCode 27). APK output is `dist/FieldOfStreams-1.20.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.20.0.

## 1.19.0 — 2026-12-22

### Added
- A new **Theaters** chip in Favorites lets you pick favorite theater chains and ticket sites (for example AMC Theatres, Cinemark, Regal Cinemas, and Atom Tickets).
- On a movie detail screen, favorite theaters show first in the **In theaters** section with a **Favorite theater** label.

### Note
- The theater list matches the cinemas that JustWatch lists. Favorite theaters stay on the phone.
- Version 1.19.0 (versionCode 26). APK output is `dist/FieldOfStreams-1.19.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.19.0.

## 1.18.0 — 2026-12-22

### Added
- A movie detail screen now has a **Find showtimes** button when JustWatch lists no theater for the movie. The button opens the Fandango search page for the title, and an **Atom Tickets** button opens the Atom Tickets search page.
- The showtime card shows a credit for Fandango and Atom Tickets, and the About dialog lists them too.

### Note
- Fandango and Atom Tickets list theaters in the United States.
- Version 1.18.0 (versionCode 25). APK output is `dist/FieldOfStreams-1.18.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.18.0.

## 1.17.0 — 2026-12-22

### Added
- Movies in theaters now show in Search with an **In theaters** badge. Open a title to see theater chains and ticket sellers (for example Fandango, AMC Theatres, and Atom Tickets), with a **Tickets** button that opens the official site.
- The new **In theaters** chip shows movies with showtimes in your region. With words in the search box, it searches only movies in theaters.
- **In theaters** offers still show when you filter results by your streaming services.
- The Favorites tab shows an **In theaters** badge for favorite movies with showtimes.

### Fixed
- A search can now find older films such as Jumanji (1995) and Jumanji: Welcome to the Jungle (2017) again. JustWatch returns them, but the app could show "No results" when JustWatch sent an empty list on a brief error. The app now tries the search one more time when it gets an empty list.

### Note
- Cinema listings come from JustWatch. Ticket links open the theater chain or ticket seller site; Field of Streams does not sell tickets.
- Version 1.17.0 (versionCode 24). APK output is `dist/FieldOfStreams-1.17.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.17.0.

## 1.16.0 — 2026-12-22

### Added
- Sports cards now show the US network for soccer games that ESPN leaves blank. When ESPN sends no channel, the app reads the public daily TV schedule from LiveSoccerTV. For example, Premier League games on Dec 26 now show **USA Network · Telemundo · Universo** or **Peacock**, and Primeira Liga games show **beIN Sports**.
- The same fallback fills **My teams** and team schedules for soccer.

### Note
- A game can still show no network when LiveSoccerTV has no US listing for it, for example EFL games that only air in other countries.
- TV listings from LiveSoccerTV are credited on the Sports tab, the Favorites tab, and the About dialog.
- Version 1.16.0 (versionCode 23). APK output is `dist/FieldOfStreams-1.16.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.16.0.

## 1.15.0 — 2026-12-22

### Added
- beIN Sports and Sky Sports are in the service list and can open from Sports games when ESPN lists them.
- NBC's Spanish channels (Universo and Telemundo, shown as "Tele" by ESPN) open Peacock.

### Note
- ESPN's free scoreboard leaves the network blank for many soccer games, mostly outside the top US leagues. The app can only show networks that ESPN sends.
- Version 1.15.0 (versionCode 22). APK output is `dist/FieldOfStreams-1.15.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.15.0.

## 1.14.0 — 2026-12-22

### Changed
- My teams game cards now use the same two team rows as All sports. Each team has its logo and name, with the score for a live or finished game, or the team record for a game that has not started.
- The matchup no longer shows as one line of text on My teams cards.
- Version 1.14.0 (versionCode 21). APK output is `dist/FieldOfStreams-1.14.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.14.0.

## 1.13.0 — 2026-12-22

### Changed
- Sports game cards now use the same compact row shape as the Plex video cards: text on the left, a small **Open** button at the right. Games with scores and scheduled games both use it.
- A game card now shows one meta line with the state or time, the TV channels, and the game detail (for example **Final · ESPN · ABC**). The league name is no longer repeated on each card, because it is the heading above the list.
- My teams cards show the matchup, one meta line (time, league, TV), and the **Open** button. The **Following:** line and the **Watch on:** line are gone, because the matchup and the button already show that data. Empty placeholder lines are gone too.
- Service tags in search results are shorter and fit the card. For example, **Fandango at Home** now shows in full instead of a cut-off label.
- The **Where to watch** list merges a service with its channel add-on. For example, **Apple TV** and **Apple TV Amazon Channel** now make one entry, shown as **Apple TV**. A channel add-on alone shows as **Apple TV (Amazon)**.
- The **Where to watch** rows no longer repeat the section name. A **Subscription** row does not say "Included with subscription".
- Version 1.13.0 (versionCode 20). APK output is `dist/FieldOfStreams-1.13.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.13.0.

## 1.12.0 — 2026-12-22

### Changed
- Sports game cards now show the **Open** watch button on the top row, at the right. The button sits on the same row as the game time or state (for example **LIVE**, **FINAL**, or **Today, 4:25 PM**) and the league name.
- The TV line now runs across the bottom of each card, with no button next to it.
- My teams game cards also put their **Open** buttons on the top row. The **Watch on** line stays at the bottom.
- Version 1.12.0 (versionCode 19). APK output is `dist/FieldOfStreams-1.12.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.12.0.

## 1.11.0 — 2026-12-22

### Changed
- Sports game cards show scores right next to the team names. Both scores line up. The team rows are a little tighter.
- The **Open** watch button on a game card now sits on the right side. With one watch service, the button shares the TV line, so the card is shorter.
- My teams game cards also put their **Open** buttons on the right.
- Version 1.11.0 (versionCode 18). APK output is `dist/FieldOfStreams-1.11.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.11.0.

## 1.10.0 — 2026-12-22

### Changed
- Upcoming games for your favorite teams moved from Favorites to Sports. On the Sports tab, tap **My teams** to see them. **All sports** shows the usual scoreboard.
- The Favorites tab now has two filter chips: **Teams** (default) and **Movies & shows**. The team picker still adds and removes favorite teams.
- The full-width **Change teams** button below the game list is gone. Manage teams in Favorites under Teams.
- An **Open** button on a sports game card now fits its text when it is the only watch button, instead of stretching across the card.
- Version 1.10.0 (versionCode 17). APK output is `dist/FieldOfStreams-1.10.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.10.0.

## 1.9.0 — 2026-12-22

### Added
- Share text to Field of Streams. Share a movie or show name from any app, and the app puts it in Search and looks it up. Share a video link (for example an `.mp4` or `.m3u8` link), and it opens in the player. A new share reaches the app even while a video is playing. The old player closes and its position is saved.
- Open with. Field of Streams appears in the Open with list for video files, so a file from a file manager or browser can play in the app.
- Picture-in-picture. While a video plays, press Home or tap **PiP** in the player to keep the video in a small floating window over other apps. Playback keeps going in the small window.
- **Cast** button in the player. It opens the phone's own cast or screen mirror settings. Pick a TV there, then return to play. This mirrors the phone screen to the TV. It is not a direct Chromecast stream inside the app.
- Version 1.9.0 (versionCode 16). APK output is `dist/FieldOfStreams-1.9.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.9.0.

## 1.8.0 — 2026-12-22

### Added
- Plex resume. The player saves the position for each video on the phone. When you open that video again and a saved position exists, the player asks **Resume from 12:34?** or **Start over**. The position is cleared when the video finishes or is near its start or end.
- **Next episode** button when a Plex episode finishes and another episode follows in the show. The button plays the next episode in the same player, with no need to go back to the show list.
- Version 1.8.0 (versionCode 15). APK output is `dist/FieldOfStreams-1.8.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.8.0.

## 1.7.4 — 2026-12-22

### Changed
- The **×** on a recent search now sits inside the same button as the search words. It is no longer in a second box next to the button. All recent search buttons have the same height, so the **×** marks line up.
- Version 1.7.4 (versionCode 14). APK output is `dist/FieldOfStreams-1.7.4.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.7.4.

## 1.7.3 — 2026-12-22

### Changed
- New app icon: the same screens, corn stalks, and gold **FIELD OF STREAMS** words inside a green rounded badge. The white background is gone, so the corners are clear. The launcher fills the space around the badge with the same green.
- Version 1.7.3 (versionCode 13). APK output is `dist/FieldOfStreams-1.7.3.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.7.3.

## 1.7.2 — 2026-12-22

### Changed
- New app icon: three screens with play buttons between corn stalks at sunrise, with the words **FIELD OF STREAMS** in large gold letters. The old corn field with five screens and the ribbon is gone.
- Version 1.7.2 (versionCode 12). APK output is `dist/FieldOfStreams-1.7.2.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.7.2 and the new icon.

## 1.7.1 — 2026-12-22

### Changed
- The League and Team menu buttons now use one line: the caption, the current choice, and the caret sit inline, for example **League: All leagues ▾**. The buttons are shorter, so the list starts higher on the screen. This applies to Sports and the Favorites team picker.
- Version 1.7.1 (versionCode 11). APK output is `dist/FieldOfStreams-1.7.1.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.7.1.

## 1.7.0 — 2026-12-21

### Added
- A **×** button on each recent search on the Search tab. Tap it to remove that search from the list.

### Changed
- The Favorites team picker now uses the Sports League menu. Tap **League** to open the grouped league list, then pick a league. The horizontal league buttons are gone.
- The League menu is shared by Sports and Favorites.
- Version 1.7.0 (versionCode 10). APK output is `dist/FieldOfStreams-1.7.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.7.0.

## 1.6.1 — 2026-12-21

### Added
- FIFA World Cup and FIFA Women's World Cup teams. Both leagues are in the Sports League and Team menus and in the Favorites team picker. The men's league lists 48 teams. The women's league lists the teams ESPN has for the 2027 tournament.

### Changed
- Version 1.6.1 (versionCode 9). APK output is `dist/FieldOfStreams-1.6.1.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.6.1 and the World Cup leagues.

## 1.6.0 — 2026-12-21

### Added
- A **$** mark on rent and buy badges in search results and Favorites. A badge with no **$** is free or included with a subscription.
- Sports tab menus. The top of the Sports tab now has two buttons: **League** and **Team**. Tap either button to open its menu. Tap it again to close the menu.
- League menu. Lists all leagues in two groups: **Teams and games** (NFL, NBA, NHL, MLB, and college) and **Soccer leagues**. Pick **All leagues** or one league.
- Team menu. Pick a league first, then pick **All teams** or one team from that league. The tab then shows that team's next games for up to two months.
- **Show all games** button on the empty message when a league or team filter is on.

### Changed
- New classic button style across the app. Buttons now have a raised two-tone face, a clear border, square corners, and capital letters. Selected buttons are amber. Other buttons are dark blue. This covers search, filters, menus, watch buttons, service buttons, Plex buttons, player buttons, and back buttons.
- New app icon: a corn field with five screens for movies, cooking, sports, music, and space, plus a banner that reads FIELD OF STREAMS.
- The GitHub repository is named `Field-of-Streams` to use the capital letters of the app name. GitHub does not allow spaces in repository names.
- Version 1.6.0 (versionCode 8). APK output is `dist/FieldOfStreams-1.6.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.6.0, the new icon, and the Sports menus.

## 1.5.0 — 2026-12-21

### Added
- 20 more soccer leagues on the Sports tab and in the team picker: LaLiga, Serie A, Bundesliga, Ligue 1, Europa League, Conference League, Liga MX, Primeira Liga, Eredivisie, Scottish Premiership, EFL Championship, Super Lig, Belgian Pro League, Austrian Bundesliga, Swiss Super League, Brazil Serie A, Argentina Liga, Saudi Pro League, NWSL, and Women's Super League.
- Soccer fixtures for the next 8 days on the Sports tab. Soccer team fixtures for the next two months on Favorites.
- Favorites filter chips: **Upcoming games** (default), **Teams**, and **Movies & shows**.
- The default Favorites view shows only upcoming games for your teams.
- The Teams view has a **My teams** and **Add teams** filter. My teams shows only your selected teams.

### Changed
- Filter chip rows scroll the selected option into view. This covers Sports league filters, Favorites filters, team picker league filters, and Plex library filters.
- Selected chips show their state to screen readers.
- Version 1.5.0 (versionCode 6). APK output is `dist/FieldOfStreams-1.5.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.5.0.

## 1.4.0 — 2026-12-21

### Added
- Plex results in the main Search tab. When your Plex server is connected, Search shows an "On your Plex" section with matching movies, shows, and episodes from your server. Tap a Plex result to open it in the Plex tab.
- A Favorites tab. Pick favorite sports teams, movies, and shows. Picks stay on the phone.
- Upcoming games for favorite teams. The app reads team schedules from ESPN and shows dates, times, TV listings, and where to watch, with buttons that open the matching service apps.
- Where to watch for favorite movies and shows in your region, shown as service badges. Tap a favorite to see all offers.
- Add movies and shows to favorites from the Favorites tab search, or from the "Add to favorites" button on any title details.
- Team picker with league filters and a name search.

### Changed
- Version 1.4.0 (versionCode 5). APK output is `dist/FieldOfStreams-1.4.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- Bottom navigation now has five tabs: Search, Sports, Favorites, Plex, and Services.
- README updated for 1.4.0, Plex results in Search, and Favorites.

## 1.3.0 — 2026-12-21

### Added
- My services filter. On the Services tab, each service has an **Add to my plan** button that changes to **✓ In my plan**. Search results and title details then show offers from those services only.
- A note above search results: "Showing only your services: …".
- A "Not on your services" badge on search result cards with no matching offer.
- A "Not on your services" notice on title details with no matching offer, with a **Show all services** button.
- The app saves your service picks on the phone. They stay after you close and reopen the app. With no services marked, all services show.

### Changed
- Version 1.3.0 (versionCode 4). APK output is `dist/FieldOfStreams-1.3.0.apk`, with a copy at `dist/FieldOfStreams.apk`.
- README updated for 1.3.0 and the services filter.
- The filter applies to Search and title details only. Sports is not filtered.

## 1.2.0 — 2026-12-21

This version was not tagged or released on its own. Its changes shipped in 1.3.0.

### Added
- Three new tabs: Sports, Plex, and an in-app player.
- Sports tab. Shows live games and upcoming matchups from ESPN across NFL, NBA, NHL, MLB, College Football, College Basketball, Premier League, Champions League, and MLS. Shows team records, scores, status, and US broadcasters. Watch buttons open the matching official service app or website.
- Plex tab. Sign in with Plex on plex.tv using a PIN. Field of Streams never sees your Plex password.
- Manual Plex setup with a server URL and token, for a local server that plex.tv discovery does not find. Manual setup stays on that address and works at home only.
- Plex libraries. Lists Movies and TV Shows in a poster grid, with search across your server. TV shows open to show their episodes.
- Full-screen player inside the app for Plex videos. Plays direct-play video with play, pause, replay, and seek controls. If the phone cannot decode a file, the player shows an error with an **Open in Plex** button.
- Plex reconnect. With Plex sign-in, if the saved server address fails, the app looks up your server again and tries each available connection, then saves the one that works.
- Local-only message. If your Plex server only works at home, the app says: "This Plex server is local only. Connect this phone to your home Wi-Fi, then try again." Your saved server stays in place.

### Changed
- Plex connection prefers a local address first, then remote, then relay.
- The Plex token stays on the phone and is not put in web addresses or logs.
- The app allows plain HTTP traffic so it can reach local Plex servers on a home network.

## 1.1.0 — 2026-12-21

### Added
- First public release.
- Search movies and TV shows and compare Free, Subscription, Rent, and Buy offers.
- Switch the availability region (for example, US or GB).
- Open offers in the official service apps and websites. Lists 21 services, including Netflix, Disney+, Hulu, HBO Max, Prime Video, Apple TV, Peacock, ESPN, Plex, FOX One, and TNT.
- New launcher icon: a corn field at twilight with five glowing TV screens.
- Signed APK for sideloading. Not on Google Play.

### Changed
- Renamed the app to Field of Streams.

## Notes

- Availability data comes from JustWatch. Sports data comes from ESPN. Plex library data comes from your own Plex server.
- Paid streaming services play in their official app or site. Field of Streams does not store streaming passwords and does not play DRM-protected video. Videos from your Plex server play inside the app.
