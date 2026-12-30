package com.dbtool.panels;

import com.mxgraph.model.mxGeometry;
import com.mxgraph.view.mxGraph;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

public class ErDiagramLayoutTest {

    @Test
    void applyCurrentLayoutHandlesSelfLoopsAndCyclesWithoutCrashing() throws Exception {
        ErDiagramPanel panel = new ErDiagramPanel();

        Field graphField = ErDiagramPanel.class.getDeclaredField("graph");
        graphField.setAccessible(true);
        mxGraph graph = (mxGraph) graphField.get(panel);

        Object parent = graph.getDefaultParent();
        graph.getModel().beginUpdate();
        Object v1, v2, v3, v4;
        try {
            v1 = graph.insertVertex(parent, null, "ad_dcr_his", 0, 0, 260, 200);
            v2 = graph.insertVertex(parent, null, "ad_dcr", 0, 0, 260, 300);
            v3 = graph.insertVertex(parent, null, "ad_cpt", 0, 0, 260, 200);
            v4 = graph.insertVertex(parent, null, "isolated_table", 0, 0, 260, 150);

            // Self-loop + cycle + multi-edges (triggers mxHierarchicalLayout -99999999 bug in JGraphX)
            graph.insertEdge(parent, null, "self_fk", v2, v2);
            graph.insertEdge(parent, null, "fk1", v1, v2);
            graph.insertEdge(parent, null, "fk2", v2, v3);
            graph.insertEdge(parent, null, "fk3", v3, v2);
            graph.insertEdge(parent, null, "fk4", v1, v3);
        } finally {
            graph.getModel().endUpdate();
        }

        Method applyLayout = ErDiagramPanel.class.getDeclaredMethod("applyCurrentLayout");
        applyLayout.setAccessible(true);
        assertDoesNotThrow(() -> applyLayout.invoke(panel));

        // Verify vertices were actually positioned (not all stuck at 0,0)
        mxGeometry g1 = graph.getModel().getGeometry(v1);
        mxGeometry g4 = graph.getModel().getGeometry(v4);
        assertNotNull(g1);
        assertNotNull(g4);
        assertTrue(g1.getX() != g4.getX() || g1.getY() != g4.getY(),
                "Vertices should be laid out at distinct coordinates");
    }
}
