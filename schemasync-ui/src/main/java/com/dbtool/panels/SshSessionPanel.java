package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import com.dbtool.panels.terminal.DynamicSettingsProvider;
import com.dbtool.panels.terminal.JSchTtyConnector;
import com.dbtool.util.ThemeManager;
import com.jcraft.jsch.*;
import com.jediterm.terminal.ui.JediTermWidget;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import java.util.Timer;
import java.util.TimerTask;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import javax.swing.table.DefaultTableModel;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.Vector;

public class SshSessionPanel extends JPanel {

    private final DatabaseManager dbManager;
    private final SshTerminalPanel parentManager;
    private String sessionTitle;

    private boolean isDetached = false;
    private JFrame detachedFrame = null;

    private com.dbtool.ui.components.SearchableComboBox<String> profileDropdown = new com.dbtool.ui.components.SearchableComboBox<>();
    private JTextField hostField = new JTextField(10);
    private JTextField portField = new JTextField("22", 3);
    private JTextField userField = new JTextField(7);
    private JPasswordField passField = new JPasswordField(7);
    private JCheckBox saveProfileCheck = new JCheckBox("Save", true);
    private JCheckBox showPassCheck = new JCheckBox("👁");
    private JButton connectBtn = new JButton("Connect");
    private JButton disconnectBtn = new JButton("Disconnect");
    private JButton detachBtn = new JButton("🗗 Detach");

    private JTextField pathField = new JTextField("/");
    private JTree fileTree;
    private DefaultTreeModel treeModel;
    private DefaultMutableTreeNode rootNode;

    private DynamicSettingsProvider settingsProvider;
    private JediTermWidget terminalArea;

    private JSch jsch;
    private Session session;
    private ChannelShell shellChannel;
    private ChannelSftp sftpChannel;
    private final Object sftpLock = new Object();
    private final JPanel transferProgressPanel = new JPanel(new BorderLayout(4, 2));
    private final JLabel transferStatusLabel = new JLabel("Uploading...");
    private final JProgressBar transferProgressBar = new JProgressBar(0, 100);
    private final java.util.concurrent.atomic.AtomicBoolean transferCancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
    private JTextArea notesArea = new JTextArea();

    private Timer metricsTimer;
    private JLabel cpuLabel = new JLabel("CPU: --%");
    private JLabel memLabel = new JLabel("Memory: -- / --");
    private JLabel diskLabel = new JLabel("Disk: --");
    private JLabel loadLabel = new JLabel("Load Avg: --");
    private JLabel uptimeLabel = new JLabel("Uptime: --");
    private JLabel usersLabel = new JLabel("Active Users: --");
    private JLabel pgLabel = new JLabel("Postgres: --");
    private JLabel httpLabel = new JLabel("HTTPD/Apache: --");
    private JLabel phpLabel = new JLabel("PHP-FPM: --");
    private JTable dockerTable;
    private DefaultTableModel dockerModel;
    private JTabbedPane rightTabbedPane = new JTabbedPane();


    public SshSessionPanel(DatabaseManager dbManager, SshTerminalPanel parentManager, String initialTitle) {
        this.dbManager = dbManager;
        this.parentManager = parentManager;
        this.sessionTitle = initialTitle;
        setLayout(new BorderLayout());

        // --- Setup profiles ---
        Properties savedProfiles = dbManager.getSavedSshProfiles();
        java.util.List<String> profileList = new java.util.ArrayList<>();
        profileList.add("-- Select --");
        profileList.addAll(savedProfiles.stringPropertyNames());
        profileDropdown.setAllItems(profileList);
        profileDropdown.setSelectedItem("-- Select --");

        profileDropdown.addActionListener(e -> {
            String selected = (String) profileDropdown.getSelectedItem();
            if (selected != null && !selected.equals("-- Select --")) {
                String val = savedProfiles.getProperty(selected);
                if (val != null) {
                    String[] parts = val.split(";");
                    if (parts.length >= 4) {
                        hostField.setText(parts[0]);
                        portField.setText(parts[1]);
                        userField.setText(parts[2]);
                        try {
                            String decodedPass = com.dbtool.util.CryptoUtil.decryptPassword(parts[3]);
                            passField.setText(decodedPass);
                        } catch (Exception ex) {
                            passField.setText("");
                        }
                    }
                }
            }
        });

        showPassCheck.setToolTipText("Show Password");
        showPassCheck.addActionListener(e -> {
            if (showPassCheck.isSelected()) {
                passField.setEchoChar((char) 0);
            } else {
                passField.setEchoChar('•');
            }
        });

        // --- Top connection bar ---
        JPanel topPanel = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 4, 2));

        JButton toggleTreeBtn = new JButton("☰");
        toggleTreeBtn.setToolTipText("Toggle File Browser");
        topPanel.add(toggleTreeBtn);

        topPanel.add(new JLabel("Profile:"));
        profileDropdown.setPreferredSize(new Dimension(110, 24));
        topPanel.add(profileDropdown);
        topPanel.add(new JLabel("Host:"));
        topPanel.add(hostField);
        topPanel.add(new JLabel("Port:"));
        topPanel.add(portField);
        topPanel.add(new JLabel("User:"));
        topPanel.add(userField);
        topPanel.add(new JLabel("Pass:"));
        topPanel.add(passField);
        topPanel.add(showPassCheck);
        topPanel.add(saveProfileCheck);
        topPanel.add(connectBtn);
        topPanel.add(disconnectBtn);
        disconnectBtn.setEnabled(false);

        JButton themeBtn = new JButton(ThemeManager.isDarkMode() ? "Light Theme" : "Dark Theme");
        themeBtn.addActionListener(e -> {
            boolean currentDark = settingsProvider.isDark();
            settingsProvider.setDark(!currentDark);
            themeBtn.setText(!currentDark ? "Light Theme" : "Dark Theme");
            if (terminalArea != null) {
                if (terminalArea.getTerminalTextBuffer() != null) {
                    updateJediTermStyleState();
                }
                terminalArea.updateUI();
                if (terminalArea.getTerminalPanel() != null) terminalArea.getTerminalPanel().repaint();
            }
        });
        topPanel.add(themeBtn);

        detachBtn.setToolTipText("Pop out terminal to standalone window");
        detachBtn.addActionListener(e -> {
            if (isDetached) {
                parentManager.redockSession(this);
            } else {
                parentManager.detachSession(this);
            }
        });
        topPanel.add(detachBtn);

        JButton toggleNotesBtn = new JButton("📝");
        toggleNotesBtn.setToolTipText("Toggle Notes & Snippets");
        topPanel.add(toggleNotesBtn);

        // --- Center Split Pane: File Tree & Terminal ---
        rootNode = new DefaultMutableTreeNode("Not Connected");
        treeModel = new DefaultTreeModel(rootNode);
        fileTree = new JTree(treeModel);

        fileTree.addTreeSelectionListener(e -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) fileTree.getLastSelectedPathComponent();
            if (node == null) return;
            if (node.getUserObject() instanceof SftpFileNode) {
                SftpFileNode fileNode = (SftpFileNode) node.getUserObject();
                pathField.setText(fileNode.fullPath);
                if (fileNode.isDir && node.getChildCount() == 1 && node.getChildAt(0).toString().equals("...")) {
                    loadDirectory(node, fileNode.fullPath);
                }
            }
        });

        fileTree.addMouseListener(new java.awt.event.MouseAdapter() {
            private void showPopup(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && e.getButton() == java.awt.event.MouseEvent.BUTTON1) {
                    int row = fileTree.getClosestRowForLocation(e.getX(), e.getY());
                    if (row != -1) {
                        fileTree.setSelectionRow(row);
                        DefaultMutableTreeNode node = (DefaultMutableTreeNode) fileTree.getLastSelectedPathComponent();
                        if (node != null && node.getUserObject() instanceof SftpFileNode) {
                            SftpFileNode fileNode = (SftpFileNode) node.getUserObject();
                            if (!fileNode.isDir) {
                                openSftpTextEditor(fileNode);
                            }
                        }
                    }
                    return;
                }
                if (!e.isPopupTrigger()) return;
                int row = fileTree.getClosestRowForLocation(e.getX(), e.getY());
                if (row == -1) return;
                fileTree.setSelectionRow(row);
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) fileTree.getLastSelectedPathComponent();
                if (node == null || !(node.getUserObject() instanceof SftpFileNode)) return;
                SftpFileNode fileNode = (SftpFileNode) node.getUserObject();

                JPopupMenu popup = new JPopupMenu();
                if (!fileNode.isDir) {
                    JMenuItem downloadItem = new JMenuItem("Download to PC");
                    downloadItem.addActionListener(evt -> downloadFile(fileNode));
                    popup.add(downloadItem);
                }
                JMenuItem deleteItem = new JMenuItem("Delete from Server");
                deleteItem.addActionListener(evt -> deleteFile(fileNode, node));
                popup.add(deleteItem);

                JMenuItem refreshItem = new JMenuItem("Refresh Directory");
                refreshItem.addActionListener(evt -> {
                    if (fileNode.isDir) loadDirectory(node, fileNode.fullPath);
                    else {
                        DefaultMutableTreeNode parent = (DefaultMutableTreeNode) node.getParent();
                        if (parent != null && parent.getUserObject() instanceof SftpFileNode) {
                            loadDirectory(parent, ((SftpFileNode) parent.getUserObject()).fullPath);
                        }
                    }
                });
                popup.add(refreshItem);
                popup.show(e.getComponent(), e.getX(), e.getY());
            }

            @Override public void mousePressed(java.awt.event.MouseEvent e) { showPopup(e); }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) { showPopup(e); }
        });

        fileTree.setDragEnabled(true);
        fileTree.setTransferHandler(new TransferHandler() {
            @Override
            public int getSourceActions(JComponent c) {
                return COPY;
            }

            @Override
            protected java.awt.datatransfer.Transferable createTransferable(JComponent c) {
                JTree tree = (JTree) c;
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
                if (node == null || !(node.getUserObject() instanceof SftpFileNode)) return null;
                SftpFileNode fileNode = (SftpFileNode) node.getUserObject();
                if (fileNode.isDir) return null;

                return new java.awt.datatransfer.Transferable() {
                    @Override
                    public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
                        return new java.awt.datatransfer.DataFlavor[]{java.awt.datatransfer.DataFlavor.javaFileListFlavor};
                    }

                    @Override
                    public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor flavor) {
                        return flavor.equals(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                    }

                    @Override
                    public Object getTransferData(java.awt.datatransfer.DataFlavor flavor) throws java.awt.datatransfer.UnsupportedFlavorException, java.io.IOException {
                        if (!isDataFlavorSupported(flavor)) throw new java.awt.datatransfer.UnsupportedFlavorException(flavor);
                        try {
                            java.nio.file.Path tmpBase = java.nio.file.Paths.get(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
                            String safeName = java.nio.file.Paths.get(fileNode.name).getFileName().toString();
                            java.nio.file.Path target = tmpBase.resolve(safeName).normalize();
                            if (!target.startsWith(tmpBase)) {
                                throw new java.io.IOException("Unsafe remote file name: " + fileNode.name);
                            }
                            File tempFile = target.toFile();
                            synchronized (sftpLock) {
                                ensureSftpChannel().get(fileNode.fullPath, tempFile.getAbsolutePath());
                            }
                            return Collections.singletonList(tempFile);
                        } catch (Exception e) {
                            throw new java.io.IOException(e);
                        }
                    }
                };
            }

            @Override
            public boolean canImport(TransferSupport support) {
                if (!support.isDrop()) return false;
                if (!support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) return false;
                JTree.DropLocation dl = (JTree.DropLocation) support.getDropLocation();
                javax.swing.tree.TreePath path = dl.getPath();
                if (path == null) return false;
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
                if (!(node.getUserObject() instanceof SftpFileNode)) return false;
                return ((SftpFileNode) node.getUserObject()).isDir;
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) return false;
                JTree.DropLocation dl = (JTree.DropLocation) support.getDropLocation();
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) dl.getPath().getLastPathComponent();
                SftpFileNode dirNode = (SftpFileNode) node.getUserObject();
                try {
                    java.awt.datatransfer.Transferable t = support.getTransferable();
                    List<File> files = (List<File>) t.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                    uploadFiles(files, dirNode, node);
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        });

        settingsProvider = new DynamicSettingsProvider();
        terminalArea = new JediTermWidget(settingsProvider);

        terminalArea.getTerminalPanel().addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    JPopupMenu popup = new JPopupMenu();
                    
                    JMenuItem pasteItem = new JMenuItem("Paste");
                    pasteItem.addActionListener(evt -> {
                        try {
                            java.awt.datatransfer.Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
                            String data = (String) cb.getData(java.awt.datatransfer.DataFlavor.stringFlavor);
                            if (data != null && terminalArea.getTtyConnector() != null) {
                                terminalArea.getTtyConnector().write(data);
                            }
                        } catch (Exception ex) {
                            ex.printStackTrace();
                        }
                    });
                    popup.add(pasteItem);
                    
                    JMenuItem closeFindItem = new JMenuItem("Close Find");
                    closeFindItem.addActionListener(evt -> {
                        for (Component c1 : terminalArea.getComponents()) {
                            if (c1 instanceof javax.swing.JLayeredPane) {
                                for (Component c2 : ((java.awt.Container)c1).getComponents()) {
                                    if (c2.getClass().getName().contains("SearchComponent")) {
                                        java.awt.Container parent = c2.getParent();
                                        if (parent != null) {
                                            parent.remove(c2);
                                            parent.revalidate();
                                            parent.repaint();
                                        }
                                    }
                                }
                            }
                        }
                        try { terminalArea.getTerminalPanel().setFindResult(null); } catch (Exception ignored) {}
                        terminalArea.requestFocusInWindow();
                    });
                    popup.add(closeFindItem);
                    
                    popup.show(terminalArea.getTerminalPanel(), e.getX(), e.getY());
                }
            }
        });

        JPanel terminalPanel = new JPanel(new BorderLayout());
        terminalPanel.add(terminalArea, BorderLayout.CENTER);

        JPanel treePanel = new JPanel(new BorderLayout());
        JPanel pathPanel = new JPanel(new BorderLayout());
        addContextMenu(pathField);
        pathField.addActionListener(e -> {
            String path = pathField.getText();
            if (path == null || path.trim().isEmpty()) return;
            rootNode.removeAllChildren();
            rootNode.setUserObject(new SftpFileNode(path, path, true));
            treeModel.reload();
            loadDirectory(rootNode, path);
        });
        pathPanel.add(new JLabel(" Path: "), BorderLayout.WEST);
        pathPanel.add(pathField, BorderLayout.CENTER);

        treePanel.add(pathPanel, BorderLayout.NORTH);
        treePanel.add(new JScrollPane(fileTree), BorderLayout.CENTER);

        transferProgressPanel.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        transferStatusLabel.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
        transferProgressBar.setStringPainted(true);
        JButton cancelTransferBtn = new JButton("✕");
        cancelTransferBtn.setMargin(new Insets(0, 4, 0, 4));
        cancelTransferBtn.setToolTipText("Cancel transfer");
        cancelTransferBtn.addActionListener(e -> {
            transferCancelled.set(true);
            transferStatusLabel.setText("Cancelling transfer...");
        });
        JPanel transferTopRow = new JPanel(new BorderLayout(4, 0));
        transferTopRow.setOpaque(false);
        transferTopRow.add(transferStatusLabel, BorderLayout.CENTER);
        transferTopRow.add(cancelTransferBtn, BorderLayout.EAST);
        transferProgressPanel.add(transferTopRow, BorderLayout.NORTH);
        transferProgressPanel.add(transferProgressBar, BorderLayout.CENTER);
        transferProgressPanel.setVisible(false);
        treePanel.add(transferProgressPanel, BorderLayout.SOUTH);

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treePanel, terminalPanel);
        splitPane.setDividerLocation(220);

        toggleTreeBtn.addActionListener(e -> {
            if (splitPane.getDividerLocation() <= 10) {
                splitPane.setDividerLocation(220);
            } else {
                splitPane.setDividerLocation(0);
            }
        });

        // --- Option B: Notes & Snippets Panel Inside Each Session ---
        Path[] currentNotesPath = new Path[1];
        new Thread(() -> {
            currentNotesPath[0] = new JFileChooser().getFileSystemView().getDefaultDirectory().toPath().resolve("SchemaSyncSaves").resolve("ssh_notes.txt");
            SwingUtilities.invokeLater(() -> {
                try {
                    Files.createDirectories(currentNotesPath[0].getParent());
                    if (Files.exists(currentNotesPath[0])) {
                        notesArea.setText(new String(Files.readAllBytes(currentNotesPath[0]), "UTF-8"));
                    }
                } catch (Exception ignored) {}
            });
        }).start();

        javax.swing.undo.UndoManager undoManager = new javax.swing.undo.UndoManager();
        notesArea.getDocument().addUndoableEditListener(e -> undoManager.addEdit(e.getEdit()));
        notesArea.getInputMap().put(KeyStroke.getKeyStroke("control Z"), "Undo");
        notesArea.getActionMap().put("Undo", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (undoManager.canUndo()) undoManager.undo();
            }
        });
        notesArea.getInputMap().put(KeyStroke.getKeyStroke("control Y"), "Redo");
        notesArea.getActionMap().put("Redo", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (undoManager.canRedo()) undoManager.redo();
            }
        });
        addContextMenu(notesArea);

        JPanel notesToolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 2));
        Insets smallMargin = new Insets(1, 4, 1, 4);
        Font smallFont = new Font("Segoe UI", Font.PLAIN, 11);

        JButton saveNotesBtn = new JButton("Save");
        saveNotesBtn.setMargin(smallMargin);
        saveNotesBtn.setFont(smallFont);
        saveNotesBtn.setToolTipText("Save snippets");
        saveNotesBtn.addActionListener(e -> {
            Object[] options = {"Current File", "New File", "Cancel"};
            int choice = JOptionPane.showOptionDialog(this,
                    "Where would you like to save this snippet?",
                    "Save Snippets",
                    JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    options,
                    options[0]);

            if (choice == 0) {
                if (currentNotesPath[0] == null) { JOptionPane.showMessageDialog(this, "Still loading default path, please wait a second..."); return; }
                try {
                    Files.createDirectories(currentNotesPath[0].getParent());
                    Files.write(currentNotesPath[0], notesArea.getText().getBytes("UTF-8"));
                    JOptionPane.showMessageDialog(this, "Saved to " + currentNotesPath[0].getFileName(), "Success", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "Error saving file: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                }
            } else if (choice == 1) {
                if (currentNotesPath[0] == null) { JOptionPane.showMessageDialog(this, "Still loading default path, please wait a second..."); return; }
                JFileChooser chooser = new JFileChooser();
                chooser.setCurrentDirectory(currentNotesPath[0].getParent().toFile());
                if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                    try {
                        currentNotesPath[0] = chooser.getSelectedFile().toPath();
                        Files.write(currentNotesPath[0], notesArea.getText().getBytes("UTF-8"));
                        JOptionPane.showMessageDialog(this, "Saved to " + currentNotesPath[0].getFileName(), "Success", JOptionPane.INFORMATION_MESSAGE);
                    } catch (Exception ex) {
                        JOptionPane.showMessageDialog(this, "Error saving file: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }
        });

        JButton loadNotesBtn = new JButton("Reload");
        loadNotesBtn.setMargin(smallMargin);
        loadNotesBtn.setFont(smallFont);
        loadNotesBtn.setToolTipText("Reload from current file");
        loadNotesBtn.addActionListener(e -> {
            if (currentNotesPath[0] == null) { JOptionPane.showMessageDialog(this, "Still loading default path, please wait a second..."); return; }
            try { if (Files.exists(currentNotesPath[0])) notesArea.setText(new String(Files.readAllBytes(currentNotesPath[0]), "UTF-8")); } catch (Exception ignored) {}
        });

        JButton importBtn = new JButton("Import");
        importBtn.setMargin(smallMargin);
        importBtn.setFont(smallFont);
        importBtn.setToolTipText("Load a text file into notes");
        importBtn.addActionListener(e -> {
            if (currentNotesPath[0] == null) { JOptionPane.showMessageDialog(this, "Still loading default path, please wait a second..."); return; }
            JFileChooser chooser = new JFileChooser();
            chooser.setCurrentDirectory(currentNotesPath[0].getParent().toFile());
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                try {
                    currentNotesPath[0] = chooser.getSelectedFile().toPath();
                    notesArea.setText(new String(Files.readAllBytes(currentNotesPath[0]), "UTF-8"));
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "Error reading file: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        });

        JButton exportBtn = new JButton("Export");
        exportBtn.setMargin(smallMargin);
        exportBtn.setFont(smallFont);
        exportBtn.setToolTipText("Save notes to a specific file");
        exportBtn.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                try {
                    Files.write(chooser.getSelectedFile().toPath(), notesArea.getText().getBytes("UTF-8"));
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "Error saving file: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        });

        JLabel snippetLbl = new JLabel("Snippets:");
        snippetLbl.setFont(smallFont);
        notesToolbar.add(snippetLbl);
        notesToolbar.add(saveNotesBtn);
        notesToolbar.add(loadNotesBtn);
        notesToolbar.add(importBtn);
        notesToolbar.add(exportBtn);

        JPanel notesPanel = new JPanel(new BorderLayout());
        notesPanel.add(notesToolbar, BorderLayout.NORTH);
        notesPanel.add(new JScrollPane(notesArea), BorderLayout.CENTER);
        
        // --- Metrics Tab ---
        JPanel metricsPanel = new JPanel(new GridLayout(9, 1, 5, 5));
        metricsPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        Font mFont = new Font("Segoe UI", Font.BOLD, 14);
        cpuLabel.setFont(mFont);
        memLabel.setFont(mFont);
        diskLabel.setFont(mFont);
        loadLabel.setFont(mFont);
        uptimeLabel.setFont(mFont);
        usersLabel.setFont(mFont);
        pgLabel.setFont(mFont);
        httpLabel.setFont(mFont);
        phpLabel.setFont(mFont);
        
        metricsPanel.add(cpuLabel);
        metricsPanel.add(memLabel);
        metricsPanel.add(diskLabel);
        metricsPanel.add(loadLabel);
        metricsPanel.add(uptimeLabel);
        metricsPanel.add(usersLabel);
        metricsPanel.add(pgLabel);
        metricsPanel.add(httpLabel);
        metricsPanel.add(phpLabel);
        
        // --- Docker Tab ---
        JPanel dockerPanel = new JPanel(new BorderLayout());
        dockerModel = new DefaultTableModel(new String[]{"ID", "Image", "Status", "Name"}, 0) {
            public boolean isCellEditable(int row, int column) { return false; }
        };
        dockerTable = new JTable(dockerModel);
        dockerTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JToolBar dockerTb = new JToolBar();
        dockerTb.setFloatable(false);
        JButton refreshDockerBtn = new JButton("Refresh");
        refreshDockerBtn.addActionListener(e -> fetchDockerContainers());
        JButton restartDockerBtn = new JButton("Restart Container");
        restartDockerBtn.addActionListener(e -> restartSelectedContainer());
        dockerTb.add(refreshDockerBtn);
        dockerTb.add(restartDockerBtn);
        dockerPanel.add(dockerTb, BorderLayout.NORTH);
        dockerPanel.add(new JScrollPane(dockerTable), BorderLayout.CENTER);
        
        // Add all to right tabbed pane
        rightTabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        rightTabbedPane.putClientProperty("JTabbedPane.scrollButtonsPolicy", "asNeeded");
        rightTabbedPane.addTab("Notes", notesPanel);
        rightTabbedPane.addTab("Metrics", metricsPanel);
        rightTabbedPane.addTab("Docker", dockerPanel);
        
        rightTabbedPane.setPreferredSize(new Dimension(350, 0));
        rightTabbedPane.setVisible(false);

        JSplitPane outerSplitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, splitPane, rightTabbedPane);
        outerSplitPane.setResizeWeight(1.0);
        outerSplitPane.setBorder(null);

        toggleNotesBtn.addActionListener(e -> {
            rightTabbedPane.setVisible(!rightTabbedPane.isVisible());
            if (rightTabbedPane.isVisible()) {
                outerSplitPane.setDividerLocation(outerSplitPane.getWidth() - 350);
            }
        });

        add(topPanel, BorderLayout.NORTH);
        add(outerSplitPane, BorderLayout.CENTER);

        connectBtn.addActionListener(e -> connect());
        disconnectBtn.addActionListener(e -> disconnect());
    }

    public boolean isConnected() {
        return session != null && session.isConnected();
    }

    public String getSessionTitle() {
        return sessionTitle;
    }

    public void setSessionTitle(String sessionTitle) {
        this.sessionTitle = sessionTitle;
    }

    public boolean isDetached() {
        return isDetached;
    }

    public JFrame getDetachedFrame() {
        return detachedFrame;
    }

    public void setDetached(boolean detached, JFrame frame) {
        this.isDetached = detached;
        this.detachedFrame = frame;
        if (detached) {
            detachBtn.setText("🗖 Re-dock");
            detachBtn.setToolTipText("Dock terminal back into SchemaSync");
        } else {
            detachBtn.setText("🗗 Detach");
            detachBtn.setToolTipText("Pop out terminal to standalone window");
        }
    }

    private void updateJediTermStyleState() {
        if (terminalArea != null && terminalArea.getTerminalTextBuffer() != null && settingsProvider != null) {
            try {
                java.lang.reflect.Field f = com.jediterm.terminal.model.TerminalTextBuffer.class.getDeclaredField("styleState");
                f.setAccessible(true);
                com.jediterm.terminal.model.StyleState styleState = (com.jediterm.terminal.model.StyleState) f.get(terminalArea.getTerminalTextBuffer());
                styleState.setDefaultStyle(settingsProvider.getDefaultStyle());
                java.lang.reflect.Field fCurrent = com.jediterm.terminal.model.StyleState.class.getDeclaredField("myCurrentStyle");
                fCurrent.setAccessible(true);
                fCurrent.set(styleState, settingsProvider.getDefaultStyle());
            } catch (Exception ex) {
                ex.printStackTrace();
            }
            if (terminalArea.getTerminalPanel() != null) {
                terminalArea.getTerminalPanel().repaint();
            }
        }
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (settingsProvider != null) {
            settingsProvider.setDark(ThemeManager.isDarkMode());
        }
        if (terminalArea != null) {
            if (settingsProvider != null && terminalArea.getTerminalTextBuffer() != null) {
                updateJediTermStyleState();
            }
            if (terminalArea.getTerminalPanel() != null) {
                terminalArea.getTerminalPanel().repaint();
            }
        }
    }

    private void connect() {
        String host = hostField.getText().trim();
        String user = userField.getText().trim();
        String pass = new String(passField.getPassword());
        int port = 22;
        try { port = Integer.parseInt(portField.getText().trim()); } catch (Exception ignored) {}

        if (host.isEmpty() || user.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Host and User are required.");
            return;
        }

        connectBtn.setEnabled(false);
        int finalPort = port;

        new Thread(() -> {
            try {
                jsch = new JSch();
                session = jsch.getSession(user, host, finalPort);
                session.setPassword(pass);
                session.setConfig("cipher.c2s", "aes128-gcm@openssh.com,aes256-gcm@openssh.com,aes128-ctr,aes256-ctr");
                session.setConfig("cipher.s2c", "aes128-gcm@openssh.com,aes256-gcm@openssh.com,aes128-ctr,aes256-ctr");
                session.setConfig("compression.c2s", "none");
                session.setConfig("compression.s2c", "none");
                session.setServerAliveInterval(15000);
                session.setServerAliveCountMax(4);
                com.dbtool.panels.terminal.SshHostKeyPolicy.configure(jsch, session, this);
                session.connect(10000);

                // Setup Shell
                shellChannel = (ChannelShell) session.openChannel("shell");
                shellChannel.setPtyType("xterm");

                if (saveProfileCheck.isSelected()) {
                    String profileName = user + "@" + host + ":" + finalPort;
                    dbManager.saveSshProfile(profileName, host, String.valueOf(finalPort), user, pass);
                }

                JSchTtyConnector connector = new JSchTtyConnector(shellChannel);
                terminalArea.setTtyConnector(connector);
                terminalArea.start();

                // Setup SFTP
                sftpChannel = (ChannelSftp) session.openChannel("sftp");
                sftpChannel.connect(5000);

                SwingUtilities.invokeLater(() -> {
                    disconnectBtn.setEnabled(true);
                    pathField.setText("/");
                    rootNode.setUserObject(new SftpFileNode("Root (/)", "/", true));
                    treeModel.nodeChanged(rootNode);
                    loadDirectory(rootNode, "/");
                    terminalArea.requestFocus();
                    
                    startMetricsTimer();
                    fetchDockerContainers();

                    // Update title with connection info
                    String newTitle = user + "@" + host;
                    parentManager.updateSessionTitle(this, newTitle);
                });

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    connectBtn.setEnabled(true);
                    JOptionPane.showMessageDialog(this, "SSH Connection failed:\n" + ex.getMessage(), "Connection Error", JOptionPane.ERROR_MESSAGE);
                });
            }
        }).start();
    }

    public void disconnect() {
        if (metricsTimer != null) {
            metricsTimer.cancel();
            metricsTimer = null;
        }
        new Thread(() -> {
            try {
                synchronized (sftpLock) {
                    if (sftpChannel != null && sftpChannel.isConnected()) sftpChannel.disconnect();
                }
                if (shellChannel != null && shellChannel.isConnected()) shellChannel.disconnect();
                if (session != null && session.isConnected()) session.disconnect();
            } catch (Exception ignored) {}

            SwingUtilities.invokeLater(() -> {
                connectBtn.setEnabled(true);
                disconnectBtn.setEnabled(false);

                rootNode.removeAllChildren();
                rootNode.setUserObject("Not Connected");
                treeModel.reload();

                parentManager.updateSessionTitle(this, sessionTitle + " (off)");
            });
        }).start();
    }

    private ChannelSftp ensureSftpChannel() throws Exception {
        if (session == null || !session.isConnected()) {
            throw new java.io.IOException("SSH session is not connected.");
        }
        if (sftpChannel == null || !sftpChannel.isConnected() || sftpChannel.isClosed()) {
            sftpChannel = (ChannelSftp) session.openChannel("sftp");
            sftpChannel.connect(5000);
        }
        return sftpChannel;
    }

    private void loadDirectory(DefaultMutableTreeNode parentNode, String path) {
        if (session == null || !session.isConnected()) return;
        new Thread(() -> {
            try {
                Vector<ChannelSftp.LsEntry> entriesVector;
                synchronized (sftpLock) {
                    entriesVector = ensureSftpChannel().ls(path);
                }
                List<ChannelSftp.LsEntry> entries = new ArrayList<>(entriesVector);
                entries.sort((a, b) -> {
                    if (a.getAttrs().isDir() && !b.getAttrs().isDir()) return -1;
                    if (!a.getAttrs().isDir() && b.getAttrs().isDir()) return 1;
                    return a.getFilename().compareToIgnoreCase(b.getFilename());
                });

                SwingUtilities.invokeLater(() -> {
                    parentNode.removeAllChildren();
                    for (ChannelSftp.LsEntry entry : entries) {
                        if (entry.getFilename().equals(".") || entry.getFilename().equals("..")) continue;
                        String fullPath = path.endsWith("/") ? path + entry.getFilename() : path + "/" + entry.getFilename();
                        boolean isDir = entry.getAttrs().isDir();
                        SftpFileNode fn = new SftpFileNode(entry.getFilename(), fullPath, isDir);
                        DefaultMutableTreeNode child = new DefaultMutableTreeNode(fn);
                        if (isDir) {
                            child.add(new DefaultMutableTreeNode("..."));
                        }
                        parentNode.add(child);
                    }
                    treeModel.reload(parentNode);
                });
            } catch (Exception e) {
                System.err.println("Error listing dir: " + e.getMessage());
            }
        }).start();
    }

    private void uploadFiles(List<File> files, SftpFileNode dirNode, DefaultMutableTreeNode node) {
        if (session == null || !session.isConnected()) {
            JOptionPane.showMessageDialog(this, "SSH session is not connected.", "Upload Error", JOptionPane.ERROR_MESSAGE);
            return;
        }
        transferCancelled.set(false);
        new Thread(() -> {
            ChannelSftp uploadChannel = null;
            try {
                uploadChannel = (ChannelSftp) session.openChannel("sftp");
                uploadChannel.connect(10000);
                try { uploadChannel.setBulkRequests(64); } catch (Exception ignored) {}
                int totalFiles = (int) files.stream().filter(f -> !f.isDirectory()).count();
                int fileIdx = 0;
                for (File file : files) {
                    if (file.isDirectory() || transferCancelled.get()) continue;
                    fileIdx++;
                    String remoteDest = dirNode.fullPath;
                    if (!remoteDest.endsWith("/")) remoteDest += "/";
                    remoteDest += file.getName();
                    final int curIdx = fileIdx;
                    final long fileBytes = Math.max(1L, file.length());
                    SftpProgressMonitor monitor = createTransferMonitor("Uploading", file.getName(), curIdx, totalFiles, fileBytes);
                    try {
                        if (!fastScpUpload(file, remoteDest, monitor)) {
                            streamUploadFile(uploadChannel, file, remoteDest, monitor);
                        }
                    } catch (Exception firstEx) {
                        if (transferCancelled.get()) break;
                        // Retry once with a fresh SFTP channel if the pipe closed
                        if (uploadChannel != null && uploadChannel.isConnected()) {
                            try { uploadChannel.disconnect(); } catch (Exception ignored) {}
                        }
                        if (session != null && session.isConnected()) {
                            uploadChannel = (ChannelSftp) session.openChannel("sftp");
                            uploadChannel.connect(10000);
                            try { uploadChannel.setBulkRequests(64); } catch (Exception ignored) {}
                            streamUploadFile(uploadChannel, file, remoteDest, monitor);
                        } else {
                            throw firstEx;
                        }
                    }
                }
            } catch (Exception e) {
                if (!transferCancelled.get()) {
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                            this,
                            "Failed to upload file(s): " + e.getMessage(),
                            "Upload Error",
                            JOptionPane.ERROR_MESSAGE));
                }
            } finally {
                if (uploadChannel != null && uploadChannel.isConnected()) {
                    try { uploadChannel.disconnect(); } catch (Exception ignored) {}
                }
                SwingUtilities.invokeLater(() -> transferProgressPanel.setVisible(false));
            }
            loadDirectory(node, dirNode.fullPath);
        }).start();
    }

    private boolean fastScpUpload(File localFile, String remoteDest, SftpProgressMonitor monitor) {
        if (session == null || !session.isConnected()) return false;
        com.jcraft.jsch.ChannelExec exec = null;
        try {
            String escapedDest = "'" + remoteDest.replace("'", "'\\''") + "'";
            exec = (com.jcraft.jsch.ChannelExec) session.openChannel("exec");
            exec.setCommand("scp -t " + escapedDest);

            OutputStream out = exec.getOutputStream();
            InputStream in = exec.getInputStream();
            exec.connect(10000);

            if (checkScpAck(in) != 0) return false;

            long fileSize = localFile.length();
            String safeFileName = localFile.getName().replace('\n', '_').replace('\r', '_');
            String header = "C0644 " + fileSize + " " + safeFileName + "\n";
            out.write(header.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.flush();
            if (checkScpAck(in) != 0) return false;

            monitor.init(SftpProgressMonitor.PUT, localFile.getAbsolutePath(), remoteDest, fileSize);
            byte[] buf = new byte[262144]; // 256 KB streaming chunks
            try (InputStream fis = new java.io.BufferedInputStream(new java.io.FileInputStream(localFile), buf.length)) {
                int len;
                while ((len = fis.read(buf)) != -1) {
                    if (transferCancelled.get() || !monitor.count(len)) {
                        try {
                            synchronized (sftpLock) {
                                ensureSftpChannel().rm(remoteDest);
                            }
                        } catch (Exception ignored) {}
                        return true; // aborted by user, do not fall back to SFTP
                    }
                    out.write(buf, 0, len);
                }
            }
            out.write(0);
            out.flush();
            if (checkScpAck(in) != 0) return false;
            monitor.end();
            return true;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (exec != null && exec.isConnected()) {
                try { exec.disconnect(); } catch (Exception ignored) {}
            }
        }
    }

    private static int checkScpAck(InputStream in) throws java.io.IOException {
        int b = in.read();
        if (b == 0 || b == -1) return b;
        if (b == 1 || b == 2) {
            StringBuilder sb = new StringBuilder();
            int c;
            while ((c = in.read()) != '\n' && c != -1) {
                sb.append((char) c);
            }
            if (sb.length() > 0) {
                System.err.println("SCP ack (" + b + "): " + sb);
            }
        }
        return b;
    }

    private void streamUploadFile(ChannelSftp channel, File localFile, String remoteDest, SftpProgressMonitor monitor) throws Exception {
        try (InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(localFile), 262144)) {
            channel.put(in, remoteDest, monitor, ChannelSftp.OVERWRITE);
        }
    }

    private SftpProgressMonitor createTransferMonitor(String verb, String fileName, int fileIndex, int totalFiles, long fallbackTotal) {
        return new SftpProgressMonitor() {
            private long maxBytes = fallbackTotal;
            private long transferred = 0L;
            private long startTimeMs = System.currentTimeMillis();
            private long lastUiUpdate = 0L;

            @Override
            public void init(int op, String src, String dest, long max) {
                if (max > 0) this.maxBytes = max;
                this.transferred = 0L;
                this.startTimeMs = System.currentTimeMillis();
                SwingUtilities.invokeLater(() -> {
                    transferProgressBar.setValue(0);
                    transferProgressBar.setString("0%");
                    String prefix = totalFiles > 1 ? String.format("%s (%d/%d): ", verb, fileIndex, totalFiles) : verb + " ";
                    transferStatusLabel.setText(prefix + fileName);
                    transferProgressPanel.setVisible(true);
                });
            }

            @Override
            public boolean count(long count) {
                if (transferCancelled.get()) return false;
                transferred += count;
                long now = System.currentTimeMillis();
                if (now - lastUiUpdate >= 80 || transferred >= maxBytes) {
                    lastUiUpdate = now;
                    int pct = maxBytes > 0 ? (int) Math.min(100, (transferred * 100L) / maxBytes) : 0;
                    double elapsedSec = Math.max(0.05, (now - startTimeMs) / 1000.0);
                    double mbPerSec = (transferred / (1024.0 * 1024.0)) / elapsedSec;
                    String sizeInfo = String.format("%.1f / %.1f MB • %.1f MB/s",
                            transferred / (1024.0 * 1024.0), maxBytes / (1024.0 * 1024.0), mbPerSec);
                    SwingUtilities.invokeLater(() -> {
                        transferProgressBar.setValue(pct);
                        transferProgressBar.setString(pct + "% (" + sizeInfo + ")");
                    });
                }
                return true;
            }

            @Override
            public void end() {
                SwingUtilities.invokeLater(() -> {
                    transferProgressBar.setValue(100);
                    transferProgressBar.setString("100%");
                });
            }
        };
    }

    private void downloadFile(SftpFileNode fileNode) {
        if (session == null || !session.isConnected()) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File(fileNode.name));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File dest = chooser.getSelectedFile();
            transferCancelled.set(false);
            new Thread(() -> {
                ChannelSftp dlChannel = null;
                try {
                    dlChannel = (ChannelSftp) session.openChannel("sftp");
                    dlChannel.connect(10000);
                    SftpProgressMonitor monitor = createTransferMonitor("Downloading", fileNode.name, 1, 1, 1L);
                    dlChannel.get(fileNode.fullPath, dest.getAbsolutePath(), monitor);
                    if (!transferCancelled.get()) {
                        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, "Downloaded " + fileNode.name));
                    }
                } catch (Exception e) {
                    if (!transferCancelled.get()) {
                        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, "Failed to download: " + e.getMessage()));
                    }
                } finally {
                    if (dlChannel != null && dlChannel.isConnected()) {
                        try { dlChannel.disconnect(); } catch (Exception ignored) {}
                    }
                    SwingUtilities.invokeLater(() -> transferProgressPanel.setVisible(false));
                }
            }).start();
        }
    }

    
    private void startMetricsTimer() {
        if (metricsTimer != null) metricsTimer.cancel();
        metricsTimer = new Timer(true);
        metricsTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                if (session == null || !session.isConnected()) return;
                try {
                    String combinedCmd = 
                        "export PATH=$PATH:/usr/local/sbin:/usr/sbin:/sbin:/usr/local/bin:/usr/bin:/bin; " +
                        "check_svc() { for s in \"$@\"; do if command -v systemctl >/dev/null 2>&1; then systemctl is-active --quiet \"$s\" && { echo 'active'; return; }; else if service \"$s\" status >/dev/null 2>&1; then echo 'active'; return; fi; service \"$s\" status 2>/dev/null | grep -Eiq 'running|en cours|ok' && { echo 'active'; return; }; fi; done; echo 'inactive'; }; " +
                        "free -m | grep Mem | awk '{print \"MEM:\"$3\"/\"$2\" MB\"}'; " +
                        "cpu=$(top -bn1 | grep 'Cpu(s)' | awk '{print $2 + $4\"%\"}'); [ -z \"$cpu\" ] && cpu=$(vmstat 1 2 | tail -1 | awk '{print 100 - $15\"%\"}'); echo \"CPU:$cpu\"; " +
                        "df -h / | tail -1 | awk '{print \"DISK:\"$3\"/\"$2\" (\"$5\")\"}'; " +
                        "uptime | awk -F'load average:' '{print \"LOAD:\"$2}'; " +
                        "echo \"UPTIME:$(awk '{d=int($1/86400); h=int(($1%86400)/3600); m=int(($1%3600)/60); if(d>0) printf \"%d days, \", d; printf \"%d hours, %d mins\", h, m}' /proc/uptime)\"; " +
                        "echo \"USERS:$(who | wc -l)\"; " +
                        "echo \"PG:$(check_svc postgresql-15 postgresql postgres)\"; " +
                        "echo \"HTTP:$(check_svc httpd apache2)\"; " +
                        "echo \"PHP:$(check_svc php56-php-fpm php-fpm php8.0-fpm php7.4-fpm)\"";
                    
                    String out = execCommand(combinedCmd);
                    
                    String mem = "", cpu = "", disk = "", load = "", uptime = "", users = "", pg = "", http = "", php = "";
                    for (String line : out.split("\n")) {
                        line = line.trim();
                        if (line.startsWith("MEM:")) mem = line.substring(4);
                        else if (line.startsWith("CPU:")) cpu = line.substring(4);
                        else if (line.startsWith("DISK:")) disk = line.substring(5);
                        else if (line.startsWith("LOAD:")) load = line.substring(5);
                        else if (line.startsWith("UPTIME:")) uptime = line.substring(7).replace("up ", "");
                        else if (line.startsWith("USERS:")) users = line.substring(6);
                        else if (line.startsWith("PG:")) pg = line.substring(3);
                        else if (line.startsWith("HTTP:")) http = line.substring(5);
                        else if (line.startsWith("PHP:")) php = line.substring(4);
                    }
                    
                    final String fMem = mem, fCpu = cpu, fDisk = disk, fLoad = load, fUptime = uptime, fUsers = users;
                    final String fPg = pg, fHttp = http, fPhp = php;
                    
                    SwingUtilities.invokeLater(() -> {
                        if (!fMem.isEmpty()) memLabel.setText("Memory: " + fMem);
                        if (!fCpu.isEmpty()) cpuLabel.setText("CPU: " + fCpu);
                        if (!fDisk.isEmpty()) diskLabel.setText("Disk: " + fDisk);
                        if (!fLoad.isEmpty()) loadLabel.setText("Load Avg:" + fLoad);
                        if (!fUptime.isEmpty()) uptimeLabel.setText("Uptime: " + fUptime);
                        if (!fUsers.isEmpty()) usersLabel.setText("Active Users: " + fUsers);
                        if (!fPg.isEmpty()) pgLabel.setText("Postgres: " + (fPg.equals("active") ? "Active [OK]" : fPg.equals("Unknown") ? "Not Found" : "Inactive [X]"));
                        if (!fHttp.isEmpty()) httpLabel.setText("HTTPD: " + (fHttp.equals("active") ? "Active [OK]" : fHttp.equals("Unknown") ? "Not Found" : "Inactive [X]"));
                        if (!fPhp.isEmpty()) phpLabel.setText("PHP: " + (fPhp.equals("active") ? "Active [OK]" : fPhp.equals("Unknown") ? "Not Found" : "Inactive [X]"));
                    });
                } catch (Exception e) {}
            }
        }, 2000, 5000);
    }

    private void fetchDockerContainers() {
        if (session == null || !session.isConnected()) return;
        new Thread(() -> {
            try {
                String out = execCommand("docker ps --format '{{.ID}}\\t{{.Image}}\\t{{.Status}}\\t{{.Names}}'");
                if (out.trim().contains("permission denied") || out.trim().contains("Cannot connect")) {
                    out = execCommand("sudo -n docker ps --format '{{.ID}}\\t{{.Image}}\\t{{.Status}}\\t{{.Names}}'");
                }
                final String finalOut = out;
                SwingUtilities.invokeLater(() -> {
                    dockerModel.setRowCount(0);
                    if (finalOut.trim().isEmpty()) return;
                    boolean added = false;
                    for (String line : finalOut.trim().split("\n")) {
                        String[] parts = line.split("\\t");
                        if (parts.length >= 4) {
                            dockerModel.addRow(new Object[]{parts[0], parts[1], parts[2], parts[3]});
                            added = true;
                        }
                    }
                    if (!added) {
                        dockerModel.addRow(new Object[]{"Error", finalOut.trim(), "-", "-"});
                    }
                });
            } catch (Exception e) {}
        }).start();
    }
    
    private void restartSelectedContainer() {
        int row = dockerTable.getSelectedRow();
        if (row == -1) return;
        String id = (String) dockerModel.getValueAt(row, 0);
        new Thread(() -> {
            try {
                execCommand("docker restart " + id);
                fetchDockerContainers();
            } catch (Exception e) {}
        }).start();
    }

    private String execCommand(String command) throws Exception {
        ChannelExec channel = (ChannelExec) session.openChannel("exec");
        channel.setCommand(command);
        channel.setInputStream(null);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        channel.setOutputStream(baos);
        channel.setErrStream(baos);
        channel.connect(3000);
        long start = System.currentTimeMillis();
        while (!channel.isClosed()) {
            Thread.sleep(100);
            if (System.currentTimeMillis() - start > 10000) break;
        }
        channel.disconnect();
        return baos.toString();
    }

    private void openSftpTextEditor(SftpFileNode fileNode) {
        new Thread(() -> {
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                synchronized (sftpLock) {
                    ensureSftpChannel().get(fileNode.fullPath, baos);
                }
                String content = baos.toString("UTF-8");
                
                SwingUtilities.invokeLater(() -> {
                    JDialog editorDialog = new JDialog(SwingUtilities.getWindowAncestor(this), "Editing: " + fileNode.name, Dialog.ModalityType.APPLICATION_MODAL);
                    editorDialog.setSize(800, 600);
                    editorDialog.setLocationRelativeTo(this);
                    
                    RSyntaxTextArea textArea = new RSyntaxTextArea(20, 60);
                    textArea.setText(content);
                    if (fileNode.name.endsWith(".json")) textArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JSON);
                    else if (fileNode.name.endsWith(".xml")) textArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_XML);
                    else if (fileNode.name.endsWith(".sh") || fileNode.name.endsWith(".conf")) textArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_UNIX_SHELL);
                    else if (fileNode.name.endsWith(".sql")) textArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_SQL);
                    else if (fileNode.name.endsWith(".py")) textArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_PYTHON);
                    
                    RTextScrollPane sp = new RTextScrollPane(textArea);
                    editorDialog.add(sp, BorderLayout.CENTER);
                    
                    JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT));
                    JButton saveBtn = new JButton("Save & Upload");
                    saveBtn.addActionListener(e -> {
                        new Thread(() -> {
                            try {
                                byte[] bytes = textArea.getText().getBytes("UTF-8");
                                ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
                                synchronized (sftpLock) {
                                    ensureSftpChannel().put(bais, fileNode.fullPath);
                                }
                                SwingUtilities.invokeLater(() -> {
                                    JOptionPane.showMessageDialog(editorDialog, "Successfully saved to server!");
                                    editorDialog.dispose();
                                });
                            } catch (Exception ex) {
                                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(editorDialog, "Error saving: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE));
                            }
                        }).start();
                    });
                    JButton cancelBtn = new JButton("Cancel");
                    cancelBtn.addActionListener(e -> editorDialog.dispose());
                    bottom.add(cancelBtn);
                    bottom.add(saveBtn);
                    editorDialog.add(bottom, BorderLayout.SOUTH);
                    
                    editorDialog.setVisible(true);
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, "Could not open file: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE));
            }
        }).start();
    }

    private void deleteFile(SftpFileNode fileNode, DefaultMutableTreeNode node) {
        if (sftpChannel == null) return;
        int confirm = JOptionPane.showConfirmDialog(this, "Delete " + fileNode.name + " from server?", "Confirm Delete", JOptionPane.YES_NO_OPTION);
        if (confirm == JOptionPane.YES_OPTION) {
            new Thread(() -> {
                try {
                    synchronized (sftpLock) {
                        ChannelSftp ch = ensureSftpChannel();
                        if (fileNode.isDir) {
                            ch.rmdir(fileNode.fullPath);
                        } else {
                            ch.rm(fileNode.fullPath);
                        }
                    }
                    SwingUtilities.invokeLater(() -> treeModel.removeNodeFromParent(node));
                } catch (Exception e) {
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, "Failed to delete: " + e.getMessage()));
                }
            }).start();
        }
    }

    private void addContextMenu(javax.swing.text.JTextComponent component) {
        JPopupMenu popup = new JPopupMenu();
        JMenuItem copy = new JMenuItem("Copy");
        copy.addActionListener(evt -> component.copy());
        JMenuItem paste = new JMenuItem("Paste");
        paste.addActionListener(evt -> component.paste());
        JMenuItem cut = new JMenuItem("Cut");
        cut.addActionListener(evt -> component.cut());
        JMenuItem selectAll = new JMenuItem("Select All");
        selectAll.addActionListener(evt -> component.selectAll());

        popup.add(cut);
        popup.add(copy);
        popup.add(paste);
        popup.addSeparator();
        popup.add(selectAll);

        component.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mousePressed(java.awt.event.MouseEvent e) { showPopup(e); }
            public void mouseReleased(java.awt.event.MouseEvent e) { showPopup(e); }
            private void showPopup(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    popup.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        });
    }

    private static class SftpFileNode {
        String name;
        String fullPath;
        boolean isDir;

        SftpFileNode(String name, String fullPath, boolean isDir) {
            this.name = name;
            this.fullPath = fullPath;
            this.isDir = isDir;
        }

        @Override
        public String toString() {
            return (isDir ? "📁 " : "📄 ") + name;
        }
    }
}
