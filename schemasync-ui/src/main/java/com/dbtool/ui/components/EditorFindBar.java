package com.dbtool.ui.components;

import com.dbtool.util.ThemeManager;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rtextarea.SearchContext;
import org.fife.ui.rtextarea.SearchEngine;
import org.fife.ui.rtextarea.SearchResult;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Reusable IDE-grade inline Find Bar (Ctrl+F) for RSyntaxTextArea editors.
 *
 * Features:
 * - Instant incremental search with highlight-all via RSyntaxTextArea's SearchEngine.
 * - Live match counter (e.g. "2 / 7" or "No matches").
 * - Next (Enter / F3) and Previous (Shift+Enter / Shift+F3) with automatic wrap-around.
 * - Match Case (Aa) and Regex (.*) toggles.
 * - Esc closes the bar, clears search highlights, and returns focus to the editor.
 * - Auto-populates from single-line editor selection when opened via Ctrl+F.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public class EditorFindBar extends JPanel {

    private final RSyntaxTextArea textArea;
    private final JTextField searchField;
    private final JLabel matchCountLabel;
    private final JButton prevBtn;
    private final JButton nextBtn;
    private final JCheckBox matchCaseBox;
    private final JCheckBox regexBox;
    private final JButton closeBtn;

    public EditorFindBar(RSyntaxTextArea textArea) {
        this.textArea = textArea;
        setLayout(new BorderLayout(6, 0));
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeManager.getBorderColor()),
                new EmptyBorder(4, 6, 4, 6)
        ));
        setVisible(false);

        JPanel leftPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        leftPanel.setOpaque(false);

        JLabel iconLabel = new JLabel("🔍");
        searchField = new JTextField(22);
        searchField.putClientProperty("JTextField.placeholderText", "Find in definition... (Enter = Next, Shift+Enter = Prev, Esc = Close)");

        matchCountLabel = new JLabel("");
        matchCountLabel.setFont(matchCountLabel.getFont().deriveFont(Font.PLAIN, 11f));
        matchCountLabel.setForeground(ThemeManager.getMutedTextColor());
        matchCountLabel.setPreferredSize(new Dimension(88, 22));
        matchCountLabel.setHorizontalAlignment(SwingConstants.CENTER);

        prevBtn = new JButton("▲");
        prevBtn.setMargin(new Insets(2, 6, 2, 6));
        prevBtn.setToolTipText("Previous match (Shift+Enter / Shift+F3)");
        prevBtn.addActionListener(e -> findPrevious());

        nextBtn = new JButton("▼");
        nextBtn.setMargin(new Insets(2, 6, 2, 6));
        nextBtn.setToolTipText("Next match (Enter / F3)");
        nextBtn.addActionListener(e -> findNext());

        matchCaseBox = new JCheckBox("Aa");
        matchCaseBox.setOpaque(false);
        matchCaseBox.setToolTipText("Match Case");
        matchCaseBox.addActionListener(e -> runIncrementalSearch());

        regexBox = new JCheckBox(".*");
        regexBox.setOpaque(false);
        regexBox.setToolTipText("Use Regular Expression");
        regexBox.addActionListener(e -> runIncrementalSearch());

        leftPanel.add(iconLabel);
        leftPanel.add(searchField);
        leftPanel.add(matchCountLabel);
        leftPanel.add(prevBtn);
        leftPanel.add(nextBtn);
        leftPanel.add(matchCaseBox);
        leftPanel.add(regexBox);

        closeBtn = new JButton("✕");
        closeBtn.setMargin(new Insets(2, 6, 2, 6));
        closeBtn.setToolTipText("Close Find Bar (Esc)");
        closeBtn.addActionListener(e -> closeFindBar());

        add(leftPanel, BorderLayout.CENTER);
        add(closeBtn, BorderLayout.EAST);

        wireKeyboardAndDocumentListeners();
    }

    private void wireKeyboardAndDocumentListeners() {
        // Incremental live search while typing
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { runIncrementalSearch(); }
            @Override public void removeUpdate(DocumentEvent e) { runIncrementalSearch(); }
            @Override public void changedUpdate(DocumentEvent e) { runIncrementalSearch(); }
        });

        // Enter -> Find Next, Shift+Enter -> Find Previous
        searchField.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "findNext");
        searchField.getActionMap().put("findNext", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { findNext(); }
        });

        searchField.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), "findPrev");
        searchField.getActionMap().put("findPrev", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { findPrevious(); }
        });

        // F3 / Shift+F3 inside Find Bar
        KeyStroke f3 = KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0);
        KeyStroke shiftF3 = KeyStroke.getKeyStroke(KeyEvent.VK_F3, InputEvent.SHIFT_DOWN_MASK);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(f3, "findNext");
        getActionMap().put("findNext", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { findNext(); }
        });
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(shiftF3, "findPrev");
        getActionMap().put("findPrev", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { findPrevious(); }
        });

        // Escape closes Find Bar and returns focus to editor
        KeyStroke esc = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(esc, "closeFind");
        getActionMap().put("closeFind", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { closeFindBar(); }
        });
    }

    /**
     * Installs Ctrl+F (or Cmd+F on macOS), F3, and Shift+F3 shortcuts on the editor
     * and an optional enclosing container (e.g. panel or dialog root pane).
     */
    public void installShortcuts(JComponent... hosts) {
        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        KeyStroke ctrlF = KeyStroke.getKeyStroke(KeyEvent.VK_F, menuMask);
        KeyStroke f3 = KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0);
        KeyStroke shiftF3 = KeyStroke.getKeyStroke(KeyEvent.VK_F3, InputEvent.SHIFT_DOWN_MASK);

        Action openAction = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { openFindBar(); }
        };
        Action nextAction = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (isVisible()) findNext();
                else openFindBar();
            }
        };
        Action prevAction = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (isVisible()) findPrevious();
                else openFindBar();
            }
        };

        // Bind directly on textArea
        textArea.getInputMap(JComponent.WHEN_FOCUSED).put(ctrlF, "openEditorFind");
        textArea.getActionMap().put("openEditorFind", openAction);
        textArea.getInputMap(JComponent.WHEN_FOCUSED).put(f3, "editorFindNext");
        textArea.getActionMap().put("editorFindNext", nextAction);
        textArea.getInputMap(JComponent.WHEN_FOCUSED).put(shiftF3, "editorFindPrev");
        textArea.getActionMap().put("editorFindPrev", prevAction);

        // Bind on enclosing hosts (e.g. DependencyGraphPanel or JDialog root pane)
        if (hosts != null) {
            for (JComponent host : hosts) {
                if (host == null) continue;
                host.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ctrlF, "openEditorFind");
                host.getActionMap().put("openEditorFind", openAction);
            }
        }
    }

    /**
     * Opens the Find Bar, pre-fills with current single-line editor selection if present,
     * and focuses the search input.
     */
    public void openFindBar() {
        String selected = textArea.getSelectedText();
        if (selected != null && !selected.isEmpty() && !selected.contains("\n") && selected.length() <= 120) {
            searchField.setText(selected);
        }
        setVisible(true);
        revalidate();
        repaint();
        searchField.requestFocusInWindow();
        searchField.selectAll();
        if (!searchField.getText().isEmpty()) {
            runIncrementalSearch();
        }
    }

    /**
     * Closes the Find Bar, clears editor search highlights, and returns focus to the editor.
     */
    public void closeFindBar() {
        setVisible(false);
        SearchContext clearCtx = new SearchContext();
        clearCtx.setSearchFor("");
        clearCtx.setMarkAll(false);
        SearchEngine.markAll(textArea, clearCtx);
        matchCountLabel.setText("");
        revalidate();
        repaint();
        textArea.requestFocusInWindow();
    }

    /**
     * Re-runs search highlighting if the bar is currently open (e.g. after switching selected object).
     */
    public void refreshIfOpen() {
        if (isVisible() && !searchField.getText().isEmpty()) {
            runIncrementalSearch();
        } else if (!isVisible()) {
            SearchContext clearCtx = new SearchContext();
            clearCtx.setSearchFor("");
            clearCtx.setMarkAll(false);
            SearchEngine.markAll(textArea, clearCtx);
        }
    }

    /**
     * Executes an incremental search from the beginning of the current selection (or caret),
     * highlighting all matches and jumping to the first match if needed.
     */
    public void runIncrementalSearch() {
        String query = searchField.getText();
        if (query == null || query.isEmpty()) {
            SearchContext clearCtx = new SearchContext();
            clearCtx.setSearchFor("");
            clearCtx.setMarkAll(false);
            SearchEngine.markAll(textArea, clearCtx);
            matchCountLabel.setText("");
            return;
        }

        if (regexBox.isSelected()) {
            try {
                Pattern.compile(query);
            } catch (PatternSyntaxException ex) {
                matchCountLabel.setText("Bad regex");
                matchCountLabel.setForeground(new Color(239, 68, 68));
                return;
            }
        }

        // Start from current selection start so typing additional characters keeps the current match anchored
        int anchor = Math.min(textArea.getSelectionStart(), textArea.getSelectionEnd());
        textArea.setCaretPosition(anchor);
        executeSearch(true);
    }

    public boolean findNext() {
        return executeSearch(true);
    }

    public boolean findPrevious() {
        return executeSearch(false);
    }

    private boolean executeSearch(boolean forward) {
        String query = searchField.getText();
        if (query == null || query.isEmpty()) {
            matchCountLabel.setText("");
            return false;
        }

        if (regexBox.isSelected()) {
            try {
                Pattern.compile(query);
            } catch (PatternSyntaxException ex) {
                matchCountLabel.setText("Bad regex");
                matchCountLabel.setForeground(new Color(239, 68, 68));
                return false;
            }
        }

        SearchContext ctx = buildSearchContext(query, forward);
        SearchResult result = SearchEngine.find(textArea, ctx);

        if (!result.wasFound()) {
            // Wrap around cleanly
            int docLen = textArea.getDocument().getLength();
            textArea.setCaretPosition(forward ? 0 : docLen);
            result = SearchEngine.find(textArea, ctx);
        }

        updateMatchCounter(query, result.wasFound());
        return result.wasFound();
    }

    private SearchContext buildSearchContext(String query, boolean forward) {
        SearchContext ctx = new SearchContext();
        ctx.setSearchFor(query);
        ctx.setMatchCase(matchCaseBox.isSelected());
        ctx.setRegularExpression(regexBox.isSelected());
        ctx.setSearchForward(forward);
        ctx.setWholeWord(false);
        ctx.setMarkAll(true);
        ctx.setSearchWrap(true);
        return ctx;
    }

    private void updateMatchCounter(String query, boolean found) {
        String text = textArea.getText();
        if (text == null || text.isEmpty() || query == null || query.isEmpty()) {
            matchCountLabel.setText("");
            return;
        }

        List<int[]> matches = computeMatchRanges(text, query, matchCaseBox.isSelected(), regexBox.isSelected());
        int total = matches.size();
        if (total == 0 || !found) {
            matchCountLabel.setText("No matches");
            matchCountLabel.setForeground(new Color(239, 68, 68));
            return;
        }

        int selStart = textArea.getSelectionStart();
        int selEnd = textArea.getSelectionEnd();
        int currentIndex = 1;
        for (int i = 0; i < matches.size(); i++) {
            int[] range = matches.get(i);
            if (range[0] == selStart && range[1] == selEnd) {
                currentIndex = i + 1;
                break;
            }
            if (range[0] >= selStart) {
                currentIndex = i + 1;
                break;
            }
        }

        matchCountLabel.setText(currentIndex + " / " + total);
        matchCountLabel.setForeground(ThemeManager.getMutedTextColor());
    }

    static List<int[]> computeMatchRanges(String text, String query, boolean matchCase, boolean regex) {
        List<int[]> ranges = new ArrayList<>();
        if (text == null || query == null || query.isEmpty()) return ranges;
        try {
            int flags = matchCase ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
            Pattern p = regex ? Pattern.compile(query, flags) : Pattern.compile(Pattern.quote(query), flags);
            Matcher m = p.matcher(text);
            while (m.find()) {
                if (m.start() == m.end()) {
                    // Prevent infinite loop on zero-width regex matches
                    if (m.end() < text.length()) continue;
                    else break;
                }
                ranges.add(new int[]{m.start(), m.end()});
            }
        } catch (PatternSyntaxException ignored) {}
        return ranges;
    }

    // Accessors for testing & integration
    public JTextField getSearchField() { return searchField; }
    public JLabel getMatchCountLabel() { return matchCountLabel; }
    public JCheckBox getMatchCaseBox() { return matchCaseBox; }
    public JCheckBox getRegexBox() { return regexBox; }
    public JButton getNextBtn() { return nextBtn; }
    public JButton getPrevBtn() { return prevBtn; }
    public JButton getCloseBtn() { return closeBtn; }
}
