import javax.swing.*;
import javax.swing.Timer;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.UndoableEditEvent;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Element;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;
import javax.swing.undo.CompoundEdit;
import javax.swing.undo.UndoManager;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.print.PrinterException;
import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * NoteNest 2 - a modern, crash-proof, tabbed text editor written in pure Swing.
 *
 *  - Custom-painted UI: floating find bar, command palette (Ctrl+K), toasts, animated buttons
 *  - Four themes (Paper, Midnight, Dusk, Mint), zen mode, zoom, current-line highlight
 *  - Multiple tabs (drag to reorder), session restore, auto-saved backups, external-change detection
 *  - Keeps file encoding and line endings; clickable status bar to change them
 */
public class Notepad extends JFrame {

    // ================= CONSTANTS =================

    static final String APP = "NoteNest";
    static final int CTRL = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
    static final int SHIFT = InputEvent.SHIFT_DOWN_MASK;
    static final int ALT = InputEvent.ALT_DOWN_MASK;
    static final int DEFAULT_FONT_SIZE = 16;
    static final int MIN_FONT = 8, MAX_FONT = 72, MAX_RECENT = 10;
    static final int M = 10; // shadow margin around floating cards

    static final Path APP_DIR = Paths.get(System.getProperty("user.home"), ".notenest");
    static final Path BACKUP_DIR = APP_DIR.resolve("backup");
    static final Path SESSION_FILE = APP_DIR.resolve("session.properties");

    static String uiFamily = "Dialog";

    // ================= THEMES =================

    static final class Theme {
        final String name;
        final boolean dark;
        final Color bg, surface, hi, fg, dim, border, selection, accent, gutterFg, lineHL;

        Theme(String name, boolean dark, int bg, int surface, int hi, int fg, int dim,
              int border, int selection, int accent, int gutterFg) {
            this.name = name; this.dark = dark;
            this.bg = new Color(bg); this.surface = new Color(surface); this.hi = new Color(hi);
            this.fg = new Color(fg); this.dim = new Color(dim); this.border = new Color(border);
            this.selection = new Color(selection); this.accent = new Color(accent);
            this.gutterFg = new Color(gutterFg);
            this.lineHL = new Color(this.fg.getRed(), this.fg.getGreen(), this.fg.getBlue(), dark ? 16 : 14);
        }
    }

    static final Theme[] THEMES = {
            new Theme("Paper", false, 0xFDFCF9, 0xF3F0E9, 0xE7E2D6, 0x2D2A26, 0x8A8478, 0xE3DED2, 0xF4D9C2, 0xC8643F, 0xB9B2A3),
            new Theme("Midnight", true, 0x161820, 0x1C1F29, 0x2A2E3C, 0xD7DCE8, 0x80889C, 0x2C303E, 0x374673, 0x7AA2F7, 0x4F566B),
            new Theme("Dusk", true, 0x1E1A2B, 0x262138, 0x373050, 0xE2DCF5, 0x968CB4, 0x3A3254, 0x503E7D, 0xBE8CFF, 0x5E5480),
            new Theme("Mint", false, 0xF7FCFA, 0xE8F2ED, 0xD6E7DE, 0x1E302A, 0x6A8076, 0xCDE0D6, 0xB2E4CD, 0x10966E, 0xA3BBB0),
    };

    // ================= SMALL HELPERS =================

    static Color mix(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    static Graphics2D aa(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    static Font ui(int style, float size) { return new Font(uiFamily, style, 12).deriveFont(style, size); }

    void shadow(Graphics2D g, int x, int y, int w, int h, int arc) {
        for (int i = 6; i >= 1; i--) {
            g.setColor(new Color(0, 0, 0, theme.dark ? 20 : 10));
            g.fillRoundRect(x - i, y - i + 3, w + 2 * i, h + 2 * i, arc + i * 2, arc + i * 2);
        }
    }

    static String accelText(int key, int mods) {
        return (mods == 0 ? "" : InputEvent.getModifiersExText(mods) + "+") + KeyEvent.getKeyText(key);
    }

    // ================= ICONS (vector, drawn with Java2D) =================

    interface IconPainter { void paint(Graphics2D g, float s, Color c); }

    static final class Icons {
        static void pen(Graphics2D g, Color c) {
            g.setColor(c);
            g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        }

        static final IconPainter PLUS = (g, s, c) -> {
            pen(g, c);
            g.draw(new Line2D.Float(s / 2, s * .2f, s / 2, s * .8f));
            g.draw(new Line2D.Float(s * .2f, s / 2, s * .8f, s / 2));
        };
        static final IconPainter FOLDER = (g, s, c) -> {
            pen(g, c);
            Path2D p = new Path2D.Float();
            p.moveTo(s * .12, s * .22); p.lineTo(s * .4, s * .22); p.lineTo(s * .5, s * .34);
            p.lineTo(s * .88, s * .34); p.lineTo(s * .88, s * .8); p.lineTo(s * .12, s * .8); p.closePath();
            g.draw(p);
        };
        static final IconPainter SAVE = (g, s, c) -> {
            pen(g, c);
            Path2D p = new Path2D.Float();
            p.moveTo(s * .16, s * .16); p.lineTo(s * .72, s * .16); p.lineTo(s * .86, s * .3);
            p.lineTo(s * .86, s * .84); p.lineTo(s * .16, s * .84); p.closePath();
            g.draw(p);
            g.draw(new Rectangle2D.Float(s * .32f, s * .16f, s * .3f, s * .2f));
            g.draw(new Rectangle2D.Float(s * .3f, s * .54f, s * .4f, s * .3f));
        };
        static final IconPainter UNDO = (g, s, c) -> {
            pen(g, c);
            Path2D p = new Path2D.Float();
            p.moveTo(s * .2, s * .42); p.curveTo(s * .4, s * .16, s * .86, s * .2, s * .84, s * .7);
            g.draw(p);
            Path2D h = new Path2D.Float();
            h.moveTo(s * .2, s * .16); h.lineTo(s * .2, s * .42); h.lineTo(s * .46, s * .42);
            g.draw(h);
        };
        static final IconPainter REDO = (g, s, c) -> {
            AffineTransform old = g.getTransform();
            g.translate(s, 0);
            g.scale(-1, 1);
            UNDO.paint(g, s, c);
            g.setTransform(old);
        };
        static final IconPainter SEARCH = (g, s, c) -> {
            pen(g, c);
            g.draw(new Ellipse2D.Float(s * .18f, s * .16f, s * .46f, s * .46f));
            g.draw(new Line2D.Float(s * .58f, s * .6f, s * .84f, s * .86f));
        };
        static final IconPainter THEME = (g, s, c) -> {
            pen(g, c);
            g.draw(new Ellipse2D.Float(s * .18f, s * .18f, s * .64f, s * .64f));
            g.fill(new Arc2D.Float(s * .18f, s * .18f, s * .64f, s * .64f, -90, 180, Arc2D.PIE));
        };
        static final IconPainter COMMAND = (g, s, c) -> {
            pen(g, c);
            Path2D p = new Path2D.Float();
            p.moveTo(s * .18, s * .28); p.lineTo(s * .44, s * .5); p.lineTo(s * .18, s * .72);
            g.draw(p);
            g.draw(new Line2D.Float(s * .54f, s * .74f, s * .84f, s * .74f));
        };
        static final IconPainter ZEN = (g, s, c) -> {
            pen(g, c);
            float a = s * .16f, b = s * .36f, e = s * .64f, f = s * .84f;
            Path2D p = new Path2D.Float();
            p.moveTo(a, b); p.lineTo(a, a); p.lineTo(b, a);
            p.moveTo(e, a); p.lineTo(f, a); p.lineTo(f, b);
            p.moveTo(f, e); p.lineTo(f, f); p.lineTo(e, f);
            p.moveTo(b, f); p.lineTo(a, f); p.lineTo(a, e);
            g.draw(p);
        };
        static final IconPainter UP = (g, s, c) -> chevron(g, s, c, 0);
        static final IconPainter DOWN = (g, s, c) -> chevron(g, s, c, 2);
        static final IconPainter RIGHT = (g, s, c) -> chevron(g, s, c, 1);
        static final IconPainter CLOSE = (g, s, c) -> {
            pen(g, c);
            g.draw(new Line2D.Float(s * .25f, s * .25f, s * .75f, s * .75f));
            g.draw(new Line2D.Float(s * .75f, s * .25f, s * .25f, s * .75f));
        };

        /** quarter-turns: 0 = up, 1 = right, 2 = down */
        static void chevron(Graphics2D g, float s, Color c, int turns) {
            pen(g, c);
            AffineTransform old = g.getTransform();
            g.rotate(Math.PI / 2 * turns, s / 2, s / 2);
            Path2D p = new Path2D.Float();
            p.moveTo(s * .26, s * .6); p.lineTo(s * .5, s * .36); p.lineTo(s * .74, s * .6);
            g.draw(p);
            g.setTransform(old);
        }
    }

    // ================= UNDO WITH GROUPING =================

    static class GroupUndo extends UndoManager {
        private CompoundEdit group;

        void beginGroup() { group = new CompoundEdit(); }

        void endGroup() {
            if (group == null) return;
            CompoundEdit g = group;
            group = null;
            g.end();
            if (g.isSignificant()) addEdit(g);
        }

        @Override public void undoableEditHappened(UndoableEditEvent e) {
            if (group != null) group.addEdit(e.getEdit());
            else super.undoableEditHappened(e);
        }
    }

    // ================= FILE DECODING =================

    static final class Decoded {
        String text;
        Charset charset = StandardCharsets.UTF_8;
        boolean bom;
        String eol = System.lineSeparator();
    }

    static Decoded decode(byte[] bytes) {
        Decoded d = new Decoded();
        int off = 0;
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            d.bom = true;
            off = 3;
        }
        try {
            d.text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, off, bytes.length - off)).toString();
        } catch (CharacterCodingException ex) {
            Charset cs;
            try { cs = Charset.forName("windows-1252"); } catch (Exception e2) { cs = StandardCharsets.ISO_8859_1; }
            d.charset = cs;
            d.bom = false;
            d.text = new String(bytes, off, bytes.length - off, cs);
        }
        if (d.text.contains("\r\n")) d.eol = "\r\n";
        else if (d.text.contains("\n")) d.eol = "\n";
        else if (d.text.contains("\r")) d.eol = "\r";
        d.text = d.text.replace("\r\n", "\n").replace('\r', '\n');
        return d;
    }

    /** One entry in the command palette. */
    static final class Cmd {
        final String name, hint;
        final Runnable run;
        Cmd(String name, String hint, Runnable run) { this.name = name; this.hint = hint; this.run = run; }
    }

    // ================= STATE =================

    private final Preferences prefs = Preferences.userRoot().node("NoteNest");
    private final LinkedList<String> recent = new LinkedList<>();
    private final List<Cmd> commands = new ArrayList<>();

    private int themeIndex = 1;
    private Theme theme = THEMES[1];
    private int fontSize = DEFAULT_FONT_SIZE;
    private String fontName = "Monospaced";
    private boolean wrap, showLines = true, showStatus = true, zen = false;
    private boolean sessionChanged = false, checkingExternal = false;
    private boolean registering = false;
    private String cmdGroup = "";
    private int untitledCount = 0;
    private String counts = "0 words";

    private JTabbedPane tabs;
    private JPanel header, statusBar;
    private JMenuBar menuBar;
    private JMenu recentMenu;
    private JRadioButtonMenuItem[] themeItems;
    private JPopupMenu areaPopup;
    private StatusItem posItem, countItem, zoomItem, eolItem, encItem;
    private IconButton themeBtn, zenBtn;
    private Logo logo;
    private FindBar findBar;
    private Palette palette;
    private Toast toast;
    private Timer countTimer, autosaveTimer;

    // ================= CONSTRUCTOR =================

    public Notepad(String[] args) {
        super(APP);
        loadPrefs();
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setLayout(new BorderLayout());

        tabs = new JTabbedPane() {
            @Override public void updateUI() { setUI(new FlatTabsUI()); }
        };
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabs.setOpaque(true);
        tabs.addChangeListener(e -> {
            sessionChanged = true;
            updateTitle();
            updateCounts();
            for (DocTab t : allTabs()) if (t.header != null) t.header.refresh();
            tabs.repaint();
            if (findBar != null) findBar.onTabChanged();
            DocTab t = cur();
            if (t != null) SwingUtilities.invokeLater(() -> {
                if (!findBar.isVisible() || !findBar.findField.hasFocus()) t.area.requestFocusInWindow();
            });
            layoutOverlays();
        });
        installTabMouse();

        header = buildHeader();
        statusBar = buildStatusBar();
        add(header, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
        add(statusBar, BorderLayout.SOUTH);

        countTimer = new Timer(250, e -> updateCounts());
        countTimer.setRepeats(false);
        autosaveTimer = new Timer(10_000, e -> { if (sessionChanged) saveSession(); });
        autosaveTimer.start();

        buildPopup();
        buildMenus();
        header.add(buildHeaderLeft(), BorderLayout.WEST);

        // ----- floating overlays -----
        toast = new Toast();
        findBar = new FindBar();
        palette = new Palette();
        JLayeredPane lp = getLayeredPane();
        lp.add(findBar, JLayeredPane.PALETTE_LAYER);
        lp.add(toast, JLayeredPane.POPUP_LAYER);
        lp.add(palette, JLayeredPane.MODAL_LAYER);
        lp.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { layoutOverlays(); }
        });

        installGlobalKeys();
        applyTheme();

        // ----- window geometry -----
        setSize(prefs.getInt("w", 1100), prefs.getInt("h", 720));
        setMinimumSize(new Dimension(640, 420));
        int x = prefs.getInt("x", Integer.MIN_VALUE), y = prefs.getInt("y", Integer.MIN_VALUE);
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (x != Integer.MIN_VALUE && screen.intersects(new Rectangle(x, y, getWidth(), getHeight()))) setLocation(x, y);
        else setLocationRelativeTo(null);
        if (prefs.getBoolean("maximized", false)) setExtendedState(MAXIMIZED_BOTH);

        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { exitApp(); }
            @Override public void windowActivated(WindowEvent e) { SwingUtilities.invokeLater(Notepad.this::checkExternalChange); }
        });

        if (!restoreSession() || tabs.getTabCount() == 0) newTab();
        for (String a : args) openFile(new File(a));

        setVisible(true);
        layoutOverlays();
        DocTab t = cur();
        if (t != null) t.area.requestFocusInWindow();
    }

    // ================= PREFERENCES =================

    private void loadPrefs() {
        themeIndex = Math.max(0, Math.min(THEMES.length - 1, prefs.getInt("theme", 1)));
        theme = THEMES[themeIndex];
        fontSize = Math.max(MIN_FONT, Math.min(MAX_FONT, prefs.getInt("fontSize", DEFAULT_FONT_SIZE)));
        fontName = prefs.get("fontName", pickDefaultFont());
        wrap = prefs.getBoolean("wrap", false);
        showLines = prefs.getBoolean("lineNumbers", true);
        showStatus = prefs.getBoolean("statusBar", true);
        for (String s : prefs.get("recent", "").split("\n")) if (!s.isBlank()) recent.add(s);
    }

    private void savePrefs() {
        prefs.putInt("theme", themeIndex);
        prefs.putInt("fontSize", fontSize);
        prefs.put("fontName", fontName);
        prefs.putBoolean("wrap", wrap);
        prefs.putBoolean("lineNumbers", showLines);
        prefs.putBoolean("statusBar", showStatus);
        prefs.put("recent", String.join("\n", recent));
        boolean max = (getExtendedState() & MAXIMIZED_BOTH) == MAXIMIZED_BOTH;
        prefs.putBoolean("maximized", max);
        if (!max) {
            prefs.putInt("w", getWidth()); prefs.putInt("h", getHeight());
            prefs.putInt("x", getX()); prefs.putInt("y", getY());
        }
    }

    private static String pickDefaultFont() {
        Set<String> have = new HashSet<>(List.of(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String f : new String[]{"JetBrains Mono", "Cascadia Code", "Cascadia Mono", "Consolas", "Menlo",
                "SF Mono", "DejaVu Sans Mono", "Liberation Mono"})
            if (have.contains(f)) return f;
        return Font.MONOSPACED;
    }

    private Font font() { return new Font(fontName, Font.PLAIN, fontSize); }

    // ================= REUSABLE ANIMATED WIDGETS =================

    /** Base for anything that hovers/clicks with a smooth animation. */
    abstract class Hov extends JComponent {
        float hover;
        boolean down, over;
        final Runnable action;
        private final Timer anim;

        Hov(Runnable action) {
            this.action = action;
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            anim = new Timer(15, e -> {
                float target = over ? 1f : 0f;
                hover += (target - hover) * 0.35f;
                if (Math.abs(target - hover) < 0.03f) { hover = target; ((Timer) e.getSource()).stop(); }
                repaint();
            });
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { over = true; anim.start(); }
                @Override public void mouseExited(MouseEvent e) { over = false; down = false; anim.start(); }
                @Override public void mousePressed(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) { down = true; repaint(); } }
                @Override public void mouseReleased(MouseEvent e) {
                    boolean fire = down && contains(e.getPoint());
                    down = false;
                    repaint();
                    if (fire) click();
                }
            });
        }

        void click() { if (action != null) action.run(); }
    }

    class IconButton extends Hov {
        final IconPainter painter;
        boolean active;

        IconButton(IconPainter painter, String tip, Runnable action) {
            super(action);
            this.painter = painter;
            setToolTipText(tip);
            setPreferredSize(new Dimension(32, 32));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            if (hover > 0.01f || active) {
                g2.setColor(active ? alpha(theme.accent, 46 + (int) (30 * hover)) : alpha(theme.hi, (int) (255 * hover)));
                g2.fillRoundRect(1, 1, w - 2, h - 2, 10, 10);
            }
            Color c = active ? theme.accent : mix(theme.dim, theme.fg, hover);
            float size = 18f;
            g2.translate((w - size) / 2f, (h - size) / 2f + (down ? 1 : 0));
            painter.paint(g2, size, c);
            g2.dispose();
        }
    }

    class Chip extends Hov {
        final String text;
        final boolean toggle;
        boolean on;

        Chip(String text, boolean toggle, String tip, Runnable action) {
            super(action);
            this.text = text;
            this.toggle = toggle;
            if (tip != null) setToolTipText(tip);
            Font f = ui(Font.BOLD, 12f);
            FontMetrics fm = getFontMetrics(f);
            setPreferredSize(new Dimension(Math.max(30, fm.stringWidth(text) + 20), 28));
        }

        @Override void click() {
            if (toggle) on = !on;
            repaint();
            super.click();
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            if (on) {
                g2.setColor(alpha(theme.accent, 55));
                g2.fillRoundRect(1, 1, w - 2, h - 2, 10, 10);
                g2.setColor(alpha(theme.accent, 150));
                g2.drawRoundRect(1, 1, w - 3, h - 3, 10, 10);
            } else if (hover > 0.01f) {
                g2.setColor(alpha(theme.hi, (int) (255 * hover)));
                g2.fillRoundRect(1, 1, w - 2, h - 2, 10, 10);
            }
            g2.setFont(ui(Font.BOLD, 12f));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(on ? theme.accent : mix(theme.dim, theme.fg, hover));
            g2.drawString(text, (w - fm.stringWidth(text)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent() + (down ? 1 : 0));
            g2.dispose();
        }
    }

    class StatusItem extends Hov {
        String text = "";
        final boolean clickable;

        StatusItem(boolean clickable, String tip, Runnable action) {
            super(action);
            this.clickable = clickable;
            if (!clickable) setCursor(Cursor.getDefaultCursor());
            if (tip != null) setToolTipText(tip);
        }

        void setText(String t) {
            if (!t.equals(text)) { text = t; revalidate(); repaint(); }
        }

        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(ui(Font.PLAIN, 12f));
            return new Dimension(fm.stringWidth(text) + 18, 24);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            if (clickable && hover > 0.01f) {
                g2.setColor(alpha(theme.hi, (int) (255 * hover)));
                g2.fillRoundRect(0, 1, w, h - 2, 8, 8);
            }
            g2.setFont(ui(Font.PLAIN, 12f));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(clickable ? mix(theme.dim, theme.fg, hover) : theme.dim);
            g2.drawString(text, 9, (h - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    /** Rounded text field with placeholder and accent focus ring. */
    class RoundField extends JTextField {
        final String hint;

        RoundField(String hint) {
            this.hint = hint;
            setOpaque(false);
            setBorder(new EmptyBorder(6, 10, 6, 10));
            setFont(ui(Font.PLAIN, 13f));
            addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { repaint(); }
                @Override public void focusLost(FocusEvent e) { repaint(); }
            });
        }

        @Override protected void paintComponent(Graphics g) {
            setForeground(theme.fg);
            setCaretColor(theme.accent);
            setSelectionColor(theme.selection);
            setSelectedTextColor(theme.fg);
            Graphics2D g2 = aa(g);
            g2.setColor(theme.bg);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            g2.setColor(hasFocus() ? theme.accent : theme.border);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            g2.dispose();
            super.paintComponent(g);
            if (getText().isEmpty()) {
                Graphics2D h = aa(g);
                h.setFont(getFont());
                h.setColor(alpha(theme.dim, 190));
                FontMetrics fm = h.getFontMetrics();
                h.drawString(hint, getInsets().left, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                h.dispose();
            }
        }
    }

    // ================= THE EDITOR TEXT AREA =================

    class Editor extends JTextArea {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = aa(g);
            try {
                if (getSelectionStart() == getSelectionEnd()) {
                    Rectangle2D r = modelToView2D(getCaretPosition());
                    if (r != null) {
                        g2.setColor(theme.lineHL);
                        g2.fillRect(0, (int) r.getY(), getWidth(), (int) Math.ceil(r.getHeight()));
                    }
                }
            } catch (BadLocationException ignored) { }
            if (getDocument().getLength() == 0) {
                g2.setFont(getFont().deriveFont(Font.ITALIC));
                g2.setColor(alpha(theme.dim, 150));
                FontMetrics fm = g2.getFontMetrics();
                Insets in = getInsets();
                g2.drawString("Start typing, drop a file here, or press " + accelText(KeyEvent.VK_K, CTRL) + " for commands",
                        in.left, in.top + fm.getAscent());
            }
            g2.dispose();
        }
    }

    // ================= DOCUMENT TAB =================

    class DocTab extends JPanel {
        final Editor area = new Editor();
        final JScrollPane scroll = new JScrollPane(area);
        final LineNumbers lines = new LineNumbers(area);
        final GroupUndo undo = new GroupUndo();
        final String id = java.util.UUID.randomUUID().toString();

        File file;
        String untitled = "Untitled";
        boolean dirty, loading;
        long lastModified;
        String eol = System.lineSeparator();
        Charset charset = StandardCharsets.UTF_8;
        boolean bom;
        TabHeader header;

        DocTab() {
            super(new BorderLayout());
            area.setTabSize(4);
            area.setMargin(new Insets(14, 18, 14, 18));
            area.setLineWrap(wrap);
            area.setWrapStyleWord(true);
            area.getDocument().addUndoableEditListener(undo);
            undo.setLimit(2000);

            scroll.setBorder(null);
            if (showLines && !zen) scroll.setRowHeaderView(lines);
            add(scroll, BorderLayout.CENTER);

            area.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { changed(); }
                @Override public void removeUpdate(DocumentEvent e) { changed(); }
                @Override public void changedUpdate(DocumentEvent e) { }
            });
            area.addCaretListener(e -> {
                area.repaint();
                if (cur() == this) updateStatus();
            });

            area.setFocusTraversalKeysEnabled(false);
            area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_H, InputEvent.CTRL_DOWN_MASK), "none");
            area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_H, CTRL), "none");
            for (int mask : new int[]{InputEvent.CTRL_DOWN_MASK, CTRL}) {
                area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_UP, mask), "none");
                area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_DOWN, mask), "none");
                // JScrollPane also grabs Ctrl+PageUp/Down (scroll sideways) before menu shortcuts see them
                scroll.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                        .put(KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_UP, mask), "none");
                scroll.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                        .put(KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_DOWN, mask), "none");
            }
            area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0), "nn-indent");
            area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, SHIFT), "nn-outdent");
            area.getActionMap().put("nn-indent", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { shift(true); }
            });
            area.getActionMap().put("nn-outdent", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { shift(false); }
            });

            area.addMouseWheelListener(e -> {
                if (e.isControlDown() || e.isMetaDown()) {
                    zoom(e.getWheelRotation() < 0 ? 1 : -1);
                    e.consume();
                } else {
                    scroll.dispatchEvent(SwingUtilities.convertMouseEvent(area, e, scroll));
                }
            });
            area.setComponentPopupMenu(areaPopup);
            installFileDrop(area);
        }

        String title() { return file != null ? file.getName() : untitled; }

        void changed() {
            if (!loading) {
                if (!dirty) {
                    dirty = true;
                    refreshHeader();
                    if (cur() == this) updateTitle();
                }
                sessionChanged = true;
            }
            if (cur() == this) {
                countTimer.restart();
                if (findBar != null && findBar.isVisible()) findBar.schedule();
            }
        }

        void setContent(String text) {
            loading = true;
            try {
                area.setText(text);
                area.setCaretPosition(0);
                undo.discardAllEdits();
            } finally {
                loading = false;
            }
        }

        void refreshHeader() {
            if (header == null) return;
            header.refresh();
            int i = tabs.indexOfComponent(this);
            if (i >= 0) tabs.setToolTipTextAt(i, file != null ? file.getPath() : title());
        }

        /** Tab / Shift+Tab: indent or outdent the selected lines. */
        void shift(boolean indent) {
            try {
                int s = area.getSelectionStart(), e = area.getSelectionEnd();
                int l1 = area.getLineOfOffset(s), l2 = area.getLineOfOffset(e);
                if (e > s && area.getLineStartOffset(l2) == e) l2--;
                if (indent && l1 == l2) { area.replaceSelection("\t"); return; }
                undo.beginGroup();
                try {
                    for (int l = l2; l >= l1; l--) {
                        int ls = area.getLineStartOffset(l);
                        if (indent) {
                            area.insert("\t", ls);
                        } else {
                            String head = area.getText(ls, Math.min(4, area.getLineEndOffset(l) - ls));
                            if (head.startsWith("\t")) {
                                area.replaceRange("", ls, ls + 1);
                            } else {
                                int k = 0;
                                while (k < head.length() && head.charAt(k) == ' ') k++;
                                if (k > 0) area.replaceRange("", ls, ls + k);
                            }
                        }
                    }
                } finally {
                    undo.endGroup();
                }
                if (l2 > l1 || e > s) {
                    int a = area.getLineStartOffset(l1);
                    int b = area.getLineEndOffset(l2);
                    if (b > a && area.getText(b - 1, 1).equals("\n")) b--;
                    area.select(a, b);
                }
            } catch (BadLocationException ignored) { }
        }
    }

    // ================= TAB HEADER =================

    class TabClose extends Hov {
        final DocTab tab;

        TabClose(DocTab t) {
            super(null);
            tab = t;
            setPreferredSize(new Dimension(20, 20));
            setToolTipText("Close (" + accelText(KeyEvent.VK_W, CTRL) + ")");
        }

        @Override void click() { closeTab(tab); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            boolean sel = tabs.getSelectedComponent() == tab;
            if (hover > 0.01f) {
                g2.setColor(alpha(mix(theme.hi, theme.fg, .15f), (int) (255 * hover)));
                g2.fillRoundRect(1, 1, w - 2, h - 2, 8, 8);
            }
            if (tab.dirty && hover < 0.5f) {
                g2.setColor(theme.accent);
                g2.fill(new Ellipse2D.Float(w / 2f - 4, h / 2f - 4, 8, 8));
            } else {
                Icons.CLOSE.paint(translate(g2, (w - 12) / 2f, (h - 12) / 2f),
                        12f, hover > 0.5f ? theme.fg : alpha(theme.dim, sel ? 255 : 150));
            }
            g2.dispose();
        }

        private Graphics2D translate(Graphics2D g, float x, float y) { g.translate(x, y); return g; }
    }

    class TabHeader extends JPanel {
        final DocTab tab;
        final JLabel label = new JLabel();
        final TabClose close;

        TabHeader(DocTab t) {
            super(new FlowLayout(FlowLayout.LEFT, 6, 0));
            tab = t;
            close = new TabClose(t);
            setOpaque(false);
            label.setBorder(new EmptyBorder(2, 4, 2, 0));
            label.setFont(ui(Font.PLAIN, 13f));
            add(label);
            add(close);
        }

        void refresh() {
            label.setText(tab.title());
            label.setForeground(tabs.getSelectedComponent() == tab ? theme.fg : theme.dim);
            close.repaint();
        }
    }

    // ================= LINE NUMBERS =================

    class LineNumbers extends JComponent {
        final JTextArea area;

        LineNumbers(JTextArea a) {
            area = a;
            setOpaque(true);
            a.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { revalidate(); repaint(); }
                @Override public void removeUpdate(DocumentEvent e) { revalidate(); repaint(); }
                @Override public void changedUpdate(DocumentEvent e) { }
            });
            a.addCaretListener(e -> repaint());
            a.addComponentListener(new ComponentAdapter() {
                @Override public void componentResized(ComponentEvent e) { repaint(); }
            });
        }

        @Override public Dimension getPreferredSize() {
            int digits = Math.max(3, String.valueOf(area.getLineCount()).length());
            FontMetrics fm = getFontMetrics(area.getFont().deriveFont(area.getFont().getSize2D() - 2));
            return new Dimension(fm.charWidth('0') * digits + 30, area.getHeight());
        }

        @Override protected void paintComponent(Graphics g) {
            Rectangle clip = g.getClipBounds();
            g.setColor(theme.bg);
            g.fillRect(clip.x, clip.y, clip.width, clip.height);
            Graphics2D g2 = aa(g);
            Font f = area.getFont().deriveFont(area.getFont().getSize2D() - 2);
            g2.setFont(f);
            FontMetrics fm = g2.getFontMetrics();
            FontMetrics areaFm = area.getFontMetrics(area.getFont());
            Element root = area.getDocument().getDefaultRootElement();
            int first = root.getElementIndex(area.viewToModel2D(new Point(0, clip.y)));
            int last = root.getElementIndex(area.viewToModel2D(new Point(0, clip.y + clip.height)));
            int caretLine = root.getElementIndex(area.getCaretPosition());
            for (int i = first; i <= last; i++) {
                try {
                    Rectangle2D r = area.modelToView2D(root.getElement(i).getStartOffset());
                    if (r == null) continue;
                    String s = String.valueOf(i + 1);
                    g2.setColor(i == caretLine ? theme.accent : theme.gutterFg);
                    int base = (int) r.getY() + areaFm.getAscent() - (areaFm.getAscent() - fm.getAscent()) / 2 - 1;
                    g2.drawString(s, getWidth() - 14 - fm.stringWidth(s), base);
                } catch (BadLocationException ignored) { }
            }
            g2.dispose();
        }
    }

    // ================= CUSTOM LOOK: TABS + SCROLLBARS =================

    class FlatTabsUI extends BasicTabbedPaneUI {
        @Override protected void installDefaults() {
            super.installDefaults();
            tabInsets = new Insets(6, 8, 6, 8);
            selectedTabPadInsets = new Insets(0, 0, 0, 0);
            tabAreaInsets = new Insets(8, 10, 0, 10);
            contentBorderInsets = new Insets(0, 0, 0, 0);
        }

        @Override protected void paintTabBackground(Graphics g, int placement, int index, int x, int y, int w, int h, boolean sel) {
            Graphics2D g2 = aa(g);
            if (sel) {
                g2.setColor(theme.bg);
                g2.fillRoundRect(x, y, w, h + 14, 14, 14);
                g2.setColor(theme.accent);
                g2.fillRoundRect(x + w / 2 - 12, y + 1, 24, 3, 3, 3);
            } else if (index == getRolloverTab()) {
                g2.setColor(alpha(theme.hi, 210));
                g2.fillRoundRect(x + 2, y + 3, w - 4, h - 4, 10, 10);
            }
            g2.dispose();
        }

        @Override protected void paintTabBorder(Graphics g, int placement, int index, int x, int y, int w, int h, boolean sel) { }
        @Override protected void paintFocusIndicator(Graphics g, int placement, Rectangle[] rects, int index,
                                                     Rectangle iconRect, Rectangle textRect, boolean sel) { }
        @Override protected void paintContentBorder(Graphics g, int placement, int selectedIndex) { }
        @Override protected int getTabLabelShiftY(int placement, int index, boolean sel) { return 0; }
        @Override protected int getTabLabelShiftX(int placement, int index, boolean sel) { return 0; }
    }

    class FlatScrollUI extends BasicScrollBarUI {
        @Override protected void configureScrollBarColors() {
            thumbColor = mix(theme.bg, theme.fg, .22f);
            trackColor = theme.bg;
        }

        private JButton zero() {
            JButton b = new JButton();
            Dimension d = new Dimension(0, 0);
            b.setPreferredSize(d); b.setMinimumSize(d); b.setMaximumSize(d);
            b.setFocusable(false);
            return b;
        }

        @Override protected JButton createDecreaseButton(int orientation) { return zero(); }
        @Override protected JButton createIncreaseButton(int orientation) { return zero(); }
        @Override public Dimension getPreferredSize(JComponent c) { return new Dimension(12, 12); }

        @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
            g.setColor(trackColor);
            g.fillRect(r.x, r.y, r.width, r.height);
        }

        @Override protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
            if (r.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g2 = aa(g);
            g2.setColor(isThumbRollover() || isDragging ? mix(theme.bg, theme.fg, .42f) : thumbColor);
            g2.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 8, 8);
            g2.dispose();
        }
    }

    // ================= HEADER + STATUS BAR =================

    class Logo extends JComponent {
        Logo() { setPreferredSize(new Dimension(138, 34)); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int s = 26, y = (getHeight() - s) / 2;
            g2.setPaint(new GradientPaint(0, y, theme.accent, s, y + s, mix(theme.accent, theme.dark ? Color.WHITE : Color.BLACK, .35f)));
            g2.fillRoundRect(2, y, s, s, 9, 9);
            g2.setColor(Color.WHITE);
            g2.setFont(ui(Font.BOLD, 15f));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString("N", 2 + (s - fm.stringWidth("N")) / 2, y + (s - fm.getHeight()) / 2 + fm.getAscent());
            g2.setColor(theme.fg);
            g2.setFont(ui(Font.BOLD, 15f));
            fm = g2.getFontMetrics();
            g2.drawString("NoteNest", 36, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    private JPanel buildHeader() {
        JPanel h = new JPanel(new BorderLayout());
        h.setBorder(new EmptyBorder(8, 14, 8, 12));
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        right.setOpaque(false);
        right.add(new IconButton(Icons.PLUS, "New tab (" + accelText(KeyEvent.VK_N, CTRL) + ")", this::newTab));
        right.add(new IconButton(Icons.FOLDER, "Open (" + accelText(KeyEvent.VK_O, CTRL) + ")", this::openDialog));
        right.add(new IconButton(Icons.SAVE, "Save (" + accelText(KeyEvent.VK_S, CTRL) + ")", () -> save(cur())));
        right.add(Box.createHorizontalStrut(8));
        right.add(new IconButton(Icons.UNDO, "Undo", this::undo));
        right.add(new IconButton(Icons.REDO, "Redo", this::redo));
        right.add(Box.createHorizontalStrut(8));
        right.add(new IconButton(Icons.SEARCH, "Find (" + accelText(KeyEvent.VK_F, CTRL) + ")", () -> findBar.open(false)));
        themeBtn = new IconButton(Icons.THEME, "Next theme (" + accelText(KeyEvent.VK_D, CTRL | SHIFT) + ")",
                () -> setTheme((themeIndex + 1) % THEMES.length));
        right.add(themeBtn);
        zenBtn = new IconButton(Icons.ZEN, "Zen mode (F11)", () -> setZen(!zen));
        right.add(zenBtn);
        right.add(new IconButton(Icons.COMMAND, "Command palette (" + accelText(KeyEvent.VK_K, CTRL) + ")", () -> palette.open()));
        h.add(right, BorderLayout.EAST);
        return h;
    }

    private JPanel buildHeaderLeft() {
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        logo = new Logo();
        left.add(logo);
        left.add(menuBar);
        return left;
    }

    private JPanel buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout());
        posItem = new StatusItem(true, "Go to line (" + accelText(KeyEvent.VK_G, CTRL) + ")", this::gotoLine);
        countItem = new StatusItem(false, null, null);
        zoomItem = new StatusItem(true, "Reset zoom", () -> { fontSize = DEFAULT_FONT_SIZE; applyFont(); toast.show("Zoom 100%"); });
        eolItem = new StatusItem(true, "Click to switch line endings", this::toggleEol);
        encItem = new StatusItem(true, "Click to toggle UTF-8 BOM", this::toggleBom);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        right.setOpaque(false);
        right.add(countItem);
        right.add(zoomItem);
        right.add(eolItem);
        right.add(encItem);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        left.add(posItem);
        bar.add(left, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private void toggleEol() {
        DocTab t = cur();
        t.eol = t.eol.equals("\r\n") ? "\n" : "\r\n";
        markDirty(t);
        toast.show("Line endings: " + (t.eol.equals("\r\n") ? "CRLF (Windows)" : "LF (Unix / macOS)"));
    }

    private void toggleBom() {
        DocTab t = cur();
        if (!t.charset.equals(StandardCharsets.UTF_8)) {
            t.charset = StandardCharsets.UTF_8;
            markDirty(t);
            toast.show("Will be saved as UTF-8");
            return;
        }
        t.bom = !t.bom;
        markDirty(t);
        toast.show(t.bom ? "UTF-8 with BOM" : "UTF-8");
    }

    private void markDirty(DocTab t) {
        if (!t.dirty) { t.dirty = true; t.refreshHeader(); updateTitle(); }
        sessionChanged = true;
        updateStatus();
    }

    // ================= THEMING =================

    private void applyTheme() {
        Theme th = theme;
        Object[][] colors = {
                {"MenuBar.background", th.surface}, {"MenuBar.foreground", th.fg},
                {"Menu.background", th.surface}, {"Menu.foreground", th.fg},
                {"MenuItem.background", th.surface}, {"MenuItem.foreground", th.fg},
                {"CheckBoxMenuItem.background", th.surface}, {"CheckBoxMenuItem.foreground", th.fg},
                {"RadioButtonMenuItem.background", th.surface}, {"RadioButtonMenuItem.foreground", th.fg},
                {"PopupMenu.background", th.surface}, {"PopupMenu.foreground", th.fg},
                {"Menu.selectionBackground", th.hi}, {"Menu.selectionForeground", th.fg},
                {"MenuItem.selectionBackground", th.hi}, {"MenuItem.selectionForeground", th.fg},
                {"CheckBoxMenuItem.selectionBackground", th.hi}, {"CheckBoxMenuItem.selectionForeground", th.fg},
                {"RadioButtonMenuItem.selectionBackground", th.hi}, {"RadioButtonMenuItem.selectionForeground", th.fg},
                {"MenuItem.acceleratorForeground", th.dim}, {"MenuItem.acceleratorSelectionForeground", th.dim},
                {"CheckBoxMenuItem.acceleratorForeground", th.dim}, {"CheckBoxMenuItem.acceleratorSelectionForeground", th.dim},
                {"RadioButtonMenuItem.acceleratorForeground", th.dim}, {"RadioButtonMenuItem.acceleratorSelectionForeground", th.dim},
                {"Menu.acceleratorForeground", th.dim}, {"Menu.acceleratorSelectionForeground", th.dim},
                {"MenuItem.disabledForeground", th.gutterFg}, {"Menu.disabledForeground", th.gutterFg},
                {"CheckBoxMenuItem.disabledForeground", th.gutterFg},
                {"Separator.foreground", th.border}, {"Separator.background", th.surface},
                {"Panel.background", th.surface}, {"OptionPane.background", th.surface}, {"OptionPane.messageForeground", th.fg},
                {"Label.foreground", th.fg}, {"CheckBox.background", th.surface}, {"CheckBox.foreground", th.fg},
                {"TextField.background", th.bg}, {"TextField.foreground", th.fg}, {"TextField.caretForeground", th.accent},
                {"TextField.selectionBackground", th.selection}, {"TextField.selectionForeground", th.fg},
                {"FormattedTextField.background", th.bg}, {"FormattedTextField.foreground", th.fg},
                {"FormattedTextField.caretForeground", th.accent},
                {"FormattedTextField.selectionBackground", th.selection}, {"FormattedTextField.selectionForeground", th.fg},
                {"ComboBox.background", th.bg}, {"ComboBox.foreground", th.fg},
                {"ComboBox.selectionBackground", th.selection}, {"ComboBox.selectionForeground", th.fg},
                {"List.background", th.bg}, {"List.foreground", th.fg},
                {"List.selectionBackground", th.selection}, {"List.selectionForeground", th.fg},
                {"Spinner.background", th.bg}, {"Spinner.foreground", th.fg},
                {"ToolTip.background", th.hi}, {"ToolTip.foreground", th.fg},
        };
        for (Object[] c : colors) UIManager.put(c[0], new ColorUIResource((Color) c[1]));
        // plain (non-UIResource) colors make Metal draw flat buttons instead of its glossy gradient
        UIManager.put("Button.background", th.hi);
        UIManager.put("Button.foreground", th.fg);
        UIManager.put("Button.select", mix(th.hi, th.accent, .25f));
        UIManager.put("Button.focus", th.accent);
        UIManager.put("Button.border", new BorderUIResource(new CompoundBorder(
                BorderFactory.createLineBorder(th.border), new EmptyBorder(5, 16, 5, 16))));
        UIManager.put("PopupMenu.border", new BorderUIResource(new CompoundBorder(
                BorderFactory.createLineBorder(th.border), new EmptyBorder(4, 2, 4, 2))));
        UIManager.put("ToolTip.border", new BorderUIResource(BorderFactory.createLineBorder(th.border)));
        UIManager.put("MenuBar.border", new BorderUIResource(new EmptyBorder(0, 0, 0, 0)));

        SwingUtilities.updateComponentTreeUI(this);
        SwingUtilities.updateComponentTreeUI(areaPopup);

        getContentPane().setBackground(th.bg);
        header.setBackground(th.surface);
        header.setOpaque(true);
        header.setBorder(new CompoundBorder(new MatteBorder(0, 0, 1, 0, th.border), new EmptyBorder(7, 14, 7, 12)));
        menuBar.setOpaque(false);
        menuBar.setBorder(null);
        for (int i = 0; i < menuBar.getMenuCount(); i++) {
            JMenu m = menuBar.getMenu(i);
            m.setOpaque(false);
            m.setFont(ui(Font.PLAIN, 13f));
            m.setBorder(new EmptyBorder(6, 9, 6, 9));
        }
        tabs.setBackground(th.surface);
        tabs.setForeground(th.fg);
        statusBar.setOpaque(true);
        statusBar.setBackground(th.surface);
        statusBar.setBorder(new CompoundBorder(new MatteBorder(1, 0, 0, 0, th.border), new EmptyBorder(3, 8, 3, 8)));
        palette.styleScroll();
        findBar.applyColors();
        for (DocTab t : allTabs()) styleTab(t);
        themeBtn.setToolTipText("Theme: " + th.name + " (click for next)");
        revalidate();
        repaint();
    }

    private void setTheme(int idx) {
        themeIndex = idx;
        theme = THEMES[idx];
        if (themeItems != null) themeItems[idx].setSelected(true);
        applyTheme();
        toast.show("Theme: " + theme.name);
    }

    private void styleTab(DocTab t) {
        Theme th = theme;
        JTextArea a = t.area;
        a.setFont(font());
        a.setBackground(th.bg);
        a.setForeground(th.fg);
        a.setCaretColor(th.accent);
        a.setSelectionColor(th.selection);
        a.setSelectedTextColor(th.fg);
        t.setBackground(th.bg);
        t.scroll.setBorder(new EmptyBorder(0, 0, 0, 0));
        t.scroll.setViewportBorder(null);
        t.scroll.setBackground(th.bg);
        t.scroll.getViewport().setBackground(th.bg);
        t.scroll.getVerticalScrollBar().setUI(new FlatScrollUI());
        t.scroll.getHorizontalScrollBar().setUI(new FlatScrollUI());
        t.lines.revalidate();
        t.lines.repaint();
        if (t.header != null) t.header.refresh();
    }

    private void applyFont() {
        Font f = font();
        for (DocTab t : allTabs()) {
            t.area.setFont(f);
            t.lines.revalidate();
            t.lines.repaint();
        }
        updateStatus();
    }

    private void zoom(int delta) {
        fontSize = Math.max(MIN_FONT, Math.min(MAX_FONT, fontSize + delta));
        applyFont();
        toast.show("Zoom " + zoomPercent() + "%");
    }

    private int zoomPercent() { return Math.round(fontSize * 100f / DEFAULT_FONT_SIZE); }

    private void setZen(boolean on) {
        zen = on;
        // collapse (don't hide) the header: menu accelerators only work while the menu bar is "showing"
        header.setPreferredSize(on ? new Dimension(0, 0) : null);
        statusBar.setVisible(!on && showStatus);
        for (DocTab t : allTabs()) t.scroll.setRowHeaderView(showLines && !on ? t.lines : null);
        zenBtn.active = on;
        toast.show(on ? "Zen mode on - press F11 to exit" : "Zen mode off");
        revalidate();
        layoutOverlays();
    }

    // ================= MENUS =================

    private JMenuItem item(String text, int key, int mods, Runnable r) {
        JMenuItem m = new JMenuItem(text);
        if (key != 0) m.setAccelerator(KeyStroke.getKeyStroke(key, mods));
        m.addActionListener(e -> r.run());
        if (registering) commands.add(new Cmd(cmdGroup + text.replace("...", ""), key != 0 ? accelText(key, mods) : "", r));
        return m;
    }

    private JCheckBoxMenuItem check(String text, int key, int mods, boolean on, Consumer<Boolean> c) {
        JCheckBoxMenuItem m = new JCheckBoxMenuItem(text, on);
        if (key != 0) m.setAccelerator(KeyStroke.getKeyStroke(key, mods));
        m.addActionListener(e -> c.accept(m.isSelected()));
        if (registering) commands.add(new Cmd(cmdGroup + text, key != 0 ? accelText(key, mods) : "", m::doClick));
        return m;
    }

    private void buildMenus() {
        registering = true;
        menuBar = new JMenuBar();

        cmdGroup = "File: ";
        JMenu file = new JMenu("File");
        file.add(item("New Tab", KeyEvent.VK_N, CTRL, this::newTab));
        file.add(item("Open...", KeyEvent.VK_O, CTRL, this::openDialog));
        recentMenu = new JMenu("Open Recent");
        file.add(recentMenu);
        rebuildRecent();
        file.addSeparator();
        file.add(item("Save", KeyEvent.VK_S, CTRL, () -> save(cur())));
        file.add(item("Save As...", KeyEvent.VK_S, CTRL | SHIFT, () -> saveAs(cur())));
        file.add(item("Save All", KeyEvent.VK_S, CTRL | ALT, this::saveAll));
        file.addSeparator();
        file.add(item("Print...", KeyEvent.VK_P, CTRL, this::printFile));
        file.addSeparator();
        file.add(item("Close Tab", KeyEvent.VK_W, CTRL, () -> closeTab(cur())));
        file.add(item("Exit", KeyEvent.VK_Q, CTRL, this::exitApp));

        cmdGroup = "Edit: ";
        JMenu edit = new JMenu("Edit");
        edit.add(item("Undo", KeyEvent.VK_Z, CTRL, this::undo));
        edit.add(item("Redo", KeyEvent.VK_Y, CTRL, this::redo));
        edit.addSeparator();
        edit.add(item("Cut", KeyEvent.VK_X, CTRL, () -> cur().area.cut()));
        edit.add(item("Copy", KeyEvent.VK_C, CTRL, () -> cur().area.copy()));
        edit.add(item("Paste", KeyEvent.VK_V, CTRL, () -> cur().area.paste()));
        edit.add(item("Select All", KeyEvent.VK_A, CTRL, () -> cur().area.selectAll()));
        edit.addSeparator();
        edit.add(item("Find...", KeyEvent.VK_F, CTRL, () -> findBar.open(false)));
        edit.add(item("Find Next", KeyEvent.VK_F3, 0, () -> findAgain(true)));
        edit.add(item("Find Previous", KeyEvent.VK_F3, SHIFT, () -> findAgain(false)));
        edit.add(item("Replace...", KeyEvent.VK_H, CTRL, () -> findBar.open(true)));
        edit.add(item("Go To Line...", KeyEvent.VK_G, CTRL, this::gotoLine));
        edit.addSeparator();
        edit.add(item("Duplicate Line / Selection", KeyEvent.VK_D, CTRL, this::duplicateLine));
        edit.add(item("Delete Line", KeyEvent.VK_K, CTRL | SHIFT, this::deleteLine));
        edit.add(item("Move Line Up", KeyEvent.VK_UP, ALT, () -> moveLine(-1)));
        edit.add(item("Move Line Down", KeyEvent.VK_DOWN, ALT, () -> moveLine(1)));
        edit.addSeparator();
        edit.add(item("Insert Date / Time", KeyEvent.VK_F5, 0, this::insertDateTime));
        edit.add(item("UPPERCASE Selection", KeyEvent.VK_U, CTRL | SHIFT, () -> convertCase(true)));
        edit.add(item("lowercase Selection", KeyEvent.VK_U, CTRL, () -> convertCase(false)));
        edit.add(item("Trim Trailing Spaces", 0, 0, this::trimTrailing));

        cmdGroup = "Format: ";
        JMenu format = new JMenu("Format");
        format.add(check("Word Wrap", KeyEvent.VK_Z, ALT, wrap, on -> {
            wrap = on;
            for (DocTab t : allTabs()) t.area.setLineWrap(on);
            toast.show(on ? "Word wrap on" : "Word wrap off");
        }));
        format.add(item("Font...", 0, 0, this::chooseFont));
        format.addSeparator();
        format.add(item("Zoom In", KeyEvent.VK_EQUALS, CTRL, () -> zoom(1)));
        format.add(item("Zoom Out", KeyEvent.VK_MINUS, CTRL, () -> zoom(-1)));
        format.add(item("Reset Zoom", KeyEvent.VK_0, CTRL, () -> { fontSize = DEFAULT_FONT_SIZE; applyFont(); toast.show("Zoom 100%"); }));

        cmdGroup = "View: ";
        JMenu view = new JMenu("View");
        JMenu themeMenu = new JMenu("Theme");
        ButtonGroup bg = new ButtonGroup();
        themeItems = new JRadioButtonMenuItem[THEMES.length];
        for (int i = 0; i < THEMES.length; i++) {
            final int idx = i;
            JRadioButtonMenuItem ri = new JRadioButtonMenuItem(THEMES[i].name, i == themeIndex);
            ri.addActionListener(e -> { if (idx != themeIndex) setTheme(idx); });
            bg.add(ri);
            themeMenu.add(ri);
            themeItems[i] = ri;
            commands.add(new Cmd("Theme: " + THEMES[i].name, "", () -> setTheme(idx)));
        }
        view.add(themeMenu);
        view.add(item("Next Theme", KeyEvent.VK_D, CTRL | SHIFT, () -> setTheme((themeIndex + 1) % THEMES.length)));
        view.add(item("Zen Mode", KeyEvent.VK_F11, 0, () -> setZen(!zen)));
        view.addSeparator();
        view.add(check("Line Numbers", 0, 0, showLines, on -> {
            showLines = on;
            for (DocTab t : allTabs()) t.scroll.setRowHeaderView(on && !zen ? t.lines : null);
        }));
        view.add(check("Status Bar", 0, 0, showStatus, on -> { showStatus = on; statusBar.setVisible(on && !zen); revalidate(); }));
        view.add(check("Always on Top", 0, 0, isAlwaysOnTop(), on -> {
            try { setAlwaysOnTop(on); } catch (SecurityException ignored) { }
        }));
        view.addSeparator();
        view.add(item("Next Tab", KeyEvent.VK_PAGE_DOWN, CTRL, () -> switchTab(1)));
        view.add(item("Previous Tab", KeyEvent.VK_PAGE_UP, CTRL, () -> switchTab(-1)));
        view.add(item("Command Palette", KeyEvent.VK_P, CTRL | SHIFT, () -> palette.open()));

        cmdGroup = "Help: ";
        JMenu help = new JMenu("Help");
        help.add(item("Keyboard Shortcuts", 0, 0, this::showShortcuts));
        help.add(item("About NoteNest", 0, 0, this::showAbout));

        menuBar.add(file);
        menuBar.add(edit);
        menuBar.add(format);
        menuBar.add(view);
        menuBar.add(help);
        registering = false;
    }

    private void buildPopup() {
        areaPopup = new JPopupMenu();
        areaPopup.add(item("Undo", 0, 0, this::undo));
        areaPopup.add(item("Redo", 0, 0, this::redo));
        areaPopup.addSeparator();
        areaPopup.add(item("Cut", 0, 0, () -> cur().area.cut()));
        areaPopup.add(item("Copy", 0, 0, () -> cur().area.copy()));
        areaPopup.add(item("Paste", 0, 0, () -> cur().area.paste()));
        areaPopup.addSeparator();
        areaPopup.add(item("Select All", 0, 0, () -> cur().area.selectAll()));
        areaPopup.addSeparator();
        areaPopup.add(item("Command Palette...", 0, 0, () -> palette.open()));
    }

    private void installGlobalKeys() {
        JRootPane root = getRootPane();
        InputMap im = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = root.getActionMap();
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ADD, CTRL), "zoomIn");
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, CTRL), "zoomOut");
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, CTRL | SHIFT), "zoomIn");
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_K, CTRL), "palette");
        am.put("zoomIn", new AbstractAction() { public void actionPerformed(ActionEvent e) { zoom(1); } });
        am.put("zoomOut", new AbstractAction() { public void actionPerformed(ActionEvent e) { zoom(-1); } });
        am.put("palette", new AbstractAction() { public void actionPerformed(ActionEvent e) { palette.open(); } });
    }

    private void switchTab(int d) {
        int n = tabs.getTabCount();
        if (n > 1) tabs.setSelectedIndex((tabs.getSelectedIndex() + d + n) % n);
    }

    // ================= TAB MANAGEMENT =================

    DocTab cur() {
        Component c = tabs == null ? null : tabs.getSelectedComponent();
        return c instanceof DocTab ? (DocTab) c : null;
    }

    private List<DocTab> allTabs() {
        List<DocTab> list = new ArrayList<>();
        for (int i = 0; i < tabs.getTabCount(); i++) list.add((DocTab) tabs.getComponentAt(i));
        return list;
    }

    private String nextUntitled() {
        untitledCount++;
        return untitledCount == 1 ? "Untitled" : "Untitled " + untitledCount;
    }

    DocTab newTab() {
        DocTab t = new DocTab();
        t.untitled = nextUntitled();
        addTab(t);
        t.area.requestFocusInWindow();
        return t;
    }

    private void addTab(DocTab t) {
        tabs.addTab("", t);
        int i = tabs.indexOfComponent(t);
        t.header = new TabHeader(t);
        tabs.setTabComponentAt(i, t.header);
        styleTab(t);
        t.refreshHeader();
        tabs.setSelectedComponent(t);
        sessionChanged = true;
    }

    boolean closeTab(DocTab t) {
        if (t == null || !confirmClose(t)) return false;
        tabs.remove(t);
        if (tabs.getTabCount() == 0) newTab();
        sessionChanged = true;
        updateTitle();
        updateCounts();
        return true;
    }

    private boolean confirmClose(DocTab t) {
        if (!t.dirty) return true;
        tabs.setSelectedComponent(t);
        Object[] opts = {"Save", "Don't Save", "Cancel"};
        int r = JOptionPane.showOptionDialog(this, "Do you want to save changes to \"" + t.title() + "\"?",
                APP, JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, opts, opts[0]);
        if (r == 0) return save(t);
        return r == 1;
    }

    private void moveTab(int from, int to) {
        DocTab t = (DocTab) tabs.getComponentAt(from);
        TabHeader h = t.header;
        String tip = tabs.getToolTipTextAt(from);
        tabs.removeTabAt(from);
        tabs.insertTab("", null, t, tip, to);
        tabs.setTabComponentAt(to, h);
        tabs.setSelectedIndex(to);
        sessionChanged = true;
    }

    private void installTabMouse() {
        MouseAdapter ma = new MouseAdapter() {
            int dragFrom = -1;

            @Override public void mousePressed(MouseEvent e) {
                dragFrom = tabs.indexAtLocation(e.getX(), e.getY());
                handleTabClick(e);
            }

            @Override public void mouseReleased(MouseEvent e) {
                dragFrom = -1;
                if (e.isPopupTrigger()) handleTabClick(e);
            }

            @Override public void mouseDragged(MouseEvent e) {
                if (dragFrom < 0 || !SwingUtilities.isLeftMouseButton(e)) return;
                int to = tabs.indexAtLocation(e.getX(), e.getY());
                if (to >= 0 && to != dragFrom) {
                    moveTab(dragFrom, to);
                    dragFrom = to;
                }
            }

            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2
                        && tabs.indexAtLocation(e.getX(), e.getY()) < 0) newTab();
            }
        };
        tabs.addMouseListener(ma);
        tabs.addMouseMotionListener(ma);
    }

    private void handleTabClick(MouseEvent e) {
        int i = tabs.indexAtLocation(e.getX(), e.getY());
        if (i < 0) return;
        DocTab t = (DocTab) tabs.getComponentAt(i);
        if (SwingUtilities.isMiddleMouseButton(e)) {
            closeTab(t);
        } else if (e.isPopupTrigger()) {
            JPopupMenu m = new JPopupMenu();
            m.add(item("Close", 0, 0, () -> closeTab(t)));
            m.add(item("Close Others", 0, 0, () -> {
                for (DocTab o : allTabs()) if (o != t && !closeTab(o)) break;
            }));
            if (t.file != null) {
                m.addSeparator();
                m.add(item("Copy Full Path", 0, 0, () -> {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(t.file.getPath()), null);
                    toast.show("Path copied");
                }));
            }
            m.show(tabs, e.getX(), e.getY());
        }
    }

    private void updateTitle() {
        DocTab t = cur();
        setTitle(t == null ? APP : (t.dirty ? "\u25CF " : "") + t.title() + " \u2014 " + APP);
    }

    // ================= FILE OPERATIONS =================

    private File lastDir() {
        File d = new File(prefs.get("lastDir", System.getProperty("user.home")));
        return d.isDirectory() ? d : new File(System.getProperty("user.home"));
    }

    private void openDialog() {
        JFileChooser ch = new JFileChooser(lastDir());
        ch.setMultiSelectionEnabled(true);
        if (ch.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
            for (File f : ch.getSelectedFiles()) openFile(f);
    }

    void openFile(File f) {
        File file = f.getAbsoluteFile();
        for (DocTab t : allTabs()) {
            if (file.equals(t.file)) {
                tabs.setSelectedComponent(t);
                return;
            }
        }
        if (!file.isFile()) {
            error("File not found:\n" + file);
            recent.remove(file.getPath());
            rebuildRecent();
            return;
        }
        try {
            long size = file.length();
            if (size > 25L * 1024 * 1024 && JOptionPane.showConfirmDialog(this,
                    "This file is " + (size / 1024 / 1024) + " MB. Large files can be slow. Open anyway?",
                    APP, JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;

            Decoded d = decode(Files.readAllBytes(file.toPath()));

            DocTab placeholder = null;
            if (tabs.getTabCount() == 1) {
                DocTab only = (DocTab) tabs.getComponentAt(0);
                if (only.file == null && !only.dirty && only.area.getDocument().getLength() == 0) placeholder = only;
            }

            DocTab t = new DocTab();
            t.file = file;
            t.charset = d.charset;
            t.bom = d.bom;
            t.eol = d.eol;
            t.lastModified = file.lastModified();
            t.setContent(d.text);
            addTab(t);
            if (placeholder != null) tabs.remove(placeholder);

            prefs.put("lastDir", String.valueOf(file.getParent()));
            addRecent(file);
            updateTitle();
            updateCounts();
            toast.show("Opened " + file.getName());
        } catch (IOException | OutOfMemoryError ex) {
            error("Could not open file:\n" + file + "\n\n" + ex.getMessage());
        }
    }

    boolean save(DocTab t) {
        if (t == null) return false;
        return t.file == null ? saveAs(t) : writeFile(t, t.file);
    }

    boolean saveAs(DocTab t) {
        if (t == null) return false;
        JFileChooser ch = new JFileChooser(t.file != null ? t.file.getParentFile() : lastDir());
        ch.setSelectedFile(t.file != null ? t.file : new File(ch.getCurrentDirectory(), t.untitled + ".txt"));
        if (ch.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return false;
        File f = ch.getSelectedFile().getAbsoluteFile();
        if (f.exists() && !f.equals(t.file) && JOptionPane.showConfirmDialog(this,
                f.getName() + " already exists.\nDo you want to replace it?", APP,
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return false;
        return writeFile(t, f);
    }

    private boolean writeFile(DocTab t, File f) {
        try {
            String text = t.area.getText();
            if (!"\n".equals(t.eol)) text = text.replace("\n", t.eol);
            Charset cs = t.charset;
            if (!cs.newEncoder().canEncode(text)) {
                cs = StandardCharsets.UTF_8;
                t.charset = cs;
                toast.show("Saved as UTF-8 (old encoding couldn't hold every character)");
            }
            byte[] body = text.getBytes(cs);
            byte[] out = body;
            if (t.bom && cs == StandardCharsets.UTF_8) {
                out = new byte[body.length + 3];
                out[0] = (byte) 0xEF; out[1] = (byte) 0xBB; out[2] = (byte) 0xBF;
                System.arraycopy(body, 0, out, 3, body.length);
            }
            Files.write(f.toPath(), out);

            t.file = f;
            t.dirty = false;
            t.lastModified = f.lastModified();
            t.refreshHeader();
            prefs.put("lastDir", String.valueOf(f.getParent()));
            addRecent(f);
            sessionChanged = true;
            updateTitle();
            updateStatus();
            toast.show("Saved " + f.getName());
            return true;
        } catch (IOException ex) {
            error("Could not save file:\n" + f + "\n\n" + ex.getMessage());
            return false;
        }
    }

    private void saveAll() {
        for (DocTab t : allTabs()) if (t.dirty && !save(t)) return;
        toast.show("All files saved");
    }

    private void printFile() {
        try {
            cur().area.print();
        } catch (PrinterException ex) {
            error("Printing failed:\n" + ex.getMessage());
        }
    }

    private void reloadFromDisk(DocTab t) {
        try {
            Decoded d = decode(Files.readAllBytes(t.file.toPath()));
            int caret = t.area.getCaretPosition();
            t.charset = d.charset;
            t.bom = d.bom;
            t.eol = d.eol;
            t.setContent(d.text);
            t.area.setCaretPosition(Math.min(caret, d.text.length()));
            t.dirty = false;
            t.lastModified = t.file.lastModified();
            t.refreshHeader();
            updateTitle();
            updateCounts();
        } catch (IOException ex) {
            toast.show("Could not reload " + t.title());
        }
    }

    private void checkExternalChange() {
        if (checkingExternal) return;
        DocTab t = cur();
        if (t == null || t.file == null || !t.file.exists()) return;
        long lm = t.file.lastModified();
        if (lm == t.lastModified) return;
        checkingExternal = true;
        try {
            if (!t.dirty) {
                reloadFromDisk(t);
                toast.show("\"" + t.title() + "\" changed on disk - reloaded");
            } else {
                int r = JOptionPane.showConfirmDialog(this,
                        "\"" + t.title() + "\" was changed by another program.\n"
                                + "Reload it and lose your unsaved changes?",
                        "File changed on disk", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                if (r == JOptionPane.YES_OPTION) reloadFromDisk(t);
                else t.lastModified = lm;
            }
        } finally {
            checkingExternal = false;
        }
    }

    private void addRecent(File f) {
        recent.remove(f.getPath());
        recent.addFirst(f.getPath());
        while (recent.size() > MAX_RECENT) recent.removeLast();
        rebuildRecent();
        prefs.put("recent", String.join("\n", recent));
    }

    private void rebuildRecent() {
        boolean was = registering;
        registering = false;
        recentMenu.removeAll();
        if (recent.isEmpty()) {
            JMenuItem none = new JMenuItem("(empty)");
            none.setEnabled(false);
            recentMenu.add(none);
        } else {
            for (String p : new ArrayList<>(recent)) recentMenu.add(item(p, 0, 0, () -> openFile(new File(p))));
            recentMenu.addSeparator();
            recentMenu.add(item("Clear Recent Files", 0, 0, () -> {
                recent.clear();
                prefs.put("recent", "");
                rebuildRecent();
            }));
        }
        registering = was;
    }

    private void error(String msg) {
        JOptionPane.showMessageDialog(this, msg, APP, JOptionPane.ERROR_MESSAGE);
    }

    // ================= DRAG & DROP FILES =================

    private void installFileDrop(JTextArea area) {
        TransferHandler base = area.getTransferHandler();
        area.setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) {
                return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor) || base.canImport(s);
            }

            @Override public boolean importData(TransferSupport s) {
                if (s.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    try {
                        @SuppressWarnings("unchecked")
                        List<File> files = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                        SwingUtilities.invokeLater(() -> { for (File f : files) if (f.isFile()) openFile(f); });
                        return true;
                    } catch (Exception ex) {
                        return false;
                    }
                }
                return base.importData(s);
            }

            @Override public int getSourceActions(JComponent c) { return base.getSourceActions(c); }

            @Override public void exportToClipboard(JComponent c, Clipboard clip, int action) {
                base.exportToClipboard(c, clip, action);
            }

            @Override public void exportAsDrag(JComponent c, InputEvent e, int action) {
                base.exportAsDrag(c, e, action);
            }
        });
        area.setDragEnabled(true);
    }

    // ================= SESSION (crash-proof "hot exit") =================

    private boolean saveSession() {
        try {
            Files.createDirectories(BACKUP_DIR);
            Properties p = new Properties();
            Set<String> keep = new HashSet<>();
            int n = 0, selected = 0;
            DocTab current = cur();
            for (DocTab t : allTabs()) {
                boolean hasText = t.area.getDocument().getLength() > 0;
                boolean needBackup = t.dirty || (t.file == null && hasText);
                if (t.file == null && !needBackup) continue;
                String k = "tab." + n + ".";
                p.setProperty(k + "path", t.file == null ? "" : t.file.getPath());
                p.setProperty(k + "untitled", t.untitled);
                p.setProperty(k + "dirty", String.valueOf(t.dirty));
                p.setProperty(k + "eol", t.eol.equals("\r\n") ? "CRLF" : t.eol.equals("\r") ? "CR" : "LF");
                p.setProperty(k + "charset", t.charset.name());
                p.setProperty(k + "bom", String.valueOf(t.bom));
                p.setProperty(k + "caret", String.valueOf(t.area.getCaretPosition()));
                if (needBackup) {
                    String name = t.id + ".txt";
                    Files.writeString(BACKUP_DIR.resolve(name), t.area.getText(), StandardCharsets.UTF_8);
                    keep.add(name);
                    p.setProperty(k + "backup", name);
                }
                if (t == current) selected = n;
                n++;
            }
            p.setProperty("count", String.valueOf(n));
            p.setProperty("selected", String.valueOf(selected));
            p.setProperty("untitledCount", String.valueOf(untitledCount));
            try (Writer w = Files.newBufferedWriter(SESSION_FILE, StandardCharsets.UTF_8)) {
                p.store(w, "NoteNest session");
            }
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(BACKUP_DIR)) {
                for (Path x : ds) if (!keep.contains(x.getFileName().toString())) Files.deleteIfExists(x);
            }
            sessionChanged = false;
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private boolean restoreSession() {
        if (!Files.exists(SESSION_FILE)) return false;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(SESSION_FILE, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException ex) {
            return false;
        }
        try {
            int n = Integer.parseInt(p.getProperty("count", "0"));
            int sel = Integer.parseInt(p.getProperty("selected", "0"));
            untitledCount = Integer.parseInt(p.getProperty("untitledCount", "0"));
            int restored = 0, selTab = -1;
            for (int i = 0; i < n; i++) {
                String k = "tab." + i + ".";
                String path = p.getProperty(k + "path", "");
                String backup = p.getProperty(k + "backup", "");
                File f = path.isEmpty() ? null : new File(path);
                DocTab t = new DocTab();
                String text = null;
                boolean dirty = Boolean.parseBoolean(p.getProperty(k + "dirty", "false"));
                try {
                    Path b = backup.isEmpty() ? null : BACKUP_DIR.resolve(backup);
                    if (b != null && Files.exists(b)) {
                        text = Files.readString(b, StandardCharsets.UTF_8);
                        String eol = p.getProperty(k + "eol", "LF");
                        t.eol = eol.equals("CRLF") ? "\r\n" : eol.equals("CR") ? "\r" : "\n";
                        try { t.charset = Charset.forName(p.getProperty(k + "charset", "UTF-8")); } catch (Exception ignored) { }
                        t.bom = Boolean.parseBoolean(p.getProperty(k + "bom", "false"));
                        dirty = true;
                    } else if (f != null && f.isFile()) {
                        Decoded d = decode(Files.readAllBytes(f.toPath()));
                        text = d.text; t.eol = d.eol; t.charset = d.charset; t.bom = d.bom;
                        dirty = false;
                    }
                } catch (IOException ex) {
                    text = null;
                }
                if (text == null) continue;
                t.file = f;
                t.untitled = p.getProperty(k + "untitled", nextUntitled());
                t.lastModified = f != null ? f.lastModified() : 0;
                t.setContent(text);
                t.dirty = dirty;
                try {
                    int caret = Integer.parseInt(p.getProperty(k + "caret", "0"));
                    t.area.setCaretPosition(Math.max(0, Math.min(caret, text.length())));
                } catch (NumberFormatException ignored) { }
                addTab(t);
                if (i == sel) selTab = restored;
                restored++;
            }
            if (restored > 0) tabs.setSelectedIndex(selTab >= 0 ? selTab : 0);
            sessionChanged = false;
            return restored > 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private void exitApp() {
        autosaveTimer.stop();
        if (!saveSession()) {
            for (DocTab t : allTabs()) {
                if (!confirmClose(t)) {
                    autosaveTimer.start();
                    return;
                }
            }
            try { Files.deleteIfExists(SESSION_FILE); } catch (IOException ignored) { }
        }
        savePrefs();
        dispose();
        System.exit(0);
    }

    // ================= EDIT OPERATIONS =================

    private void undo() {
        DocTab t = cur();
        try { if (t.undo.canUndo()) t.undo.undo(); } catch (CannotUndoException ignored) { }
    }

    private void redo() {
        DocTab t = cur();
        try { if (t.undo.canRedo()) t.undo.redo(); } catch (CannotRedoException ignored) { }
    }

    private void replaceWholeText(DocTab t, String newText) {
        JTextArea a = t.area;
        int caret = a.getCaretPosition();
        Point vp = t.scroll.getViewport().getViewPosition();
        t.undo.beginGroup();
        try {
            a.replaceRange(newText, 0, a.getDocument().getLength());
        } finally {
            t.undo.endGroup();
        }
        a.setCaretPosition(Math.min(caret, newText.length()));
        SwingUtilities.invokeLater(() -> t.scroll.getViewport().setViewPosition(vp));
    }

    private void duplicateLine() {
        JTextArea a = cur().area;
        try {
            if (a.getSelectionStart() != a.getSelectionEnd()) {
                String s = a.getSelectedText();
                int end = a.getSelectionEnd();
                a.insert(s, end);
                a.select(end, end + s.length());
                return;
            }
            int line = a.getLineOfOffset(a.getCaretPosition());
            int s = a.getLineStartOffset(line), e = a.getLineEndOffset(line);
            String txt = a.getText(s, e - s);
            int col = a.getCaretPosition() - s;
            if (txt.endsWith("\n")) {
                a.insert(txt, e);
                a.setCaretPosition(e + col);
            } else {
                a.insert("\n" + txt, e);
                a.setCaretPosition(e + 1 + col);
            }
        } catch (BadLocationException ignored) { }
    }

    private void deleteLine() {
        JTextArea a = cur().area;
        try {
            int line = a.getLineOfOffset(a.getCaretPosition());
            int s = a.getLineStartOffset(line), e = a.getLineEndOffset(line);
            if (e >= a.getDocument().getLength() && s > 0) s--;
            a.replaceRange("", s, e);
        } catch (BadLocationException ignored) { }
    }

    private void moveLine(int dir) {
        DocTab t = cur();
        JTextArea a = t.area;
        try {
            int line = a.getLineOfOffset(a.getCaretPosition());
            int target = line + dir;
            if (target < 0 || target >= a.getLineCount()) return;
            int col = a.getCaretPosition() - a.getLineStartOffset(line);
            int up = Math.min(line, target), down = Math.max(line, target);
            int us = a.getLineStartOffset(up), ue = a.getLineEndOffset(up);
            int ds = a.getLineStartOffset(down), de = a.getLineEndOffset(down);
            String upTxt = strip(a.getText(us, ue - us));
            String downRaw = a.getText(ds, de - ds);
            String downTxt = strip(downRaw);
            boolean trailingNl = downRaw.endsWith("\n");
            t.undo.beginGroup();
            try {
                a.replaceRange(downTxt + "\n" + upTxt + (trailingNl ? "\n" : ""), us, de);
            } finally {
                t.undo.endGroup();
            }
            int newLineStart = dir < 0 ? us : us + downTxt.length() + 1;
            int newLineLen = (dir < 0 ? downTxt : upTxt).length();
            a.setCaretPosition(newLineStart + Math.min(col, newLineLen));
        } catch (BadLocationException ignored) { }
    }

    private static String strip(String s) { return s.endsWith("\n") ? s.substring(0, s.length() - 1) : s; }

    private void convertCase(boolean upper) {
        JTextArea a = cur().area;
        String s = a.getSelectedText();
        if (s == null) { toast.show("Select some text first"); return; }
        int st = a.getSelectionStart();
        String r = upper ? s.toUpperCase() : s.toLowerCase();
        a.replaceSelection(r);
        a.select(st, st + r.length());
    }

    private void trimTrailing() {
        DocTab t = cur();
        String text = t.area.getText();
        String out = text.replaceAll("(?m)[ \\t]+$", "");
        if (out.equals(text)) { toast.show("Nothing to trim"); return; }
        replaceWholeText(t, out);
        toast.show("Trailing spaces removed");
    }

    private void insertDateTime() {
        cur().area.replaceSelection(LocalDateTime.now().format(DateTimeFormatter.ofPattern("h:mm a  d MMM yyyy")));
    }

    private void gotoLine() {
        DocTab t = cur();
        int max = t.area.getLineCount();
        String s = JOptionPane.showInputDialog(this, "Go to line (1 - " + max + "):", "Go To Line", JOptionPane.PLAIN_MESSAGE);
        if (s == null) return;
        try {
            int n = Math.max(1, Math.min(max, Integer.parseInt(s.trim())));
            t.area.setCaretPosition(t.area.getLineStartOffset(n - 1));
            t.area.requestFocusInWindow();
        } catch (Exception ex) {
            toast.show("Not a valid line number");
        }
    }

    private void chooseFont() {
        String[] families = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        JComboBox<String> box = new JComboBox<>(families);
        box.setSelectedItem(fontName);
        JSpinner size = new JSpinner(new SpinnerNumberModel(fontSize, MIN_FONT, MAX_FONT, 1));
        JLabel preview = new JLabel("The quick brown fox 0123456789 {}[]();");
        Runnable upd = () -> preview.setFont(new Font((String) box.getSelectedItem(), Font.PLAIN, (Integer) size.getValue()));
        box.addActionListener(e -> upd.run());
        size.addChangeListener(e -> upd.run());
        upd.run();
        JPanel p = new JPanel(new GridLayout(0, 1, 4, 6));
        p.add(new JLabel("Font family:"));
        p.add(box);
        p.add(new JLabel("Size:"));
        p.add(size);
        p.add(preview);
        if (JOptionPane.showConfirmDialog(this, p, "Font", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                == JOptionPane.OK_OPTION) {
            fontName = (String) box.getSelectedItem();
            fontSize = (Integer) size.getValue();
            applyFont();
        }
    }

    // ================= STATUS =================

    private void updateCounts() {
        DocTab t = cur();
        if (t == null) return;
        String s = t.area.getText();
        int words = 0;
        boolean in = false;
        for (int i = 0; i < s.length(); i++) {
            boolean ws = Character.isWhitespace(s.charAt(i));
            if (!ws && !in) words++;
            in = !ws;
        }
        counts = words + (words == 1 ? " word" : " words") + "  \u00B7  " + s.length() + " chars  \u00B7  "
                + t.area.getLineCount() + (t.area.getLineCount() == 1 ? " line" : " lines");
        updateStatus();
    }

    private void updateStatus() {
        DocTab t = cur();
        if (t == null || posItem == null) return;
        JTextArea a = t.area;
        try {
            int pos = a.getCaretPosition();
            int line = a.getLineOfOffset(pos);
            int col = pos - a.getLineStartOffset(line) + 1;
            int sel = Math.abs(a.getCaret().getDot() - a.getCaret().getMark());
            posItem.setText("Ln " + (line + 1) + ", Col " + col + (sel > 0 ? "  (" + sel + " selected)" : ""));
        } catch (BadLocationException ignored) { }
        countItem.setText(counts);
        zoomItem.setText(zoomPercent() + "%");
        eolItem.setText(t.eol.equals("\r\n") ? "CRLF" : t.eol.equals("\r") ? "CR" : "LF");
        encItem.setText(t.charset.displayName() + (t.bom ? " BOM" : ""));
        statusBar.revalidate();
    }

    // ================= OVERLAY LAYOUT =================

    void layoutOverlays() {
        JLayeredPane lp = getLayeredPane();
        int w = lp.getWidth(), h = lp.getHeight();
        if (w <= 0 || h <= 0 || palette == null) return;
        palette.setBounds(0, 0, w, h);
        toast.reposition();
        if (findBar.isVisible()) {
            Dimension d = findBar.getPreferredSize();
            DocTab t = cur();
            int y = t != null ? SwingUtilities.convertPoint(t, 0, 0, lp).y : 90;
            findBar.setBounds(w - d.width - 12, y - 2, d.width, d.height);
        }
    }

    // ================= TOAST =================

    class Toast extends JComponent {
        String text = "";
        float alpha;
        int phase, hold;
        final Timer timer = new Timer(16, e -> tick());

        Toast() {
            setOpaque(false);
            setVisible(false);
        }

        void show(String msg) {
            text = msg;
            phase = 1;
            hold = 0;
            setVisible(true);
            reposition();
            timer.start();
            repaint();
        }

        private void tick() {
            if (phase == 1) {
                alpha = Math.min(1f, alpha + .14f);
                if (alpha >= 1f) phase = 2;
            } else if (phase == 2) {
                hold += 16;
                if (hold > 2200) phase = 3;
            } else if (phase == 3) {
                alpha -= .07f;
                if (alpha <= 0f) {
                    alpha = 0;
                    phase = 0;
                    timer.stop();
                    setVisible(false);
                }
            }
            repaint();
        }

        void reposition() {
            JLayeredPane lp = getLayeredPane();
            if (lp.getWidth() <= 0 || text.isEmpty()) return;
            FontMetrics fm = getFontMetrics(ui(Font.PLAIN, 13f));
            int w = fm.stringWidth(text) + 62 + 2 * M, h = 44 + 2 * M;
            int bottom = statusBar.isVisible() ? statusBar.getHeight() : 0;
            setBounds((lp.getWidth() - w) / 2, lp.getHeight() - bottom - h - 14, w, h);
        }

        @Override protected void paintComponent(Graphics g) {
            if (alpha <= 0) return;
            Graphics2D g2 = aa(g);
            g2.setComposite(AlphaComposite.SrcOver.derive(Math.min(1f, alpha)));
            g2.translate(0, (1 - alpha) * 10);
            int w = getWidth() - 2 * M, h = getHeight() - 2 * M;
            shadow(g2, M, M, w, h, 22);
            g2.setColor(theme.hi);
            g2.fillRoundRect(M, M, w, h, 22, 22);
            g2.setColor(theme.border);
            g2.drawRoundRect(M, M, w - 1, h - 1, 22, 22);
            g2.setColor(theme.accent);
            g2.fill(new Ellipse2D.Float(M + 16, M + h / 2f - 4, 8, 8));
            g2.setColor(theme.fg);
            g2.setFont(ui(Font.PLAIN, 13f));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(text, M + 34, M + (h - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    // ================= FLOATING FIND / REPLACE BAR =================

    private void findAgain(boolean forward) {
        if (findBar.findField.getText().isEmpty()) findBar.open(false);
        else findBar.step(forward);
    }

    class FindBar extends JPanel {
        final RoundField findField = new RoundField("Find"), replaceField = new RoundField("Replace");
        final Chip caseChip, wordChip, regexChip, replaceBtn, replaceAllBtn;
        final IconButton toggleBtn, prevBtn, nextBtn, closeBtn;
        final JLabel countLabel = new JLabel(" ");
        final JPanel replaceRow = new JPanel(new GridBagLayout());
        final Timer refreshTimer;
        boolean replaceMode;
        List<int[]> matches = new ArrayList<>();
        final List<Object> tags = new ArrayList<>();
        JTextArea tagged;
        Object curTag;

        FindBar() {
            setOpaque(false);
            setVisible(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(new EmptyBorder(M + 10, M + 10, M + 10, M + 10));

            caseChip = new Chip("Aa", true, "Match case", () -> refresh(true));
            wordChip = new Chip("W", true, "Whole word", () -> refresh(true));
            regexChip = new Chip(".*", true, "Regular expression", () -> refresh(true));
            toggleBtn = new IconButton(Icons.RIGHT, "Toggle replace", () -> setReplaceMode(!replaceMode));
            prevBtn = new IconButton(Icons.UP, "Previous (Shift+Enter)", () -> step(false));
            nextBtn = new IconButton(Icons.DOWN, "Next (Enter)", () -> step(true));
            closeBtn = new IconButton(Icons.CLOSE, "Close (Esc)", this::close);
            replaceBtn = new Chip("Replace", false, null, this::replaceOne);
            replaceAllBtn = new Chip("Replace all", false, null, this::replaceAll);
            for (IconButton b : new IconButton[]{prevBtn, nextBtn, closeBtn, toggleBtn}) b.setPreferredSize(new Dimension(28, 28));

            countLabel.setFont(ui(Font.PLAIN, 12f));
            countLabel.setPreferredSize(new Dimension(70, 20));
            findField.setPreferredSize(new Dimension(230, 32));
            replaceField.setPreferredSize(new Dimension(230, 32));

            JPanel r1 = new JPanel(new GridBagLayout());
            r1.setOpaque(false);
            put(r1, toggleBtn, 0, 0);
            put(r1, findField, 1, 1);
            put(r1, countLabel, 2, 0);
            put(r1, caseChip, 3, 0);
            put(r1, wordChip, 4, 0);
            put(r1, regexChip, 5, 0);
            put(r1, prevBtn, 6, 0);
            put(r1, nextBtn, 7, 0);
            put(r1, closeBtn, 8, 0);

            replaceRow.setOpaque(false);
            put(replaceRow, Box.createHorizontalStrut(28), 0, 0);
            put(replaceRow, replaceField, 1, 1);
            put(replaceRow, replaceBtn, 2, 0);
            put(replaceRow, replaceAllBtn, 3, 0);
            replaceRow.setBorder(new EmptyBorder(6, 0, 0, 0));
            replaceRow.setVisible(false);

            add(r1);
            add(replaceRow);

            refreshTimer = new Timer(90, e -> refresh(true));
            refreshTimer.setRepeats(false);
            findField.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { refreshTimer.restart(); }
                @Override public void removeUpdate(DocumentEvent e) { refreshTimer.restart(); }
                @Override public void changedUpdate(DocumentEvent e) { }
            });
            findField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "next");
            findField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, SHIFT), "prev");
            findField.getActionMap().put("next", new AbstractAction() { public void actionPerformed(ActionEvent e) { step(true); } });
            findField.getActionMap().put("prev", new AbstractAction() { public void actionPerformed(ActionEvent e) { step(false); } });
            replaceField.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "rep");
            replaceField.getActionMap().put("rep", new AbstractAction() { public void actionPerformed(ActionEvent e) { replaceOne(); } });
            Action esc = new AbstractAction() { public void actionPerformed(ActionEvent e) { close(); } };
            for (JComponent c : new JComponent[]{findField, replaceField}) {
                c.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "esc");
                c.getActionMap().put("esc", esc);
            }
        }

        private void put(JPanel p, Component c, int x, double wx) {
            GridBagConstraints gc = new GridBagConstraints();
            gc.gridx = x;
            gc.gridy = 0;
            gc.weightx = wx;
            gc.fill = wx > 0 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
            gc.insets = new Insets(0, 3, 0, 3);
            p.add(c, gc);
        }

        void applyColors() {
            countLabel.setForeground(theme.dim);
            repaint();
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth() - 2 * M, h = getHeight() - 2 * M;
            shadow(g2, M, M, w, h, 16);
            g2.setColor(theme.surface);
            g2.fillRoundRect(M, M, w, h, 16, 16);
            g2.setColor(theme.border);
            g2.drawRoundRect(M, M, w - 1, h - 1, 16, 16);
            g2.dispose();
        }

        void setReplaceMode(boolean on) {
            replaceMode = on;
            replaceRow.setVisible(on);
            revalidate();
            layoutOverlays();
            repaint();
        }

        void open(boolean withReplace) {
            DocTab t = cur();
            String sel = t == null ? null : t.area.getSelectedText();
            if (sel != null && !sel.isEmpty() && sel.indexOf('\n') < 0) findField.setText(sel);
            if (withReplace) setReplaceMode(true);
            setVisible(true);
            layoutOverlays();
            JTextField f = withReplace && !findField.getText().isEmpty() ? replaceField : findField;
            f.requestFocusInWindow();
            f.selectAll();
            refresh(true);
        }

        void close() {
            setVisible(false);
            clearTags();
            DocTab t = cur();
            if (t != null) t.area.requestFocusInWindow();
        }

        void schedule() { refreshTimer.restart(); }

        void onTabChanged() {
            clearTags();
            if (isVisible()) refresh(false);
        }

        Pattern pattern() {
            String q = findField.getText();
            if (q.isEmpty()) return null;
            String src = regexChip.on ? q : Pattern.quote(q);
            if (wordChip.on) src = "\\b(?:" + src + ")\\b";
            int flags = Pattern.MULTILINE;
            if (!caseChip.on) flags |= Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
            try {
                return Pattern.compile(src, flags);
            } catch (PatternSyntaxException ex) {
                countLabel.setForeground(new Color(228, 94, 94));
                countLabel.setText("Bad regex");
                return null;
            }
        }

        List<int[]> compute(JTextArea a, Pattern p) {
            List<int[]> out = new ArrayList<>();
            Matcher m = p.matcher(a.getText());
            while (m.find() && out.size() < 50_000) if (m.end() > m.start()) out.add(new int[]{m.start(), m.end()});
            return out;
        }

        void clearTags() {
            if (tagged != null) {
                for (Object tag : tags) tagged.getHighlighter().removeHighlight(tag);
                if (curTag != null) tagged.getHighlighter().removeHighlight(curTag);
            }
            tags.clear();
            curTag = null;
            tagged = null;
        }

        void refresh(boolean jump) {
            clearTags();
            DocTab t = cur();
            if (t == null) return;
            countLabel.setForeground(theme.dim);
            Pattern p = pattern();
            if (p == null) {
                matches = new ArrayList<>();
                if (findField.getText().isEmpty()) countLabel.setText(" ");
                return;
            }
            JTextArea a = t.area;
            matches = compute(a, p);
            tagged = a;
            DefaultHighlighter.DefaultHighlightPainter soft = new DefaultHighlighter.DefaultHighlightPainter(alpha(theme.accent, 70));
            try {
                for (int i = 0; i < Math.min(matches.size(), 2500); i++)
                    tags.add(a.getHighlighter().addHighlight(matches.get(i)[0], matches.get(i)[1], soft));
            } catch (BadLocationException ignored) { }
            if (jump && !matches.isEmpty()) {
                int from = a.getSelectionStart();
                int[] pick = null;
                for (int[] m : matches) if (m[0] >= from) { pick = m; break; }
                select(pick != null ? pick : matches.get(0));
            }
            updateCount();
        }

        void select(int[] m) {
            DocTab t = cur();
            if (t == null) return;
            JTextArea a = t.area;
            a.select(m[0], m[1]);
            a.getCaret().setSelectionVisible(true);
            try {
                if (curTag != null) a.getHighlighter().removeHighlight(curTag);
                curTag = a.getHighlighter().addHighlight(m[0], m[1],
                        new DefaultHighlighter.DefaultHighlightPainter(alpha(theme.accent, 150)));
            } catch (BadLocationException ignored) { }
            tagged = a;
            updateCount();
        }

        void updateCount() {
            if (findField.getText().isEmpty()) { countLabel.setText(" "); return; }
            if (matches.isEmpty()) {
                countLabel.setForeground(new Color(228, 94, 94));
                countLabel.setText("No results");
                return;
            }
            countLabel.setForeground(theme.dim);
            DocTab t = cur();
            int idx = -1;
            if (t != null) {
                int s = t.area.getSelectionStart(), e = t.area.getSelectionEnd();
                for (int i = 0; i < matches.size(); i++) if (matches.get(i)[0] == s && matches.get(i)[1] == e) { idx = i; break; }
            }
            String total = matches.size() >= 50_000 ? "50000+" : String.valueOf(matches.size());
            countLabel.setText(idx >= 0 ? (idx + 1) + " of " + total : total + " found");
        }

        void step(boolean forward) {
            DocTab t = cur();
            Pattern p = pattern();
            if (t == null || p == null) return;
            JTextArea a = t.area;
            matches = compute(a, p);
            if (matches.isEmpty()) { updateCount(); toast.show("No matches"); return; }
            int s = a.getSelectionStart(), e = a.getSelectionEnd();
            int[] pick = null;
            boolean wrapped = false;
            if (forward) {
                for (int[] m : matches) if (m[0] >= e && !(m[0] == s && m[1] == e)) { pick = m; break; }
                if (pick == null) { pick = matches.get(0); wrapped = true; }
            } else {
                for (int i = matches.size() - 1; i >= 0; i--) if (matches.get(i)[0] < s) { pick = matches.get(i); break; }
                if (pick == null) { pick = matches.get(matches.size() - 1); wrapped = true; }
            }
            if (isVisible()) {
                // keep highlights in sync with the new match list
                clearTags();
                tagged = a;
                DefaultHighlighter.DefaultHighlightPainter soft = new DefaultHighlighter.DefaultHighlightPainter(alpha(theme.accent, 70));
                try {
                    for (int i = 0; i < Math.min(matches.size(), 2500); i++)
                        tags.add(a.getHighlighter().addHighlight(matches.get(i)[0], matches.get(i)[1], soft));
                } catch (BadLocationException ignored) { }
            }
            select(pick);
            if (wrapped) toast.show(forward ? "Reached the end - wrapped to top" : "Reached the top - wrapped to bottom");
        }

        private String replacement() {
            String r = replaceField.getText();
            return regexChip.on ? r : Matcher.quoteReplacement(r);
        }

        void replaceOne() {
            DocTab t = cur();
            Pattern p = pattern();
            if (t == null || p == null) return;
            String sel = t.area.getSelectedText();
            if (sel != null && !sel.isEmpty()) {
                Matcher m = p.matcher(sel);
                if (m.matches()) {
                    try {
                        t.area.replaceSelection(m.replaceAll(replacement()));
                    } catch (RuntimeException ex) {
                        toast.show("Invalid replacement text");
                        return;
                    }
                }
            }
            step(true);
        }

        void replaceAll() {
            DocTab t = cur();
            Pattern p = pattern();
            if (t == null || p == null) return;
            String text = t.area.getText();
            int count = compute(t.area, p).size();
            if (count == 0) { toast.show("No matches"); return; }
            String out;
            try {
                out = p.matcher(text).replaceAll(replacement());
            } catch (RuntimeException ex) {
                toast.show("Invalid replacement text");
                return;
            }
            replaceWholeText(t, out);
            refresh(false);
            toast.show(count + (count == 1 ? " replacement made" : " replacements made"));
        }
    }

    // ================= COMMAND PALETTE =================

    class Palette extends JPanel {
        final RoundField field = new RoundField("Type a command, tab or recent file...");
        final DefaultListModel<Cmd> model = new DefaultListModel<>();
        final JList<Cmd> list = new JList<>(model);
        final JScrollPane sp = new JScrollPane(list);
        final JPanel card;
        List<Cmd> all = new ArrayList<>();

        Palette() {
            super(new GridBagLayout());
            setOpaque(false);
            setVisible(false);
            card = new JPanel(new BorderLayout(0, 8)) {
                @Override protected void paintComponent(Graphics g) {
                    Graphics2D g2 = aa(g);
                    int w = getWidth() - 2 * M, h = getHeight() - 2 * M;
                    shadow(g2, M, M, w, h, 18);
                    g2.setColor(theme.surface);
                    g2.fillRoundRect(M, M, w, h, 18, 18);
                    g2.setColor(theme.border);
                    g2.drawRoundRect(M, M, w - 1, h - 1, 18, 18);
                    g2.dispose();
                }
            };
            card.setOpaque(false);
            card.setBorder(new EmptyBorder(M + 12, M + 12, M + 12, M + 12));
            field.setPreferredSize(new Dimension(500, 38));
            list.setCellRenderer(new CmdRenderer());
            list.setOpaque(false);
            list.setFixedCellHeight(36);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            sp.setBorder(null);
            sp.setViewportBorder(null);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            list.setBorder(null);
            card.add(field, BorderLayout.NORTH);
            card.add(sp, BorderLayout.CENTER);
            GridBagConstraints gc = new GridBagConstraints();
            gc.anchor = GridBagConstraints.NORTH;
            gc.weightx = 1;
            gc.weighty = 1;
            gc.insets = new Insets(60, 0, 0, 0);
            add(card, gc);

            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    if (!card.getBounds().contains(e.getPoint())) close();
                }
            });
            field.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { filter(); }
                @Override public void removeUpdate(DocumentEvent e) { filter(); }
                @Override public void changedUpdate(DocumentEvent e) { }
            });
            bind(KeyEvent.VK_DOWN, () -> move(1));
            bind(KeyEvent.VK_UP, () -> move(-1));
            bind(KeyEvent.VK_PAGE_DOWN, () -> move(6));
            bind(KeyEvent.VK_PAGE_UP, () -> move(-6));
            bind(KeyEvent.VK_ENTER, this::runSelected);
            bind(KeyEvent.VK_ESCAPE, this::close);
            list.addMouseMotionListener(new MouseMotionAdapter() {
                @Override public void mouseMoved(MouseEvent e) {
                    int i = list.locationToIndex(e.getPoint());
                    if (i >= 0 && i != list.getSelectedIndex()) list.setSelectedIndex(i);
                }
            });
            list.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    int i = list.locationToIndex(e.getPoint());
                    if (i >= 0 && list.getCellBounds(i, i).contains(e.getPoint())) runSelected();
                }
            });
        }

        private void bind(int key, Runnable r) {
            String name = "p" + key;
            field.getInputMap().put(KeyStroke.getKeyStroke(key, 0), name);
            field.getActionMap().put(name, new AbstractAction() { public void actionPerformed(ActionEvent e) { r.run(); } });
        }

        void styleScroll() {
            sp.setBorder(new EmptyBorder(0, 0, 0, 0));
            sp.setViewportBorder(null);
            sp.getVerticalScrollBar().setUI(new FlatScrollUI());
        }

        void open() {
            all = new ArrayList<>();
            for (DocTab t : allTabs()) if (t != cur()) {
                all.add(new Cmd("Go to tab: " + t.title(), "", () -> tabs.setSelectedComponent(t)));
            }
            all.addAll(commands);
            for (String p : new ArrayList<>(recent)) all.add(new Cmd("Open recent: " + p, "", () -> openFile(new File(p))));
            field.setText("");
            filter();
            setVisible(true);
            layoutOverlays();
            field.requestFocusInWindow();
        }

        void close() {
            setVisible(false);
            DocTab t = cur();
            if (t != null) t.area.requestFocusInWindow();
        }

        void runSelected() {
            Cmd c = list.getSelectedValue();
            if (c == null) return;
            close();
            SwingUtilities.invokeLater(c.run);
        }

        void move(int d) {
            int n = model.getSize();
            if (n == 0) return;
            int i = Math.max(0, Math.min(n - 1, list.getSelectedIndex() + d));
            list.setSelectedIndex(i);
            list.ensureIndexIsVisible(i);
        }

        void filter() {
            String q = field.getText().trim();
            model.clear();
            if (q.isEmpty()) {
                for (int i = 0; i < Math.min(all.size(), 60); i++) model.addElement(all.get(i));
            } else {
                List<Cmd> hits = new ArrayList<>();
                List<Integer> scores = new ArrayList<>();
                for (Cmd c : all) {
                    int s = fuzzy(q, c.name);
                    if (s < 0) continue;
                    int pos = 0;
                    while (pos < scores.size() && scores.get(pos) >= s) pos++;
                    hits.add(pos, c);
                    scores.add(pos, s);
                }
                for (int i = 0; i < Math.min(hits.size(), 60); i++) model.addElement(hits.get(i));
            }
            if (model.getSize() > 0) list.setSelectedIndex(0);
            int rows = Math.max(1, Math.min(8, model.getSize()));
            sp.setPreferredSize(new Dimension(500, rows * 36));
            sp.setVerticalScrollBarPolicy(model.getSize() > 8 ? ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
                    : ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
            card.revalidate();
            card.repaint();
        }

        int fuzzy(String q, String s) {
            q = q.toLowerCase();
            String low = s.toLowerCase();
            int qi = 0, score = 0, last = -2;
            for (int i = 0; i < low.length() && qi < q.length(); i++) {
                if (low.charAt(i) == q.charAt(qi)) {
                    score += 2;
                    if (i == last + 1) score += 4;
                    if (i == 0 || !Character.isLetterOrDigit(low.charAt(i - 1))) score += 5;
                    last = i;
                    qi++;
                }
            }
            return qi == q.length() ? score * 10 - low.length() : -1;
        }

        @Override protected void paintComponent(Graphics g) {
            g.setColor(new Color(0, 0, 0, theme.dark ? 130 : 70));
            g.fillRect(0, 0, getWidth(), getHeight());
        }
    }

    class CmdRenderer extends JPanel implements ListCellRenderer<Cmd> {
        boolean selected;
        final JLabel name = new JLabel(), hint = new JLabel();

        CmdRenderer() {
            super(new BorderLayout(8, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(0, 14, 0, 14));
            name.setFont(ui(Font.PLAIN, 13f));
            hint.setFont(ui(Font.PLAIN, 12f));
            add(name, BorderLayout.CENTER);
            add(hint, BorderLayout.EAST);
        }

        @Override public Component getListCellRendererComponent(JList<? extends Cmd> l, Cmd c, int i, boolean sel, boolean focus) {
            selected = sel;
            name.setText(c.name);
            name.setForeground(theme.fg);
            hint.setText(c.hint);
            hint.setForeground(theme.dim);
            return this;
        }

        @Override protected void paintComponent(Graphics g) {
            if (selected) {
                Graphics2D g2 = aa(g);
                g2.setColor(alpha(theme.accent, 48));
                g2.fillRoundRect(2, 1, getWidth() - 4, getHeight() - 2, 10, 10);
                g2.setColor(theme.accent);
                g2.fillRoundRect(2, 8, 3, getHeight() - 16, 3, 3);
                g2.dispose();
            }
        }
    }

    // ================= HELP =================

    private void showShortcuts() {
        String s = "Command palette:  Ctrl+K   (search every action, tab and recent file)\n\n"
                + "File\n"
                + "  Ctrl+N  New tab         Ctrl+O  Open         Ctrl+S  Save\n"
                + "  Ctrl+Shift+S  Save As   Ctrl+Alt+S  Save All  Ctrl+W  Close tab\n\n"
                + "Edit\n"
                + "  Ctrl+Z / Ctrl+Y  Undo / Redo\n"
                + "  Ctrl+F  Find   Enter / Shift+Enter  next / previous   Ctrl+H  Replace\n"
                + "  Ctrl+G  Go to line     F5  Insert date/time\n"
                + "  Ctrl+D  Duplicate line   Ctrl+Shift+K  Delete line   Alt+Up/Down  Move line\n"
                + "  Tab / Shift+Tab  Indent / outdent selected lines\n\n"
                + "View\n"
                + "  Alt+Z  Word wrap      Ctrl+Shift+D  Next theme      F11  Zen mode\n"
                + "  Ctrl +/-/0 or Ctrl+Wheel  Zoom     Ctrl+PageUp/Down  Switch tabs\n\n"
                + "Tips: drag tabs to reorder, middle-click a tab to close it, drop files to open them,\n"
                + "click the status bar items (line endings, encoding, zoom) to change them.";
        JTextArea ta = new JTextArea(s);
        ta.setEditable(false);
        ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        ta.setBackground(theme.surface);
        ta.setForeground(theme.fg);
        JOptionPane.showMessageDialog(this, ta, "Keyboard Shortcuts", JOptionPane.PLAIN_MESSAGE);
    }

    private void showAbout() {
        JOptionPane.showMessageDialog(this,
                APP + " \u2014 a cozy space for all your thoughts and ideas.\n\n"
                        + "Unsaved work is kept safe automatically and restored next time you open the app.\n"
                        + "Session data lives in: " + APP_DIR,
                "About " + APP, JOptionPane.INFORMATION_MESSAGE);
    }

    // ================= MAIN =================

    static void initLookAndFeel() {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        UIManager.put("swing.boldMetal", Boolean.FALSE);
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) { }

        Set<String> have = new HashSet<>(List.of(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String f : new String[]{"Segoe UI", "SF Pro Text", "Helvetica Neue", "Inter", "Noto Sans", "Ubuntu", "DejaVu Sans"})
            if (have.contains(f)) { uiFamily = f; break; }
        for (Enumeration<Object> keys = UIManager.getDefaults().keys(); keys.hasMoreElements(); ) {
            Object k = keys.nextElement();
            if (UIManager.get(k) instanceof FontUIResource)
                UIManager.put(k, new FontUIResource(new Font(uiFamily, Font.PLAIN, 13)));
        }
        UIManager.put("Caret.width", 2);
        UIManager.put("MenuItem.margin", new javax.swing.plaf.InsetsUIResource(5, 8, 5, 8));
        UIManager.put("CheckBoxMenuItem.margin", new javax.swing.plaf.InsetsUIResource(5, 8, 5, 8));
        UIManager.put("RadioButtonMenuItem.margin", new javax.swing.plaf.InsetsUIResource(5, 8, 5, 8));
        UIManager.put("Menu.margin", new javax.swing.plaf.InsetsUIResource(5, 8, 5, 8));
    }

    public static void main(String[] args) {
        initLookAndFeel();
        SwingUtilities.invokeLater(() -> new Notepad(args));
    }
}
