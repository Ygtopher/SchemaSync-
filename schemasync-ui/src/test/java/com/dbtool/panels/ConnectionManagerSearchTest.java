package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import com.dbtool.util.CryptoUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class ConnectionManagerSearchTest {

    @TempDir
    Path tempConfigDir;

    private DatabaseManager dbManager;
    private final String p1 = "tstuser1@192.168.254.101:5432/uniquedb_alpha";
    private final String p2 = "tstuser1@192.168.254.102:5432/uniquedb_beta";
    private final String p3 = "tstuser2@10.254.254.103:5432/otherdb_gamma";

    @BeforeEach
    void setUp() {
        CryptoUtil.setConfigDirOverrideForTesting(tempConfigDir);
        dbManager = new DatabaseManager();
        dbManager.saveConnectionProfile(p1, "192.168.254.101", "5432", "tstuser1", "pass1", "uniquedb_alpha");
        dbManager.saveConnectionProfile(p2, "192.168.254.102", "5432", "tstuser1", "pass2", "uniquedb_beta");
        dbManager.saveConnectionProfile(p3, "10.254.254.103", "5432", "tstuser2", "pass3", "otherdb_gamma");
    }

    @AfterEach
    void tearDown() {
        try {
            if (dbManager != null) {
                dbManager.deleteConnectionProfile(p1);
                dbManager.deleteConnectionProfile(p2);
                dbManager.deleteConnectionProfile(p3);
            }
        } finally {
            CryptoUtil.setConfigDirOverrideForTesting(null);
        }
    }

    @Test
    void testConnectionProfileSearchAndFiltering() {
        ConnectionManagerDialog dialog = new ConnectionManagerDialog(null, dbManager);
        DefaultListModel<String> model = dialog.getProfileListModel();

        // Initially all profiles are loaded
        assertTrue(model.size() >= 3, "Expected at least 3 profiles");
        assertTrue(model.contains(p1));
        assertTrue(model.contains(p2));
        assertTrue(model.contains(p3));

        // Filter by unique database name "uniquedb_alpha"
        dialog.setSearchQuery("uniquedb_alpha");
        assertEquals(1, model.size());
        assertEquals(p1, model.get(0));

        // Filter by unique subnet host IP "192.168.254" (matches p1 and p2)
        dialog.setSearchQuery("192.168.254");
        assertEquals(2, model.size());
        assertTrue(model.contains(p1));
        assertTrue(model.contains(p2));
        assertFalse(model.contains(p3));

        // Filter by unique username "tstuser2"
        dialog.setSearchQuery("tstuser2");
        assertEquals(1, model.size());
        assertTrue(model.contains(p3));
        assertFalse(model.contains(p1));

        // Filter by non-matching query
        dialog.setSearchQuery("non_existent_xyz_987654");
        assertEquals(0, model.size());

        // Clear filter
        dialog.setSearchQuery("");
        assertTrue(model.size() >= 3);
        assertTrue(model.contains(p1));
        assertTrue(model.contains(p2));
        assertTrue(model.contains(p3));

        // Verify profiles are classified by IP address in the JTree and collapsed by default
        JTree initialTree = dialog.getProfileTree();
        javax.swing.tree.DefaultMutableTreeNode initialRoot =
                (javax.swing.tree.DefaultMutableTreeNode) initialTree.getModel().getRoot();
        for (int i = 0; i < initialRoot.getChildCount(); i++) {
            javax.swing.tree.DefaultMutableTreeNode g =
                    (javax.swing.tree.DefaultMutableTreeNode) initialRoot.getChildAt(i);
            assertTrue(initialTree.isCollapsed(new javax.swing.tree.TreePath(g.getPath())),
                    "IP group must start collapsed/minimized by default: " + g.getUserObject());
        }

        String p4 = "tstuser1@192.168.254.101:5432/uniquedb_second";
        dbManager.saveConnectionProfile(p4, "192.168.254.101", "5432", "tstuser1", "pass4", "uniquedb_second");
        try {
            dialog.setSearchQuery("192.168.254");
            JTree tree = dialog.getProfileTree();
            assertNotNull(tree);
            // Reload profiles to pick up p4
            java.lang.reflect.Method loadMethod = ConnectionManagerDialog.class.getDeclaredMethod("loadProfiles");
            loadMethod.setAccessible(true);
            loadMethod.invoke(dialog);
            dialog.setSearchQuery("");

            javax.swing.tree.DefaultMutableTreeNode root =
                    (javax.swing.tree.DefaultMutableTreeNode) tree.getModel().getRoot();
            boolean found101WithTwo = false;
            boolean found102WithOne = false;
            boolean found103WithOne = false;
            for (int i = 0; i < root.getChildCount(); i++) {
                javax.swing.tree.DefaultMutableTreeNode groupNode =
                        (javax.swing.tree.DefaultMutableTreeNode) root.getChildAt(i);
                String label = groupNode.getUserObject().toString();
                if (label.startsWith("192.168.254.101 ")) {
                    assertEquals(2, groupNode.getChildCount(), "192.168.254.101 group must contain both p1 and p4");
                    found101WithTwo = true;
                } else if (label.startsWith("192.168.254.102 ")) {
                    assertEquals(1, groupNode.getChildCount(), "192.168.254.102 group must contain p2");
                    found102WithOne = true;
                } else if (label.startsWith("10.254.254.103 ")) {
                    assertEquals(1, groupNode.getChildCount(), "10.254.254.103 group must contain p3");
                    found103WithOne = true;
                }
            }
            assertTrue(found101WithTwo, "Expected IP group for 192.168.254.101");
            assertTrue(found102WithOne, "Expected IP group for 192.168.254.102");
            assertTrue(found103WithOne, "Expected IP group for 10.254.254.103");

            // Verify Green (ONLINE) IP groups and child profiles sort before Red (OFFLINE) ones
            dialog.getStatusMap().put(p1, new ConnectionManagerDialog.StatusInfo(ConnectionManagerDialog.ConnectionStatus.OFFLINE, "Down", 0));
            dialog.getStatusMap().put(p4, new ConnectionManagerDialog.StatusInfo(ConnectionManagerDialog.ConnectionStatus.ONLINE, "Up", 5));
            dialog.getStatusMap().put(p2, new ConnectionManagerDialog.StatusInfo(ConnectionManagerDialog.ConnectionStatus.ONLINE, "Up", 8));
            dialog.getStatusMap().put(p3, new ConnectionManagerDialog.StatusInfo(ConnectionManagerDialog.ConnectionStatus.OFFLINE, "Down", 0));
            dialog.filterProfiles();

            // 192.168.254.101 (has ONLINE p4) and 192.168.254.102 (ONLINE p2) must appear BEFORE 10.254.254.103 (OFFLINE p3)
            int idx101 = -1, idx102 = -1, idx103 = -1;
            javax.swing.tree.DefaultMutableTreeNode node101 = null;
            for (int i = 0; i < root.getChildCount(); i++) {
                javax.swing.tree.DefaultMutableTreeNode groupNode =
                        (javax.swing.tree.DefaultMutableTreeNode) root.getChildAt(i);
                String label = groupNode.getUserObject().toString();
                if (label.startsWith("192.168.254.101 ")) { idx101 = i; node101 = groupNode; }
                else if (label.startsWith("192.168.254.102 ")) idx102 = i;
                else if (label.startsWith("10.254.254.103 ")) idx103 = i;
            }
            assertTrue(idx101 >= 0 && idx102 >= 0 && idx103 >= 0);
            assertTrue(idx101 < idx103 && idx102 < idx103, "Green (ONLINE) IP groups must sort before Red (OFFLINE) IP groups");
            assertEquals(p4, ((javax.swing.tree.DefaultMutableTreeNode) node101.getChildAt(0)).getUserObject(),
                    "Green (ONLINE) child profile must sort before Red (OFFLINE) child profile inside the same IP group");
            assertEquals(p1, ((javax.swing.tree.DefaultMutableTreeNode) node101.getChildAt(1)).getUserObject());
        } catch (Exception ex) {
            fail("Failed to verify IP grouping: " + ex.getMessage(), ex);
        } finally {
            dbManager.deleteConnectionProfile(p4);
        }

        // Verify natural IPv4 sorting (.9 before .108 before .190)
        assertTrue(ConnectionManagerDialog.compareHostsNaturally("192.168.0.9", "192.168.0.108") < 0);
        assertTrue(ConnectionManagerDialog.compareHostsNaturally("192.168.0.108", "192.168.0.190") < 0);
        assertTrue(ConnectionManagerDialog.compareHostsNaturally("10.254.254.103", "192.168.0.9") < 0);

        dialog.dispose();
    }
}
