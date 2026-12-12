# Recall: build plan

Recall (working name) is a client-side Fabric mod that asks you a study question each time you die. It works for any subject. You answer with your own hotbar keys, or by typing a longer answer in a chat box. Flashcard sets you already have can be imported, so no AI is needed. If you do have an AI, the mod finds it and uses it to make cards and check answers.

This file is a handoff for Claude Code. Build it in the phases below, in order. Each phase ends with something you can test. Mockups are in `mockups/`.

---

## 1. How it looks

Pure vanilla Minecraft. No new colors, panels, icons or fonts. The mod reuses the game's own HUD and screens and only changes where they sit and what they mean.

### The question

When a card comes up, the whole bottom HUD (hearts, hunger, XP bar, hotbar) slides up to the middle of the screen at 2x scale. The question shows above it in the title text spot.

| Mockup | What it shows |
| --- | --- |
| `mockups/1-question.png` | You died. The question is in title text. Answers sit in hotbar slots 1 to 4. Empty hearts mean you haven't learned this card yet. |
| `mockups/2-right.png` | Right answer. The selected-slot frame jumps to your pick, the other answers vanish, and hearts go up. |
| `mockups/3-wrong.png` | Wrong answer. The frame shows your pick, only the right answer stays in its slot, and the title changes to the right answer. Hearts flash like you took damage and go down. |
| `mockups/4-known-card.png` | A longer question at subtitle size, on a card you know well (full hearts). Longer answers use the smaller font in the slot. |
| `mockups/5-learned-book.png` | The learned book. One page per topic, a checklist like Google Docs: a ticked box crosses the line off. All black. |
| `mockups/6-ask-claude.png` | The book's last page is writable, like a book and quill. Type to Claude and press Send. |
| `mockups/7-typed-answer.png` | A typed card: a long chat box replaces the hotbar and runs from edge to edge. As you type, the start of the text scrolls off the left side. |
| `mockups/8-import.png` | The book's import page. Paste a flashcard set and press Add. |

### What each part of the HUD means while a card is up

| Vanilla part | Meaning |
| --- | --- |
| Hotbar | The answers, one per slot. Press the slot's key with your own binds. |
| Chat box | On typed cards it replaces the hotbar, edge to edge, at the hotbar's height. Type and press Enter. |
| Selected-slot frame | Hidden until you answer, then it moves to your pick. |
| Title text | The question. After a wrong answer, the right answer. |
| XP bar | The timer. It drains as the respawn pause runs out. |
| XP level number | Seconds left on the timer. |
| Hearts | How well you know this card. Empty means new, full means mastered. Half hearts are allowed. |
| Hunger | How caught up you are today. Full means nothing is due. Each card that comes due takes away some hunger, and answering them fills it back up. |

When the card closes, the HUD slides back down and shows your real hearts, hunger and XP again.

### Visual rules

- Draw everything with the game's own sprites (`hud/heart/*`, `hud/food_*`, `hud/experience_bar_*`, `hud/hotbar`, `hud/hotbar_selection`) and the game's font, so resource packs apply.
- HUD scale: 2x by default, 3x as an option. If 3x would be wider than 90% of the screen, fall back to 2x.
- Question text uses the vanilla title renderer: title size (4x) if it fits in one line, otherwise subtitle size (2x). Up to 2 lines at subtitle size.
- Answer text is white with the vanilla shadow, centered in the slot. It's drawn at HUD scale if it fits, otherwise at 1x. With 4 or fewer answers each takes two or more slots (dividers removed), and a long answer gets the spare slot. Text grows up to 1.5x if it fits, wraps to two lines between words, then shrinks to normal GUI size. Cards with answers over 12 characters become typed cards.
- Answers go into slots 1 to N in a random order each time. N is 2 to 4.
- No green or red. Right and wrong are shown with vanilla effects only: hearts going up with a regen bounce, or a damage flash on the hearts going down.
- Sounds: the XP orb sound for right, the player hurt sound for wrong. Both quiet, and both can be turned off.
- The slide up and down takes 150 ms. A right answer closes after 400 ms, a wrong one after 1.2 s.
- The crosshair is hidden while a card is up.

### Hearts from the scheduler

- Hearts = 10 × min(1, FSRS stability ÷ 21 days), rounded to half hearts.
- A card counts as mastered at full hearts. That takes about three right answers on different days, which is the successive relearning target.

---

### Two kinds of cards

- **Choice cards:** 2 to 4 short answers in the hotbar. Press the slot's key.
- **Typed cards:** for longer answers. The hotbar is replaced by a long chat input in the same spot, the vanilla chat box look (dark translucent bar, white text, blinking cursor). It is the hotbar's width, with the vanilla chat input's look (12 px tall, text 2 px in). It's open as soon as the card shows, so you just start typing. Long answers scroll off the left side like vanilla chat. Up to 256 characters. Enter submits.
- Typed text is caught by the mod and never sent to the server, not even as a message or command.
- Right and wrong look the same for both kinds: hearts up, or a damage flash and the right answer in title text.

### Grading typed answers

A setting with two choices. **Auto** is the default.

- **Auto (no AI):** lowercase both, drop punctuation and filler words (a, an, the, is, of), then mark it right if it's within a small typo distance of any accepted answer, or if it contains every key word of one. Instant and free.
- **AI:** the AI decides whether your answer means the same thing as the accepted answer. It's only offered when an AI is found (see section 5). If the AI doesn't answer within the pause, auto grading decides.
- Either way, the book shows your answer next to the accepted one, and you can mark it right if the grading was wrong.

## 2. When cards show: death only (for now)

- Detect the local player dying. Auto respawn is on, so there is no death screen. Watch for health reaching 0 or a respawn.
- Show a card right away. Hold movement input until you answer or press the skip key (default: hold sneak for 1 second).
- If the round restarts first (game mode changes away from spectator, or a large teleport), the card hides and stays due. It never carries into play.
- Show a card only if its usual answer time × 1.5 fits in the usual respawn pause for that server. Keep both as running medians. If none fits, show nothing.
- While a card is up, hotbar key presses are used for answering and don't change your held item. On typed cards, typing goes to the card's chat box.
- Typed cards need more time, so use their own answer-time median when checking the fit.

Other triggers (world loading, spectating, survival waits) come later. Leave a trigger interface so they can be added without touching the HUD.

### Which card

- Due cards first, the ones you're most likely to forget first (FSRS).
- Mix subjects: never two in a row from the same subject when another subject has a card due.
- If nothing is due, review early the cards with the fewest hearts.
- A card you got wrong quickly (a confident mistake) comes back later that session and again the next day.

---

## 3. Content

Any subject. A card is a short question with either 2 to 4 short choices, or a typed answer.

```json
{
  "id": "calc-power-01",
  "subject": "Calculus",
  "topic": "Power rule",
  "prompt": "Derivative of x²?",
  "choices": ["2x", "x", "x³", "2"],
  "answer": 0,
  "approved": true
}
```

```json
{
  "id": "phys-newton-02",
  "subject": "Physics",
  "topic": "Newton's laws",
  "prompt": "Newton's 2nd law?",
  "typed": ["F = ma", "F=ma", "net force = mass times acceleration"],
  "approved": true
}
```

- Limits: prompt 60 characters at most, each choice 12 characters at most, typed answers 256 characters at most.
- Review log entry: card id, time, pause length, answer time, picked choice, right or wrong.
### Importing flashcard sets (no AI needed)

The book has an import page (mockup 8). Ways in:
- **Paste text** copied from any flashcard site or notes. Detect the format: tab, comma, dash, colon or " - " between term and definition, one card per line; or term and definition on alternating lines.
- **Paste a link.** The server tries to download it. That works for plain files (CSV, TXT, an Anki `.apkg` deck). Many sites, Quizlet included, block downloads like this, so if the link can't be read, the page says to copy the set's text and paste that instead. Don't scrape around a site's blocks.
- **Drop a file** in the decks folder: CSV, TXT, `.apkg` or the mod's JSON.
- The page shows how many cards it found ("Add 5"). One press adds them as a new subject.

Turning a term and definition into a card, with no AI:
- Ask with the longer side and answer with the shorter side.
- If the answer is 12 characters or less, make a choice card. The 3 wrong choices are answers from other cards in the same set.
- Otherwise make a typed card, with the answer as the accepted answer.

### Cards from AI

If an AI is found, the book's "ask" page appears. Paste notes or describe what you're studying, and the AI drafts cards. They wait on an "approve" page in the book. Nothing enters rotation until you approve it, because a wrong card teaches a wrong fact.

---

## 4. The book

The book is the mod's only screen. Open it with a key, or from ModMenu's config button. It's a client-side screen that looks exactly like the vanilla book, so no item is needed.

- **Page 1, contents:** one line per subject. Click a line to jump to it.
- **Topic pages:** one page per topic with a checklist of its items. A box is ticked, and the line crossed off, when the item reaches full hearts. If it slips below 8 hearts, the tick comes off. Black only.
- **Import page:** paste a set or a link, press Add (mockup 8).
- **Approve page:** cards the AI drafted (only when an AI is found). Click a line to approve it, shift-click to drop it.
- **Ask page:** writable, like a book and quill, with Send and Done buttons. The AI's reply shows on the next page. Hidden when no AI is found.
- **Settings:** a small page near the end with vanilla buttons: HUD scale, sounds, max hold time, grading (Auto or AI), and on or off. It also shows which AI was found, if any.

---

## 5. The background server and AI

A small companion server owns all the studying. The mod just asks for the next card and reports answers.

- **Runs:** as a separate Java process on the same PC, listening only on `127.0.0.1`. The mod starts it if it isn't running.
- **Owns:** decks, imports, FSRS state, review logs, drafts waiting for approval, and every AI call.
- **Keeps a queue:** it always has the next few cards ready, so the game never waits on the network.
- **Offline:** if the server is down, the mod uses its cached queue and stores answers locally, then uploads them later.
- **Everything works without AI.** Import, scheduling, auto grading and the book all run locally.

### Finding an AI

On start, and each time the book opens, the server checks in this order and uses the first one it finds:
1. An `ANTHROPIC_API_KEY` environment variable, or a key in the mod's config file (kept outside the repo). Uses the official Anthropic Java SDK. Calls cost money per use.
2. Claude Code installed and signed in: `claude` on the PATH, run headless with `claude -p --output-format json`. Uses the person's own Claude plan.
3. A local model server such as Ollama on `127.0.0.1:11434`. Free, runs on the PC.

If none is found, AI features stay hidden. The model name is a setting, not hard-coded. Make AI calls only to draft cards, grade with AI when that's on, or answer the ask page.

| Method | Path | Does |
| --- | --- | --- |
| GET | `/next?seconds=6` | The best card that fits, or nothing |
| POST | `/result` | One review log entry |
| GET | `/book` | Subjects, topics and items with their hearts |
| GET/POST | `/pending` | Drafted cards; approve or drop |
| POST | `/grade` | A typed answer and the card id; returns right or wrong, by the chosen grading |
| POST | `/import` | Pasted text, a link or a file path; returns the cards found, then adds them |
| GET | `/ai` | Which AI was found, or none |
| POST | `/ask` | Text from the last page; returns Claude's reply and any drafted cards |
| GET | `/health` | Up or not |

---

## 6. Build phases

### Phase 1: core (plain Java, no Minecraft)
- Card model, deck loading, import parsing and term-to-card conversion, auto grading, FSRS, hearts mapping, pause-fit selector, subject mixing, answer-time stats, review log.
- Tests: FSRS matches the reference implementation on sample histories; the selector never returns a card that doesn't fit; mixing never repeats a subject when another has a card due; the hearts mapping gives 0 for new cards and 10 at 21 days of stability; import detects tab, comma, dash and alternating-line sets; auto grading accepts small typos and key-word answers and rejects wrong ones.
- **Done when:** `./gradlew -PcoreOnly :core:test` passes.

### Phase 2: the HUD
- Move and scale the vanilla bottom HUD to the center, put the question in title text, answers in slots, the XP bar timer, and hearts, hunger and level from card data. Right and wrong effects.
- Read the hotbar binds from the game options and consume them while a card is up.
- Typed cards: the edge-to-edge chat box in place of the hotbar, scrolling as you type, caught by the mod and kept off the network, graded locally.
- A debug key shows a card from a local test deck.
- **Done when:** in a dev client, the debug key gives screens that match mockups 1 to 4 and 7, a resource pack's hearts and hotbar show up in them, your own hotbar binds answer, and a typed answer is graded and never reaches the server.

### Phase 3: death trigger
- Death detection with auto respawn, the movement hold, the skip key, auto-release on round restart, respawn pause tracking.
- **Done when:** with `doImmediateRespawn` on, dying shows a card, you can't move until you answer or skip, and a round restart hides it.

### Phase 4: server, import and AI
- `server/` module using `core/`, the endpoints above, the queue, and the offline cache in the mod.
- Import from pasted text, links and files. AI detection in the order in section 5, and AI drafting and AI grading when one is found.
- **Done when:** with no AI at all, a pasted set becomes cards that show up on death; with an AI found, text from a test client makes drafted cards and AI grading works; and the mod still shows cards with the server stopped.

### Phase 5: the book
- Contents, topic checklists, import page, approve page, ask page, settings page. ModMenu opens it.
- **Done when:** the book matches mockups 5, 6 and 8, ticks follow hearts, Add on the import page adds the set, and with no AI the ask and approve pages are hidden.

### Phase 6: proof it works
- Hold back 1 in 5 new cards from in-game review. After 2 to 4 weeks, a short quiz on both groups.
- Export review logs and deaths per session to CSV.

### Later
- More triggers: world loading, spectating, survival waits (sleeping, smelting).
- Teach a villager, memory palace pins.

---

## 7. Rules for Claude Code

- Copy SortSphere's setup: Minecraft 26.3 (unobfuscated, no mappings), Fabric Loader 0.20.1, Fabric API 0.165.0+26.3, Loom 1.19.3, Java 25. Same split: `core/` is plain Java with tests, `mod/` is the Fabric client, plus a new `server/`.
- Client only. Never send packets that change gameplay, and never read game data to get an edge. Holding your own movement after death is the only gameplay effect, and it only affects you.
- A typed answer must never be sent as a chat message. Add a test that fails if one reaches the network layer.
- The mod talks only to `127.0.0.1`. Only the server reaches the internet: the AI it found and links pasted on the import page.
- Never commit an API key.
- Nothing new on screen beyond vanilla parts. If a feature seems to need a new visual, check the vanilla HUD and screens for something to reuse first.
- Speedruns: verified runs only allow approved mods. Add a one-click off switch, and note in the README that the mod must be removed for submitted runs.

## 8. Open questions for Meow

- Which Minecraft version does the murder game server run? This plan assumes 26.3, like SortSphere.
- Which subjects should the first decks cover?
- Which AI do you want it to find first on your PC: an Anthropic API key (costs per use), Claude Code, or a local model? The mod works without any.
