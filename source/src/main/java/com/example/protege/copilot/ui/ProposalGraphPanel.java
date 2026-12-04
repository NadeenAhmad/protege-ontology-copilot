package com.example.protege.copilot.ui;

import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLObjectPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLObjectPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.OWLSubClassOfAxiom;
import org.semanticweb.owlapi.model.RemoveAxiom;

import javax.swing.JPanel;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How the ticked changes alter the hierarchy around them.
 *
 * <p>The classes the changes touch are drawn with their existing neighbourhood from the
 * ontology (parents, children, and the siblings a new class joins), so a new or deleted
 * class is seen in place. New classes and links are green, deleted ones red and dashed,
 * existing ones grey; object properties are blue arrows from domain to range. Unticked
 * changes are left out, so the picture is what Apply would do. Layers follow the
 * hierarchy and wrap to the width: the panel only ever scrolls down.</p>
 */
final class ProposalGraphPanel extends JPanel implements Scrollable {

    private static final int MAX_NODES = 30;
    private static final int MAX_CONTEXT_PER_CLASS = 6;
    private static final int BOX_W = 100;
    private static final int BOX_H = 34;
    private static final int GAP_X = 12;
    private static final int GAP_Y = 34;
    /** Between the wrapped rows of one level: closer than between levels, so they read as one. */
    private static final int GAP_WRAP = 8;
    /** Since 0.9.27, when the graph has property lines (they need length for their labels). */
    private static final int GAP_X_PROPERTIES = 64;
    private static final int GAP_WRAP_PROPERTIES = 34;
    private int gapX = GAP_X;
    private int gapWrap = GAP_WRAP;
    private static final int MARGIN = 14;
    private static final int LEGEND_H = 40;

    private static final Color NEW_FILL = new Color(231, 247, 235);
    private static final Color NEW_LINE = new Color(34, 139, 60);
    private static final Color DELETED_FILL = new Color(255, 235, 235);
    private static final Color DELETED_LINE = new Color(196, 48, 48);
    private static final Color EXISTING_LINE = new Color(160, 166, 176);
    private static final Color TOUCHED_LINE = new Color(90, 98, 110);
    private static final Color PROPERTY_LINE = new Color(52, 104, 196);

    private enum Status { NEW, DELETED, EXISTING }

    private ChangeProposal proposal;
    /** Since 0.9.28: without a draft, the open ontology is drawn (all as existing), so step 4 is never blank. */
    private OWLOntology ontologyView;
    private final Map<OWLClass, Set<OWLClass>> existingParents = new HashMap<>();
    private final Map<OWLClass, Set<OWLClass>> existingChildren = new HashMap<>();
    private final Set<OWLClass> existingClasses = new LinkedHashSet<>();
    private Graph graph = new Graph();
    private String graphKey = "";
    private Layout layout;
    private int layoutWidth = -1;

    // Since 0.9.27: zoom (−/+/Fit, Ctrl or ⌘ + wheel) and a copy in its own window that follows this one.
    static final double MIN_ZOOM = 0.5;
    static final double MAX_ZOOM = 2.5;
    private double zoom = 1.0;
    private final java.util.List<Runnable> zoomListeners = new java.util.ArrayList<>();
    private ProposalGraphPanel mirror;

    ProposalGraphPanel() {
        setBackground(Color.WHITE);
        addMouseWheelListener(event -> {
            if (event.isControlDown() || event.isMetaDown()) {
                setZoom(zoom * (event.getWheelRotation() < 0 ? 1.15 : 1 / 1.15));
                event.consume();
            } else if (getParent() != null) {
                // Plain wheel: scroll the page as before (a wheel listener would otherwise swallow it).
                getParent().dispatchEvent(javax.swing.SwingUtilities.convertMouseEvent(this, event, getParent()));
            }
        });
    }

    double zoom() {
        return zoom;
    }

    void setZoom(double next) {
        double clamped = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, next));
        if (Math.abs(clamped - zoom) < 0.001) return;
        zoom = clamped;
        layoutWidth = -1;
        revalidate();
        repaint();
        for (Runnable listener : zoomListeners) listener.run();
    }

    /** The largest zoom up to 100 % at which the whole graph fits the visible height. */
    void fit() {
        java.awt.Container view = getParent();
        int height = view == null ? 0 : view.getHeight();
        if (height <= 0) {
            setZoom(1.0);
            return;
        }
        double z = 1.0;
        while (z > MIN_ZOOM && layoutFor((int) Math.max(200, getWidth() / z)).height * z > height) z /= 1.1;
        setZoom(z);
    }

    void onZoom(Runnable listener) {
        zoomListeners.add(listener);
    }

    /** Another panel (the graph's own window) that shows the same proposal and selection. */
    void setMirror(ProposalGraphPanel other) {
        mirror = other;
        if (other != null) other.setProposal(proposal);
    }

    /** Repaints this graph and its window copy after the ticks changed. */
    void refresh() {
        repaint();
        if (mirror != null) mirror.repaint();
    }

    /** The width the layout uses: the visible width at 100 %, wider when zoomed out. */
    private int logicalWidth() {
        return (int) Math.max(200, getWidth() / zoom);
    }

    /** The graph with its zoom controls; {@code openWindow} adds "Open in a window" when not null. */
    static JPanel withControls(ProposalGraphPanel graph, Runnable openWindow) {
        JPanel panel = new JPanel(new java.awt.BorderLayout());
        javax.swing.JButton out = new javax.swing.JButton("−");
        javax.swing.JButton in = new javax.swing.JButton("+");
        javax.swing.JButton fit = new javax.swing.JButton("Fit");
        javax.swing.JLabel percent = new javax.swing.JLabel("100 %");
        out.setToolTipText("Zoom out (or Ctrl/⌘ + mouse wheel)");
        in.setToolTipText("Zoom in (or Ctrl/⌘ + mouse wheel)");
        fit.setToolTipText("Show the whole graph");
        out.addActionListener(event -> graph.setZoom(graph.zoom() / 1.25));
        in.addActionListener(event -> graph.setZoom(graph.zoom() * 1.25));
        fit.addActionListener(event -> graph.fit());
        Runnable update = () -> {
            percent.setText(Math.round(graph.zoom() * 100) + " %");
            out.setEnabled(graph.zoom() > MIN_ZOOM + 0.001);
            in.setEnabled(graph.zoom() < MAX_ZOOM - 0.001);
        };
        graph.onZoom(update);
        JPanel bar = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 4));
        bar.add(out);
        bar.add(percent);
        bar.add(in);
        bar.add(fit);
        if (openWindow != null) {
            javax.swing.JButton open = new javax.swing.JButton("Open in a window");
            open.setToolTipText("The graph in its own window, which you can make as large as you like");
            open.addActionListener(event -> openWindow.run());
            bar.add(open);
        }
        panel.add(bar, java.awt.BorderLayout.NORTH);
        panel.add(UiUtils.scroll(graph), java.awt.BorderLayout.CENTER);
        update.run();
        return panel;
    }

    /** Since 0.9.28: the ontology to draw while there is no draft (null: nothing). */
    void setOntology(OWLOntology ontology) {
        ontologyView = ontology;
        if (mirror != null) mirror.setOntology(ontology);
        graphKey = "";
        revalidate();
        repaint();
    }

    /** True while the open ontology is drawn instead of a draft. */
    boolean showsOntology() {
        return proposal == null && ontologyView != null;
    }

    void setProposal(ChangeProposal proposal) {
        this.proposal = proposal;
        if (mirror != null) mirror.setProposal(proposal);
        existingParents.clear();
        existingChildren.clear();
        existingClasses.clear();
        if (proposal != null) {
            for (OWLOntology ontology : proposal.targetOntology().getImportsClosure()) {
                existingClasses.addAll(ontology.getClassesInSignature());
                for (OWLAxiom axiom : ontology.getAxioms()) {
                    if (axiom instanceof OWLSubClassOfAxiom) {
                        OWLSubClassOfAxiom sub = (OWLSubClassOfAxiom) axiom;
                        if (!sub.getSubClass().isAnonymous() && !sub.getSuperClass().isAnonymous()) {
                            OWLClass child = sub.getSubClass().asOWLClass();
                            OWLClass parent = sub.getSuperClass().asOWLClass();
                            existingParents.computeIfAbsent(child, k -> new LinkedHashSet<>()).add(parent);
                            existingChildren.computeIfAbsent(parent, k -> new LinkedHashSet<>()).add(child);
                        }
                    }
                }
            }
        }
        graphKey = "";
        revalidate();
        repaint();
    }

    // ------------------------------------------------------------------ graph

    /** Rebuilt only when the proposal or its ticks change, not on every repaint. */
    private Graph currentGraph() {
        StringBuilder key = new StringBuilder(String.valueOf(System.identityHashCode(proposal)));
        if (proposal == null && ontologyView != null) {
            key.append("|ontology|").append(System.identityHashCode(ontologyView)).append('|').append(ontologyView.getAxiomCount());
        }
        if (proposal != null) {
            for (ProposedChange change : proposal.changes()) key.append(change.isSelected() ? '1' : '0');
        }
        if (!key.toString().equals(graphKey)) {
            graphKey = key.toString();
            graph = collectGraph();
            layout = null;
        }
        return graph;
    }

    private Graph collectGraph() {
        Graph g = new Graph();
        if (proposal == null) return ontologyView == null ? g : ontologyGraph(ontologyView);

        Set<OWLClass> declaredNew = new LinkedHashSet<>();
        Set<OWLClass> deleted = new LinkedHashSet<>();
        Set<OWLClass> touched = new LinkedHashSet<>();
        Map<OWLObjectProperty, OWLClass> domains = new LinkedHashMap<>();
        Map<OWLObjectProperty, OWLClass> ranges = new LinkedHashMap<>();
        List<Edge> proposed = new ArrayList<>();

        for (ProposedChange change : proposal.changes()) {
            if (!change.isSelected()) continue;
            for (OWLOntologyChange ontologyChange : change.ontologyChanges()) {
                boolean added = ontologyChange instanceof AddAxiom;
                boolean removed = ontologyChange instanceof RemoveAxiom;
                if (!added && !removed) continue;
                OWLAxiom axiom = ontologyChange.getAxiom();
                if (axiom instanceof OWLDeclarationAxiom
                        && ((OWLDeclarationAxiom) axiom).getEntity().isOWLClass()) {
                    OWLClass cls = ((OWLDeclarationAxiom) axiom).getEntity().asOWLClass();
                    (added ? declaredNew : deleted).add(cls);
                    touched.add(cls);
                } else if (axiom instanceof OWLSubClassOfAxiom) {
                    OWLSubClassOfAxiom sub = (OWLSubClassOfAxiom) axiom;
                    if (!sub.getSubClass().isAnonymous() && !sub.getSuperClass().isAnonymous()) {
                        OWLClass child = sub.getSubClass().asOWLClass();
                        OWLClass parent = sub.getSuperClass().asOWLClass();
                        touched.add(child);
                        touched.add(parent);
                        proposed.add(new Edge(parent, child, "", added ? Status.NEW : Status.DELETED, false));
                    }
                } else if (added && axiom instanceof OWLObjectPropertyDomainAxiom) {
                    OWLObjectPropertyDomainAxiom d = (OWLObjectPropertyDomainAxiom) axiom;
                    if (!d.getProperty().isAnonymous() && !d.getDomain().isAnonymous()) {
                        domains.put(d.getProperty().asOWLObjectProperty(), d.getDomain().asOWLClass());
                    }
                } else if (added && axiom instanceof OWLObjectPropertyRangeAxiom) {
                    OWLObjectPropertyRangeAxiom r = (OWLObjectPropertyRangeAxiom) axiom;
                    if (!r.getProperty().isAnonymous() && !r.getRange().isAnonymous()) {
                        ranges.put(r.getProperty().asOWLObjectProperty(), r.getRange().asOWLClass());
                    }
                }
            }
        }
        for (Map.Entry<OWLObjectProperty, OWLClass> domain : domains.entrySet()) {
            OWLClass range = ranges.get(domain.getKey());
            if (range != null) {
                touched.add(domain.getValue());
                touched.add(range);
                proposed.add(new Edge(domain.getValue(), range, shortForm(domain.getKey().getIRI()),
                        Status.NEW, true));
            }
        }
        touched.removeIf(OWLClass::isOWLThing);

        for (OWLClass cls : touched) {
            Status status = deleted.contains(cls) ? Status.DELETED
                    : declaredNew.contains(cls) && !existingClasses.contains(cls) ? Status.NEW
                    : Status.EXISTING;
            g.addNode(cls, status, true);
        }
        for (Edge edge : proposed) {
            if (g.has(edge.from) && g.has(edge.to)) g.edges.add(edge);
        }

        // The neighbourhood from the ontology: parents and children of touched classes,
        // and the existing children of a parent that gains a new child (its siblings).
        Set<OWLClass> parentsGainingChildren = new LinkedHashSet<>();
        for (Edge edge : proposed) {
            if (!edge.property && edge.status == Status.NEW) parentsGainingChildren.add(edge.from);
        }
        for (OWLClass cls : new ArrayList<>(touched)) {
            for (OWLClass parent : limit(existingParents.get(cls))) {
                if (parent.isOWLThing()) continue;
                g.addNode(parent, Status.EXISTING, false);
                g.addExistingEdge(parent, cls);
            }
            boolean showChildren = deleted.contains(cls) || parentsGainingChildren.contains(cls)
                    || existingClasses.contains(cls);
            if (showChildren) {
                for (OWLClass child : limit(existingChildren.get(cls))) {
                    g.addNode(child, Status.EXISTING, false);
                    g.addExistingEdge(cls, child);
                }
            }
        }
        return g;
    }

    /** The open ontology: its classes, subclass links and object properties with a named domain and range. */
    private static Graph ontologyGraph(OWLOntology ontology) {
        Graph g = new Graph();
        List<OWLClass> classes = new ArrayList<>(ontology.getClassesInSignature());
        classes.removeIf(OWLClass::isOWLThing);
        classes.sort((a, b) -> a.getIRI().toString().compareTo(b.getIRI().toString()));
        for (OWLClass cls : classes) g.addNode(cls, Status.EXISTING, true);
        Map<OWLObjectProperty, OWLClass> domains = new LinkedHashMap<>();
        Map<OWLObjectProperty, OWLClass> ranges = new LinkedHashMap<>();
        for (OWLAxiom axiom : ontology.getAxioms()) {
            if (axiom instanceof OWLSubClassOfAxiom) {
                OWLSubClassOfAxiom sub = (OWLSubClassOfAxiom) axiom;
                if (!sub.getSubClass().isAnonymous() && !sub.getSuperClass().isAnonymous()
                        && !sub.getSuperClass().isOWLThing()) {
                    OWLClass child = sub.getSubClass().asOWLClass();
                    OWLClass parent = sub.getSuperClass().asOWLClass();
                    if (g.has(child) && g.has(parent)) g.addExistingEdge(parent, child);
                }
            } else if (axiom instanceof OWLObjectPropertyDomainAxiom) {
                OWLObjectPropertyDomainAxiom d = (OWLObjectPropertyDomainAxiom) axiom;
                if (!d.getProperty().isAnonymous() && !d.getDomain().isAnonymous()) {
                    domains.put(d.getProperty().asOWLObjectProperty(), d.getDomain().asOWLClass());
                }
            } else if (axiom instanceof OWLObjectPropertyRangeAxiom) {
                OWLObjectPropertyRangeAxiom r = (OWLObjectPropertyRangeAxiom) axiom;
                if (!r.getProperty().isAnonymous() && !r.getRange().isAnonymous()) {
                    ranges.put(r.getProperty().asOWLObjectProperty(), r.getRange().asOWLClass());
                }
            }
        }
        for (Map.Entry<OWLObjectProperty, OWLClass> d : domains.entrySet()) {
            OWLClass range = ranges.get(d.getKey());
            if (range != null && g.has(d.getValue()) && g.has(range)) {
                g.edges.add(new Edge(d.getValue(), range, shortForm(d.getKey().getIRI()), Status.EXISTING, true));
            }
        }
        return g;
    }

    private static List<OWLClass> limit(Set<OWLClass> classes) {
        List<OWLClass> out = new ArrayList<>();
        if (classes == null) return out;
        for (OWLClass cls : classes) {
            if (out.size() == MAX_CONTEXT_PER_CLASS) break;
            out.add(cls);
        }
        return out;
    }

    // ------------------------------------------------------------------ layout

    private Layout layoutFor(int width) {
        Graph g = currentGraph();
        if (layout != null && layoutWidth == width) return layout;
        layoutWidth = width;
        layout = new Layout();
        // Depth from the subclass links in the picture: parents above children.
        Map<OWLClass, Integer> depth = new LinkedHashMap<>();
        for (OWLClass node : g.nodes.keySet()) depth.put(node, 0);
        for (int pass = 0; pass < g.nodes.size(); pass++) {
            boolean changed = false;
            for (Edge edge : g.edges) {
                if (edge.property) continue;
                int wanted = depth.get(edge.from) + 1;
                if (depth.get(edge.to) < wanted && wanted < g.nodes.size()) {
                    depth.put(edge.to, wanted);
                    changed = true;
                }
            }
            if (!changed) break;
        }
        // Since 0.9.27: with property lines, more room between boxes and wrapped rows, so each line is
        // long enough to carry its label.
        boolean properties = false;
        for (Edge edge : g.edges) properties |= edge.property;
        gapX = properties ? GAP_X_PROPERTIES : GAP_X;
        gapWrap = properties ? GAP_WRAP_PROPERTIES : GAP_WRAP;
        int perRow = Math.max(1, (width - 2 * MARGIN + gapX) / (BOX_W + gapX));
        int maxDepth = 0;
        for (int d : depth.values()) maxDepth = Math.max(maxDepth, d);
        // Since 0.9.27: classes without a subclass link wait in a band at the bottom ("Not linked"), so
        // they no longer sit between a parent and its children; and each level is ordered under its
        // parents, with the classes that have children in the row nearest the level below.
        java.util.Set<OWLClass> linked = new java.util.HashSet<>();
        java.util.Set<OWLClass> hasChildren = new java.util.HashSet<>();
        for (Edge edge : g.edges) {
            if (edge.property) continue;
            linked.add(edge.from);
            linked.add(edge.to);
            hasChildren.add(edge.from);
        }
        boolean anyLinked = !linked.isEmpty();
        int y = MARGIN + LEGEND_H;
        for (int level = 0; level <= maxDepth; level++) {
            List<OWLClass> layer = new ArrayList<>();
            for (Map.Entry<OWLClass, Integer> entry : depth.entrySet()) {
                if (entry.getValue() == level && (!anyLinked || linked.contains(entry.getKey()))) layer.add(entry.getKey());
            }
            if (layer.isEmpty()) continue;
            Map<OWLClass, Double> under = new HashMap<>();
            for (int i = 0; i < layer.size(); i++) under.put(layer.get(i), parentsCentre(g, layer.get(i), i));
            layer.sort((a, b) -> {
                int children = Boolean.compare(hasChildren.contains(a), hasChildren.contains(b));
                return children != 0 ? children : Double.compare(under.get(a), under.get(b));
            });
            y = placeRows(layer, perRow, width, y);
        }
        if (anyLinked) {
            List<OWLClass> loose = new ArrayList<>();
            for (OWLClass node : g.nodes.keySet()) if (!linked.contains(node)) loose.add(node);
            if (!loose.isEmpty()) {
                layout.looseLabelY = y - GAP_Y / 2 + 6;
                y = placeRows(loose, perRow, width, y + 8);
            }
        }
        layout.height = y + (g.truncated ? 18 : 0) + (properties ? 24 : 0);
        return layout;
    }

    /** The mean x centre of a class's parents already placed; its list position when it has none. */
    private double parentsCentre(Graph g, OWLClass node, int position) {
        double sum = 0;
        int count = 0;
        for (Edge edge : g.edges) {
            if (edge.property || !edge.to.equals(node)) continue;
            Rectangle parent = layout.boxes.get(edge.from);
            if (parent != null) {
                sum += parent.getCenterX();
                count++;
            }
        }
        return count == 0 ? 1e6 + position : sum / count;
    }

    /** Places one level's classes in rows (wrapped closer together than levels); returns the next y. */
    private int placeRows(List<OWLClass> nodes, int perRow, int width, int y) {
        for (int start = 0; start < nodes.size(); start += perRow) {
            if (start > 0) y -= GAP_Y - gapWrap;
            int count = Math.min(perRow, nodes.size() - start);
            int rowWidth = count * BOX_W + (count - 1) * gapX;
            int x = Math.max(MARGIN, (width - rowWidth) / 2);
            // Since 0.9.27 a wrapped row sits half a slot over, so its lines up pass between the boxes above.
            if (start > 0 && x + rowWidth + (BOX_W + gapX) / 2 <= width - MARGIN) x += (BOX_W + gapX) / 2;
            for (int i = 0; i < count; i++) {
                layout.boxes.put(nodes.get(start + i), new Rectangle(x, y, BOX_W, BOX_H));
                x += BOX_W + gapX;
            }
            y += BOX_H + GAP_Y;
        }
        return y;
    }

    /**
     * Since 0.9.27, for the tests: how many subclass links, drawn as now, cross a box other than their own
     * two, at {@code width} (the layout's own width at 100 %).
     */
    int linksThroughBoxes(int width) {
        Graph g = currentGraph();
        Layout at = layoutFor(width);
        int crossing = 0;
        for (Edge edge : g.edges) {
            if (edge.property) continue;
            Rectangle parent = at.boxes.get(edge.from);
            Rectangle child = at.boxes.get(edge.to);
            if (parent == null || child == null) continue;
            java.awt.geom.Line2D line = new java.awt.geom.Line2D.Double(child.getCenterX(), child.y,
                    parent.getCenterX(), parent.y + parent.height);
            for (Map.Entry<OWLClass, Rectangle> box : at.boxes.entrySet()) {
                if (box.getKey().equals(edge.from) || box.getKey().equals(edge.to)) continue;
                Rectangle inner = new Rectangle(box.getValue());
                inner.grow(-2, -2);
                if (line.intersects(inner)) {
                    crossing++;
                    break;
                }
            }
        }
        return crossing;
    }

    @Override
    public Dimension getPreferredSize() {
        int width = getWidth() > 0 ? getWidth()
                : getParent() != null && getParent().getWidth() > 0 ? getParent().getWidth() : 600;
        Graph g = currentGraph();
        int logical = (int) Math.max(200, width / zoom);
        return new Dimension(width, g.nodes.isEmpty() ? 120 : (int) Math.ceil(layoutFor(logical).height * zoom));
    }

    // ------------------------------------------------------------------ painting

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.scale(zoom, zoom);
            Graph current = currentGraph();
            if (current.nodes.isEmpty()) {
                g.setColor(UiUtils.MUTED);
                g.drawString(proposal == null
                        ? (ontologyView == null ? "No ontology is open."
                           : "Your ontology has no classes yet. A draft shows here once you generate one.")
                        : "Tick a change that adds or removes classes or links to see it in the hierarchy.",
                        MARGIN, 30);
                return;
            }
            Layout positions = layoutFor(logicalWidth());
            if (showsOntology()) paintOntologyTitle(g, current);
            else paintLegend(g);
            if (positions.looseLabelY > 0) {
                g.setColor(UiUtils.MUTED);
                g.drawString("Not linked to a parent or child here:", MARGIN, positions.looseLabelY);
            }
            // Since 0.9.27: subclass lines, then property lines, then the boxes, then the property labels
            // on top, each placed where it covers neither a box nor another label.
            for (Edge edge : current.edges) {
                if (edge.property) continue;
                Rectangle from = positions.boxes.get(edge.from);
                Rectangle to = positions.boxes.get(edge.to);
                if (from != null && to != null) paintEdge(g, edge, from, to);
            }
            Font labelFont = g.getFont();
            List<PropertyDraw> properties = propertyGeometry(current, positions, g.getFontMetrics(), logicalWidth());
            for (PropertyDraw draw : properties) paintPropertyLine(g, draw);
            for (Map.Entry<OWLClass, Node> entry : current.nodes.entrySet()) {
                Rectangle box = positions.boxes.get(entry.getKey());
                if (box != null) paintNode(g, entry.getKey(), entry.getValue(), box);
            }
            // The boxes leave a bold font behind; the labels were measured in the legend's font.
            g.setFont(labelFont);
            for (PropertyDraw draw : properties) paintPropertyLabel(g, draw);
            if (current.truncated) {
                g.setColor(UiUtils.MUTED);
                g.drawString("Showing the first " + MAX_NODES + " classes.", MARGIN, positions.height - 6);
            }
        } finally {
            g.dispose();
        }
    }

    /** Instead of the legend while the ontology is drawn: what this is, in one line. */
    private void paintOntologyTitle(Graphics2D g, Graph current) {
        Font font = g.getFont().deriveFont(10.5f);
        g.setFont(font);
        g.setColor(UiUtils.MUTED);
        int classes = ontologyView.getClassesInSignature().size();
        int properties = ontologyView.getObjectPropertiesInSignature().size();
        g.drawString("Your ontology · " + classes + (classes == 1 ? " class" : " classes") + " · " + properties
                + (properties == 1 ? " property" : " properties") + ". A draft shows here in colour once you generate one.",
                MARGIN, MARGIN + 6);
    }

    private void paintLegend(Graphics2D g) {
        Font font = g.getFont().deriveFont(10.5f);
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();
        int x = MARGIN;
        int y = MARGIN + 6;
        x = legendBox(g, fm, x, y, NEW_FILL, NEW_LINE, "new");
        x = legendBox(g, fm, x, y, DELETED_FILL, DELETED_LINE, "deleted");
        legendBox(g, fm, x, y, Color.WHITE, EXISTING_LINE, "existing");
        // Second row, so "removed link" is never cut off in a narrow view.
        x = MARGIN;
        y += 16;
        x = legendLine(g, fm, x, y, NEW_LINE, false, "added link");
        x = legendLine(g, fm, x, y, DELETED_LINE, true, "removed link");
        legendLine(g, fm, x, y, PROPERTY_LINE, false, "property");
    }

    private int legendBox(Graphics2D g, FontMetrics fm, int x, int y, Color fill, Color line, String text) {
        if (x + 14 + fm.stringWidth(text) > logicalWidth() - MARGIN) return x;
        g.setColor(fill);
        g.fillRect(x, y - 8, 11, 11);
        g.setColor(line);
        g.drawRect(x, y - 8, 11, 11);
        g.setColor(UiUtils.MUTED);
        g.drawString(text, x + 15, y + 2);
        return x + 15 + fm.stringWidth(text) + 12;
    }

    private int legendLine(Graphics2D g, FontMetrics fm, int x, int y, Color color, boolean dashed, String text) {
        if (x + 26 + fm.stringWidth(text) > logicalWidth() - MARGIN) return x;
        Stroke old = g.getStroke();
        g.setColor(color);
        g.setStroke(stroke(dashed, 2f));
        g.drawLine(x, y - 3, x + 18, y - 3);
        g.setStroke(old);
        g.setColor(UiUtils.MUTED);
        g.drawString(text, x + 22, y + 2);
        return x + 22 + fm.stringWidth(text) + 12;
    }

    private void paintEdge(Graphics2D g, Edge edge, Rectangle from, Rectangle to) {
        Stroke old = g.getStroke();
        Color color = edge.property ? PROPERTY_LINE
                : edge.status == Status.NEW ? NEW_LINE
                : edge.status == Status.DELETED ? DELETED_LINE : EXISTING_LINE;
        g.setColor(color);
        g.setStroke(stroke(edge.status == Status.DELETED, edge.status == Status.EXISTING ? 1.2f : 2.2f));
        // Property lines are drawn by paintPropertyLine since 0.9.27.
        // Subclass link: from the child's top to the parent's bottom, arrow at the parent.
        int x1 = to.x + to.width / 2, y1 = to.y;
        int x2 = from.x + from.width / 2, y2 = from.y + from.height;
        arrow(g, x1, y1, x2, y2);
        g.setStroke(old);
    }

    private void paintNode(Graphics2D g, OWLClass cls, Node node, Rectangle box) {
        Color fill = node.status == Status.NEW ? NEW_FILL
                : node.status == Status.DELETED ? DELETED_FILL : Color.WHITE;
        Color line = node.status == Status.NEW ? NEW_LINE
                : node.status == Status.DELETED ? DELETED_LINE
                : node.touched ? TOUCHED_LINE : EXISTING_LINE;
        g.setColor(fill);
        g.fillRoundRect(box.x, box.y, box.width, box.height, 10, 10);
        Stroke old = g.getStroke();
        g.setStroke(new BasicStroke(node.touched ? 1.8f : 1.1f));
        g.setColor(line);
        g.drawRoundRect(box.x, box.y, box.width, box.height, 10, 10);
        g.setStroke(old);
        g.setFont(getFont().deriveFont(node.touched ? Font.BOLD : Font.PLAIN, 11.5f));
        FontMetrics fm = g.getFontMetrics();
        String name = fit(shortForm(cls.getIRI()), fm, box.width - 12);
        int x = box.x + (box.width - fm.stringWidth(name)) / 2;
        int y = box.y + (box.height + fm.getAscent() - fm.getDescent()) / 2;
        g.setColor(node.status == Status.EXISTING && !node.touched ? UiUtils.MUTED : new Color(32, 42, 52));
        g.drawString(name, x, y);
        if (node.status == Status.DELETED) {
            g.setColor(DELETED_LINE);
            g.drawLine(x - 2, y - fm.getAscent() / 2 + 1, x + fm.stringWidth(name) + 2, y - fm.getAscent() / 2 + 1);
        }
    }

    private static Stroke stroke(boolean dashed, float width) {
        return dashed
                ? new BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{6f, 4f}, 0f)
                : new BasicStroke(width);
    }

    /** Since 0.9.27: one property line (a curve when several share two classes) and where its label goes. */
    private static final class PropertyDraw {
        final Edge edge;
        final java.awt.geom.Point2D p1;
        final java.awt.geom.Point2D control;
        final java.awt.geom.Point2D p2;
        final String text;
        final Rectangle label;

        PropertyDraw(Edge edge, java.awt.geom.Point2D p1, java.awt.geom.Point2D control,
                     java.awt.geom.Point2D p2, String text, Rectangle label) {
            this.edge = edge;
            this.p1 = p1;
            this.control = control;
            this.p2 = p2;
            this.text = text;
            this.label = label;
        }
    }

    private static final int PARALLEL_GAP = 22;
    private static final int LABEL_STEP = 13;

    private List<PropertyDraw> propertyGeometry(Graph g, Layout at, FontMetrics fm, int width) {
        Map<String, List<Edge>> pairs = new LinkedHashMap<>();
        for (Edge edge : g.edges) {
            if (!edge.property || !at.boxes.containsKey(edge.from) || !at.boxes.containsKey(edge.to)) continue;
            String a = edge.from.getIRI().toString();
            String b = edge.to.getIRI().toString();
            pairs.computeIfAbsent(a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a, k -> new ArrayList<>()).add(edge);
        }
        // Boxes (with the legend and the "Not linked" caption) must never be covered; labels preferably not.
        List<Rectangle> blocked = new ArrayList<>();
        blocked.add(new Rectangle(0, 0, Math.max(width, 1), MARGIN + LEGEND_H - 4));
        if (at.looseLabelY > 0) blocked.add(new Rectangle(MARGIN, at.looseLabelY - fm.getAscent(), 260, fm.getHeight()));
        for (Rectangle box : at.boxes.values()) {
            Rectangle grown = new Rectangle(box);
            grown.grow(3, 3);
            blocked.add(grown);
        }
        List<Rectangle> taken = new ArrayList<>();
        List<PropertyDraw> out = new ArrayList<>();
        for (List<Edge> group : pairs.values()) {
            for (int i = 0; i < group.size(); i++) {
                Edge edge = group.get(i);
                Rectangle from = at.boxes.get(edge.from);
                Rectangle to = at.boxes.get(edge.to);
                java.awt.geom.Point2D p1;
                java.awt.geom.Point2D p2;
                java.awt.geom.Point2D control;
                double nx;
                double ny;
                if (edge.from.equals(edge.to)) {
                    // Domain and range are the same class: a small loop above it (not into its neighbour).
                    double cx = from.getCenterX() + 22;
                    p1 = new java.awt.geom.Point2D.Double(cx - 12, from.y);
                    p2 = new java.awt.geom.Point2D.Double(cx + 12, from.y);
                    control = new java.awt.geom.Point2D.Double(cx, from.y - 44 - PARALLEL_GAP * i);
                    nx = 0;
                    ny = -1;
                } else {
                    int x1 = from.x + from.width, y1 = from.y + from.height / 2;
                    int x2 = to.x, y2 = to.y + to.height / 2;
                    if (to.x < from.x) { x1 = from.x; x2 = to.x + to.width; }
                    if (Math.abs(from.y - to.y) > 4 && Math.abs(from.x - to.x) < BOX_W) {
                        x1 = from.x + from.width / 2; y1 = from.y + (to.y > from.y ? from.height : 0);
                        x2 = to.x + to.width / 2; y2 = to.y + (to.y > from.y ? 0 : to.height);
                    }
                    p1 = new java.awt.geom.Point2D.Double(x1, y1);
                    p2 = new java.awt.geom.Point2D.Double(x2, y2);
                    // The side is fixed per pair of classes (not per direction), so lines both ways part too.
                    boolean canonical = edge.from.getIRI().toString().compareTo(edge.to.getIRI().toString()) <= 0;
                    double dx = (canonical ? x2 - x1 : x1 - x2);
                    double dy = (canonical ? y2 - y1 : y1 - y2);
                    double length = Math.max(1, Math.hypot(dx, dy));
                    nx = -dy / length;
                    ny = dx / length;
                    double offset = (i - (group.size() - 1) / 2.0) * PARALLEL_GAP;
                    control = new java.awt.geom.Point2D.Double((x1 + x2) / 2.0 + nx * offset * 2,
                            (y1 + y2) / 2.0 + ny * offset * 2);
                    // A line that would run through another box bows out further, on either side, until clear.
                    for (int bow = 1; bow <= 6 && crossesBoxes(p1, control, p2, at, edge); bow++) {
                        double more = offset + (bow % 2 == 1 ? 1 : -1) * ((bow + 1) / 2) * 36;
                        control = new java.awt.geom.Point2D.Double((x1 + x2) / 2.0 + nx * more * 2,
                                (y1 + y2) / 2.0 + ny * more * 2);
                    }
                }
                String text = fit(edge.label, fm, 120);
                Rectangle label = placeLabel(p1, control, p2, fm.stringWidth(text) + 4, fm.getHeight(), nx, ny,
                        blocked, taken, width);
                taken.add(label);
                out.add(new PropertyDraw(edge, p1, control, p2, text, label));
            }
        }
        return out;
    }

    /** True when the curve passes through a box other than its own two. */
    private static boolean crossesBoxes(java.awt.geom.Point2D p1, java.awt.geom.Point2D c, java.awt.geom.Point2D p2,
                                        Layout at, Edge edge) {
        for (Map.Entry<OWLClass, Rectangle> box : at.boxes.entrySet()) {
            if (box.getKey().equals(edge.from) || box.getKey().equals(edge.to)) continue;
            Rectangle inner = new Rectangle(box.getValue());
            inner.grow(-2, -2);
            for (int k = 1; k < 24; k++) {
                double t = k / 24.0;
                double x = (1 - t) * (1 - t) * p1.getX() + 2 * (1 - t) * t * c.getX() + t * t * p2.getX();
                double y = (1 - t) * (1 - t) * p1.getY() + 2 * (1 - t) * t * c.getY() + t * t * p2.getY();
                if (inner.contains(x, y)) return true;
            }
        }
        return false;
    }

    /** Since 0.9.27, for the tests: property lines that run through a box other than their own two. */
    int propertyLinesThroughBoxes(int width) {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setFont(getFont().deriveFont(10.5f));
            Layout at = layoutFor(width);
            int crossing = 0;
            for (PropertyDraw draw : propertyGeometry(currentGraph(), at, g.getFontMetrics(), width)) {
                if (crossesBoxes(draw.p1, draw.control, draw.p2, at, draw.edge)) crossing++;
            }
            return crossing;
        } finally {
            g.dispose();
        }
    }

    /**
     * The first spot that covers no box and no label placed so far: along the line (middle first), then stepping
     * across it and sideways. When nothing is free, the middle.
     */
    private static Rectangle placeLabel(java.awt.geom.Point2D p1, java.awt.geom.Point2D control, java.awt.geom.Point2D p2,
                                        int w, int h, double nx, double ny, List<Rectangle> blocked,
                                        List<Rectangle> taken, int width) {
        boolean flat = Math.abs(nx) < 0.2 && Math.abs(ny) < 0.2;
        double ax = flat ? 0 : nx;
        double ay = flat ? 1 : ny;
        Rectangle first = null;
        Rectangle best = null;
        int bestScore = Integer.MAX_VALUE;
        for (int step = 0; step < 21; step++) {
            int k = (step + 1) / 2 * (step % 2 == 0 ? 1 : -1);
            for (double t : new double[]{0.5, 0.38, 0.62, 0.27, 0.73}) {
                double x = (1 - t) * (1 - t) * p1.getX() + 2 * (1 - t) * t * control.getX() + t * t * p2.getX();
                double y = (1 - t) * (1 - t) * p1.getY() + 2 * (1 - t) * t * control.getY() + t * t * p2.getY();
                for (int shift : new int[]{0, -w / 2 - 4, w / 2 + 4}) {
                    Rectangle candidate = new Rectangle((int) Math.round(x + ax * k * LABEL_STEP - w / 2.0 + shift),
                            (int) Math.round(y + ay * k * LABEL_STEP - h / 2.0), w, h);
                    if (first == null) first = candidate;
                    boolean inside = candidate.x >= 2 && candidate.y >= 0 && candidate.x + candidate.width <= width - 2;
                    if (!inside) continue;
                    int boxes = 0;
                    for (Rectangle other : blocked) if (other.intersects(candidate)) boxes++;
                    int labels = 0;
                    for (Rectangle other : taken) if (other.intersects(candidate)) labels++;
                    if (boxes == 0 && labels == 0) return candidate;
                    // Least bad: covering a class name counts ten times more than touching a label.
                    int score = boxes * 10 + labels;
                    if (score < bestScore) {
                        bestScore = score;
                        best = candidate;
                    }
                }
            }
        }
        return best != null ? best : first;
    }

    private void paintPropertyLine(Graphics2D g, PropertyDraw draw) {
        Stroke old = g.getStroke();
        g.setColor(PROPERTY_LINE);
        g.setStroke(stroke(draw.edge.status == Status.DELETED, draw.edge.status == Status.EXISTING ? 1.2f : 2.2f));
        g.draw(new java.awt.geom.QuadCurve2D.Double(draw.p1.getX(), draw.p1.getY(), draw.control.getX(),
                draw.control.getY(), draw.p2.getX(), draw.p2.getY()));
        double angle = Math.atan2(draw.p2.getY() - draw.control.getY(), draw.p2.getX() - draw.control.getX());
        AffineTransform transform = g.getTransform();
        g.translate(draw.p2.getX(), draw.p2.getY());
        g.rotate(angle);
        g.fillPolygon(new int[]{0, -9, -9}, new int[]{0, -4, 4}, 3);
        g.setTransform(transform);
        g.setStroke(old);
    }

    private void paintPropertyLabel(Graphics2D g, PropertyDraw draw) {
        FontMetrics fm = g.getFontMetrics();
        g.setColor(Color.WHITE);
        g.fillRect(draw.label.x, draw.label.y, draw.label.width, draw.label.height);
        g.setColor(PROPERTY_LINE);
        g.drawString(draw.text, draw.label.x + 2, draw.label.y + fm.getAscent());
    }

    /**
     * Since 0.9.27, for the tests: property labels that cover a box or another label at {@code width},
     * with the font the graph paints them in.
     */
    int overlappingLabels(int width) {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setFont(getFont().deriveFont(10.5f));
            Layout at = layoutFor(width);
            List<PropertyDraw> draws = propertyGeometry(currentGraph(), at, g.getFontMetrics(), width);
            int overlaps = 0;
            for (int i = 0; i < draws.size(); i++) {
                Rectangle label = draws.get(i).label;
                boolean hit = false;
                for (Rectangle box : at.boxes.values()) hit |= box.intersects(label);
                for (int j = 0; j < i; j++) hit |= draws.get(j).label.intersects(label);
                hit |= label.y < MARGIN + LEGEND_H - 4 || label.x < 0 || label.x + label.width > width;
                if (hit) overlaps++;
            }
            return overlaps;
        } finally {
            g.dispose();
        }
    }

    private static void arrow(Graphics2D g, int x1, int y1, int x2, int y2) {
        g.drawLine(x1, y1, x2, y2);
        double angle = Math.atan2(y2 - y1, x2 - x1);
        AffineTransform old = g.getTransform();
        g.translate(x2, y2);
        g.rotate(angle);
        g.fillPolygon(new int[]{0, -9, -9}, new int[]{0, -4, 4}, 3);
        g.setTransform(old);
    }

    private static String fit(String text, FontMetrics fm, int width) {
        if (fm.stringWidth(text) <= width) return text;
        String cut = text;
        while (cut.length() > 1 && fm.stringWidth(cut + "…") > width) cut = cut.substring(0, cut.length() - 1);
        return cut + "…";
    }

    private static String shortForm(IRI iri) {
        String value = iri == null ? "" : iri.toString();
        int cut = Math.max(value.lastIndexOf('#'), value.lastIndexOf('/'));
        return cut >= 0 && cut < value.length() - 1 ? value.substring(cut + 1) : value;
    }

    // ------------------------------------------------------------------ Scrollable

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
        return 16;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
        return orientation == SwingConstants.VERTICAL ? visible.height : visible.width;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return false;
    }

    // ------------------------------------------------------------------ model

    private static final class Node {
        final Status status;
        final boolean touched;

        Node(Status status, boolean touched) {
            this.status = status;
            this.touched = touched;
        }
    }

    private static final class Edge {
        final OWLClass from;
        final OWLClass to;
        final String label;
        final Status status;
        final boolean property;

        Edge(OWLClass from, OWLClass to, String label, Status status, boolean property) {
            this.from = from;
            this.to = to;
            this.label = label;
            this.status = status;
            this.property = property;
        }
    }

    private static final class Graph {
        final Map<OWLClass, Node> nodes = new LinkedHashMap<>();
        final List<Edge> edges = new ArrayList<>();
        boolean truncated;

        boolean has(OWLClass cls) {
            return nodes.containsKey(cls);
        }

        void addNode(OWLClass cls, Status status, boolean touched) {
            if (nodes.containsKey(cls)) return;
            if (nodes.size() >= MAX_NODES) {
                truncated = true;
                return;
            }
            nodes.put(cls, new Node(status, touched));
        }

        /** An ontology link, unless the changes remove it (then it is already drawn red). */
        void addExistingEdge(OWLClass parent, OWLClass child) {
            if (!has(parent) || !has(child)) return;
            for (Edge edge : edges) {
                if (!edge.property && edge.from.equals(parent) && edge.to.equals(child)) return;
            }
            Status status = nodes.get(child).status == Status.DELETED || nodes.get(parent).status == Status.DELETED
                    ? Status.DELETED : Status.EXISTING;
            edges.add(new Edge(parent, child, "", status, false));
        }
    }

    private static final class Layout {
        final Map<OWLClass, Rectangle> boxes = new HashMap<>();
        int height;
        /** Where the "Not linked" band's label goes; -1 when there is none. */
        int looseLabelY = -1;
    }
}
