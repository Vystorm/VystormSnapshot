## 1.30.0 — 2026-12-27

- New languages: Dutch, Polish, Indonesian, Japanese, Korean, Turkish, Vietnamese and Greek. All texts are translated, 16 languages in total. Players get the language of their Minecraft client automatically or pick one with `/language`. Vystorm Core 0.92.0 has the same languages for its own menus and the language selection.

## 1.29.0 — 2026-12-26

- Needs Vystorm Core 0.91.0 or newer.
- YAML error handling now comes from Vystorm Core: a config.yml with a typo is still left as it is and reported with line and column, and `/snapshot reload album|gallery` still names the line and column of a typo and keeps the photos in use.

## 1.28.0 — 2026-12-23

- The album can open as an HTML screen (with Vystorm Core 0.90.0 or newer): your photos appear as the real pictures, six per page, big photos with their parts side by side, each with its date and caption. Buttons under each photo print one map or the whole photo, send it as a postcard and put it in the gallery; caption search and page buttons sit at the top and bottom. The buttons do exactly what the album menu does, with the same film cost and messages.
- With an older Core, a world filter (`/snapshot album WORLD`) or a client that cannot show the screen, the album menu opens as before. Switch: `album.html-screen` (on).

## 1.27.1 — 2026-12-22

- config.yml: every setting now has a short explanation in plain English, which the config editor (/vadmin config) shows as well. No setting, default or behaviour changed, and an existing config.yml is kept as it is.

## 1.27.0 — 2026-12-20

- Album (`/snapshot album`): each photo now starts with printing ("Print whole photo" for photos of several maps, then "Print this map"), followed by publishing and the postcard; "Choose tile" (it showed the chest hint "Shift + right-click to choose a tile") and taking a photo down from the gallery come last. The list line under a photo shows its date instead of your own name.
- Only the first action of a photo is highlighted; the other buttons are plain, and taking a photo down stays red. "Take down from gallery" is the button's name again; the number of likes you would lose is asked in the confirmation.
- Photo details leave out empty rows (a location the photographer keeps private), and "Photographer" is now "Taken by" so it is no longer cut off.
- Contest (`/snapshot contest`): "Vote" comes before "Preview photo", and "Enter a photo" is the highlighted button.
- Camera menu: shorter setting names (Format, Frame, Quality); the description under each setting still explains it.
- Photo albums (`/snapshot albums`): "Create album", "Select album photos" and "Share with a player" are highlighted as the main actions; "Add the photo in your main hand" is now "Add held photo".
- Contest, photo albums and sharing screens no longer show the line "Select an entry to see details and actions."
- Requires Vystorm Core 0.88.0 or newer.

## 1.26.0 — 2026-12-17

- Animals and monsters in photos are now their real models with Minecraft's own textures instead of coloured blocks: cow (temperate, warm and cold), mooshroom, pig, chicken, sheep in its wool colour (shorn sheep without wool), zombie, husk, drowned, zombie villager, skeleton, stray, wither skeleton, creeper, spider, cave spider, horse with its coat and markings, donkey, mule, skeleton and zombie horse, wolf (all variants, tame and angry), cat (all breeds), ocelot and villager with its biome and profession. Babies get their baby models where the game has them.
- Also as models: enderman and phantom with their glowing eyes, witch, slime (its jelly lets the face show through) and magma cube in their size, pillager, vindicator, evoker, iron golem, goat, fox (red and snow), bee (angry, with nectar), frog, axolotl, rabbit, llama and trader llama, polar bear, panda (all genes), turtle, squid and glow squid, blaze, ghast, piglin, piglin brute, zombified piglin, hoglin, zoglin, strider, warden, allay, sniffer, camel, armadillo, breeze and wandering trader.
- Mobs without a model (guardian, ravager, snow golem, parrot, fish and others), and every mob while `textures.zip` has no mob textures, are no longer solid blocks: they are a soft cloud of particles in their colours, thick in the middle and thin at the edge, so the background shows through. A mob looks the same in every photo.
- The mob textures come from the same `textures.zip` as the block textures. Nothing from Minecraft is in the plugin. A `textures.zip` downloaded by an older version of Snapshot has no mob textures, so it is downloaded again once (only when the download from Mojang is on); a `textures.zip` you made yourself from a client jar already has them. Without mob textures every mob is such a cloud.
- Switch: `rendering.mob-models` (default `true`), listed in `/vadmin features` as "Mob models"; `false` brings back the coloured blocks for every mob. The console start line says how many mob textures were loaded.
- Photos take about as long as before. A frame filled with one mob costs a few milliseconds more.
- Inside: the code is split into smaller parts by feature, the way Vystorm Core is. Apart from the points above, commands, permissions, configs and saved data stay the same.
- Requires Vystorm Core 0.88.0 or newer.

## 1.25.1 — 2026-12-16

- Runs on Folia: photos develop on the thread of the place the camera stands in; rays that reach a part of the world run by another thread end there and show the sky, and only the entities of that part are in the picture.
- Requires Vystorm Core 0.88.0 or newer.

## 1.25.0 — 2026-12-15

- Photos show block surfaces right after install, with no setup. When `textures.zip` is missing, Snapshot now draws its own block textures: stone grain, cobblestone, ore specks, planks, bark with rings on log ends, leaves, bricks, stone bricks, tiles, sand, gravel, dirt, grass, wool, concrete, glass, water, lava, ice, layered stone and metal blocks. They are made by the plugin's own code from each block's map colour. Nothing is copied from Minecraft. With a `textures.zip`, its textures come first and the generated ones only fill in blocks it lacks. Switch: `rendering.generated-textures` (default `true`), listed in `/vadmin features` as "Own block textures".
- Minecraft's original textures in two clicks: `/vadmin`, Vystorm Snapshot, "Load Mojang textures". It shows the Minecraft EULA sentence and link, asks you to confirm, then turns on `rendering.vanilla-textures.download` and `accept-download` and starts the existing download. "Own textures" goes back: the download is switched off and the downloaded `textures.zip` is put aside in `cache/` (not deleted), so switching back to Mojang later needs no new download. A `textures.zip` you put there yourself is never moved. Command: `/snapshot textures mojang|own` (from the console `/snapshot textures mojang confirm`).
- The console start line names the active texture source (generated, your own `textures.zip`, or the download from Mojang), and `/snapshot status` says so too. Without `textures.zip` the console no longer warns at every start and admins no longer get the "textures missing" hint while the generated textures are on.
- The generated textures look closer to the game: stone and gravel are brighter, deepslate is darker and layered, ores show clear clusters of the mineral, hay bales have straws and bindings, sand and sandstone have grain and bands, grass and leaves have more depth, planks have board seams, bricks light mortar, and mossy or cracked blocks show their moss and cracks. New patterns for lanterns, torches, glowstone and other lights, bookshelves, crafting tables, furnaces (front lit while burning), chests, doors, trapdoors, flowers and crops.
- Light sources glow in photos: lanterns, torches, glowstone, shroomlights, froglights, end rods, lava and fire stay bright in a dark cave, with any texture source.

## 1.24.4 — 2026-12-12

- Fine, Finer and Finest photos: smooth areas next to an edge (water below the horizon, sky beside a tree) no longer get stray dots or a second, shifted line from the dithering of the edge; they keep their one nearest map colour, as in Normal photos.
- Photos are calmer by default: `photo-quality.dithering` is now `false`, so Fine, Finer and Finest photos use the nearest map colour for every pixel and no longer show grain inside block textures. Colours stay as close to the game as before. Set it to `true` for the old fine grain. Existing configs keep their value.

## 1.24.3 — 2026-12-10

- Everything is on by default again (with Vystorm Core 0.85.0 or newer): a new install starts with all features on, exactly as shipped, and there is no "click to set it up" line any more. Switch off what you do not want in `/vadmin features VystormSnapshot` or in the setup wizard (`/vadmin setup VystormSnapshot`), which is now optional. Noisy chat messages are off by default. A server that installed this plugin with Core 0.84.0 and never changed it gets its features switched on once when Core 0.85.0 starts; anything you chose yourself stays as it is.
- Photo contest results are no longer announced in chat to every camera user on new installs (`contest.public-results`, also when the key is missing); entrants and players who subscribed to contest news still get them.

## 1.24.2

- Requires Vystorm Core again (the no-Core Lite mode was removed).

## 1.24.1 — 2026-12-06

- Original prints and reprints that do not fit wait for pickup. Opening the album or joining again collects available prints. Paid renders interrupted by a restart return their film.
- The shutter reserves space for timed photos. Press it again to cancel a countdown or leave the waiting list. Longer renders show progress.
- Contest votes, entries and awards now depend on a successful save. Removing a gallery photo withdraws its contest entry, and offline winners can collect their XP on return.
- Album browsing groups wall photos and lets the photographer choose a tile. New walls label each tile with its dimensions and position.
- Postcard allowances survive restarts. Collecting several cards plays one sound and leaves the greetings on the cards.
- Moderators can hold gallery photos with a reason and release them later. Coordinates are private on shared copies until the photographer opts in.
- Staff can preview archival by map ID, archive a wall, and validate repaired albums and galleries.

## 1.24.0 — 2026-12-03

- Lite cameras now use the same Fine sampling and gentle sky dithering as the full camera default. Lite also loads the server's configured local block texture pack in the background when block textures are enabled.

- Calmer skies in photos. The dithering now spreads colour error only where the picture itself has detail (block textures, edges, leaves). Smooth areas such as a clear sky, which the map palette cannot show exactly, get clean colour steps instead of coloured speckles; textures stay as sharp as before.

- Open your Album with `/vsnapshot`, filter photos by saved world or caption, collect waiting postcards, and return to Community. The Album and Community show the current contest and time left. Collections and caption search follow the server switches.
- Contest chests now page through every entry and eligible photo. Taking a photo down shows the likes it will lose and asks for confirmation. Ending a contest early also requires confirmation.
- Postcards with unavailable maps stay queued for another attempt. Camera format suggestions respect each player's permissions. Admins can open a Capture form in `/vadmin` with their position and facing filled in.
- Players can now craft a camera and take single-map photos even when Vystorm Core is missing or older than 0.66.0. Photos still work in item frames and survive restarts. Install or update Core to use camera settings, albums, galleries and multi-map photos.

## 1.23.0 — 2026-11-29

- Finer photos. A map always has 128×128 pixels in the map colours, so a photo cannot get more pixels on one map; the camera now looks at every pixel more closely instead. New photos are taken in **fine** quality by default: two rays per map pixel, and up to 2×2 where they hit different things (a roof edge against the sky, leaves, fences), averaged in linear light. Edges against the sky and between blocks are smoother, leaves and thin things break up less, and block textures far away are averaged instead of showing one random texel, so distant ground and forests no longer glitter.
- The colours are then matched to the map palette with a gentle dithering: haze, dusk and soft shadows become a fine grain instead of a few hard colour bands. Where the palette has no colour close to the sky (a pale sky lies between blue, lavender and white) the grain stays light on purpose. `photo-quality.dithering: false` switches it off.
- The camera menu has a new **quality** choice (chest menu: a fifth row; Vystorm screens: a new setting): Normal, Fine, Finer and Finest. Normal takes exactly the photos of 1.22.0 and before (one ray per pixel, nearest colour). Finer and Finest look up to 3×3 and 4×4 times inside a pixel; on single maps the difference to Fine is small and they take 1.5 to 2 times as long. The camera lore names the quality.
- Bigger formats: up to 8×8 maps (1024×1024 pixels). The default `formats` list for new servers adds 3x3, 4x3, 4x4, 6x4, 6x6, 8x6 and 8x8. Formats with more than 16 maps need the new permission `vystormsnapshot.format.large` (ops have it); `big-photos.max-maps` sets that limit. Each map still uses one film. Your existing `formats` list is kept: add the new sizes there if you want them.
- Photos still develop a little every tick, now with a time limit: `render-milliseconds-per-tick` (default 5 ms of the 50 ms of a tick, for all photos together) next to `rows-per-tick`. A finer or bigger photo takes longer instead of slowing the server. Measured on a Purpur 26.3 test server: a 1×1 photo is ready after about 0.9 to 1.4 s in fine quality (normal 0.7 s, as before), a 4×4 photo after 11 to 20 s in fine quality, and the server tick grew by about 4 ms while photos developed (1.22.0: about 8 ms, and up to 1.5 s in the tick a 4×4 photo was saved).
- Fixed: a big photo stopped the server for a moment when it was finished, because every map was written to disk and `photos/album.yml` was rewritten once per map in that one tick (a 6×6 photo: about 2 seconds, a 4×4 photo: up to 1.5 seconds). The PNG files are now written by a background thread and the album once per photo; finishing a 6×6 or 8×8 photo now costs a few milliseconds. On stop the plugin waits for photos still being written.
- `photo-quality.max-samples-per-photo` (default 1048576) caps one photo: a big photo whose worst case would need more rays is taken one quality lower, and the player is told in the action bar. With the defaults, fine quality reaches up to 4×4 maps, finer up to 3×2, finest up to 2×2; bigger photos drop to the next level that fits, 6×6 and 8×8 are taken in normal quality.
- `/snapshot status` shows the quality settings and, for the last five photos, the format, quality, rays, the server time they cost, the ticks and the seconds until they were ready. `/snapshot capture WORLD X Y Z YAW PITCH [WxH] [quality]` takes an admin photo in any quality.
- Fixed: on Purpur 26.3 the opt-in texture download was refused because the server version "26.3.build.2659-alpha" was read as "26.3.build.2659", which Mojang's version list does not know. Only the leading game version ("26.3") is used now.
- Block textures are read a little faster: a block's model faces are prepared once instead of for every ray. Normal-quality photos are pixel for pixel the same as before.
- New switch `photo-quality.enabled` (listed in `/vadmin features` in seven languages). Off, every photo is taken in normal quality and the choice is hidden. All new texts are in all seven languages. The new keys are added to your existing `config.yml` with their comments. Photos that already exist are not touched. Still runs with Vystorm Core 0.66.0 or newer.
- With Vystorm Core 0.74.0 or newer and Vystorm Protect, open **Plugins** in an area's Protect menu and deny **Photography** to stop players standing there from taking photos. This covers the camera, self-timer and player-issued capture command. Without this integration, photos work as before.

## 1.22.0 — 2026-11-27

- Album menu: the selected photo has a new button **Send as postcard** and a field for an optional greeting. The button opens Vystorm Core's player picker (online, nearby, recent, search) on Core 0.71.0 or newer, sends the card to the player you pick and brings you back to the album with the same photo; with an older Core it asks for the name in a text window. It does what `/snapshot postcard PLAYER [greeting]` does, with the same limits and messages, and you no longer have to hold the photo.
- The selected photo also has a **Caption** field: what you type is saved for the whole photo, as with `/snapshot caption TEXT`, without holding a print. An empty field removes the caption.
- In the chest album (Spigot, Paper 1.20.6, screens off) press Q on a photo to send it as a postcard (player picker or name, then the greeting) and Ctrl+Q to edit its caption; the photo lore names both keys. Before, Q on a photo reprinted it like a left-click; with postcards switched off or without `vystormsnapshot.postcard` it still does.
- The postcard button shows for players with `vystormsnapshot.postcard` while `postcards.enabled` is on, the caption field while `captions.enabled` is on. All commands stay as they were. Still runs with Vystorm Core 0.66.0 or newer; `config.yml` and the data files are unchanged.

## 1.21.0 — 2026-11-22

- Rankings for boards: with Vystorm Core 0.67.0 or newer and Vystorm Boards 1.21.0 or newer, a board can show the players with the most photos (`snapshot:photos`) and with the most likes in the gallery (`snapshot:likes`), for example `{type: top, source: "snapshot:photos", rows: 10}` with a `text` element above it as the heading. Both rankings are counted from the album and the gallery the plugin already saves, so they are complete from the first start and list offline players too. They never show where a photo was taken.
- The same rankings work as placeholders in every text that shows Vystorm placeholders: `%vystorm_snapshot_top_photos_1_name%`, `%vystorm_snapshot_top_photos_1_value%`, `%vystorm_snapshot_rank_likes%` and more, listed in the README. `/vadmin placeholders rankings snapshot` shows them with their names in seven languages.
- New switch `rankings.enabled`, on by default and listed in `/vadmin features` in seven languages. Off, the rankings are removed at the next `/snapshot reload`. With `album.enabled` off there is no photo ranking, with `gallery.enabled` off no like ranking.
- The plugin still runs with Vystorm Core 0.66.0 or newer. On a Core older than 0.67.0 it offers no rankings and everything else works as before.
- The plugin can now fetch the block textures from Mojang itself, so you no longer have to build `textures.zip` by hand. It is off by default and needs two new keys in `config.yml`: `rendering.vanilla-textures.download: true` and `rendering.vanilla-textures.accept-download: true`. Setting the second one means you accept the Minecraft EULA (https://www.minecraft.net/eula). Nothing is downloaded unless both are true. The new keys are added to your existing `config.yml` with their comments.
- With both keys on, the plugin downloads the official client jar of your server's Minecraft version once (about 40 MB, over HTTPS from Mojang's hosts only, checked against Mojang's SHA-1), writes the block textures, block models and blockstates into `plugins/VystormSnapshot/textures.zip` (about 2 MB) and deletes the jar again. This runs in the background at start and on `/snapshot reload` when `textures.zip` is missing or the server's Minecraft version changed. The console shows the size, the progress and the result. Mojang's textures stay on your server.
- A `textures.zip` you made yourself is never overwritten. The plugin marks its own zip with `textures.source.json` and only replaces that one.
- If Mojang does not list your server's Minecraft version, nothing is downloaded and the console says so. `rendering.vanilla-textures.version` takes another listed version or `latest-release` (default `auto`, the server's version).
- A failed download names its reason in the console and is tried again after 30 seconds, 5 minutes and 30 minutes, then at the next start or `/snapshot reload`. `/snapshot status` shows the state of the download in all seven languages, and the hint about missing textures now names the two keys. The switch is listed in `/vadmin features` as "Block textures from Mojang".
- New `/snapshot status` for admins (permission `vystormsnapshot.admin`, all seven languages). It shows whether block textures are loaded and how many, or that `textures.zip` is missing and the exact path where it has to go, and whether player skins are on, how many are cached and the last failure with its reason.
- Missing block textures are no longer easy to overlook. The console now warns at every start while `textures.zip` is missing (before: one info line), and an admin who takes a photo while it is missing gets one hint per session with the exact path. The plugin still ships no Minecraft assets: copy a `textures.zip` from your own Minecraft client as described in the README.
- Player skins that fail to load are no longer dropped without a word. Before, one failed download (for example a timeout to textures.minecraft.net) left that player as a plain coloured figure in every photo until they rejoined, and nothing said why. Now the console names the reason once (the same kind of failure at most once an hour, never once per photo), and the plugin tries again after 30 seconds, then after 2, 10 and 30 minutes and then every hour.
- `/snapshot reload` now also asks again for the skins of all online players at once, so a fixed connection or a changed skin shows in the next photo.
- Skin downloads wait up to 5 seconds for a connection and for the answer (before: 3 seconds).

## 1.20.2 — 2026-11-21

- Fixed on Spigot: `/snapshot postcard <player>` failed with an internal error (NoSuchMethodError in the console) and sent nothing. It looked the player up with a Paper-only method that Spigot does not have. The lookup now goes through Vystorm Core, which works on Spigot too. Broken on Spigot since postcards came in with 1.16.0; Paper and Purpur were not affected.

## 1.20.1 — 2026-11-20

- Faster start on servers with many photos: the plugin no longer reads and decodes every PNG in `photos/` when the server starts. A photo is read the first time a player sees its map after a restart.
- Less memory: photos nobody looks at during an uptime are not held in memory, and after a photo is drawn on its map the plugin lets go of its own copy of the pixels. The map keeps the picture.
- Photos look the same as before. Nothing changes in `photos/` or `album.yml`, so you can go back to 1.20.0 at any time.

## 1.20.0 — 2026-11-20

- Fixed: a `config.yml` with a YAML mistake is no longer overwritten. The plugin leaves the file as it is, names the line and column of the mistake in the console and in the answer of `/snapshot reload`, and keeps the last working settings (at start: the default settings) until you fix it.
- `/vadmin features` shows every switch of the plugin with a readable name in the admin's language, for example "Player skins" and "Camera menu on the F key", instead of a name built from the config key such as "Rendering › Player skins".
- `/snapshot search` with `album.enabled` off stays in help and tab completion and answers "This needs “Album” (album.enabled), which is switched off on this server." Before, it disappeared and typing it gave "unknown subcommand".
- The camera menu shows the camera settings as a list on Vystorm Screens: "Film style", "Photo size in maps", "Frame around the photo" and "Self-timer" each stand on one row with the chosen value on the right and a one-line description below, in all seven languages. A click picks the next value, a right click the previous one. Before, every setting had its own tab. Players without screens see the menu as before.
- Fixed: on Vystorm Screens a click on a camera setting ("Photo size in maps", "Film style" ...) answered "You lack permission for this." The screen hides your hand while it is open, so the plugin now changes the camera you held when you opened the menu. "Add the photo in your main hand" in a collection uses the photo you held when you opened the screens, too.
- README: names the platforms the plugin was tested on (Paper and Purpur 26.2, Paper 1.20.6, Spigot 26.2).
- Requires Vystorm Core 0.66.0 or newer. Update Core before you update this plugin.

## 1.19.0 — 2026-11-18

- Requires Vystorm Core 0.65.0 or newer. Update Core before you update this plugin.
- Every feature can now be switched on and off in `config.yml`. All switches are on by default, so a server that updates keeps working as before; the new keys are added to your existing `config.yml` with their comments. Each switch is listed in Core's `/vadmin features` with a one-line description in seven languages and applies at once, without a restart (only `tutorial.enabled` needs one).
  - The whole plugin: `camera.enabled`. Off: the camera takes no photos and opens no menu, and every `/snapshot` command except `reload` is switched off. Photos already taken keep showing.
  - Taking photos: `film-cost.enabled` (off: photos are free), `saved-photos.enabled` (off: new photos are not written to disk and show only until the next restart), `big-photos.enabled`, `camera-menu.enabled`, `film-styles.enabled`, `photo-frames.enabled`, `self-timer.enabled`, `telephoto.enabled`, `block-textures.enabled`.
  - Keeping photos: `album.enabled`, `caption-search.enabled`, `captions.enabled`, `collections.enabled`.
  - Admin tools: `admin-photos.enabled` (`/snapshot capture` and `/snapshot give`).
  - Tutorial: `tutorial.enabled` (needs a restart).
  - Keys that already existed keep their names and are now listed as switches too: `camera.craftable`, `camera.menu-key`, `selfie`, `show-location`, `rendering.player-skins`, `gallery.prints`.
- A switched-off feature answers one shared message, "This feature is switched off on this server.", in all seven languages (new language key `feature-off`), its subcommands are hidden from help and tab completion, and its menus and buttons are closed. Photos, albums, captions, collections, the gallery, postcards and contests stay saved and work again when the switch is back on.
- Tab completion and help follow a switch at once, without registering the command again.
- Placeholders: the plugin registers its values with Vystorm Core under the namespace `snapshot`: photos in the album, photos and likes in the gallery and the gallery limit, collections, the running contest with theme, minutes left and entries, and the camera cooldown. Examples: `%vystorm_snapshot_photos%` (photos in the player's album) and `{snapshot:contest_theme}`. `/vadmin placeholders snapshot` lists them. A value of a switched-off feature is empty.
- Faster: a click in a chest or another block container no longer copies its block state to check whether it is the contest menu.
- The off messages of postcards and contests are now the shared message. README: postcards are in the command and permission tables, and the compatibility line says what the build checks.

## 1.18.0 — 2026-11-17

- Requires Vystorm Core 0.64.0 or newer. Update Core before you update this plugin.
- The order in which Vystorm plugins react to the same event is now set in one place, Vystorm Core (`event-order` in Core's `config.yml`).
- A damaged `postcards.yml` or `contest.yml` is now set aside instead of being overwritten by the next save.
- License: GPL-3.0 from this version. Earlier versions stay under the MIT License.

## 1.17.1 — 2026-11-16

- Tab completion for `/snapshot albums`: the first word now suggests the available actions (create, open, add, title, share, unshare, delete).

## 1.17.0 — 2026-11-15

- Rebuild camera settings, photo album/search, gallery, contest entries and picker, private collections, collection photos and sharing as Core Panels with selection, paging and confirmed print/removal actions.
- Keep all previous chest menus as fallbacks for older Core or unavailable Panels. No item-moving menus require a chest-only interface.
- Add panel labels in all seven languages and retain existing photo, printing and access rules.

## 1.16.0 — 2026-11-12

- Postcards: hold a photo and use `/snapshot postcard <player> [greeting]` to send a copy with a short greeting. Online players get it at once; offline players receive it on their next join, with a note in the Vystorm Core inbox. `/snapshot postcards` collects cards that did not fit into the inventory. Ten cards per player per day by default (`postcards.per-day`), also in the first-run setup; permission `vystormsnapshot.postcard`.

## 1.15.0 — 2026-11-11

- Photo contest: admins start one with `/snapshot contest start <hours> <theme>`. Players enter one of their gallery photos and vote once per photo (not for their own) in `/snapshot contest`. When time is up the most-voted photo wins (earlier entry on a tie); everyone is told, a Core news post goes out and the winner gets XP or your reward commands (`contest.*`). `/snapshot contest end` closes it early.

## 1.14.0 — 2026-11-11

- Short tutorial in the main menu (/vmenu → Tutorials) in all seven languages.
- /snapshot without arguments opens your album.

## 1.13.0 — 2026-11-10

- First-run setup: when the plugin is installed for the first time, admins answer a few questions or take the recommended settings, with a preview before anything is saved (needs Vystorm Core 0.54.0 or newer).
- All settings, including extra configuration files, appear in Core's new `/vadmin config` menu.

## 1.12.0 - Private photo collections

Create named collections with `/snapshot albums create NAME`, add one of your own held photographs with `/snapshot albums add NAME`, and browse them through `/snapshot albums` or the Core menu. A multi-map photograph occupies one album entry; printing returns the whole photograph using the existing film/paper rules. The original `/snapshot album` library remains available.

Collections start private. Owners can edit the title, explicitly share with a known player, revoke that access, remove individual photos or delete the collection. Every viewing and printing action rechecks access, including menus opened before revocation. Revoking access does not remove previously printed items. Photos themselves are retained when deleting a collection.

Data is stored atomically in `photos/collections.yml`. Limits: 20 collections per owner, 200 photographs per collection and 32 readers. A failed save leaves existing access unchanged; malformed data is retained and editing disabled. All new messages support English, German, Simplified Chinese, French, Brazilian Portuguese, Italian and Russian.

## 1.11.0 - Spigot and CraftBukkit compatibility

- Require Vystorm Core 0.51.0 or newer.
- Use portable spyglass detection and live player profiles, retaining the existing rendering and photo data.
- Validation: 83 automated checks (0 skipped), plus combined startup, listener registration and Core diagnostics/help on official Spigot26.3 and CraftBukkit26.3.

## 1.10.0 (2026-11-06)

- Add complete French (`fr`), Brazilian Portuguese (`pt_br`), Italian (`it`) and Russian (`ru`) language bundles. Minecraft client locales and the Core language selector choose them automatically.
- Validate packaged language keys, placeholders, formatting and tutorial coverage in server-loader tests.

## 1.8.0 (2026-11-05)

- Add `/snapshot search TEXT` to find your own photos by caption, with literal case-insensitive matching, paging and the existing reprint/gallery actions. Includes English, German and Simplified Chinese commands and titles.
- Preserve malformed album records when adding photos. A malformed `photos` root stays unchanged and disables saving until restart. Invalid entries remain unavailable and must be repaired; new entries cannot overwrite their map IDs.

## 1.7.0 (2026-11-03)

- Runs on Paper 1.20.6 – 26.x. Java 21 bytecode; plugin API minimum is now 1.20.6. Use the Java runtime required by your Paper server.
- Requires Vystorm Core 0.48.0+: camera, album and gallery menus use Core's feature-detected inventory compatibility adapter for the class/interface change in InventoryView.
- No Snapshot features disabled on older servers. The flash falls back to an uncoloured particle; unavailable camera materials fall back to the spyglass and unavailable film materials to paper. Mobs and blocks added later are only available on newer servers.
- Offline `compat1206` compilation and compatibility tests with both API generations are part of `check`.

## 1.6.0 (2026-11-03)

- **Photo captions**: hold one of your photos and use `/snapshot caption [text]` to set or clear a persistent caption. Any tile updates the whole big photo. Captions appear in the album, gallery and future reprints, and immediately on the held print. Only the photographer can edit them; text stays plain, with Unicode support and a configurable character limit (`captions.max-length`, default 80, added to existing configs). Stored atomically in `photos/album.yml`; failed saves leave the old caption intact. Uses `vystormsnapshot.use`, with English, German and Simplified Chinese commands and messages.

## 1.5.0 (2026-11-02)

- **Album world filter**: `/snapshot album [world]` shows only your photos from that world, newest first. Tab completion suggests worlds from your own saved photos, including unloaded worlds. The filter stays active when changing pages or publishing a photo; omit the world to see the full album. Uses the existing `vystormsnapshot.use` permission, no new configuration.

## 1.4.0 (unreleased)

- **Self-timer**: pick 3 or 10 seconds in the camera menu (swap-hand key with the camera, or `/snapshot camera`), click, and step into the picture. The camera stays where you clicked, counts down with ticks and an action-bar countdown, then takes the photo from there – with you in it. Film and cooldown work as for a normal photo; the setting stays on the camera and shows in its lore. Config `timers` (default `[0, 3, 10]`, at most 30 seconds; `[0]` hides the choice).

## 1.3.0 (unreleased)

Needs Vystorm Core 0.45.0.

- Simplified Chinese (zh_cn) translation.
- `/snapshot` now runs through Vystorm Core's command system: subcommands, help, tab completion and error messages in the player's language (`/snapshot galerie`, `/snapshot kamera`, `/snapshot 相册` work next to the English names for everyone), a clickable `/snapshot help` (`hilfe`, `帮助`), a "did you mean" for typos and an entry in `/vhelp`. New localized root commands `/schnappschuss` (German) and `/相机` (Chinese) from the language files (`commands.snapshot.*`); which languages are active is set server-wide in Core (`commands.localized-aliases`). `/snapshot` and every English subcommand stay, also from the console. The command is no longer declared in plugin.yml.

## 1.2.0 (2026-10-30)

- Camera menu with film styles and frames: press the swap-hand key (F) with the camera in hand (or `/snapshot camera`) to pick a film style (color, black & white, sepia, vintage, noir, vivid), the photo format and a frame (none, white instant-photo frame, black) with one click, plus shortcuts to the album and the gallery. The settings stay on the camera and show in its lore. Config: `camera.menu-key`, `styles`, `frames`.
- Photo gallery: right-click a photo in the album to put it on show (big photos count as one). `/snapshot gallery` (also in `/vmenu` → Community) shows the photos of all players, newest or most liked first; click to like (the photographer gets a notice), shift-click for a print, shift-right-click to take your own photo down (moderators: any photo). With Vystorm Core 0.43.0 the player menu (sneak + right-click a player) gets a "Photos by …" entry; `/snapshot gallery <player>` does the same. Stored in `photos/gallery.yml`. Config: `gallery.enabled`, `gallery.prints`, `gallery.max-per-player`; permissions `vystormsnapshot.gallery` (everyone) and `vystormsnapshot.gallery.moderate` (op).
- The album and the gallery are also in the Vystorm Core main menu (`/vmenu` → Community).

### Fixed

- Album hint now says "Left-click to reprint": with the gallery on, right-click puts a photo on show instead of reprinting it.
- An unreadable `photos/gallery.yml` (for example after a hand edit with a YAML error) loaded as an empty gallery and was then overwritten by the next like or publish, so all exhibits and likes were lost. The file is now moved aside as `gallery.yml.broken-<date-time>`, the console explains how to restore it and the gallery stays off (read-only, players get a notice, moderators the file name) until the next restart.
- The same for `photos/album.yml`: an unreadable album loaded as empty and the next photo overwrote it, so all players lost their album (and with it the photo credits). The file is now moved aside as `album.yml.broken-<date-time>`, the console explains how to restore it and the album is not saved again until the next restart.
- Every like click rewrote the whole `gallery.yml`. Changes are now collected and written atomically at most every 10 seconds and on shutdown.

## 1.1.0 (2026-10-29)

- Album pages: players with more than 54 photos now see all of them; the album switches to pages of 45 with arrows in the bottom row (before, only the newest 54 were shown).
- Reprint whole big photos: shift-click any part of a 2x1, 2x2 … photo in the album to reprint all of its maps at once (one paper per map); a normal click still reprints just that map.

## 1.0.1 (2026-10-28)

- Registers itself for the Vystorm Core update check (Core 0.40.2+); older Cores are unaffected.

# Changelog

## 1.0.0 (2026-10-28)

- First release: craftable camera, photos as maps rendered over ticks with face shading, block and sky light, day/night sky, distance haze, see-through glass, mobs and players; PNG storage restored after restarts; film cost, cooldown, parallel limit; `/snapshot give|capture|reload`; English and German messages.
- Built on Vystorm Core: Core language system (`lang/en.yml`, `lang/de.yml`), in-game config editor (`/vadmin config`), Core task groups and atomic file writes.
- Photo formats over several maps (`/snapshot format`), photo album with reprints (`/snapshot album`), selfie when sneaking, telephoto through the spyglass, flash in the dark, location in the lore, `capture` with a format.
