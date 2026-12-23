# Vystorm Snapshot

**A camera for your players.** Craft a camera, aim and click: a moment later the photo arrives as a map you can hang in an item frame, trade or put in a book of memories. Day and night, light from torches, distance haze, water, mobs and players are all in the picture.

- Camera recipe: iron ingots around a glass pane, redstone below. Default item is a spyglass, so right-click zooms like a viewfinder and left-click takes the photo (configurable).
- Each photo uses one paper (configurable item or free; creative is always free).
- Photos render a few rows per tick, so taking one never lags the server; parallel photos are limited.
- Every photo is saved as a 128x128 PNG in `plugins/VystormSnapshot/photos/<map id>.png` and restored after restarts.
- Big photos: `/snapshot format 2x1` (also 2x2, 3x2 â¦) turns one shot into several maps that form one picture on a wall.
- `/snapshot album`: all your photos as a menu with pages, click one to reprint it, shift-click a part of a big photo to reprint the whole picture.
- Camera menu (sneak + right-click, or swap-hand key F): film styles like black & white, sepia, vintage and noir, photo frames and the format with one click. Sneak + right-click always opens settings, even with a right-click shutter.
- Photo gallery: put your best photos on show, browse everyone's photos newest or most liked first, like them and take prints.
- Look through the spyglass for a telephoto shot, sneak for a selfie, and in the dark the flash lights up the scene.
- Self-timer (3 or 10 seconds, camera menu): the camera stays where you clicked, counts down and takes the photo with you in it.
- Photos remember where they were taken (coordinates and compass direction in the lore).
- `/snapshot capture <world> <x> <y> <z> <yaw> <pitch>`: admins and the console take photos from any position (spawn boards, news, events).
- Texts in eight languages (`lang/en.yml`, `de`, `fr`, `es`, `it`, `pt_br`, `ru` and `zh_cn`) through the Vystorm Core language system (player language, `/vadmin language audit`); `config.yml` is editable in game with `/vadmin config`.
- Needs [Vystorm Core](https://www.spigotmc.org/resources/139848/) 0.88.0 or newer (free). What the build checks: Java 21 bytecode (`--release 21`), compiled against the Paper API 1.21.11 and, in `compat1206` and `compat1206Test`, against Paper 1.20.6. Use the Java version your server needs.
- Tested on Paper and Purpur 26.2, Paper 1.20.6 and Spigot 26.2.

## Photo contest (1.15.0)

Admins start a themed contest (`/snapshot contest start <hours> <theme>`); players enter a gallery photo and vote in `/snapshot contest`. The winner is announced and rewarded.

## Camera menu: film styles and frames

**Sneak + right-click** with the camera in your main hand, press the **swap-hand key (F)**, or type `/snapshot camera` and set up the camera with one click:

- **Film style:** Color, Black & white, Sepia, Vintage (warm, faded, dark corners), Noir (hard contrast) or Vivid (strong colours).
- **Format:** every photo format the server allows (1x1, 2x1, 2x2, 3x2 …), no need to type `/snapshot format`.
- **Frame:** none, a white instant-photo frame (wider at the bottom) or a thin black frame. On big photos the frame runs around the whole picture.
- Shortcuts to your album and to the gallery.

The settings stay on the camera and show in its lore, so every camera can have its own look.

## Album as an HTML screen (1.28.0)

With Vystorm Core 0.90.0 or newer, `/snapshot album` opens as an HTML screen that shows your photos as the real pictures (six per page, big photos with their parts side by side) with print, postcard and gallery buttons, caption search and pages. Players whose client cannot show it, older Core versions and the world filter get the album menu as before. Switch it off with `album.html-screen: false`.

## Album world filter

Use `/snapshot album world_nether` to find your Nether photos, or choose a world with tab completion. Suggestions come from your own saved photos, including worlds that are no longer loaded. World matching ignores case. The filtered album keeps newest-first ordering, page navigation, reprints and gallery publishing; its title shows the world and matching map count. An unknown world opens an empty album. Use `/snapshot album` to see everything again. No new configuration or permissions are needed.

## Find photos by caption

`/snapshot search TEXT` finds your own saved photos by caption, newest first. Matching is literal and ignores letter case; phrases, Chinese text and emoji work. Page navigation and publishing keep the search active, and reprinting a large photo still prints its complete set. Other players' private photos are never included. `/snapshot album` returns to the unfiltered album. German: `suchen`; Chinese: `搜索`. Uses the existing `vystormsnapshot.use` permission.

## Block textures and player skins (1.9.0)

Camera photos can use Minecraft's actual block textures. The plugin ships no Minecraft assets; until you add them, photos use the textures Snapshot generates itself (see below). To add them, put your own vanilla client JAR or resource-pack ZIP at `plugins/VystormSnapshot/textures.zip`, then run `/snapshot reload`. The archive must contain `assets/minecraft/textures/block`, `models/block` and optionally `blockstates` (a client JAR from `.minecraft/versions/<version>/` has all three; you can also zip just those folders). Set `rendering.resource-pack` for another path. Loading happens in the background and the console says "Camera textures loaded: N". The console start line names the texture source in use. With `rendering.generated-textures: false` and no file, the console warns at every start and an admin who takes a photo gets one hint per session with the exact path. A file that cannot be read keeps the previous textures and is named in the console. No Minecraft assets are included in this plugin's JAR or Git repository.

### Textures without any setup (generated by Snapshot)

A fresh install does not take flat-colour photos any more. While `textures.zip` is missing, Snapshot draws its own 16×16 block textures in memory: stone grain, cobblestone, ores with clusters of the mineral, planks with board seams, bark (with rings on the ends of logs, white birch bark), leaves, bricks with mortar, stone bricks (mossy and cracked ones too), tiles, sand, sandstone bands, gravel, dirt, grass (green top, dirt sides with a green edge), layered deepslate, hay bales, wool, concrete, glass with a frame, water and lava ripples, ice, metal blocks, lanterns, torches and glowstone, bookshelves, crafting tables, furnaces (lit while burning), chests, doors, trapdoors, flowers and crops. The pattern is chosen from the block's name (`..._PLANKS`, `..._LOG`, `..._LEAVES`, `..._ORE`, `BRICKS` and so on); the colour starts from the block's map colour with our own tone per material (for example brighter stone, darker deepslate). Light sources stay bright in photos. Everything is made by the plugin's code; no Minecraft texture is copied, traced or included. The same block always looks the same, and nothing is written to disk.

Order: a `textures.zip` (your own or the one downloaded from Mojang) comes first; the generated textures fill in every block it does not cover; flat map colours are only used when `rendering.generated-textures` is `false`. The switch is listed in `/vadmin features` as "Own block textures". The generated textures are simpler than Minecraft's own; for the original look use the download below.

Two entries in the admin menu (`/vadmin`, Vystorm Snapshot) switch the source: **Load Mojang textures** shows the Minecraft EULA sentence and link and asks you to confirm, then turns on the download described below. **Own textures** turns the download off and puts the downloaded `textures.zip` aside in `plugins/VystormSnapshot/cache/` (it is not deleted, and switching back reuses it without a new download). A `textures.zip` you put there yourself is never moved; the menu tells you to remove or rename it. **Texture status** shows `/snapshot status`. The same as commands: `/snapshot textures mojang`, `/snapshot textures own`; from the console `/snapshot textures mojang confirm`.

### Let the plugin fetch the textures from Mojang (1.21.0)

Instead of building `textures.zip` yourself, you can let the plugin download it. This is off by default and needs two keys in `config.yml`:

```yaml
rendering:
  vanilla-textures:
    download: true
    accept-download: true   # you accept the Minecraft EULA: https://www.minecraft.net/eula
    version: auto           # the server's Minecraft version; or e.g. 26.2, or latest-release
```

Nothing is downloaded unless both are true. Setting `accept-download` to true means you, the server owner, accept the [Minecraft EULA](https://www.minecraft.net/eula). At the next start or `/snapshot reload` the plugin reads Mojang's version list, downloads the official client jar for your server's Minecraft version (about 40 MB, only over HTTPS from Mojang's own hosts, checked against Mojang's SHA-1) into `plugins/VystormSnapshot/cache/`, keeps only the block textures, block models and blockstates in `plugins/VystormSnapshot/textures.zip` (about 2 MB) and deletes the jar again. The work runs in the background; the console shows the size, the progress and the result. Mojang's textures stay on your server; the plugin sends them nowhere.

The plugin marks the zip it wrote with `textures.source.json` next to it and replaces that zip when the server's Minecraft version changes. A `textures.zip` you put there yourself is never overwritten. If Mojang does not list your server's version, nothing is downloaded and the console says so; set `version` to a listed version or to `latest-release` then. A failed download is tried again a few times (after 30 seconds, 5 and 30 minutes), then again at the next start or `/snapshot reload`. `/snapshot status` shows the state: off, waiting for consent, downloading with percent, done with the version, or the reason it failed. The switch is listed in `/vadmin features` as "Block textures from Mojang".

The renderer samples texture pixels directly, follows model texture inheritance and block-state rotations, and composites tinted layers. Animated textures use their first frame. Multipart models, biome-exact tinting, custom namespaces and client-only displays/shaders are not reproduced. Geometry still follows the server's block collision shapes; decorative model geometry can differ from the client.

With `rendering.player-skins: true` (default), official profile skins are fetched asynchronously and mapped onto a six-part player figure, including skin overlays and slim arms. Pose, armour, capes and held items are not reproduced. A skin that is still loading or unavailable keeps the existing colour fallback. Skins are fetched when a player joins and when they are first photographed. When a skin cannot be loaded (no connection to textures.minecraft.net, an error answer, an offline-mode server where players have no official skin), the console names the reason once (the same kind of failure at most once an hour) and the plugin tries again later, after 30 seconds and then less often up to once an hour. `/snapshot reload` asks again for every online player at once. Invisible players and players hidden from the photographer are excluded. Downloads and decoded image sizes are bounded; shutdown closes the loader.

`/snapshot status` (permission `vystormsnapshot.admin`) shows what photos use right now: how many block textures are loaded or where `textures.zip` has to go, and whether player skins are on, how many are cached and the last failure with its reason.

One Minecraft map is always 128×128 pixels in the map colours. For more pixels, choose a bigger format in the camera menu: `2x2` (256×256), `3x2`, `3x3`, `4x3`, `4x4` (512×512) for everyone by default, and `6x4`, `6x6`, `8x6` and `8x8` (1024×1024 on 64 maps) for players with `vystormsnapshot.format.large` (ops by default; `big-photos.max-maps` sets where "large" starts). Textures improve the content of new photos; they do not change old prints or turn a single map into a high-resolution display. A photo uses one paper per map. With the default left-click shutter, sneak + left-click still takes a selfie; sneak + right-click is reserved for settings.

## Photo quality

The camera menu has a **quality** choice. A map cannot get more than 128×128 pixels, so a finer photo looks at each pixel more closely instead:

- **Normal**: one ray through the middle of each map pixel, matched to the nearest map colour. Exactly the photos of 1.22.0 and before, and the fastest.
- **Fine** (default): two rays per map pixel; where they hit different things (an edge against the sky, a leaf, a fence) up to 2×2 rays, averaged in linear light. Block textures far away are averaged instead of picking one random texel, so they stop glittering. The colours are then matched to the map palette with a gentle dithering: soft gradients (haze, dusk, shadows) become a fine grain instead of hard bands.
- **Finer** and **Finest**: the same with up to 3×3 and 4×4 rays per pixel. The difference to Fine is small; they mostly cost time.

Photos are developed a little every tick: `rows-per-tick` and `render-milliseconds-per-tick` (default 5 ms of the 50 ms of a tick, for all photos together) limit the work per tick, so a finer or bigger photo takes longer instead of slowing the server. `photo-quality.max-samples-per-photo` caps one photo: a big photo that would need more is taken one quality lower and the player is told. `photo-quality.dithering: false` switches the dithering off. `/snapshot status` shows the quality settings and, for the last five photos, the rays, the server time and the ticks they took. Photos that already exist are not touched.

## Photo captions

Hold one of your photo maps and use `/snapshot caption Our first castle` to attach a permanent caption to the photo in the album. Only its photographer may edit it. Any tile of a big photo updates the whole picture. `/snapshot caption` without text removes the caption. In the album menu the selected photo has a caption field too (in the chest album: Ctrl+Q on a photo), and "Send as postcard" sends it with an optional greeting to a player you choose (in the chest album: Q on a photo).

Captions are stored in `photos/album.yml` and appear in the album, gallery and future reprints. The held print is updated immediately; other existing prints and already open menus keep their old lore until reprinted or reopened. Text is plain text, including Chinese and emoji; formatting codes and control characters are rejected. The default limit is 80 Unicode characters, configurable with `captions.max-length` (1–200). Existing configurations receive this setting automatically; `/snapshot reload` applies changes. Uses `vystormsnapshot.use`.

## Photo gallery

Show your best photos to the whole server:

- In the album, **right-click** a photo to put it on show in the gallery (right-click again takes it down). A big photo counts as one exhibit.
- `/snapshot gallery` (or `/vmenu` → Community → Photo gallery) shows the photos of all players, **newest** or **most liked** first.
- **Click** a photo to like it, the photographer gets a notice. **Shift-click** for a print (one paper per map, like a reprint). **Shift-right-click** takes your own photo down; moderators can take down any photo.
- Sneak + right-click a player (Vystorm Core player menu) → **Photos by …** opens that player's photos; `/snapshot gallery <player>` does the same.
- Each player may show up to 20 photos at once (configurable). Stored in `plugins/VystormSnapshot/photos/gallery.yml`. Changes are saved every 10 seconds and on shutdown; if the file cannot be read it is kept as `gallery.yml.broken-<date-time>` and the gallery stays off until you fix it and restart.

## Commands

| | |
|---|---|
| `/snapshot album [world]` | your photos (optionally from one world): click to reprint, shift-click to reprint a whole big photo, right-click to show it in the gallery |
| `/snapshot camera` | camera menu (same as the swap-hand key with the camera in hand) |
| `/snapshot caption [text]` | caption your held photo (all tiles); omit text to clear it |
| `/snapshot gallery [player]` | the public photo gallery, or the photos of one player |
| `/snapshot format WxH` | photo format of the camera in hand |
| `/snapshot postcard PLAYER [greeting]` | send a copy of the held photo with a short greeting, also to offline players |
| `/snapshot postcards` | take postcards that did not fit into your inventory |
| `/snapshot give [player]`, `capture WORLD X Y Z YAW PITCH [WxH] [quality]`, `status`, `reload` | admin tools |

## Permissions

| | |
|---|---|
| `vystormsnapshot.use` | take photos, album, camera menu, caption own photos (everyone) |
| `vystormsnapshot.gallery` | browse the gallery, like photos, show own photos (everyone) |
| `vystormsnapshot.gallery.moderate` | take any photo down from the gallery (op) |
| `vystormsnapshot.postcard` | send and collect postcards |
| `vystormsnapshot.admin` | `/snapshot give`, `capture`, `status`, `reload` (op) |

## Area flags

With Vystorm Core 0.74.0 or newer and Vystorm Protect, open **Plugins** in Protect's area menu to set `take-photos`. Denying it blocks the camera shutter (including the self-timer) and player-issued `/snapshot capture` where the player stands. Console captures have no player location.

## Switches

Every feature has an on/off switch in `config.yml` (all on by default except `rendering.vanilla-textures.download`, listed in Vystorm Core's `/vadmin features`, applied on reload with current Core): `camera.enabled` (the whole plugin), `camera.craftable`, `film-cost.enabled`, `saved-photos.enabled`, `big-photos.enabled`, `camera-menu.enabled`, `camera.menu-key`, `film-styles.enabled`, `photo-frames.enabled`, `self-timer.enabled`, `telephoto.enabled`, `selfie`, `flash.enabled`, `show-location`, `block-textures.enabled`, `rendering.player-skins`, `rendering.vanilla-textures.download` (off by default, also needs `rendering.vanilla-textures.accept-download`), `album.enabled`, `caption-search.enabled`, `captions.enabled`, `collections.enabled`, `gallery.enabled`, `gallery.prints`, `postcards.enabled`, `contest.enabled`, `admin-photos.enabled`, `rankings.enabled`, `tutorial.enabled`. A switched-off feature answers "This feature is switched off on this server."; `/snapshot search` with `album.enabled` off names that switch; photos, albums, captions, collections, the gallery, postcards and contests stay saved.

## Placeholders

With Vystorm Core 0.65.0 the plugin registers the namespace `snapshot` (server thread; empty while the feature is switched off): `photos`, `gallery_shown`, `gallery_max`, `gallery_likes`, `collections`, `contest_running`, `contest_theme`, `contest_ends_minutes`, `contest_entries`, `camera_cooldown`. Examples: `%vystorm_snapshot_photos%` (photos in the player's album) and `{snapshot:contest_theme}`. `/vadmin placeholders snapshot` lists them.

## Rankings (1.21.0)

With Vystorm Core 0.67.0 or newer the plugin offers two rankings that Vystorm Boards 1.21.0 or newer can show on a board and that every text with Vystorm placeholders can use. Both are counted from the album and the gallery the plugin already saves, so they are complete from the first start and list offline players too. Neither shows where a photo was taken.

| Source id | Counts | Needs |
| --- | --- | --- |
| `snapshot:photos` | Photos in the player's album, the same number as `%vystorm_snapshot_photos%` (a big photo counts one per map) | `album.enabled` |
| `snapshot:likes` | Likes on the photos the player shows in the gallery | `gallery.enabled` |

Placeholders (`<key>` is `photos` or `likes`, `<n>` is 1 to 100): `%vystorm_snapshot_top_<key>_<n>_name%`, `%vystorm_snapshot_top_<key>_<n>_value%`, `%vystorm_snapshot_top_<key>_<n>_raw%`, `%vystorm_snapshot_top_<key>_<n>_uuid%`, and for the viewer `%vystorm_snapshot_rank_<key>%` and `%vystorm_snapshot_value_<key>%`. Short form in Vystorm texts: `{snapshot:top_photos:1:name}`, `{snapshot:rank_likes}`. A board in Vystorm Boards:

```yaml
elements:
  - {type: text, text: "<gold>Most photos", x: 16, y: 12, size: 22}
  - {type: top, source: "snapshot:photos", x: 16, y: 48, rows: 10}
```

`rankings.enabled: false` removes both rankings at the next `/snapshot reload`. `/vadmin placeholders rankings snapshot` lists them. On a Core older than 0.67.0 the plugin runs as before and offers no rankings; it still needs Vystorm Core 0.66.0 or newer.

## Configuration

```yaml
camera:
  menu-key: true            # F with the camera in hand opens the camera menu
styles: [color, black-white, sepia, vintage, noir, vivid]
frames: [none, white, black]
captions:
  max-length: 80           # caption limit in Unicode characters, clamped to 1–200
gallery:
  enabled: true
  prints: true              # shift-click in the gallery gives a print
  max-per-player: 20        # 0 = no limit
```

## Building

`./gradlew build` → `build/libs/VystormSnapshot-<version>.jar`


## Compatibility and verification

All Snapshot features remain available on Paper 1.20.6, including the chest menus, photos, captions and gallery. The flash uses the uncoloured particle on older servers. Materials configured as the camera that do not exist on the server fall back to the spyglass, and unavailable film materials to paper (only `none` makes photos free); newer mobs and blocks naturally appear only on servers that provide them. Core's inventory adapter detects the runtime API shape without parsing server versions.

Build with JDK 25 and `-PvystormCoreJar=<path-to-Core-0.88.0-or-newer.jar>`; all Java sources target release 21. `check` includes `compat1206` (compiles main sources against only the old API and its libraries plus Core) and `compat1206Test` (runs the compatibility tests against those libraries using the shipped main classes). Set `-Ppaper1206Libraries=<libraries-directory>` to override the default `<home>/source/tools/smoke-1206/libraries`. These checks use local jars and work offline once the normal build dependencies are cached.

## Private photo collections

Create named collections with `/snapshot albums create NAME`, add one of your own held photographs with `/snapshot albums add NAME`, and browse them through `/snapshot albums` or the Core menu. A multi-map photograph occupies one album entry; printing returns the whole photograph using the existing film/paper rules. The original `/snapshot album` library remains available.

Collections start private. Owners can edit the title, explicitly share with a known player, revoke that access, remove individual photos or delete the collection. Every viewing and printing action rechecks access, including menus opened before revocation. Revoking access does not remove previously printed items. Photos themselves are retained when deleting a collection.

Data is stored atomically in `photos/collections.yml`. Limits: 20 collections per owner, 200 photographs per collection and 32 readers. A failed save leaves existing access unchanged; malformed data is retained and editing disabled. All new messages support English, German, Simplified Chinese, French, Brazilian Portuguese, Italian and Russian.

## License

Copyright (c) 2026 Esoren / Vystorm

Versions after 1.17.1 are licensed under the GNU General Public License v3.0 (GPL-3.0), see [LICENSE](LICENSE).
Version 1.17.1 and earlier were released under the MIT License ([LICENSE-MIT-until-1.17.1.txt](LICENSE-MIT-until-1.17.1.txt)) and stay available under those terms.

### Photo pickup and sharing

Open your album after making inventory space to collect waiting prints. `/snapshot camera pickup` also collects prints and refundable film. A second shutter press cancels a queued shot or countdown. The camera describes the format and film cost for its current holder.

Use `/snapshot camera swap-menu` to toggle the F-key shortcut, `sneak-selfie` to toggle the crouch gesture, or `selfie-mode` to switch the lens explicitly. These preferences stay with the player. Hold a photo and use `/snapshot camera location` to preview its coordinates and change whether new shared copies show them. Use `like-alerts` and `contest-news` under the same command to change notifications.

Use `/snapshot postcards inbox` for pickup on demand or `auto` for immediate delivery. Use `block PLAYER` or `unblock PLAYER` to change sender permissions. Sneak and right-click a postcard from a wall photo to preview the full picture.

### Photo administration

- `/snapshot status storage` reports the map count and total PNG size. Append a map ID to preview a wall’s tiles and references. Append `archive` after the ID to move the originals to `photos/archive/`. Archived prints still render and their album metadata stays available.
- `/snapshot reload album` and `/snapshot reload gallery` validate the repaired file before applying it. Restore the repaired data at its original path and retain your backup. Use `/snapshot reload map ID` to refresh a repaired PNG immediately.
- `/snapshot gallery release ID` releases a moderation hold. Players can then publish the picture again.
- `/snapshot capture WORLD X Y Z YAW PITCH WxH QUALITY PLAYER` sends the full set in wall order to the named online player.

## Support

Questions, bug reports and update news: [Vystorm Discord](https://discord.gg/U9DK6Huv7z)
