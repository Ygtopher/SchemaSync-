package com.dbtool.panels;

import com.dbtool.util.ThemeManager;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public class MultiTabContainer<T extends JPanel> extends JPanel {
    private final JTabbedPane tabbedPane = new JTabbedPane();
    private final JPanel centerCardPanel = new JPanel(new CardLayout());
    private final JPanel emptyStatePanel = new JPanel(new GridBagLayout());
    private final Supplier<T> tabFactory;
    private final String baseTitle;
    private int tabCount = 1;
    private final List<T> tabs = new ArrayList<>();
    private final java.util.Map<T, JLabel> tabTitleLabels = new java.util.IdentityHashMap<>();
    private final java.util.Map<T, String> defaultTabTitles = new java.util.IdentityHashMap<>();
    private final JButton closeAllBtn;

    private static final String CARD_TABS = "TABS";
    private static final String CARD_EMPTY = "EMPTY";

    public MultiTabContainer(String baseTitle, Supplier<T> tabFactory) {
        this(baseTitle, tabFactory, true);
    }

    public MultiTabContainer(String baseTitle, Supplier<T> tabFactory, boolean openInitialTab) {
        this.baseTitle = baseTitle;
        this.tabFactory = tabFactory;
        setLayout(new BorderLayout());

        tabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabbedPane.putClientProperty("JTabbedPane.scrollButtonsPolicy", "asNeeded");

        JPanel topPanel = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 4, 2));
        JButton addBtn = new JButton("+ New " + baseTitle);
        addBtn.setToolTipText("Open a new " + baseTitle + " tab (Ctrl+N)");
        addBtn.addActionListener(e -> addNewTab());
        topPanel.add(addBtn);

        registerKeyboardAction(e -> addNewTab(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_N, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()),
                JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);

        registerKeyboardAction(e -> closeActiveTab(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_W, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()),
                JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);

        closeAllBtn = new JButton("✕ Close All");
        closeAllBtn.setToolTipText("Close all open " + baseTitle + " tabs");
        closeAllBtn.addActionListener(e -> confirmAndClearAllTabs());
        topPanel.add(closeAllBtn);

        buildEmptyStatePanel();
        centerCardPanel.add(tabbedPane, CARD_TABS);
        centerCardPanel.add(emptyStatePanel, CARD_EMPTY);

        add(topPanel, BorderLayout.NORTH);
        add(centerCardPanel, BorderLayout.CENTER);

        if (openInitialTab) {
            addNewTab(); // Start with one tab
        } else {
            updateEmptyState();
        }
    }

    private void buildEmptyStatePanel() {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setOpaque(false);

        JLabel msgLabel = new JLabel("No open " + baseTitle + " tabs.");
        msgLabel.setFont(ThemeManager.getUiFont(Font.BOLD, 14));
        msgLabel.setForeground(ThemeManager.getMutedTextColor());
        msgLabel.setAlignmentX(Component.CENTER_ALIGNMENT);

        JButton openNewBtn = new JButton("+ New " + baseTitle + " Tab");
        openNewBtn.setFont(ThemeManager.getUiFont(Font.BOLD, 12));
        openNewBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
        openNewBtn.addActionListener(e -> addNewTab());

        box.add(msgLabel);
        box.add(Box.createVerticalStrut(10));
        box.add(openNewBtn);

        emptyStatePanel.add(box);
    }

    public T addNewTabAndGet() {
        addNewTab();
        return tabs.get(tabs.size() - 1);
    }

    public void addNewTab() {
        if (tabs.isEmpty()) {
            tabCount = 1;
        }
        T newPanel = tabFactory.get();
        tabs.add(newPanel);
        String title = baseTitle + " " + (tabCount++);

        JPanel tabPanel = new JPanel(new BorderLayout());
        tabPanel.add(newPanel, BorderLayout.CENTER);

        tabbedPane.addTab(title, tabPanel);
        int index = tabbedPane.indexOfComponent(tabPanel);

        JPanel headerPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        headerPanel.setOpaque(false);
        JLabel titleLabel = new JLabel(title);
        tabTitleLabels.put(newPanel, titleLabel);
        defaultTabTitles.put(newPanel, title);
        JButton closeBtn = new JButton("✕") {
            @Override
            protected void paintComponent(Graphics g) {
                if (getModel().isRollover()) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(new Color(239, 68, 68, 50));
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 4, 4);
                    g2.dispose();
                }
                super.paintComponent(g);
            }
        };
        closeBtn.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
        closeBtn.setPreferredSize(new Dimension(18, 18));
        closeBtn.setMargin(new Insets(0, 0, 0, 0));
        closeBtn.setBorder(BorderFactory.createEmptyBorder());
        closeBtn.setFocusPainted(false);
        closeBtn.setContentAreaFilled(false);
        closeBtn.setOpaque(false);
        closeBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        closeBtn.setToolTipText("Close this " + baseTitle + " tab");

        closeBtn.addActionListener(e -> closeTab(newPanel));

        closeBtn.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent evt) {
                closeBtn.setForeground(new Color(239, 68, 68));
            }
            @Override
            public void mouseExited(MouseEvent evt) {
                closeBtn.setForeground(UIManager.getColor("Button.foreground"));
            }
        });

        // Right-click context menu on tab header (Rename, Reset, Close, Close Others, Close All)
        JPopupMenu tabMenu = new JPopupMenu();
        JMenuItem mRename = new JMenuItem("✏️ Rename Tab...");
        mRename.addActionListener(e -> promptRenameTab(newPanel));
        JMenuItem mResetName = new JMenuItem("↺ Reset Tab Name");
        mResetName.addActionListener(e -> resetTabTitle(newPanel));
        JMenuItem mClose = new JMenuItem("Close Tab");
        mClose.addActionListener(e -> closeTab(newPanel));
        JMenuItem mCloseOthers = new JMenuItem("Close Other Tabs");
        mCloseOthers.addActionListener(e -> closeOtherTabs(newPanel));
        JMenuItem mCloseAll = new JMenuItem("Close All Tabs");
        mCloseAll.addActionListener(e -> confirmAndClearAllTabs());
        tabMenu.add(mRename);
        tabMenu.add(mResetName);
        tabMenu.addSeparator();
        tabMenu.add(mClose);
        tabMenu.add(mCloseOthers);
        tabMenu.addSeparator();
        tabMenu.add(mCloseAll);

        MouseAdapter popupTrigger = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isMiddleMouseButton(e)) {
                    closeTab(newPanel);
                } else if (e.isPopupTrigger()) {
                    String defTitle = defaultTabTitles.get(newPanel);
                    String curTitle = getTabTitle(newPanel);
                    mResetName.setEnabled(defTitle != null && !defTitle.equals(curTitle));
                    tabMenu.show(e.getComponent(), e.getX(), e.getY());
                } else if (SwingUtilities.isLeftMouseButton(e)) {
                    int idx = tabbedPane.indexOfComponent(tabPanel);
                    if (idx >= 0) tabbedPane.setSelectedIndex(idx);
                }
            }
            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    String defTitle = defaultTabTitles.get(newPanel);
                    String curTitle = getTabTitle(newPanel);
                    mResetName.setEnabled(defTitle != null && !defTitle.equals(curTitle));
                    tabMenu.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        };
        headerPanel.addMouseListener(popupTrigger);
        titleLabel.addMouseListener(popupTrigger);

        headerPanel.add(titleLabel);
        headerPanel.add(closeBtn);

        tabbedPane.setTabComponentAt(index, headerPanel);
        tabbedPane.setSelectedIndex(index);
        updateEmptyState();
    }

    public void closeTab(T panel) {
        int idx = tabs.indexOf(panel);
        if (idx >= 0) {
            tabs.remove(idx);
            tabTitleLabels.remove(panel);
            defaultTabTitles.remove(panel);
            if (idx < tabbedPane.getTabCount()) {
                tabbedPane.removeTabAt(idx);
            }
            if (tabs.isEmpty()) {
                tabCount = 1;
            }
            updateEmptyState();
        }
    }

    public void closeActiveTab() {
        T active = getActiveTab();
        if (active != null) {
            int idx = tabs.indexOf(active);
            String title = (idx >= 0 && idx < tabbedPane.getTabCount()) ? tabbedPane.getTitleAt(idx) : baseTitle;
            if (title == null || title.isBlank()) {
                JLabel lbl = tabTitleLabels.get(active);
                title = lbl != null ? lbl.getText() : baseTitle;
            }
            int confirm = JOptionPane.showConfirmDialog(
                    this,
                    "Are you sure you want to close tab '" + title + "'?",
                    "Confirm Close Tab",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE
            );
            if (confirm == JOptionPane.YES_OPTION) {
                closeTab(active);
            }
        }
    }

    public void closeTabAt(int index) {
        if (index >= 0 && index < tabs.size()) {
            closeTab(tabs.get(index));
        }
    }

    public void closeOtherTabs(T keepPanel) {
        for (T p : new ArrayList<>(tabs)) {
            if (p != keepPanel) {
                closeTab(p);
            }
        }
    }

    private void updateEmptyState() {
        CardLayout cl = (CardLayout) centerCardPanel.getLayout();
        if (tabs.isEmpty()) {
            cl.show(centerCardPanel, CARD_EMPTY);
            if (closeAllBtn != null) closeAllBtn.setEnabled(false);
        } else {
            cl.show(centerCardPanel, CARD_TABS);
            if (closeAllBtn != null) closeAllBtn.setEnabled(true);
        }
        centerCardPanel.revalidate();
        centerCardPanel.repaint();
    }

    public List<T> getTabs() {
        return tabs;
    }

    public T getActiveTab() {
        int idx = tabbedPane.getSelectedIndex();
        if (idx >= 0 && idx < tabs.size()) {
            return tabs.get(idx);
        }
        return tabs.isEmpty() ? null : tabs.get(0);
    }

    public int getSelectedIndex() {
        return tabbedPane.getSelectedIndex();
    }

    public void setSelectedIndex(int idx) {
        if (idx >= 0 && idx < tabbedPane.getTabCount()) {
            tabbedPane.setSelectedIndex(idx);
        }
    }

    public void confirmAndClearAllTabs() {
        if (tabs.isEmpty()) return;
        int confirm = JOptionPane.showConfirmDialog(
                this,
                "Are you sure you want to close all " + tabs.size() + " open " + baseTitle + " tab(s)?",
                "Confirm Close All",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (confirm == JOptionPane.YES_OPTION) {
            clearAllTabs();
        }
    }

    public void promptRenameTab(T tab) {
        if (tab == null) return;
        String current = getTabTitle(tab);
        Object input = JOptionPane.showInputDialog(
                this,
                "Enter a new name for this tab:",
                "Rename Tab",
                JOptionPane.PLAIN_MESSAGE,
                null,
                null,
                current
        );
        if (input != null) {
            String trimmed = input.toString().trim();
            if (!trimmed.isEmpty()) {
                setTabTitle(tab, trimmed);
            }
        }
    }

    public String getTabTitle(T tab) {
        if (tab == null) return "";
        JLabel lbl = tabTitleLabels.get(tab);
        if (lbl != null) return lbl.getText();
        int idx = tabs.indexOf(tab);
        return (idx >= 0 && idx < tabbedPane.getTabCount()) ? tabbedPane.getTitleAt(idx) : "";
    }

    public void setTabTitle(T tab, String newTitle) {
        if (tab == null || newTitle == null) return;
        String trimmed = newTitle.trim();
        if (trimmed.isEmpty()) return;
        JLabel lbl = tabTitleLabels.get(tab);
        if (lbl != null) {
            lbl.setText(trimmed);
            lbl.setToolTipText(trimmed);
        }
        int idx = tabs.indexOf(tab);
        if (idx >= 0 && idx < tabbedPane.getTabCount()) {
            tabbedPane.setTitleAt(idx, trimmed);
            tabbedPane.setToolTipTextAt(idx, trimmed);
        }
        tabbedPane.revalidate();
        tabbedPane.repaint();
    }

    public void resetTabTitle(T tab) {
        if (tab == null) return;
        String defTitle = defaultTabTitles.get(tab);
        if (defTitle != null) {
            setTabTitle(tab, defTitle);
        }
    }

    public void clearAllTabs() {
        tabbedPane.removeAll();
        tabs.clear();
        tabTitleLabels.clear();
        defaultTabTitles.clear();
        tabCount = 1;
        updateEmptyState();
    }
}
