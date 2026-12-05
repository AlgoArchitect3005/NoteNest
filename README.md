# NoteNest

![Java](https://img.shields.io/badge/Java-17%2B-orange?logo=openjdk&logoColor=white)
![UI](https://img.shields.io/badge/UI-Swing-blue)
![Dependencies](https://img.shields.io/badge/dependencies-none-brightgreen)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

**A cozy space for all your thoughts and ideas.**
NoteNest is a modern, crash-proof, tabbed text editor written in pure Java Swing: one source file, zero dependencies, with a fully custom-painted UI.

<p align="center">
  <img src="docs/screenshots/editor-midnight.png" alt="NoteNest in the Midnight theme" width="800">
</p>

## Screenshots

| Floating find bar | Command palette | Mint theme |
| --- | --- | --- |
| <img src="docs/screenshots/find-bar.png" width="280"> | <img src="docs/screenshots/command-palette.png" width="280"> | <img src="docs/screenshots/theme-mint.png" width="280"> |

## Features

**Look and feel**
- Custom-painted UI: animated icon buttons, rounded tabs, toasts, floating cards with soft shadows
- Four themes: **Paper**, **Midnight**, **Dusk**, **Mint**
- Current-line highlight, accent-colored line numbers, thin custom scrollbars
- Zen mode (`F11`) for distraction-free writing

**Interactive tools**
- **Command palette** (`Ctrl+K`): fuzzy-search every action, open tab and recent file
- **Floating find and replace bar**: live match highlighting, "3 of 12" counter, match case, whole word, regex
- Drag tabs to reorder, middle-click to close, drag and drop files to open
- Clickable status bar: switch line endings, toggle UTF-8 BOM, reset zoom, jump to a line

**Built to never lose your work**
- Unsaved tabs (even untitled ones) are backed up every 10 seconds and restored after a crash or close
- Detects files changed on disk and offers to reload
- Keeps each file's original encoding (UTF-8 or legacy) and line endings (LF or CRLF)

**Editing**
- Undo/redo with grouped edits (replace all is a single undo step)
- Duplicate, delete and move lines; indent/outdent selected lines with `Tab` / `Shift+Tab`
- UPPERCASE / lowercase selection, trim trailing spaces, insert date and time
- Word wrap, zoom (`Ctrl+Wheel`), font picker, print

## Getting started

### Requirements

- JDK 17 or newer

### Build and run

```bash
git clone https://github.com/AlgoArchitect3005/NoteNest.git
cd NoteNest
javac -d out src/Notepad.java
java -cp out Notepad
```

Open files directly from the command line:

```bash
java -cp out Notepad notes.txt todo.md
```

### Package as a runnable JAR (optional)

```bash
javac -d out src/Notepad.java
jar --create --file NoteNest.jar --main-class Notepad -C out .
java -jar NoteNest.jar
```

## Keyboard shortcuts

| Shortcut | Action |
| --- | --- |
| `Ctrl+K` | Command palette |
| `Ctrl+N` / `Ctrl+O` / `Ctrl+S` | New tab / Open / Save |
| `Ctrl+Shift+S` / `Ctrl+Alt+S` | Save As / Save All |
| `Ctrl+W` | Close tab |
| `Ctrl+F` / `Ctrl+H` | Find / Replace |
| `Enter` / `Shift+Enter` | Next / previous match |
| `F3` / `Shift+F3` | Find next / previous |
| `Ctrl+G` | Go to line |
| `Ctrl+D` | Duplicate line or selection |
| `Ctrl+Shift+K` | Delete line |
| `Alt+Up` / `Alt+Down` | Move line |
| `Tab` / `Shift+Tab` | Indent / outdent |
| `Ctrl+U` / `Ctrl+Shift+U` | lowercase / UPPERCASE selection |
| `F5` | Insert date and time |
| `Alt+Z` | Toggle word wrap |
| `Ctrl+Shift+D` | Next theme |
| `F11` | Zen mode |
| `Ctrl +` / `Ctrl -` / `Ctrl 0` or `Ctrl+Wheel` | Zoom |
| `Ctrl+PageUp` / `Ctrl+PageDown` | Previous / next tab |

On macOS, `Ctrl` is `Cmd`.

## How it works

Everything lives in `src/Notepad.java`:

| Part | What it does |
| --- | --- |
| `Theme` | Color palettes; `applyTheme()` pushes them into Swing's `UIManager` and repaints custom components |
| `Hov`, `IconButton`, `Chip`, `StatusItem` | Small animated widgets (hover easing via `javax.swing.Timer`) |
| `Icons` | Vector icons drawn with Java2D, so they stay sharp at any DPI |
| `FlatTabsUI`, `FlatScrollUI` | Custom `BasicTabbedPaneUI` and `BasicScrollBarUI` |
| `DocTab`, `Editor` | One tab: text area, line numbers, undo manager, encoding and line-ending state |
| `FindBar`, `Palette`, `Toast` | Floating overlays added to the frame's `JLayeredPane` |
| `saveSession()` / `restoreSession()` | Crash-safe session in `~/.notenest/` |

### Where data is stored

- `~/.notenest/session.properties` and `~/.notenest/backup/`: open tabs and unsaved content
- Java `Preferences` (node `NoteNest`): theme, font, zoom, window size, recent files

Closing the window keeps unsaved tabs in the session instead of prompting, and they come back on the next launch. If the session can't be written, NoteNest falls back to the classic "Save changes?" prompts.

## Roadmap

- [ ] Syntax highlighting for common languages
- [ ] Find in all open tabs
- [ ] Markdown preview
- [ ] Custom theme files
- [ ] Split view

## Contributing

Issues and pull requests are welcome. For larger changes, please open an issue first to discuss what you'd like to change.

1. Fork the repo
2. Create a branch: `git checkout -b feature/my-feature`
3. Commit your changes: `git commit -m "Add my feature"`
4. Push and open a pull request

## License

[MIT](LICENSE) © 2026 Yash Gupta
