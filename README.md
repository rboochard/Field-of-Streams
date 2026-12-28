<p align="center">
  <img src="icon/field-of-streams-icon-preview.png" alt="Field of Streams icon: three screens with play buttons between corn stalks at sunrise, above the words FIELD OF STREAMS, inside a green rounded badge" width="180">
</p>

# Field of Streams

Find a movie or show, see where to watch it, follow sports and favorite teams, and play your own Plex library. Field of Streams searches across streaming services for your region and groups offers as Free, Subscription, Rent, Buy, or In theaters. When you pick an offer, it opens the official service app or website.

Paid streaming services still play in their official app or site. Field of Streams does not collect streaming passwords and does not bypass DRM. Videos from your Plex server play inside the app.

## Install

1. Download [FieldOfStreams-1.56.0.apk](dist/FieldOfStreams-1.56.0.apk).
2. Open the file on an Android phone or tablet (Android 8.0 or newer).
3. Allow install from this source if Android asks.

The APK is signed for local sideloading. It is not on Google Play.

## What it does

### Search

- Search movies and TV shows by title.
- Before you type, the Search screen shows **Popular movies** and **Popular TV shows** for your region, from JustWatch. Tap a poster for details and where to watch it. **Refresh** reloads the rows.
- **Saved data when offline**: Search keeps the last popular rows, the **In theaters** list, and recent search results on the phone. When JustWatch is unreachable, they show with an **Offline · Saved data from your last visit** note.
- Compare offers as Free, Subscription, Rent, Buy, or In theaters.
- Movies in theaters show an **In theaters** badge and ticket links for theater chains and ticket sellers (for example Fandango, AMC Theatres, and Atom Tickets). In-theater movies still show when you filter by your streaming services.
- When JustWatch lists no theater for a movie, the detail screen shows **Find showtimes**, which opens the Fandango search page for the title, and **Atom Tickets**, which opens the Atom Tickets search page. A credit names both sites.
- **Share into Field of Streams.** Share a link or a name from another app and pick Field of Streams, for example from a browser, chat, or notes. The app opens Search with that title. Share or open a JustWatch title link and the app searches for the title in the link. A shared video file or direct video link still opens in the player.
- On a title screen, **Share** in the top bar opens the Android share sheet with the title name, year, and its JustWatch page link. When the service app is on your phone, the offer button says **Open in app** and opens the title inside that app (the app's start screen when the app does not take the link). Otherwise the button opens the link in the browser. Watch list service buttons also open inside the installed service app.
- On a movie title screen, **Mark as watched** adds the movie to your watched history on the Favorites tab under **History**. The button then says **✓ Watched**. Tap it again to remove the movie from history.
- On a TV show title screen, **Your Episodes** shows the next episode to watch, the last episode you marked, and the air date, with a **Mark S01E01 as watched** button. Episode titles and air dates come from TVmaze. Marked episodes go in your watched history on the Favorites tab under **History**. When every episode is watched, the card says **All caught up**.
- Title screens end with **More like this**: a row of similar movies and shows from JustWatch. Tap one to open it.
- Pick favorite theaters in Favorites under **Theaters**. On a movie detail screen, favorite theaters show first in the **In theaters** section with a **Favorite theater** label.
- Local theaters with a showtimes link, such as Big Rapids Theater, show in a **Your theaters** card on movie detail screens with a **Showtimes** button that opens the theater's own showtimes page.
- The **In theaters** chip shows movies with showtimes in your region, or searches only in-theater movies when you type a title. If JustWatch sends an empty list on a brief error, the app tries the search one more time.
- Filter chips: **All**, **Movies**, **TV shows**, **In theaters**, **Watch list**, and **Plex**. With an empty search field, the **Plex** chip opens your Plex library. When you type a movie or show name and tap **Plex**, the app shows only matches from your Plex library, and each movie or episode has a **Play** button that starts the video in the app player.
- **Watch list** shows the movies and shows you want to watch. Streaming titles show buttons for the services where you can watch them; tap a button to open that service app or website. Plex items show **On your Plex** with an **Open** button, plus streaming offers from JustWatch for your region (Plex episodes use their show title). Every row has a **Remove** button. Use the search field inside the Watch list to add a title. Filter chips narrow the list to **All**, **Movies**, **TV shows**, **Episodes**, or **Plex**. Sort chips pick **Recently added**, **Watch now first**, **A to Z**, or **Z to A**. **Watch now first** puts titles you can watch now at the top. A card shows **On my services** when the title is on a subscription service you marked, or **Free** when a service offers it free; rent, buy, and in-theater offers get no label. Sort and filter stay on the phone. The **Watch list alerts** card sits below your titles and turns on phone alerts for titles that are on the services you marked on the Services tab, for titles that become free on any service, and for rent or buy price drops. **Free titles: On/Off** turns the free title alerts on or off, and **Price drops: On/Off** turns the rent and buy price drop alerts on or off; both are on by default. Price drop alerts cover rent and buy offers on any service. The app remembers the last price for each service and tells you when the price goes down, for example "Dune (2021): rent on Apple TV is now 2.99 (was 5.99)." Prices show as JustWatch sends them, the same as on title screens. The first price it sees is the starting point and does not alert. When alerts are on, the card shows a **Last checked** line with the time of the last completed check. Alerts check when the list opens and every 12 hours in the background. Each alert names the new services and has an **Open** button for the first service app or website. Tap the notification to open the Watch list. Allow notifications when Android asks.
- **Plex library** opens your Plex library screen from the **Plex** chip in the Search filter row (with an empty search field) or from the Plex tile on the Services tab: a poster grid, library chips, and Plex search. The screen has a **Back** button to return to the tab or screen where you opened it. When you type a title and tap the **Plex** chip in the Search filter row, Search shows only Plex matches: movies and episodes have a **Play** button that plays the video in the app player, and TV shows have an **Episodes** button that opens the show in the Plex screen.
- When your Plex server is connected, Search also shows matches from your Plex library in an "On your Plex" section. Tap a Plex result to open it in Plex.
- Mark your services on the Services tab. Search and title details then show offers from those services only. With none marked, all services show.
- Switch the availability region (for example, US or GB) in the **About** dialog. Tap the **i** button in the top bar of any tab.
- **Update from GitHub.** In the **About** dialog, tap **Check for updates**. The app reads the latest release from the Field of Streams page on GitHub. When a newer version is out, it shows the version and release notes, with an **Update** button that downloads the release APK and opens the phone's install screen, and a **GitHub page** button. On Android 8.0 and newer, allow installs from Field of Streams the first time. The download starts when you return to the app. Your picks and settings stay after the update.
- **Back up and restore your picks** in the **About** dialog. **Back up my picks** saves your teams, favorites and theaters, Watch list, watched history, marked services, region, list sorts, reminders, the team game alert setting, the new episode alert setting, and Watch list alert settings (including the price drop setting) to one JSON file. **Restore my picks** replaces them on this phone from that file. Plex sign-in, Plex progress, and alert history stay on the phone. Android backup also saves your picks; Plex sign-in, Plex playback positions, and saved Plex library data stay on the phone.
- **First-run setup.** On the first start, a **Welcome to Field of Streams** dialog asks for your region and offers to mark the service apps on your phone.
- **Home-screen widgets.** Long-press the home screen, then **Widgets**, and pick **Field of Streams: Watch next** or **Field of Streams: My Sports**. **Watch next** shows the next episode from your History with the show title, episode code and title, and air date, or **All caught up**. For a Plex show in History, **Watch next** shows the next episode from the episodes saved on the phone for that show, with **On your Plex** in place of the air date. With no tracked show it shows up to three titles from your Watch list, in your saved Watch list order, with type and year. Tap it to open History (or the Watch list). **My Sports** shows live scores first (with the game clock and TV channel), then final scores for 3 hours (with the league and TV channel), then upcoming games for your favorite teams, with time, league, and TV channel. Games that start within 6 hours show a countdown, for example `in 45 min · 8:15 PM · NFL · ESPN`. Tap a game row to open that team's games, or tap the header or footer to open Sports under **My teams**. It has a **↻** refresh button and updates every 30 minutes and when the Sports tab loads My teams. While a live game is shown, it checks every 90 seconds. When no game is live, it sets one check for one minute after the next game's start time, updates a countdown every 15 minutes for games that start soon, and removes a final score after 3 hours.
- The bottom bar has five tabs: **Search**, **Sports**, **Favorites**, **For you**, and **Services**. Every tab has the same top bar: the tab name, a **Refresh** button, and the **i** (About) button.
- Long-press the app icon on the home screen for two shortcuts: **Watch list** and **Sports**. Tap one to open that screen.
- Open official service apps and websites from the Services tab.
- The service list is a grid of small tiles at the top of the Services tab, 4 to a row. Each tile shows the service icon and name, and **Installed**, **In plan**, or **Not installed**. Tiles in your plan have a lighter background. Tap a tile for its description and the **Open app** (or **Install**), **Website**, and **Add to my plan** (or **✓ In my plan**) buttons. The Plex tile also has a **Plex library** button that opens your Plex library inside the app.
- Sort the service grid: pick **A to Z** or **Z to A**, then switch **Installed first** or **My plan first** on to move those services to the top. You can pick only one of the two. The sort stays on the phone.
- **Use installed apps** marks every service whose app is on the phone in one tap.
- Lists 23 services: Netflix, Disney+, ESPN, Peacock, Apple TV, Hulu, HBO Max, Prime Video, Paramount+, Plex, FOX One, TNT, YouTube, YouTube TV, Tubi, Pluto TV, Crunchyroll, Fubo, Starz, Fandango at Home, Discovery+, beIN Sports, and Sky Sports.

### Sports

- Shows live games and upcoming matchups from ESPN. When a live game is on screen, scores refresh on their own every 30 seconds (All sports, a league, My teams, or a team schedule) with a **Live scores refresh every 30 seconds.** note. The timer stops when you leave the Sports tab or the app is in the background. A failed automatic refresh keeps the scores on screen. **Refresh** reloads at once.
- **Saved data when offline**: Sports keeps the last scoreboard, **My teams** games, and team schedules on the phone. When ESPN is unreachable, they show with an **Offline · Saved scores from your last check** note. The **My services** filter works on the saved games.
- The **My services** chip narrows the list to games with a watch button for a service you marked on the Services tab. It shows only when you marked at least one service. With no matching games, **Show all games** turns the chip off.
- The **League** and **Team** menus narrow the list. **Team** starts with **My teams**, which shows upcoming games for your favorite teams, with dates, times, TV listings, and "Open" buttons for the matching service apps. Soccer teams use league fixtures from the current and next month. Favorite teams are picked in Favorites.
- Covers NFL, NBA, NHL, MLB, College Football, and College Basketball.
- Covers soccer: Premier League, LaLiga, Serie A, Bundesliga, Ligue 1, Champions League, Europa League, Conference League, MLS, Liga MX, Primeira Liga, Eredivisie, Scottish Premiership, EFL Championship, Super Lig, Belgian Pro League, Austrian Bundesliga, Swiss Super League, Brazil Serie A, Argentina Liga, Saudi Pro League, NWSL, Women's Super League, FIFA World Cup, and FIFA Women's World Cup. Soccer leagues show fixtures for the next 8 days.
- Shows team records, scores, status, and US broadcasters. When ESPN has no channel for a soccer game, the app looks up the US network in the public daily TV schedule from LiveSoccerTV. A game can still show no network when no US listing exists.
- Filter chips keep the selected option in view when you pick one.
- Watch buttons open the matching official service app. When the app is not installed, or it is not offered in your region (for example Sky Sports outside the UK and Ireland), the app offers the service website and the Google Play page instead.
- **Team game alerts** on the Sports tab send a phone alert when a favorite team has a game in the next 24 hours, for example "Celtics at Lakers" with "Today, 7:30 PM · NBA · TNT". Open the Sports tab, then **Team** > **My teams**, to see the **Team game alerts** card and the **Game alerts: On/Off** button. Alerts are off by default. Each game alerts once. The alert opens Field of Streams on the Sports tab, and its **Open** button starts the service app (or the service website when the app is not installed). The app checks when you turn alerts on, when you add a favorite team, when you open the Sports tab (at most once an hour), and every 12 hours in the background. When alerts are on, the card shows a **Last checked** line. Alerts stay on the phone and are set again after a reboot. Allow notifications when Android asks.
- **Remind me** on an upcoming game card sets a phone notification before the game starts: 5 minutes, 15 minutes, 30 minutes, or 1 hour before. The notification opens Field of Streams on the Sports tab, and its **Open** button starts the service app (or the service website when the app is not installed). Reminders stay on the phone and are set again after a reboot. Allow notifications when Android asks, and allow **Alarms & reminders** in settings when the app asks (Android may delay a reminder by up to an hour without it).
- **Calendar** on an upcoming game card adds the game to the phone's calendar app, or to Google Calendar in the browser when no calendar app is found. The calendar note has the game time, the TV channels, and a link to the service. On the phone, the link opens the service app when the app is installed and supports app links; otherwise it opens the service website. Field of Streams does not set a calendar alert; set one in the calendar app if you want one.

### Favorites

- Filter chips at the top: **Teams** (default), **Movies & shows**, and **Theaters**.
- The **Theaters** view lists the theater chains and ticket sites from JustWatch listings (for example AMC Theatres, Cinemark, Regal Cinemas, and Atom Tickets), plus **Big Rapids Theater** with a link to its own showtimes page. Add or remove favorites; they stay on the phone.
- **Now playing at your theaters** on the Theaters view lists the movies with showtimes that JustWatch lists for each favorite theater. Tap a movie for details. A theater with no listings shows a note, and a theater with its own showtimes link gets an **Open showtimes** button.
- **Add your own theater** takes a theater name and a showtimes link, so a small local theater can be a favorite too. Its **Showtimes** button then shows on movie detail screens.
- The Teams view lists your favorite teams and has an **Add teams** button that opens the team picker. Their upcoming games show on the Sports tab in the Team menu under **My teams**.
- The team picker has a name search and the same League menu as Sports, with all leagues, including soccer.
- The **Movies & shows** view lists the movies and shows you like as favorites. Add one with the search field there, or tap **Add to favorites** on any title detail screen. Every row has a **Remove** button. When you have at least one favorite TV show, a **New episode alerts** card turns on phone alerts for new episodes of your favorite shows. The app checks with TVmaze when you turn alerts on, when this tab opens (at most once an hour), and every 12 hours in the background. It alerts once per episode that airs today or in the next two days, for example "Severance: S02E03 is out today". Alerts are off by default, and the card shows a **Last checked** line when they are on. Tap the alert to open Favorites.
- The **History** view lists the movies and episodes you marked as watched, newest first, with the date and time you watched them. Tap a title to open it again, or **Remove** to take it off the list. Mark a movie with **Mark as watched** on its title screen. Mark episodes of a TV show on the show page. Mark a Plex movie or episode with **Mark as watched** on its Plex screen; a Plex video that finishes in the player is added too. History keeps the last 100 titles on the phone. TV shows with watched episodes show in a **Next up** section at the top of History with the next episode to watch and its own **Mark SxxEyy as watched** button.
- Your favorites stay on the phone. They help the **For you** tab suggest new things to watch.

### For you

- **Suggested for you** lists titles that JustWatch marks as similar to your favorite movies and shows and to titles on your Watch list. A card says why it is there (for example "Because you like Dune" or "Because Dune is on your Watch list") and where to watch it. Tap a suggestion for details, or tap **Add to Watch list** to save it. Suggestions skip titles that are already favorites, on your Watch list, or hidden.
- Each suggestion shows **On my services** or **Free** under the title, the same labels as the Watch list. The **Watchable now** chip hides suggestions without a label. Pick **All** to see every suggestion.
- **Not interested** hides a suggestion for good. When titles are hidden, **Show hidden titles** at the bottom brings them back.
- **Refresh** reloads the suggestions. When the lookup fails, it shows **Try again**.
- Suggestions come from JustWatch and need an internet connection. The region (**i** > Region) sets the country for them.

### Plex

- Plex sign-in and server setup are on the **Services** tab, in the **Plex** section below the service grid. Open your Plex library from the **Plex** chip in the Search filter row, or from the Services tab: tap the **Plex** tile, then **Plex library**.
- Sign in with Plex on plex.tv using a PIN. Field of Streams never sees your Plex password.
- Finds your Plex Media Server, preferring a local connection first, then remote, then relay.
- Local-only servers: the app keeps your saved server. When it is not reachable, it says the server may be local only and asks you to connect to your home Wi-Fi. With Plex sign-in, it also looks up the server again and tries remote and relay connections when you are away. Manual URL and token setup stays on that address and works at home only.
- Lists your Movies and TV Shows, with a poster grid and search across your server. Library screens have **A to Z** and **Recently added** sort chips; the choice stays on the phone.
- **Offline cache**: when your Plex server cannot be reached, the Plex screen shows the library list and items saved from your last visit, with an **Offline · Saved items** note. It also shows saved episodes for shows you opened before. Saved posters show from the phone's image cache. Playing a video still needs the server. Signing out of Plex removes the saved Plex data.
- Opens TV shows to show their episodes. A show with more than one season gets season chips (**All**, **Season 1**, and so on). **Next episode** still continues into the next season.
- **Add to Watch list** on a Plex movie, show, or episode screen adds it to the Watch list in Search. Tap the same button again to remove it.
- **Where to watch** on a Plex movie or episode screen lists streaming offers for the title from JustWatch in your region, with the offer type (Free, Subscription, Rent, Buy, or In theaters), the price when there is one, and an **Open** button that starts the official app or website (inside the service app when it is installed). A Plex show screen shows up to two service buttons under **Where to watch**. The region (**i** > Region) sets the country for these offers.
- Plays direct-play video in a full-screen player inside the app, with play, pause, replay, and seek controls.
- Saves the playback position for each video on the phone. When you open a video again, the player asks **Resume from 12:34?** or **Start over**. The saved position is cleared when the video finishes or is near its start or end.
- **Continue watching** at the top of the Plex screen shows the movies and episodes that have a saved position, newest first, with a progress bar and a **Resume** button. **Resume** starts the video at the saved point without asking again, and a resumed episode still offers **Next episode** when it ends. The row shows only for the connected server and holds up to 10 items. When your Plex server is online, the row also shows movies and episodes in progress on the server (for example from Plex on a TV) and resumes them at that position.
- **Watched state from your Plex server**: movies and episodes watched on the server show a **Watched** label. The movie and episode screens get **Mark as watched** and **Mark as unwatched**. While a video plays, the player sends your position to the server and marks the video watched when it ends. The app also keeps these movies and episodes in your watched history on the Favorites tab under **History**; **Mark as unwatched** removes the item from History.
- Shows a **Next episode** button when an episode ends and another episode follows in the show. The next episode plays in the same player. After 5 seconds the player starts the next episode on its own, with a **Cancel** button; the countdown stops when you leave the player or enter the small video window.
- Picture-in-picture. Press Home while a video plays, or tap **PiP** in the player, to keep watching in a small floating window over other apps.
- **Cast** button in the player. It opens the phone's own Cast or screen mirror settings. Pick a TV there, then return to play. This mirrors the phone screen to the TV. It does not stream directly to a Chromecast from inside the app.
- Includes a manual server URL and token option for a server that discovery does not find.
- The Plex token stays on this phone. Local Plex servers often use plain HTTP on a home network, so the app allows cleartext traffic for those connections.
- **Tracks** in the player's top bar lists the audio tracks and subtitles Plex has for the file. Tap an audio track to switch to it. Text subtitles (SRT and WebVTT) download from your Plex server and show at the bottom of the video; image subtitles such as PGS cannot show. The track Plex marks as selected is picked on its own. The app remembers the audio track and subtitle you pick for a show (or a movie) on the phone: the next episode of the show starts with the same subtitle and audio track, and a movie uses them the next time you play it. Subtitles **Off** is saved too. When the next file has no matching track, the player uses the Plex default.
- Direct play only: Plex does not convert video for this app. If the phone cannot decode a file, the player shows an error with an "Open in Plex" button.

Availability data comes from JustWatch. Sports data comes from ESPN, and soccer TV listings for games that ESPN leaves blank come from LiveSoccerTV. TV show episode lists and air dates come from TVmaze. When JustWatch lists no theater for a movie, Find showtimes opens the Fandango or Atom Tickets search page; Field of Streams is not affiliated with either site and does not sell tickets. Plex library data comes from your own Plex server. Some links may be affiliate links. Availability, prices, and schedules can change. Field of Streams is not affiliated with any streaming service, Plex, ESPN, or TVmaze. Plex is a trademark of Plex, Inc.

## Build the APK

Needs JDK 17 or 21, Android SDK Platform 36, and Android SDK Build-Tools 36.0.0. Gradle is not used.

```bash
bash build-apk.sh
```

The script compiles resources, Java, and dex files, then aligns and signs the APK. Output: `dist/FieldOfStreams-1.56.0.apk` and a copy at `dist/FieldOfStreams.apk`.

`signing/streamfinder.keystore` is not in the repository. The build script creates a local key when it is missing. Keep that key to install later builds as updates.

## App icon

The icon and its source are in `icon/`:

- `field-of-streams-icon-1024.png` — master art (1024 x 1024) with transparent corners
- `field-of-streams-icon-preview.png` — round launcher preview
- `make-icons.ps1` — generates the Android launcher resources

## Project layout

- `app/src/main/` — Android manifest, Java code, and resources
- `dist/` — signed APKs
- `icon/` — source art and icon tools
- `build-apk.sh` — command-line build script

Package: `com.streamfinder.app`
