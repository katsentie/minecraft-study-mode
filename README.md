# Minecraft Study Mode

A client-side Fabric mod for Minecraft 26.3 that asks a study question each time you die. Your hotbar moves to the middle of the screen and becomes the answer slots: press 1 to 9 to answer. Longer answers are typed into a chat-style bar. Hearts show how well you know the card, hunger shows your progress on everything you're studying, and the XP bar is the timer.

Works for any subject. No AI is needed. If one is found on your computer, Study Mode can use it to draft cards and grade typed answers.

## Build

Needs JDK 25 and internet access to Maven Central and maven.fabricmc.net.

```
./gradlew build
```

The mod jar is `mod/build/libs/minecraft-study-mode-0.1.0.jar`. It already contains the study logic and the local server, so it's the only file you need.

To build and test only the parts that don't need Minecraft:

```
./gradlew -PcoreOnly :core:test :server:test
```

## Install

1. Install Fabric Loader for 26.3 and Fabric API.
2. Put `minecraft-study-mode-0.1.0.jar` in your `mods` folder.
3. Start the game. Study Mode starts a small helper on your computer (127.0.0.1 only) using the same Java as Minecraft. It stops when the game closes.

Your data lives in `config/recall/`:

- `state.json`: your cards and progress.
- `decks/`: drop flashcard files here (`.json`, `.csv`, `.tsv`, `.txt`, or an Anki `.apkg`). They're read at start and from the book's Settings page.
- `export/`: CSV files from Export CSV.
- `server.log`: look here if the book says it's still starting.

A small sample deck (Spanish and science) is added the first time.

## Keys

- **B:** open the Study Mode book (contents, checklists, import, settings).
- **Turn Study Mode on or off:** no key until you set one in Controls. The book's Settings page has the same switch.

During a card: 1 to 9 (or scroll and click) picks an answer (or say it, with Answer by: Voice), Enter submits a typed answer, and holding Sneak for a second skips the card. Esc closes the card without recording anything. After a miss, the right answer lights up and stays until you press a key. You respawn when the card closes.

## Cards get harder as you learn them

Every card starts easy and steps up:

1. Pick the right answer from 2.
2. Pick it from all of them (up to 4).
3. Type it (typed cards only).

A right answer moves the card up a step and a wrong one moves it back. A typed card's wrong options are borrowed from other cards in the same subject. Easy steps count for less: getting a card right from 2 choices won't fill its hearts the way typing it will.

What the bars on a card mean: **hearts** show how well you know this card (empty = new). **Hunger** is your progress on everything you're studying: each card counts for how far it has stepped up and how many hearts it has, so the bar fills as the whole set goes from new to known. The **XP bar** is the timer, with the seconds left as the level.

## Commands

- `/studymode book`: gives you a Study Book item in single player (using it opens the book). On a server it opens the book.
- `/studymode study <subject>`: only ask that subject (part of the name is enough). `/studymode study all` brings every subject back. Each subject's page in the book also has an on/off switch.
- `/studymode toggle`: switch Study Mode on or off.
- `/studymode settings`: the settings screen (cards editor, data folder and the rest are there).

Mod Menu's config button opens the settings screen, which also has the card editor.

## Settings worth knowing

When questions appear:

- **Mode: PvP** (the default) asks only when you die. **Survival** also asks before a villager trade or a workstation (crafting table, furnace, anvil, enchanting table, brewing stand, grindstone, stonecutter, loom, smithing and cartography tables) opens, at most once every 3 minutes. The trade or workstation opens when the card closes, whatever you answered. Sneak-clicking skips it.
- **Answer to respawn:** after you die, another card comes up until you get one right. Esc still leaves.
- **Close on teleport** (off by default): for minigames. When the next round starts after a death (you get teleported far, or leave spectator), the card closes so you can play.

Answering:

- **Answer by: Voice** (Windows): say the answer, or its slot number ("one", "two"...), into your default microphone. For typed cards, say the answer. Only that card's possible answers are listened for, and nothing is recorded. Keys still work.
- **Grading: AI** checks typed answers that don't match exactly, so a right answer in other words still counts. Exact matches are right at once without asking the AI.
- **Card animation:** off makes cards appear and go away instantly.
- **Book size:** Big draws the book as large as the window allows, whatever your GUI scale.

## Live editing

Deck files in `config/recall/decks` are watched: save a file and its cards update in game within a couple of seconds, while you play. A card keeps its progress as long as its question stays the same; cards you take out of the file are removed, and deleting a deck file removes all of its cards (and their progress). The sample deck only comes once: delete `sample-deck.json` and it stays gone. Pictures in `config/recall/images` reload the same way, and the book and card list refresh by themselves.

## Pictures and notes on cards

A card can name a picture (a PNG in `config/recall/images`), shown above the question: graphs, diagrams, long math. A card can also have a note, shown under the right answer after a miss. Set both in the card editor, or in a deck file with `"image": "graph.png"` and `"note": "..."`.

## Importing cards

Open the book, go to Import, and paste a set. Tab, comma, colon, dash, or alternating lines all work. Start with `# Name` on the first line to name the subject. Paste a single link instead to fetch a set from the web (pages that need a browser can't be read; copy the text instead). Press Check, then Add.

## AI (optional)

Study Mode looks for an AI in this order and uses the first it finds:

1. The Claude API. Sign in once with `ant auth login   # or set ANTHROPIC_API_KEY`, or put `anthropic_api_key=...` in `config/recall/recall-secrets.properties`. Never commit that file. If you run `ant auth login` from inside Claude Code and it warns that its own `/login` is expiring or has ended, run `/login` first.
2. Claude Code: on your PATH, from the Claude Code installer, or the copy that comes with the Claude desktop app. If it isn't signed in, the settings screen shows **Sign in to Claude for AI grading…**, which opens the sign-in in your browser; once that's done, Grading switches to AI by itself.
3. Ollama running on this computer.

With none found, everything AI-related is hidden and grading is automatic.

## Speedruns

Remove Study Mode for any run you submit. The off switch stops cards, but leaderboards expect the mod not to be installed.

## Status

- `core` (study logic) and `server` (local helper) build and their tests pass.
- The `mod` module has never been compiled with Fabric's tools or run in game. Fabric's Maven was blocked where it was written, so it was only type-checked against the decompiled 26.3 source. Expect small fixes on first build.
