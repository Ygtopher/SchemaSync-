package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ConnectionManagerDialog extends JDialog {
    public enum ConnectionStatus {
        UNKNOWN,
        CHECKING,
        ONLINE,
        OFFLINE
    }

    public static class StatusInfo {
        public final ConnectionStatus status;
        public final String message;
        public final long latencyMs;

        public StatusInfo(ConnectionStatus status, String message, long latencyMs) {
            this.status = status;
            this.message = message != null ? message : "";
            this.latencyMs = latencyMs;
        }
    }

    public static class StatusDotIcon implements Icon {
        private final Color color;
        private final Color borderColor;
        private final int size;

        public StatusDotIcon(Color color, Color borderColor, int size) {
            this.color = color;
            this.borderColor = borderColor;
            this.size = size;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int drawY = y + (getIconHeight() - size) / 2;
            g2.setColor(color);
            g2.fillOval(x + 2, drawY, size, size);
            if (borderColor != null) {
                g2.setColor(borderColor);
                g2.setStroke(new BasicStroke(1.2f));
                g2.drawOval(x + 2, drawY, size, size);
            }
            g2.dispose();
        }

        @Override
        public int getIconWidth() { return size + 5; }

        @Override
        public int getIconHeight() { return size + 2; }
    }

    private static final Icon ICON_ONLINE = new StatusDotIcon(new Color(40, 167, 69), new Color(28, 120, 48), 10);
    private static final Icon ICON_OFFLINE = new StatusDotIcon(new Color(220, 53, 69), new Color(178, 30, 44), 10);
    private static final Icon ICON_CHECKING = new StatusDotIcon(new Color(245, 175, 0), new Color(195, 140, 0), 10);
    private static final Icon ICON_UNKNOWN = new StatusDotIcon(new Color(175, 175, 175), new Color(130, 130, 130), 10);

    public static Icon getStatusIcon(ConnectionStatus status) {
        if (status == null) return ICON_UNKNOWN;
        switch (status) {
            case ONLINE: return ICON_ONLINE;
            case OFFLINE: return ICON_OFFLINE;
            case CHECKING: return ICON_CHECKING;
            default: return ICON_UNKNOWN;
        }
    }

    private DatabaseManager dbManager;
    private DefaultListModel<String> profileListModel;
    private JList<String> profileList;
    private DefaultMutableTreeNode profileTreeRoot;
    private DefaultTreeModel profileTreeModel;
    private JTree profileTree;
    private final Set<String> expandedHosts = new HashSet<>();
    private boolean syncingTreeSelection = false;
    private boolean isAutoExpandingSearch = false;
    private JTextField searchField;
    private JLabel countLabel;
    private JLabel statusBadgeLabel;
    private final List<String> allProfileNames = new ArrayList<>();
    private final Map<String, StatusInfo> statusMap = new ConcurrentHashMap<>();
    private ExecutorService pingExecutor;
    private JTextField hostField;
    private JTextField portField;
    private JTextField userField;
    private JPasswordField passField;
    private JTextField dbNameField;
    private JComboBox<String> dbNameCombo;
    private JButton discoverDbsBtn;
    private JButton connectBtn;
    private JComboBox<String> dbTypeCombo = new JComboBox<>(new String[]{"PostgreSQL", "MySQL", "SQLite"});
    private JComboBox<com.dbtool.core.model.SslMode> sslModeCombo = new JComboBox<>(com.dbtool.core.model.SslMode.values());
    
    private boolean isApproved = false;
    private String selectedType = "PostgreSQL";
    private com.dbtool.core.model.SslMode selectedSslMode = com.dbtool.core.model.SslMode.PREFER;
    private String selectedHost;
    private String selectedPort;
    private String selectedUser;
    private String selectedPass;
    private String selectedDbName;

    public String getSelectedType() { return selectedType != null ? selectedType : "PostgreSQL"; }
    public com.dbtool.core.model.SslMode getSelectedSslMode() { return selectedSslMode != null ? selectedSslMode : com.dbtool.core.model.SslMode.PREFER; }

    public String getEnteredDbName() {
        if (dbNameCombo == null) return dbNameField != null ? dbNameField.getText().trim() : "";
        Object item = dbNameCombo.getEditor().getItem();
        if (item == null) {
            item = dbNameCombo.getSelectedItem();
        }
        return item != null ? item.toString().trim() : "";
    }

    public void setEnteredDbName(String name) {
        String val = name != null ? name.trim() : "";
        if (dbNameCombo != null) {
            dbNameCombo.getEditor().setItem(val);
            boolean exists = false;
            for (int i = 0; i < dbNameCombo.getItemCount(); i++) {
                if (val.equalsIgnoreCase(dbNameCombo.getItemAt(i))) {
                    dbNameCombo.setSelectedIndex(i);
                    exists = true;
                    break;
                }
            }
            if (!exists && !val.isEmpty()) {
                dbNameCombo.addItem(val);
                dbNameCombo.setSelectedItem(val);
            }
        }
        if (dbNameField != null && !dbNameField.getText().equals(val)) {
            dbNameField.setText(val);
        }
    }

    public ConnectionManagerDialog(JFrame parent, DatabaseManager dbManager) {
        super(parent, "Connection Profile Manager", true);
        this.dbManager = dbManager != null ? dbManager : new DatabaseManager();
        
        setSize(800, 500);
        setLocationRelativeTo(parent);
        setLayout(new BorderLayout());

        // --- Left Panel: Profile List & Search ---
        JPanel leftPanel = new JPanel(new BorderLayout(0, 5));
        leftPanel.setPreferredSize(new Dimension(300, 0));
        leftPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 5));
        
        // Search bar
        JPanel searchBoxPanel = new JPanel(new BorderLayout(4, 0));
        searchBoxPanel.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
        
        JLabel searchIcon = new JLabel("🔍 ");
        searchField = new JTextField();
        searchField.putClientProperty("JTextField.placeholderText", "Search profiles (or 'online' / 'offline')...");
        searchField.putClientProperty("JTextField.showClearButton", true);
        searchField.setToolTipText("Filter by name, host IP, database, username, or status ('online' / 'offline')");
        
        JButton clearSearchBtn = new JButton("✕");
        clearSearchBtn.setMargin(new Insets(1, 5, 1, 5));
        clearSearchBtn.setFocusable(false);
        clearSearchBtn.setToolTipText("Clear search filter");
        clearSearchBtn.addActionListener(e -> {
            searchField.setText("");
            searchField.requestFocusInWindow();
        });
        
        searchBoxPanel.add(searchIcon, BorderLayout.WEST);
        searchBoxPanel.add(searchField, BorderLayout.CENTER);
        searchBoxPanel.add(clearSearchBtn, BorderLayout.EAST);
        
        leftPanel.add(searchBoxPanel, BorderLayout.NORTH);
        
        profileListModel = new DefaultListModel<>();
        profileList = new JList<String>(profileListModel);
        profileList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        profileList.setCellRenderer(new ProfileCellRenderer());

        profileTreeRoot = new DefaultMutableTreeNode("ROOT");
        profileTreeModel = new DefaultTreeModel(profileTreeRoot);
        profileTree = new JTree(profileTreeModel) {
            @Override
            public String getToolTipText(MouseEvent e) {
                TreePath path = getPathForLocation(e.getX(), e.getY());
                if (path != null) {
                    Object uo = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
                    if (uo instanceof IpGroupNode group) {
                        return "<html><b>🖥️ Host / IP: " + escapeHtml(group.host) + "</b><br/>"
                                + group.profileNames.size() + " saved profile(s) • Right-click to Ping All on this host</html>";
                    } else if (uo instanceof String profileName) {
                        StatusInfo info = statusMap.get(profileName);
                        if (info != null) {
                            if (info.status == ConnectionStatus.ONLINE) {
                                return "<html><b style='color:#28a745;'>● Online</b> (latency: " + info.latencyMs + " ms)<br/>" + escapeHtml(profileName) + "</html>";
                            } else if (info.status == ConnectionStatus.OFFLINE) {
                                return "<html><b style='color:#dc3545;'>● Offline / Error</b><br/>" + escapeHtml(info.message) + "<br/>" + escapeHtml(profileName) + "</html>";
                            } else if (info.status == ConnectionStatus.CHECKING) {
                                return "<html><b style='color:#f39c12;'>● Testing...</b><br/>" + escapeHtml(profileName) + "</html>";
                            }
                        }
                        return "<html><b style='color:gray;'>● Status Unverified</b><br/>Click '⚡ Ping All' or right-click to test.<br/>" + escapeHtml(profileName) + "</html>";
                    }
                }
                return super.getToolTipText(e);
            }
        };
        profileTree.setRootVisible(false);
        profileTree.setShowsRootHandles(true);
        profileTree.setRowHeight(22);
        profileTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        profileTree.setCellRenderer(new ProfileTreeCellRenderer());
        ToolTipManager.sharedInstance().registerComponent(profileTree);

        leftPanel.add(new JScrollPane(profileTree), BorderLayout.CENTER);
        
        JPanel listButtonsPanel = new JPanel(new BorderLayout(0, 2));
        JPanel leftButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 2));
        JButton addBtn = new JButton("+");
        addBtn.setToolTipText("Add New Profile");
        JButton delBtn = new JButton("-");
        delBtn.setToolTipText("Delete Selected Profile");
        JButton pingAllBtn = new JButton("⚡ Ping All");
        pingAllBtn.setFont(pingAllBtn.getFont().deriveFont(11f));
        pingAllBtn.setMargin(new Insets(1, 5, 1, 5));
        pingAllBtn.setToolTipText("Test connectivity for all saved profiles in the background");
        pingAllBtn.addActionListener(e -> pingAllProfiles());

        JButton vaultBtn = new JButton("🛡️ Vault");
        vaultBtn.setFont(vaultBtn.getFont().deriveFont(11f));
        vaultBtn.setMargin(new Insets(1, 5, 1, 5));
        vaultBtn.setToolTipText("Manage Master Password, lock/unlock vault, export/import AES-256 encrypted profiles");
        vaultBtn.addActionListener(e -> new VaultDialog(this, dbManager, this::loadProfiles).setVisible(true));

        leftButtons.add(addBtn);
        leftButtons.add(delBtn);
        leftButtons.add(pingAllBtn);
        leftButtons.add(vaultBtn);
        listButtonsPanel.add(leftButtons, BorderLayout.NORTH);

        countLabel = new JLabel("0 profiles");
        countLabel.setFont(countLabel.getFont().deriveFont(11f));
        countLabel.setForeground(Color.GRAY);
        JPanel rightCountPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        rightCountPanel.add(countLabel);
        listButtonsPanel.add(rightCountPanel, BorderLayout.SOUTH);
        
        leftPanel.add(listButtonsPanel, BorderLayout.SOUTH);
        
        // --- Right Panel: Details Form ---
        JPanel rightPanel = new JPanel(new BorderLayout());
        rightPanel.setBorder(BorderFactory.createEmptyBorder(10, 5, 10, 10));
        
        JPanel headerPanel = new JPanel(new BorderLayout(0, 2));
        headerPanel.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        JLabel titleLabel = new JLabel("Connection Details", SwingConstants.CENTER);
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 13f));
        statusBadgeLabel = new JLabel("● Status: Unverified", SwingConstants.CENTER);
        statusBadgeLabel.setFont(statusBadgeLabel.getFont().deriveFont(11f));
        statusBadgeLabel.setForeground(Color.GRAY);
        headerPanel.add(titleLabel, BorderLayout.NORTH);
        headerPanel.add(statusBadgeLabel, BorderLayout.SOUTH);
        
        JPanel formPanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        
        hostField = new JTextField();
        portField = new JTextField();
        userField = new JTextField();
        passField = new JPasswordField();
        
        dbNameCombo = new JComboBox<>();
        dbNameCombo.setEditable(true);
        dbNameField = (JTextField) dbNameCombo.getEditor().getEditorComponent();
        dbNameField.putClientProperty("JTextField.placeholderText", "(Optional) Leave blank to pick from all databases");

        discoverDbsBtn = new JButton("↻ Fetch DBs");
        discoverDbsBtn.setFocusable(false);
        discoverDbsBtn.setFont(discoverDbsBtn.getFont().deriveFont(Font.BOLD, 11f));
        discoverDbsBtn.setToolTipText("Fetch all databases on this PostgreSQL/MySQL server using credentials");
        discoverDbsBtn.addActionListener(e -> discoverDatabases(false));

        // Ergonomic keyboard navigation & instant Enter-to-connect
        hostField.addActionListener(e -> portField.requestFocusInWindow());
        portField.addActionListener(e -> userField.requestFocusInWindow());
        userField.addActionListener(e -> passField.requestFocusInWindow());
        passField.addActionListener(e -> {
            if (connectBtn != null) connectBtn.doClick();
        });
        dbNameField.addActionListener(e -> {
            if (connectBtn != null) connectBtn.doClick();
        });

        JPanel dbNamePanel = new JPanel(new BorderLayout(5, 0));
        dbNamePanel.add(dbNameCombo, BorderLayout.CENTER);
        dbNamePanel.add(discoverDbsBtn, BorderLayout.EAST);
        
        JToggleButton showPassBtn = new JToggleButton("\uD83D\uDC41"); // Eye icon
        showPassBtn.setMargin(new Insets(0, 4, 0, 4));
        showPassBtn.setFocusable(false);
        showPassBtn.addActionListener(e -> {
            if (showPassBtn.isSelected()) {
                passField.setEchoChar((char) 0);
            } else {
                passField.setEchoChar('•');
            }
        });
        JPanel passPanel = new JPanel(new BorderLayout());
        passPanel.add(passField, BorderLayout.CENTER);
        passPanel.add(showPassBtn, BorderLayout.EAST);

        sslModeCombo.setSelectedItem(com.dbtool.core.model.SslMode.PREFER);
        sslModeCombo.setToolTipText("TLS encryption mode (Prefer TLS recommended; use Verify Full for strict certificate validation)");

        int row = 0;
        addFormRow(formPanel, "Database Type:", dbTypeCombo, gbc, row++);
        addFormRow(formPanel, "Host:", hostField, gbc, row++);
        addFormRow(formPanel, "Port:", portField, gbc, row++);
        addFormRow(formPanel, "Database Name:", dbNamePanel, gbc, row++);
        addFormRow(formPanel, "Username:", userField, gbc, row++);
        addFormRow(formPanel, "Password:", passPanel, gbc, row++);
        addFormRow(formPanel, "SSL / TLS Mode:", sslModeCombo, gbc, row++);

        dbTypeCombo.addActionListener(e -> {
            String t = (String) dbTypeCombo.getSelectedItem();
            if ("MySQL".equalsIgnoreCase(t)) {
                if (portField.getText().isEmpty() || portField.getText().equals("5432")) portField.setText("3306");
                if (userField.getText().isEmpty() || userField.getText().equals("postgres")) userField.setText("root");
                hostField.setEnabled(true);
                portField.setEnabled(true);
                userField.setEnabled(true);
                passField.setEnabled(true);
                sslModeCombo.setEnabled(true);
                discoverDbsBtn.setEnabled(true);
                discoverDbsBtn.setToolTipText("Fetch all databases from MySQL server");
            } else if ("SQLite".equalsIgnoreCase(t)) {
                hostField.setEnabled(false);
                portField.setEnabled(false);
                userField.setEnabled(false);
                passField.setEnabled(false);
                sslModeCombo.setEnabled(false);
                discoverDbsBtn.setEnabled(false);
                discoverDbsBtn.setToolTipText("Auto-discovery is for network database servers");
            } else {
                if (portField.getText().isEmpty() || portField.getText().equals("3306")) portField.setText("5432");
                if (userField.getText().isEmpty() || userField.getText().equals("root")) userField.setText("postgres");
                hostField.setEnabled(true);
                portField.setEnabled(true);
                userField.setEnabled(true);
                passField.setEnabled(true);
                sslModeCombo.setEnabled(true);
                discoverDbsBtn.setEnabled(true);
                discoverDbsBtn.setToolTipText("Fetch all databases from PostgreSQL server using credentials");
            }
        });
        
        // Push everything up
        gbc.gridy = row;
        gbc.weighty = 1.0;
        formPanel.add(new JPanel(), gbc);
        
        JPanel formButtonsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton saveBtn = new JButton("Save Profile");
        JButton testBtn = new JButton("Test Connection");
        formButtonsPanel.add(testBtn);
        formButtonsPanel.add(saveBtn);
        
        rightPanel.add(headerPanel, BorderLayout.NORTH);
        rightPanel.add(formPanel, BorderLayout.CENTER);
        rightPanel.add(formButtonsPanel, BorderLayout.SOUTH);

        // --- Bottom Panel: Action Buttons ---
        JPanel bottomPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 10));
        connectBtn = new JButton("Connect");
        connectBtn.setFont(connectBtn.getFont().deriveFont(Font.BOLD));
        JButton cancelBtn = new JButton("Cancel");
        bottomPanel.add(cancelBtn);
        bottomPanel.add(connectBtn);
        
        // --- Add to Split Pane ---
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftPanel, rightPanel);
        splitPane.setDividerLocation(300);
        add(splitPane, BorderLayout.CENTER);
        add(bottomPanel, BorderLayout.SOUTH);

        // --- Context Menu for Profile List ---
        JPopupMenu profilePopupMenu = new JPopupMenu();
        JMenuItem pingItem = new JMenuItem("⚡ Check Connection (Ping)");
        JMenuItem connectItem = new JMenuItem("Connect");
        JMenuItem deleteItem = new JMenuItem("Delete Profile");

        pingItem.addActionListener(e -> {
            String sel = profileList.getSelectedValue();
            if (sel != null) checkSingleProfile(sel);
        });

        connectItem.addActionListener(e -> {
            if (profileList.getSelectedValue() != null) connectBtn.doClick();
        });

        deleteItem.addActionListener(e -> {
            delBtn.doClick();
        });

        profilePopupMenu.add(pingItem);
        profilePopupMenu.addSeparator();
        profilePopupMenu.add(connectItem);
        profilePopupMenu.add(deleteItem);

        // --- Context Menu for IP Group Headers ---
        JPopupMenu groupPopupMenu = new JPopupMenu();
        JMenuItem pingGroupItem = new JMenuItem("⚡ Ping All on This Host");
        JMenuItem expandAllItem = new JMenuItem("📂 Expand All IP Groups");
        JMenuItem collapseAllItem = new JMenuItem("📁 Collapse All IP Groups");

        pingGroupItem.addActionListener(e -> {
            IpGroupNode group = getSelectedIpGroup();
            if (group != null) {
                pingProfiles(group.profileNames);
            }
        });
        expandAllItem.addActionListener(e -> {
            for (int i = 0; i < profileTreeRoot.getChildCount(); i++) {
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) profileTreeRoot.getChildAt(i);
                if (node.getUserObject() instanceof IpGroupNode g) {
                    expandedHosts.add(g.host);
                }
                profileTree.expandPath(new TreePath(node.getPath()));
            }
        });
        collapseAllItem.addActionListener(e -> {
            expandedHosts.clear();
            for (int i = 0; i < profileTreeRoot.getChildCount(); i++) {
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) profileTreeRoot.getChildAt(i);
                profileTree.collapsePath(new TreePath(node.getPath()));
            }
        });

        groupPopupMenu.add(pingGroupItem);
        groupPopupMenu.addSeparator();
        groupPopupMenu.add(expandAllItem);
        groupPopupMenu.add(collapseAllItem);

        profileTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                handlePopup(e);
            }
            @Override
            public void mouseReleased(MouseEvent e) {
                handlePopup(e);
            }
            private void handlePopup(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    TreePath path = profileTree.getPathForLocation(e.getX(), e.getY());
                    if (path != null) {
                        profileTree.setSelectionPath(path);
                        Object uo = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
                        if (uo instanceof IpGroupNode g) {
                            pingGroupItem.setText("⚡ Ping All on " + g.host + " (" + g.profileNames.size() + ")");
                            groupPopupMenu.show(profileTree, e.getX(), e.getY());
                        } else if (uo instanceof String) {
                            profilePopupMenu.show(profileTree, e.getX(), e.getY());
                        }
                    }
                }
            }
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    TreePath path = profileTree.getPathForLocation(e.getX(), e.getY());
                    if (path != null) {
                        Object uo = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
                        if (uo instanceof String) {
                            connectBtn.doClick();
                        }
                    }
                }
            }
        });

        profileTree.addTreeExpansionListener(new javax.swing.event.TreeExpansionListener() {
            @Override
            public void treeExpanded(javax.swing.event.TreeExpansionEvent event) {
                if (isAutoExpandingSearch) return;
                Object uo = ((DefaultMutableTreeNode) event.getPath().getLastPathComponent()).getUserObject();
                if (uo instanceof IpGroupNode g) expandedHosts.add(g.host);
            }
            @Override
            public void treeCollapsed(javax.swing.event.TreeExpansionEvent event) {
                if (isAutoExpandingSearch) return;
                Object uo = ((DefaultMutableTreeNode) event.getPath().getLastPathComponent()).getUserObject();
                if (uo instanceof IpGroupNode g) expandedHosts.remove(g.host);
            }
        });

        profileTree.addTreeSelectionListener(e -> {
            if (syncingTreeSelection) return;
            String selectedProfile = getSelectedTreeProfile();
            if (selectedProfile != null) {
                syncingTreeSelection = true;
                try {
                    profileList.setSelectedValue(selectedProfile, true);
                } finally {
                    syncingTreeSelection = false;
                }
            }
        });

        // Search filtering listener
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { filterProfiles(); }
            @Override public void removeUpdate(DocumentEvent e) { filterProfiles(); }
            @Override public void changedUpdate(DocumentEvent e) { filterProfiles(); }
        });

        searchField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_DOWN) {
                    if (profileListModel.getSize() > 0) {
                        profileTree.requestFocusInWindow();
                        if (getSelectedTreeProfile() == null) {
                            selectProfileInTree(profileListModel.getElementAt(0), true);
                        }
                    }
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    searchField.setText("");
                } else if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    if (profileList.getSelectedValue() != null) {
                        profileTree.requestFocusInWindow();
                    }
                }
            }
        });

        profileTree.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    searchField.requestFocusInWindow();
                } else if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    if (getSelectedTreeProfile() != null) {
                        connectBtn.doClick();
                    }
                }
            }
        });
        
        profileList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                loadSelectedProfile();
            }
        });
        
        addBtn.addActionListener(e -> {
            profileList.clearSelection();
            if (profileTree != null) profileTree.clearSelection();
            hostField.setText("localhost");
            portField.setText("5432");
            setEnteredDbName("");
            userField.setText("postgres");
            passField.setText("");
            hostField.requestFocusInWindow();
            updateStatusBadge(null);
        });
        
        delBtn.addActionListener(e -> {
            String selected = profileList.getSelectedValue();
            if (selected != null) {
                int ans = JOptionPane.showConfirmDialog(this, "Delete profile '" + selected + "'?", "Confirm", JOptionPane.YES_NO_OPTION);
                if (ans == JOptionPane.YES_OPTION) {
                    statusMap.remove(selected);
                    dbManager.deleteConnectionProfile(selected);
                    loadProfiles();
                }
            }
        });
        
        saveBtn.addActionListener(e -> {
            String typeLabel = (String) dbTypeCombo.getSelectedItem();
            com.dbtool.core.model.SslMode ssl = (com.dbtool.core.model.SslMode) sslModeCombo.getSelectedItem();
            String h = hostField.getText().trim();
            String p = portField.getText().trim();
            String d = getEnteredDbName();
            String u = userField.getText().trim();
            String pw = new String(passField.getPassword());
            if (!"SQLite".equalsIgnoreCase(typeLabel) && (h.isEmpty() || d.isEmpty() || u.isEmpty())) {
                JOptionPane.showMessageDialog(this, "Host, Database, and User cannot be empty.\nTip: Click '↻ Fetch DBs' to discover available databases on the server.");
                return;
            }
            if ("SQLite".equalsIgnoreCase(typeLabel) && d.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Database file path cannot be empty.");
                return;
            }
            String enumType = "MySQL".equalsIgnoreCase(typeLabel) ? com.dbtool.core.model.DatabaseType.MYSQL.name()
                    : ("SQLite".equalsIgnoreCase(typeLabel) ? com.dbtool.core.model.DatabaseType.SQLITE.name()
                    : com.dbtool.core.model.DatabaseType.POSTGRESQL.name());
            String profileName = "SQLite".equalsIgnoreCase(typeLabel) ? ("sqlite:" + d) : (u + "@" + h + ":" + p + "/" + d);
            
            dbManager.saveConnectionProfile(profileName, enumType, h, p, u, pw, d, ssl);
            if (searchField != null && !searchField.getText().trim().isEmpty()) {
                if (!profileName.toLowerCase().contains(searchField.getText().trim().toLowerCase())) {
                    searchField.setText("");
                }
            }
            loadProfiles();
            profileList.setSelectedValue(profileName, true);
            checkSingleProfile(profileName);
            JOptionPane.showMessageDialog(this, "Profile saved as: " + profileName);
        });
        
        testBtn.addActionListener(e -> {
            String h = hostField.getText().trim();
            String p = portField.getText().trim();
            String d = getEnteredDbName();
            String u = userField.getText().trim();
            String pw = new String(passField.getPassword());
            String type = (String) dbTypeCombo.getSelectedItem();
            com.dbtool.core.model.SslMode ssl = (com.dbtool.core.model.SslMode) sslModeCombo.getSelectedItem();
            
            testBtn.setEnabled(false);
            testBtn.setText("Testing...");
            new Thread(() -> {
                long start = System.currentTimeMillis();
                try {
                    List<String> discovered = Collections.emptyList();
                    if (d.isEmpty() && !"SQLite".equalsIgnoreCase(type)) {
                        // Test server connection via catalog discovery
                        discovered = dbManager.discoverRemoteDatabases(type, h, p, u, pw, ssl);
                    } else {
                        com.dbtool.core.model.ConnectionConfig cfg = buildConfigFromInputs(type, h, p, d, u, pw, ssl, 5);
                        String url = com.dbtool.core.connection.JdbcUrlBuilder.buildUrl(cfg);
                        if (cfg.getType() == com.dbtool.core.model.DatabaseType.POSTGRESQL) {
                            url += "&connectTimeout=5&socketTimeout=10";
                        }
                        try (java.sql.Connection conn = (cfg.getType() == com.dbtool.core.model.DatabaseType.SQLITE)
                                ? com.dbtool.core.connection.ConnectionUtil.getConnection(url)
                                : com.dbtool.core.connection.ConnectionUtil.getConnection(url, u, pw)) {
                            // Verified live connectivity
                        }
                    }
                    final List<String> finalDiscovered = discovered;
                    long elapsed = System.currentTimeMillis() - start;
                    SwingUtilities.invokeLater(() -> {
                        testBtn.setEnabled(true);
                        testBtn.setText("Test Connection");
                        String selected = profileList.getSelectedValue();
                        if (selected != null) {
                            statusMap.put(selected, new StatusInfo(ConnectionStatus.ONLINE, "Connected successfully", elapsed));
                            profileList.repaint();
                            updateCountLabel();
                            updateStatusBadge(selected);
                        }
                        if (!finalDiscovered.isEmpty()) {
                            dbNameCombo.removeAllItems();
                            for (String dbItem : finalDiscovered) {
                                dbNameCombo.addItem(dbItem);
                            }
                            setEnteredDbName(finalDiscovered.get(0));
                            JOptionPane.showMessageDialog(this,
                                    "Connection Successful! (" + elapsed + " ms)\n\n"
                                    + "Discovered " + finalDiscovered.size() + " database(s) on server.\n"
                                    + "Databases loaded into selector dropdown.",
                                    "Success", JOptionPane.INFORMATION_MESSAGE);
                        } else {
                            JOptionPane.showMessageDialog(this, "Connection Successful! (" + elapsed + " ms)", "Success", JOptionPane.INFORMATION_MESSAGE);
                        }
                    });
                } catch (Exception ex) {
                    long elapsed = System.currentTimeMillis() - start;
                    String errMsg = ex.getMessage() != null ? ex.getMessage() : "Error";
                    SwingUtilities.invokeLater(() -> {
                        testBtn.setEnabled(true);
                        testBtn.setText("Test Connection");
                        String selected = profileList.getSelectedValue();
                        if (selected != null) {
                            statusMap.put(selected, new StatusInfo(ConnectionStatus.OFFLINE, errMsg, elapsed));
                            profileList.repaint();
                            updateCountLabel();
                            updateStatusBadge(selected);
                        }
                        JOptionPane.showMessageDialog(this, "Connection Failed:\n" + errMsg, "Error", JOptionPane.ERROR_MESSAGE);
                    });
                }
            }).start();
        });
        
        connectBtn.addActionListener(e -> {
            selectedType = (String) dbTypeCombo.getSelectedItem();
            selectedSslMode = (com.dbtool.core.model.SslMode) sslModeCombo.getSelectedItem();
            selectedHost = hostField.getText().trim();
            selectedPort = portField.getText().trim();
            selectedDbName = getEnteredDbName();
            selectedUser = userField.getText().trim();
            selectedPass = new String(passField.getPassword());

            if (selectedDbName.isEmpty() && !"SQLite".equalsIgnoreCase(selectedType)) {
                // User didn't specify a database name — auto-discover and show picker dialog
                discoverDatabases(true);
                return;
            }

            isApproved = true;
            setVisible(false);
        });
        
        cancelBtn.addActionListener(e -> {
            isApproved = false;
            setVisible(false);
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                shutdownExecutor();
            }
        });
        
        // --- Initial Load ---
        loadProfiles();
        
        // Select first if available
        if (profileListModel.getSize() > 0) {
            profileList.setSelectedIndex(0);
        }

        // Auto-ping saved profiles in the background
        pingAllProfiles();
    }
    
    private void addFormRow(JPanel panel, String label, JComponent field, GridBagConstraints gbc, int y) {
        gbc.gridx = 0; gbc.gridy = y; gbc.weightx = 0.0;
        panel.add(new JLabel(label), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        panel.add(field, gbc);
    }
    
    private void loadProfiles() {
        allProfileNames.clear();
        Properties props = dbManager.getSavedConnections();
        List<String> sortedKeys = new ArrayList<>(props.stringPropertyNames());
        Collections.sort(sortedKeys, String.CASE_INSENSITIVE_ORDER);
        allProfileNames.addAll(sortedKeys);
        filterProfiles();
    }

    public void filterProfiles() {
        String query = searchField != null ? searchField.getText().trim().toLowerCase() : "";
        String previouslySelected = profileList != null ? profileList.getSelectedValue() : null;

        profileListModel.clear();
        Properties props = dbManager.getSavedConnections();

        Map<String, List<String>> groupedByHost = new LinkedHashMap<>();
        List<String> matchingProfiles = new ArrayList<>();

        for (String name : allProfileNames) {
            boolean matches;
            if (query.isEmpty()) {
                matches = true;
            } else {
                StatusInfo info = statusMap.get(name);
                ConnectionStatus st = info != null ? info.status : ConnectionStatus.UNKNOWN;

                if (query.equals("online") || query.equals("green") || query.equals(":online")) {
                    matches = (st == ConnectionStatus.ONLINE);
                } else if (query.equals("offline") || query.equals("red") || query.equals(":offline")) {
                    matches = (st == ConnectionStatus.OFFLINE);
                } else {
                    matches = name.toLowerCase().contains(query);
                    if (!matches) {
                        String val = props.getProperty(name);
                        if (val != null) {
                            String[] parts = val.split(";");
                            if (parts.length >= 5) {
                                String host = parts[0].toLowerCase();
                                String port = parts[1].toLowerCase();
                                String user = parts[2].toLowerCase();
                                String db = parts[4].toLowerCase();
                                if (host.contains(query) || db.contains(query) || user.contains(query) || port.contains(query)) {
                                    matches = true;
                                }
                            }
                        }
                    }
                }
            }
            if (matches) {
                matchingProfiles.add(name);
            }
        }

        // Classify matching profiles by Host / IP Address
        for (String name : matchingProfiles) {
            String host = extractHostFromProfile(props.getProperty(name), name);
            groupedByHost.computeIfAbsent(host, k -> new ArrayList<>()).add(name);
        }

        List<String> sortedHosts = new ArrayList<>(groupedByHost.keySet());
        sortedHosts.sort((h1, h2) -> {
            int rank1 = getStatusSortRank(computeGroupStatus(groupedByHost.get(h1)));
            int rank2 = getStatusSortRank(computeGroupStatus(groupedByHost.get(h2)));
            if (rank1 != rank2) {
                return Integer.compare(rank1, rank2);
            }
            return compareHostsNaturally(h1, h2);
        });

        if (profileTreeRoot != null) {
            profileTreeRoot.removeAllChildren();
        }
        for (String host : sortedHosts) {
            List<String> members = groupedByHost.get(host);
            members.sort((m1, m2) -> {
                ConnectionStatus s1 = statusMap.containsKey(m1) ? statusMap.get(m1).status : ConnectionStatus.UNKNOWN;
                ConnectionStatus s2 = statusMap.containsKey(m2) ? statusMap.get(m2).status : ConnectionStatus.UNKNOWN;
                int r1 = getStatusSortRank(s1);
                int r2 = getStatusSortRank(s2);
                if (r1 != r2) {
                    return Integer.compare(r1, r2);
                }
                return m1.compareToIgnoreCase(m2);
            });
            for (String m : members) {
                profileListModel.addElement(m);
            }
            if (profileTreeRoot != null) {
                DefaultMutableTreeNode groupNode = new DefaultMutableTreeNode(new IpGroupNode(host, members));
                for (String m : members) {
                    groupNode.add(new DefaultMutableTreeNode(m));
                }
                profileTreeRoot.add(groupNode);
            }
        }
        if (profileTreeModel != null) {
            profileTreeModel.reload();
        }
        if (profileTree != null) {
            isAutoExpandingSearch = true;
            try {
                for (int i = 0; i < profileTreeRoot.getChildCount(); i++) {
                    DefaultMutableTreeNode groupNode = (DefaultMutableTreeNode) profileTreeRoot.getChildAt(i);
                    IpGroupNode g = (IpGroupNode) groupNode.getUserObject();
                    TreePath path = new TreePath(groupNode.getPath());
                    if (!query.isEmpty() || expandedHosts.contains(g.host)) {
                        profileTree.expandPath(path);
                    } else {
                        profileTree.collapsePath(path);
                    }
                }
            } finally {
                isAutoExpandingSearch = false;
            }
        }

        updateCountLabel();

        if (previouslySelected != null && profileListModel.contains(previouslySelected)) {
            profileList.setSelectedValue(previouslySelected, true);
            selectProfileInTree(previouslySelected, !query.isEmpty());
        } else if (profileListModel.getSize() > 0) {
            profileList.setSelectedIndex(0);
            if (!query.isEmpty()) {
                selectProfileInTree(profileListModel.getElementAt(0), true);
            } else if (profileTree != null) {
                profileTree.clearSelection();
            }
        } else {
            profileList.clearSelection();
            if (profileTree != null) profileTree.clearSelection();
            updateStatusBadge(null);
        }
    }

    private static String extractHostFromProfile(String rawVal, String profileName) {
        if (rawVal != null) {
            String[] parts = rawVal.split(";");
            if (parts.length >= 1) {
                String h = parts[0].trim();
                if (!h.isEmpty()) {
                    if (h.endsWith(".sqlite") || h.endsWith(".db") || h.endsWith(".sqlite3") || h.contains("/") || h.contains("\\")) {
                        return "Local / SQLite";
                    }
                    return h;
                }
            }
        }
        if (profileName != null && profileName.contains("@")) {
            String afterAt = profileName.substring(profileName.indexOf('@') + 1);
            int colon = afterAt.indexOf(':');
            if (colon > 0) return afterAt.substring(0, colon);
            int slash = afterAt.indexOf('/');
            if (slash > 0) return afterAt.substring(0, slash);
        }
        return "Local / Other";
    }

    /**
     * Sorts IPv4 addresses numerically by octet (e.g. 192.168.0.9 before 192.168.0.108),
     * and non-IP hostnames alphabetically.
     */
    static int compareHostsNaturally(String a, String b) {
        long[] octA = parseIpv4Octets(a);
        long[] octB = parseIpv4Octets(b);
        if (octA != null && octB != null) {
            for (int i = 0; i < 4; i++) {
                int cmp = Long.compare(octA[i], octB[i]);
                if (cmp != 0) return cmp;
            }
            return 0;
        }
        if (octA != null) return 1; // Named hosts first, then IPv4 addresses
        if (octB != null) return -1;
        return a.compareToIgnoreCase(b);
    }

    private static long[] parseIpv4Octets(String host) {
        if (host == null) return null;
        String[] parts = host.trim().split("\\.");
        if (parts.length != 4) return null;
        long[] octets = new long[4];
        try {
            for (int i = 0; i < 4; i++) {
                int v = Integer.parseInt(parts[i]);
                if (v < 0 || v > 255) return null;
                octets[i] = v;
            }
            return octets;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String getSelectedTreeProfile() {
        if (profileTree == null) return null;
        TreePath path = profileTree.getSelectionPath();
        if (path != null) {
            Object uo = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
            if (uo instanceof String s) return s;
        }
        return null;
    }

    private IpGroupNode getSelectedIpGroup() {
        if (profileTree == null) return null;
        TreePath path = profileTree.getSelectionPath();
        if (path != null) {
            Object uo = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
            if (uo instanceof IpGroupNode g) return g;
        }
        return null;
    }

    private void selectProfileInTree(String profileName, boolean expandGroupIfCollapsed) {
        if (profileTree == null || profileName == null) return;
        for (int i = 0; i < profileTreeRoot.getChildCount(); i++) {
            DefaultMutableTreeNode groupNode = (DefaultMutableTreeNode) profileTreeRoot.getChildAt(i);
            IpGroupNode g = (IpGroupNode) groupNode.getUserObject();
            if (!expandGroupIfCollapsed && !expandedHosts.contains(g.host)) {
                continue;
            }
            for (int j = 0; j < groupNode.getChildCount(); j++) {
                DefaultMutableTreeNode child = (DefaultMutableTreeNode) groupNode.getChildAt(j);
                if (profileName.equals(child.getUserObject())) {
                    syncingTreeSelection = true;
                    isAutoExpandingSearch = true;
                    try {
                        TreePath p = new TreePath(child.getPath());
                        profileTree.setSelectionPath(p);
                        profileTree.scrollPathToVisible(p);
                    } finally {
                        isAutoExpandingSearch = false;
                        syncingTreeSelection = false;
                    }
                    return;
                }
            }
        }
    }

    private void updateCountLabel() {
        if (countLabel == null) return;
        String query = searchField != null ? searchField.getText().trim() : "";
        String baseText = query.isEmpty() ? (allProfileNames.size() + " profiles")
                : (profileListModel.size() + " of " + allProfileNames.size());

        int online = 0;
        int offline = 0;
        int checking = 0;
        for (int i = 0; i < profileListModel.size(); i++) {
            String name = profileListModel.get(i);
            StatusInfo info = statusMap.get(name);
            if (info != null) {
                if (info.status == ConnectionStatus.ONLINE) online++;
                else if (info.status == ConnectionStatus.OFFLINE) offline++;
                else if (info.status == ConnectionStatus.CHECKING) checking++;
            }
        }

        StringBuilder sb = new StringBuilder(baseText);
        if (online > 0 || offline > 0 || checking > 0) {
            sb.append("  •  ");
            if (online > 0) sb.append("🟢 ").append(online).append(" ");
            if (offline > 0) sb.append("🔴 ").append(offline).append(" ");
            if (checking > 0) sb.append("🟡 ").append(checking);
        }
        countLabel.setText(sb.toString().trim());
    }

    private void updateStatusBadge(String profileName) {
        if (statusBadgeLabel == null) return;
        if (profileName == null || profileName.isEmpty()) {
            statusBadgeLabel.setText("● Status: No profile selected");
            statusBadgeLabel.setForeground(Color.GRAY);
            statusBadgeLabel.setToolTipText(null);
            return;
        }
        StatusInfo info = statusMap.get(profileName);
        if (info == null || info.status == ConnectionStatus.UNKNOWN) {
            statusBadgeLabel.setText("● Status: Unverified");
            statusBadgeLabel.setForeground(Color.GRAY);
            statusBadgeLabel.setToolTipText("Click '⚡ Ping All' or 'Test Connection' to verify.");
        } else if (info.status == ConnectionStatus.CHECKING) {
            statusBadgeLabel.setText("● Status: Checking connection...");
            statusBadgeLabel.setForeground(new Color(230, 160, 0));
            statusBadgeLabel.setToolTipText("Testing connection...");
        } else if (info.status == ConnectionStatus.ONLINE) {
            statusBadgeLabel.setText("● Status: Online (" + info.latencyMs + " ms)");
            statusBadgeLabel.setForeground(new Color(40, 167, 69));
            statusBadgeLabel.setToolTipText("Connected successfully (" + info.latencyMs + " ms)");
        } else if (info.status == ConnectionStatus.OFFLINE) {
            String msg = info.message != null && !info.message.isEmpty() ? info.message : "Unreachable";
            if (msg.length() > 40) {
                msg = msg.substring(0, 37) + "...";
            }
            statusBadgeLabel.setText("● Status: Offline (" + msg + ")");
            statusBadgeLabel.setForeground(new Color(220, 53, 69));
            statusBadgeLabel.setToolTipText("<html><b>Offline:</b> " + escapeHtml(info.message) + "</html>");
        }
    }
    
    private void loadSelectedProfile() {
        String selected = profileList.getSelectedValue();
        if (selected != null) {
            Properties props = dbManager.getSavedConnections();
            String val = props.getProperty(selected);
            if (val != null) {
                String[] parts = val.split(";");
                if (parts.length >= 5) {
                    if (parts.length >= 6 && !parts[5].trim().isEmpty()) {
                        String rawType = parts[5].trim();
                        if ("MYSQL".equalsIgnoreCase(rawType)) dbTypeCombo.setSelectedItem("MySQL");
                        else if ("SQLITE".equalsIgnoreCase(rawType)) dbTypeCombo.setSelectedItem("SQLite");
                        else dbTypeCombo.setSelectedItem("PostgreSQL");
                    } else if ("3306".equals(parts[1].trim())) {
                        dbTypeCombo.setSelectedItem("MySQL");
                    } else {
                        dbTypeCombo.setSelectedItem("PostgreSQL");
                    }
                    if (parts.length >= 7 && !parts[6].trim().isEmpty()) {
                        try {
                            sslModeCombo.setSelectedItem(com.dbtool.core.model.SslMode.valueOf(parts[6].trim().toUpperCase()));
                        } catch (Exception ignored) {
                            sslModeCombo.setSelectedItem(com.dbtool.core.model.SslMode.PREFER);
                        }
                    } else {
                        sslModeCombo.setSelectedItem(com.dbtool.core.model.SslMode.PREFER);
                    }
                    hostField.setText(parts[0]);
                    portField.setText(parts[1]);
                    userField.setText(parts[2]);
                    try {
                        String decodedPass = com.dbtool.util.CryptoUtil.decryptPassword(parts[3]);
                        passField.setText(decodedPass);
                    } catch (Exception ex) {
                        passField.setText("");
                    }
                    setEnteredDbName(parts[4]);
                }
            }
            updateStatusBadge(selected);
        } else {
            updateStatusBadge(null);
        }
    }

    private static com.dbtool.core.model.ConnectionConfig buildConfigFromInputs(
            String typeStr, String host, String portStr, String db, String user, String pass,
            com.dbtool.core.model.SslMode sslMode, int timeoutSec) {
        com.dbtool.core.model.ConnectionConfig cfg = new com.dbtool.core.model.ConnectionConfig();
        String lower = typeStr != null ? typeStr.trim().toLowerCase() : "";
        if (lower.contains("mysql")) {
            cfg.setType(com.dbtool.core.model.DatabaseType.MYSQL);
            cfg.setPort(parsePortOrDefault(portStr, 3306));
        } else if (lower.contains("sqlite")) {
            cfg.setType(com.dbtool.core.model.DatabaseType.SQLITE);
            cfg.setFilePath(db);
        } else {
            cfg.setType(com.dbtool.core.model.DatabaseType.POSTGRESQL);
            cfg.setPort(parsePortOrDefault(portStr, 5432));
        }
        cfg.setHost(host);
        cfg.setDatabaseName(db);
        cfg.setUsername(user);
        cfg.setPassword(pass);
        cfg.setTimeoutSeconds(timeoutSec);
        cfg.setSslMode(sslMode != null ? sslMode : com.dbtool.core.model.SslMode.PREFER);
        return cfg;
    }

    private static int parsePortOrDefault(String portStr, int def) {
        try {
            int p = Integer.parseInt(portStr != null ? portStr.trim() : "");
            return p > 0 ? p : def;
        } catch (Exception e) {
            return def;
        }
    }

    public synchronized void pingAllProfiles() {
        pingProfiles(allProfileNames);
    }

    public synchronized void pingProfiles(List<String> profileNames) {
        List<String> toCheck = new ArrayList<>(profileNames);
        if (toCheck.isEmpty()) return;

        for (String name : toCheck) {
            statusMap.put(name, new StatusInfo(ConnectionStatus.CHECKING, "Testing...", 0));
        }
        profileList.repaint();
        if (profileTree != null) profileTree.repaint();
        updateCountLabel();
        updateStatusBadge(profileList.getSelectedValue());

        ExecutorService exec = getOrCreateExecutor();
        java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(toCheck.size());
        for (String name : toCheck) {
            exec.submit(() -> {
                if (Thread.currentThread().isInterrupted()) return;
                StatusInfo info = testProfileConnectivity(name);
                if (Thread.interrupted()) return;
                statusMap.put(name, info);
                boolean finishedAll = remaining.decrementAndGet() == 0;
                try {
                    SwingUtilities.invokeLater(() -> {
                        if (info.status == ConnectionStatus.ONLINE || finishedAll) {
                            filterProfiles();
                        } else {
                            profileList.repaint();
                            if (profileTree != null) profileTree.repaint();
                            updateCountLabel();
                        }
                        String curr = profileList.getSelectedValue();
                        if (name.equals(curr)) {
                            updateStatusBadge(curr);
                        }
                    });
                } catch (Throwable ignored) {}
            });
        }
    }

    public void checkSingleProfile(String profileName) {
        if (profileName == null || profileName.isEmpty()) return;
        statusMap.put(profileName, new StatusInfo(ConnectionStatus.CHECKING, "Testing...", 0));
        profileList.repaint();
        if (profileTree != null) profileTree.repaint();
        updateCountLabel();
        updateStatusBadge(profileName);

        getOrCreateExecutor().submit(() -> {
            if (Thread.currentThread().isInterrupted()) return;
            StatusInfo info = testProfileConnectivity(profileName);
            if (Thread.interrupted()) return;
            statusMap.put(profileName, info);
            try {
                SwingUtilities.invokeLater(() -> {
                    filterProfiles();
                    String curr = profileList.getSelectedValue();
                    if (profileName.equals(curr)) {
                        updateStatusBadge(curr);
                    }
                });
            } catch (Throwable ignored) {}
        });
    }

    public StatusInfo testProfileConnectivity(String profileName) {
        Properties props = dbManager.getSavedConnections();
        String val = props.getProperty(profileName);
        if (val == null) {
            return new StatusInfo(ConnectionStatus.UNKNOWN, "Profile not found", 0);
        }
        String[] parts = val.split(";");
        if (parts.length < 5) {
            return new StatusInfo(ConnectionStatus.UNKNOWN, "Invalid profile configuration", 0);
        }
        String host = parts[0].trim();
        String port = parts[1].trim();
        String user = parts[2].trim();
        String pass = "";
        try {
            pass = com.dbtool.util.CryptoUtil.decryptPassword(parts[3]);
        } catch (Exception ignored) {}
        String db = parts[4].trim();
        String profileType = parts.length >= 6 ? parts[5].trim() : com.dbtool.core.config.ProfileStoreV2.inferDatabaseType(host, port, db);
        com.dbtool.core.model.SslMode sslMode = com.dbtool.core.model.SslMode.PREFER;
        if (parts.length >= 7 && !parts[6].trim().isEmpty()) {
            try {
                sslMode = com.dbtool.core.model.SslMode.valueOf(parts[6].trim().toUpperCase());
            } catch (Exception ignored) {}
        }

        // Check if MS Access / SQLite / file path
        if (host.isEmpty() || "SQLITE".equalsIgnoreCase(profileType) || "MS_ACCESS".equalsIgnoreCase(profileType)
                || db.toLowerCase().endsWith(".accdb") || db.toLowerCase().endsWith(".mdb")
                || db.toLowerCase().endsWith(".sqlite") || db.toLowerCase().endsWith(".db")) {
            File f = new File(db);
            if (f.exists()) {
                return new StatusInfo(ConnectionStatus.ONLINE, "Database file exists", 0);
            } else {
                return new StatusInfo(ConnectionStatus.OFFLINE, "Database file not found", 0);
            }
        }

        int defaultPort = "MYSQL".equalsIgnoreCase(profileType) ? 3306 : 5432;
        int portNum = parsePortOrDefault(port, defaultPort);

        long startTime = System.currentTimeMillis();

        // 1. Fast socket check (1500 ms)
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, portNum), 1500);
        } catch (SocketTimeoutException e) {
            return new StatusInfo(ConnectionStatus.OFFLINE, "Timed out connecting to " + host + ":" + portNum, System.currentTimeMillis() - startTime);
        } catch (ConnectException e) {
            return new StatusInfo(ConnectionStatus.OFFLINE, "Connection refused at " + host + ":" + portNum, System.currentTimeMillis() - startTime);
        } catch (UnknownHostException e) {
            return new StatusInfo(ConnectionStatus.OFFLINE, "Unknown host: " + host, System.currentTimeMillis() - startTime);
        } catch (Exception e) {
            return new StatusInfo(ConnectionStatus.OFFLINE, e.getMessage() != null ? e.getMessage() : "Network unreachable", System.currentTimeMillis() - startTime);
        }

        // 2. Fast JDBC login check via JdbcUrlBuilder + ConnectionUtil (connectTimeout=3s)
        com.dbtool.core.model.ConnectionConfig cfg = buildConfigFromInputs(profileType, host, String.valueOf(portNum), db, user, pass, sslMode, 3);
        String url = com.dbtool.core.connection.JdbcUrlBuilder.buildUrl(cfg);
        if (cfg.getType() == com.dbtool.core.model.DatabaseType.POSTGRESQL) {
            url += "&connectTimeout=3&socketTimeout=3";
        }
        try (Connection conn = com.dbtool.core.connection.ConnectionUtil.getConnection(url, user, pass)) {
            long elapsed = System.currentTimeMillis() - startTime;
            return new StatusInfo(ConnectionStatus.ONLINE, "Connected successfully", elapsed);
        } catch (SQLException e) {
            long elapsed = System.currentTimeMillis() - startTime;
            String err = e.getMessage();
            if (err != null && err.contains("\n")) {
                err = err.split("\n")[0];
            }
            return new StatusInfo(ConnectionStatus.OFFLINE, err != null ? err : "Authentication / DB error", elapsed);
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - startTime;
            return new StatusInfo(ConnectionStatus.OFFLINE, e.getMessage() != null ? e.getMessage() : "Failed to connect", elapsed);
        }
    }

    private synchronized ExecutorService getOrCreateExecutor() {
        if (pingExecutor == null || pingExecutor.isShutdown()) {
            pingExecutor = Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "profile-ping-worker");
                t.setDaemon(true);
                return t;
            });
        }
        return pingExecutor;
    }

    public synchronized void shutdownExecutor() {
        if (pingExecutor != null && !pingExecutor.isShutdown()) {
            pingExecutor.shutdownNow();
        }
    }

    @Override
    public void dispose() {
        shutdownExecutor();
        super.dispose();
    }

    public void discoverDatabases(boolean connectAfterSelection) {
        String type = (String) dbTypeCombo.getSelectedItem();
        if ("SQLite".equalsIgnoreCase(type)) {
            JOptionPane.showMessageDialog(this,
                    "Auto-discovery is only applicable for network databases (PostgreSQL, MySQL).",
                    "Notice", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        String h = hostField.getText().trim();
        String p = portField.getText().trim();
        String u = userField.getText().trim();
        String pw = new String(passField.getPassword());
        com.dbtool.core.model.SslMode ssl = (com.dbtool.core.model.SslMode) sslModeCombo.getSelectedItem();

        if (h.isEmpty()) {
            h = "localhost";
            hostField.setText(h);
        }
        if (p.isEmpty()) {
            p = "MySQL".equalsIgnoreCase(type) ? "3306" : "5432";
            portField.setText(p);
        }
        if (u.isEmpty()) {
            u = "MySQL".equalsIgnoreCase(type) ? "root" : "postgres";
            userField.setText(u);
        }

        final String finalHost = h;
        final String finalPort = p;
        final String finalUser = u;

        if (discoverDbsBtn != null) {
            discoverDbsBtn.setEnabled(false);
            discoverDbsBtn.setText("Fetching...");
        }
        if (connectAfterSelection && connectBtn != null) {
            connectBtn.setEnabled(false);
            connectBtn.setText("Discovering...");
        }

        new Thread(() -> {
            try {
                List<String> dbs = dbManager.discoverRemoteDatabases(type, finalHost, finalPort, finalUser, pw, ssl);
                SwingUtilities.invokeLater(() -> {
                    if (discoverDbsBtn != null) {
                        discoverDbsBtn.setEnabled(true);
                        discoverDbsBtn.setText("↻ Fetch DBs");
                    }
                    if (connectAfterSelection && connectBtn != null) {
                        connectBtn.setEnabled(true);
                        connectBtn.setText("Connect");
                    }
                    if (dbs == null || dbs.isEmpty()) {
                        JOptionPane.showMessageDialog(ConnectionManagerDialog.this,
                                "No accessible databases found on " + finalHost + ":" + finalPort + " for user '" + finalUser + "'.",
                                "No Databases Found", JOptionPane.WARNING_MESSAGE);
                        return;
                    }

                    // Populate combo box with discovered databases
                    String current = getEnteredDbName();
                    dbNameCombo.removeAllItems();
                    for (String db : dbs) {
                        dbNameCombo.addItem(db);
                    }

                    // Show visual picker dialog so the user can easily see and choose
                    String chosen = DatabasePickerDialog.showPicker(ConnectionManagerDialog.this, finalHost, parsePortOrDefault(finalPort, 5432), finalUser, dbs, current);
                    if (chosen != null && !chosen.trim().isEmpty()) {
                        setEnteredDbName(chosen);
                        if (connectAfterSelection) {
                            selectedType = (String) dbTypeCombo.getSelectedItem();
                            selectedSslMode = (com.dbtool.core.model.SslMode) sslModeCombo.getSelectedItem();
                            selectedHost = hostField.getText().trim();
                            selectedPort = portField.getText().trim();
                            selectedDbName = chosen;
                            selectedUser = userField.getText().trim();
                            selectedPass = new String(passField.getPassword());
                            isApproved = true;
                            setVisible(false);
                        }
                    }
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    if (discoverDbsBtn != null) {
                        discoverDbsBtn.setEnabled(true);
                        discoverDbsBtn.setText("↻ Fetch DBs");
                    }
                    if (connectAfterSelection && connectBtn != null) {
                        connectBtn.setEnabled(true);
                        connectBtn.setText("Connect");
                    }
                    String msg = ex.getMessage() != null ? ex.getMessage() : "Unknown error";
                    JOptionPane.showMessageDialog(ConnectionManagerDialog.this,
                            "Failed to discover databases from " + finalHost + ":" + finalPort + ":\n" + msg,
                            "Database Discovery Failed", JOptionPane.ERROR_MESSAGE);
                });
            }
        }).start();
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static class IpGroupNode {
        final String host;
        final List<String> profileNames;

        IpGroupNode(String host, List<String> profileNames) {
            this.host = host;
            this.profileNames = profileNames;
        }

        @Override
        public String toString() {
            return host + " (" + profileNames.size() + ")";
        }
    }

    private static int getStatusSortRank(ConnectionStatus status) {
        if (status == null) return 2;
        switch (status) {
            case ONLINE: return 0;   // Green first
            case CHECKING: return 1; // Amber testing next
            case UNKNOWN: return 2;  // Unverified gray next
            case OFFLINE: return 3;  // Red last
            default: return 2;
        }
    }

    private ConnectionStatus computeGroupStatus(List<String> names) {
        boolean anyChecking = false;
        boolean anyOffline = false;
        boolean allOffline = !names.isEmpty();
        for (String n : names) {
            StatusInfo info = statusMap.get(n);
            ConnectionStatus st = info != null ? info.status : ConnectionStatus.UNKNOWN;
            if (st == ConnectionStatus.ONLINE) {
                return ConnectionStatus.ONLINE;
            }
            if (st == ConnectionStatus.CHECKING) {
                anyChecking = true;
            }
            if (st == ConnectionStatus.OFFLINE) {
                anyOffline = true;
            } else {
                allOffline = false;
            }
        }
        if (anyChecking) return ConnectionStatus.CHECKING;
        if (allOffline && anyOffline) return ConnectionStatus.OFFLINE;
        return ConnectionStatus.UNKNOWN;
    }

    private String formatChildProfileLabel(String profileName, String groupHost) {
        if (profileName == null) return "";
        int atIdx = profileName.indexOf('@');
        if (atIdx > 0) {
            String user = profileName.substring(0, atIdx);
            String rest = profileName.substring(atIdx + 1);
            int slashIdx = rest.indexOf('/');
            if (slashIdx >= 0 && slashIdx < rest.length() - 1) {
                String db = rest.substring(slashIdx + 1);
                String hostPort = rest.substring(0, slashIdx);
                if (hostPort.startsWith(groupHost)) {
                    String portPart = hostPort.substring(groupHost.length());
                    return db + "  (" + user + portPart + ")";
                }
            }
        }
        return profileName;
    }

    private class ProfileTreeCellRenderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel,
                                                      boolean expanded, boolean leaf, int row, boolean hasFocus) {
            JLabel label = (JLabel) super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
            if (value instanceof DefaultMutableTreeNode node) {
                Object uo = node.getUserObject();
                if (uo instanceof IpGroupNode group) {
                    label.setIcon(getStatusIcon(computeGroupStatus(group.profileNames)));
                    label.setIconTextGap(6);
                    label.setFont(label.getFont().deriveFont(Font.BOLD));
                    label.setText(group.host + "  (" + group.profileNames.size() + ")");
                } else if (uo instanceof String profileName) {
                    StatusInfo info = statusMap.get(profileName);
                    ConnectionStatus st = info != null ? info.status : ConnectionStatus.UNKNOWN;
                    label.setIcon(getStatusIcon(st));
                    label.setIconTextGap(6);
                    label.setFont(label.getFont().deriveFont(Font.PLAIN));
                    String groupHost = "";
                    if (node.getParent() instanceof DefaultMutableTreeNode p && p.getUserObject() instanceof IpGroupNode g) {
                        groupHost = g.host;
                    }
                    label.setText(formatChildProfileLabel(profileName, groupHost));
                }
            }
            return label;
        }
    }

    private class ProfileCellRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
            JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof String) {
                String profileName = (String) value;
                StatusInfo info = statusMap.get(profileName);
                ConnectionStatus st = info != null ? info.status : ConnectionStatus.UNKNOWN;
                label.setIcon(getStatusIcon(st));
                label.setIconTextGap(6);
                label.setText(profileName);
            }
            return label;
        }
    }
    
    public boolean isApproved() { return isApproved; }
    public String getHost() { return selectedHost; }
    public String getPort() { return selectedPort; }
    public String getUser() { return selectedUser; }
    public String getPass() { return selectedPass; }
    public String getDbName() { return selectedDbName; }
    public JComboBox<String> getDbNameCombo() { return dbNameCombo; }
    public JButton getDiscoverDbsBtn() { return discoverDbsBtn; }
    public JTextField getSearchField() { return searchField; }
    public JList<String> getProfileList() { return profileList; }
    public DefaultListModel<String> getProfileListModel() { return profileListModel; }
    public JTree getProfileTree() { return profileTree; }
    public ConnectionStatus getProfileStatus(String profileName) {
        StatusInfo info = statusMap.get(profileName);
        return info != null ? info.status : ConnectionStatus.UNKNOWN;
    }
    public StatusInfo getProfileStatusInfo(String profileName) {
        return statusMap.get(profileName);
    }
    public Map<String, StatusInfo> getStatusMap() {
        return statusMap;
    }
    public void setSearchQuery(String query) {
        if (searchField != null) {
            searchField.setText(query);
        }
        filterProfiles();
    }
}

