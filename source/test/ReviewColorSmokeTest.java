package com.example.protege.copilot.ui;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;

public class ReviewColorSmokeTest {
  private static void check(boolean b, String msg) { if (!b) throw new AssertionError(msg); }
  private static void labels(Component root, StringBuilder out) {
    if (root instanceof JLabel) out.append(((JLabel)root).getText()).append(';');
    if (root instanceof Container) for (Component c : ((Container)root).getComponents()) labels(c,out);
  }
  private static Color color(JTable table,int row,int col) {
    return table.prepareRenderer(table.getCellRenderer(row,col),row,col).getBackground();
  }
  public static void main(String[] args) throws Exception {
    System.setProperty("java.awt.headless","true");
    SwingUtilities.invokeAndWait(() -> {
      try {
        ProposedChange a = new ProposedChange(ProposedChange.Kind.ADD,"New class","","Class A","Declaration(A)",Collections.singletonList(new OWLOntologyChange()));
        ProposedChange r = new ProposedChange(ProposedChange.Kind.REMOVE,"Remove class","Class B","","Remove(B)",Collections.singletonList(new OWLOntologyChange()));
        ProposedChange m = new ProposedChange(ProposedChange.Kind.MODIFY,"Change label","old","new","Label(new)",Collections.singletonList(new OWLOntologyChange()));
        ChangeProposal proposal = new ChangeProposal("Review","", "Test", "", "", new OWLOntology(){}, Arrays.asList(a,r,m));
        ChangePreviewPanel panel = new ChangePreviewPanel();
        panel.setProposal(proposal);
        Field f = ChangePreviewPanel.class.getDeclaredField("table"); f.setAccessible(true);
        JTable table = (JTable)f.get(panel);
        check(table.getRowCount()==3, "3 rows");
        Color green = color(table,0,1), red = color(table,1,1), amber = color(table,2,1);
        check(green.getGreen()>green.getRed(), "addition green: "+green);
        check(red.getRed()>red.getGreen(), "deletion red: "+red);
        check(amber.getRed()>amber.getBlue(), "modification amber: "+amber);
        check(color(table,0,0).equals(green),"checkbox column uses same addition background");
        table.getModel().setValueAt(false,0,0);
        check(!a.isSelected() && proposal.selectedRowCount()==2 && proposal.selectedOntologyChanges().size()==2,"untick excludes change");
        check(!proposal.selectedFormalSyntax().contains("Declaration(A)"),"unticked formal syntax excluded");
        Color gray = color(table,0,1);
        check(Math.abs(gray.getRed()-gray.getGreen())<4,"unticked gray: "+gray);
        table.setRowSelectionInterval(1,1);
        Color selectedRed = color(table,1,1);
        check(selectedRed.getRed()>selectedRed.getGreen(),"selected delete retains red");
        table.setSize(650,260);
        Rectangle rect = table.getCellRect(1,1,true);
        MouseEvent hover = new MouseEvent(table,MouseEvent.MOUSE_MOVED,System.currentTimeMillis(),0,rect.x+8,rect.y+8,0,false);
        String tooltip = table.getToolTipText(hover);
        check(tooltip!=null && tooltip.contains("Deletion") && tooltip.contains("included in Apply"),"row tooltip: "+tooltip);
        StringBuilder texts=new StringBuilder(); labels(panel,texts);
        check(texts.toString().contains("Addition") && texts.toString().contains("Deletion") && texts.toString().contains("Unchecked = not applied"),"legend: "+texts);
        System.out.println("REVIEW COLOR SMOKE TEST PASSED");
        System.out.println("Add "+green+" Remove "+red+" Modify "+amber+" Unchecked "+gray);
      } catch (Exception e) { throw new RuntimeException(e); }
    });
  }
}
