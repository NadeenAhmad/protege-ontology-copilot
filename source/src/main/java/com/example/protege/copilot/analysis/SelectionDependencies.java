package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;

import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps a reviewed selection self-contained.
 *
 * <p>Each new entity is declared in its own row and used by the axiom rows after it.
 * Unticking only the declaration would apply axioms that refer to an undeclared entity:
 * an OWL 2 DL violation, and a nameless entity in Protégé. So unticking a declaration
 * also unticks the rows that use it, and ticking a row also ticks the declarations it
 * needs. Entities the target ontology (or its imports) already has are never
 * dependencies.</p>
 */
public final class SelectionDependencies {

    /** The rows to toggle together with the one the user clicked, and why. */
    public static final class Linked {
        private final List<ProposedChange> rows;
        private final Set<OWLEntity> entities;

        private Linked(List<ProposedChange> rows, Set<OWLEntity> entities) {
            this.rows = Collections.unmodifiableList(rows);
            this.entities = Collections.unmodifiableSet(entities);
        }

        public List<ProposedChange> rows() {
            return rows;
        }

        /** The entities whose declarations link the rows. */
        public Set<OWLEntity> entities() {
            return entities;
        }

        public boolean isEmpty() {
            return rows.isEmpty();
        }
    }

    private SelectionDependencies() { }

    /** Unticking {@code row}: the ticked rows that use an entity no other ticked row declares. */
    public static Linked dependents(ChangeProposal proposal, ProposedChange row) {
        Set<OWLEntity> existing = existingEntities(proposal);
        List<ProposedChange> off = new ArrayList<>();
        off.add(row);
        List<ProposedChange> result = new ArrayList<>();
        Set<OWLEntity> via = new LinkedHashSet<>();
        Deque<ProposedChange> pending = new ArrayDeque<>();
        pending.add(row);
        while (!pending.isEmpty()) {
            ProposedChange removed = pending.poll();
            for (OWLEntity entity : declared(removed)) {
                if (existing.contains(entity) || declaredByTicked(proposal, entity, off)) {
                    continue;
                }
                for (ProposedChange other : proposal.changes()) {
                    if (other.isSelected() && !off.contains(other) && used(other).contains(entity)) {
                        off.add(other);
                        result.add(other);
                        via.add(entity);
                        pending.add(other);
                    }
                }
            }
        }
        return new Linked(result, via);
    }

    /** Ticking {@code row}: the unticked rows that declare an entity it uses. */
    public static Linked prerequisites(ChangeProposal proposal, ProposedChange row) {
        Set<OWLEntity> existing = existingEntities(proposal);
        List<ProposedChange> on = new ArrayList<>();
        on.add(row);
        List<ProposedChange> result = new ArrayList<>();
        Set<OWLEntity> via = new LinkedHashSet<>();
        Deque<ProposedChange> pending = new ArrayDeque<>();
        pending.add(row);
        while (!pending.isEmpty()) {
            ProposedChange added = pending.poll();
            for (OWLEntity entity : used(added)) {
                if (existing.contains(entity) || isDeclaredBy(entity, proposal, on)) {
                    continue;
                }
                for (ProposedChange other : proposal.changes()) {
                    if (!other.isSelected() && !on.contains(other) && declared(other).contains(entity)) {
                        on.add(other);
                        result.add(other);
                        via.add(entity);
                        pending.add(other);
                        break;
                    }
                }
            }
        }
        return new Linked(result, via);
    }

    /** Entities declared by a row's added axioms. */
    public static Set<OWLEntity> declared(ProposedChange row) {
        Set<OWLEntity> entities = new LinkedHashSet<>();
        for (OWLAxiom axiom : addedAxioms(row)) {
            if (axiom instanceof OWLDeclarationAxiom) {
                entities.add(((OWLDeclarationAxiom) axiom).getEntity());
            }
        }
        return entities;
    }

    /** Non-built-in entities a row's added axioms use without declaring them itself. */
    public static Set<OWLEntity> used(ProposedChange row) {
        Set<OWLEntity> entities = new LinkedHashSet<>();
        for (OWLAxiom axiom : addedAxioms(row)) {
            if (axiom instanceof OWLDeclarationAxiom) {
                continue;
            }
            for (OWLEntity entity : axiom.getSignature()) {
                if (!entity.isBuiltIn()) {
                    entities.add(entity);
                }
            }
        }
        entities.removeAll(declared(row));
        return entities;
    }

    private static List<OWLAxiom> addedAxioms(ProposedChange row) {
        List<OWLAxiom> axioms = new ArrayList<>();
        for (OWLOntologyChange change : row.ontologyChanges()) {
            if (change instanceof AddAxiom) {
                axioms.add(((AddAxiom) change).getAxiom());
            }
        }
        return axioms;
    }

    private static boolean declaredByTicked(ChangeProposal proposal, OWLEntity entity,
                                            List<ProposedChange> off) {
        for (ProposedChange other : proposal.changes()) {
            if (other.isSelected() && !off.contains(other) && declared(other).contains(entity)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDeclaredBy(OWLEntity entity, ChangeProposal proposal,
                                        List<ProposedChange> on) {
        for (ProposedChange other : proposal.changes()) {
            if ((other.isSelected() || on.contains(other)) && declared(other).contains(entity)) {
                return true;
            }
        }
        return false;
    }

    /** The primitive signature API works on every OWLAPI 4.5 build Protégé 5.6 ships. */
    private static Set<OWLEntity> existingEntities(ChangeProposal proposal) {
        Set<OWLEntity> entities = new LinkedHashSet<>();
        OWLOntology target = proposal.targetOntology();
        for (OWLOntology ontology : target.getImportsClosure()) {
            entities.addAll(ontology.getSignature());
        }
        return entities;
    }
}
