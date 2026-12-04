package com.example.protege.copilot.model;

import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * A complete, reviewable ontology edit proposed by the Copilot.
 *
 * <p>This is the boundary between generation/analysis and mutation. Producers
 * may create proposals in different ways, but Protégé is only mutated after the
 * user reviews this object and explicitly applies selected rows.</p>
 */
public final class ChangeProposal {

    private final String title;
    private final String explanation;
    private final String provenance;
    private final String method;
    private final String model;
    private final OWLOntology targetOntology;
    private final List<ProposedChange> changes;
    private final List<String> validationWarnings;
    private final List<String> blockingIssues;
    private final boolean autoRepairExhausted;

    /** Existing producers use this constructor and receive no extra validation messages. */
    public ChangeProposal(String title,
                          String explanation,
                          String provenance,
                          String method,
                          String model,
                          OWLOntology targetOntology,
                          List<ProposedChange> changes) {
        this(title, explanation, provenance, method, model, targetOntology, changes,
                Collections.emptyList(), Collections.emptyList());
    }

    /** Phase-5 constructor for proposals that carry deterministic quality checks. */
    public ChangeProposal(String title,
                          String explanation,
                          String provenance,
                          String method,
                          String model,
                          OWLOntology targetOntology,
                          List<ProposedChange> changes,
                          List<String> validationWarnings,
                          List<String> blockingIssues) {
        this(title, explanation, provenance, method, model, targetOntology, changes,
                validationWarnings, blockingIssues, false);
    }

    /** Allows a consciously warned review of parseable NeOn-GPT output after two failed repairs. */
    public ChangeProposal(String title, String explanation, String provenance,
                          String method, String model, OWLOntology targetOntology,
                          List<ProposedChange> changes, List<String> validationWarnings,
                          List<String> blockingIssues, boolean autoRepairExhausted) {
        this.autoRepairExhausted = autoRepairExhausted;
        this.title = clean(title);
        this.explanation = clean(explanation);
        this.provenance = clean(provenance);
        this.method = clean(method);
        this.model = clean(model);
        this.targetOntology = Objects.requireNonNull(targetOntology, "targetOntology");
        this.changes = Collections.unmodifiableList(
                new ArrayList<>(Objects.requireNonNull(changes, "changes")));
        this.validationWarnings = immutableClean(validationWarnings);
        this.blockingIssues = immutableClean(blockingIssues);
    }

    public String title() {
        return title;
    }

    public String explanation() {
        return explanation;
    }

    public String provenance() {
        return provenance;
    }

    public String method() {
        return method;
    }

    public String model() {
        return model;
    }

    public OWLOntology targetOntology() {
        return targetOntology;
    }

    public List<ProposedChange> changes() {
        return changes;
    }

    public List<String> validationWarnings() {
        return validationWarnings;
    }

    public List<String> blockingIssues() {
        return blockingIssues;
    }

    public boolean autoRepairExhausted() { return autoRepairExhausted; }

    public boolean hasBlockingIssues() {
        return !blockingIssues.isEmpty();
    }

    public boolean hasValidationWarnings() {
        return !validationWarnings.isEmpty();
    }

    public int selectedRowCount() {
        int count = 0;
        for (ProposedChange change : changes) {
            if (change.isSelected()) {
                count++;
            }
        }
        return count;
    }

    public int selectedOwlChangeCount() {
        int count = 0;
        for (ProposedChange change : changes) {
            if (change.isSelected()) {
                count += change.owlChangeCount();
            }
        }
        return count;
    }

    public List<OWLOntologyChange> selectedOntologyChanges() {
        List<OWLOntologyChange> selected = new ArrayList<>();
        for (ProposedChange change : changes) {
            if (change.isSelected()) {
                selected.addAll(change.ontologyChanges());
            }
        }
        return selected;
    }

    public String selectedFormalSyntax() {
        StringBuilder text = new StringBuilder();
        for (ProposedChange change : changes) {
            if (!change.isSelected() || change.formalSyntax().isEmpty()) {
                continue;
            }
            if (text.length() > 0) {
                text.append("\n\n");
            }
            text.append("# ").append(change.summary()).append('\n')
                    .append(change.formalSyntax());
        }
        return text.toString();
    }

    private static List<String> immutableClean(List<String> values) {
        List<String> cleaned = new ArrayList<>();
        if (values != null) {
            for (String value : values) {
                String item = clean(value);
                if (!item.isEmpty()) {
                    cleaned.add(item);
                }
            }
        }
        return Collections.unmodifiableList(cleaned);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
