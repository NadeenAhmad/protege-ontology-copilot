package com.example.protege.copilot.verification;

import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.RemoveAxiom;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Phase 5 controlled correction proposals. The caller supplies a justified, concrete
 * OWL axiom edit associated with a current verification finding; this planner does
 * NOT infer repairs from unstructured OOPS! text or perform any ontology mutation.
 *
 * All generated correction rows are UNSELECTED by default and cannot be submitted
 * as an automatic fix. Phase 6 connects the resulting proposal to Change Preview.
 */
public final class VerificationCorrectionPlanner {
    private VerificationCorrectionPlanner() { }

    public enum Operation { ADD, REMOVE }

    /** An explicit expert/author-specified candidate, NOT an automatically trusted fix. */
    public static final class Edit {
        private final Operation operation;
        private final String findingCategory;
        private final String findingCode;
        private final OWLAxiom axiom;
        private final String rationale;

        public Edit(Operation operation, String findingCategory, String findingCode,
                    OWLAxiom axiom, String rationale) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.findingCategory = required(findingCategory, "Finding category");
            this.findingCode = required(findingCode, "Finding code");
            this.axiom = Objects.requireNonNull(axiom, "axiom");
            this.rationale = required(rationale, "Correction rationale");
        }
        public Operation operation() { return operation; }
        public String findingCategory() { return findingCategory; }
        public String findingCode() { return findingCode; }
        public OWLAxiom axiom() { return axiom; }
        public String rationale() { return rationale; }
    }

    public static final class Reverification {
        private final Owl2DlProfileVerifier.Result owl2dl;
        private final DetachedReasonerVerifier.Result reasoner;
        private final Plan plan;
        private final String verifiedFingerprint;
        private Reverification(Owl2DlProfileVerifier.Result owl2dl,
                               DetachedReasonerVerifier.Result reasoner,
                               Plan plan, String verifiedFingerprint) {
            this.owl2dl = owl2dl;
            this.reasoner = reasoner;
            this.plan = plan;
            this.verifiedFingerprint = verifiedFingerprint;
        }
        public Owl2DlProfileVerifier.Result owl2dl() { return owl2dl; }
        public DetachedReasonerVerifier.Result reasoner() { return reasoner; }
        /** A change to ANY selected candidate row makes this earlier result stale. */
        public boolean isCurrent() {
            return plan.isCurrent() && verifiedFingerprint.equals(fingerprint(plan.corrected));
        }
        /** Only a structural/logical preflight; CQ/OOPS! and human review must still rerun. */
        public boolean structuralPreflightPassed() {
            return isCurrent() && owl2dl.passed() && reasoner.verified();
        }
    }

    public static final class Plan {
        private final ChangeProposal original;
        private final ChangeProposal corrected;
        private final VerificationReviewSession review;
        private final int revision;
        private final String originalFingerprint;
        private final String reviewedFingerprint;
        private final int correctionStart;

        private Plan(ChangeProposal original, ChangeProposal corrected,
                     VerificationReviewSession review, int revision, String fingerprint,
                     String reviewedFingerprint, int correctionStart) {
            this.original = original;
            this.corrected = corrected;
            this.review = review;
            this.revision = revision;
            this.originalFingerprint = fingerprint;
            this.reviewedFingerprint = reviewedFingerprint;
            this.correctionStart = correctionStart;
        }
        public ChangeProposal proposal() { return corrected; }
        public int revision() { return revision; }
        public int correctionCount() { return corrected.changes().size() - correctionStart; }
        public boolean isCurrent() {
            return review.revision() == revision
                    && originalFingerprint.equals(fingerprint(original))
                    && reviewedFingerprint.equals(fingerprintReview(review));
        }
        public boolean hasSelectedCorrection() {
            for (int i = correctionStart; i < corrected.changes().size(); i++)
                if (corrected.changes().get(i).isSelected()) return true;
            return false;
        }
        /**
         * Rerun formal OWL 2 DL and a supplied reasoner on a DETACHED selected snapshot.
         * A missing reasoner is UNAVAILABLE, never a successful consistency check.
         * Does not authorize Apply: fresh CQ, OOPS!, and expert decisions belong to Phase 6.
         */
        public Reverification reverify(Object reasonerFactory) throws Exception {
            if (!isCurrent()) throw new IllegalStateException(
                    "Correction proposal is stale; rebuild after the ontology, selection or review changes.");
            if (!hasSelectedCorrection()) throw new IllegalStateException(
                    "Select and review a correction row before reverification.");
            String selectedFingerprint = fingerprint(corrected);
            OWLOntology snapshot = DetachedOntologySnapshot.selectedProposal(corrected);
            Owl2DlProfileVerifier.Result profile = Owl2DlProfileVerifier.check(snapshot);
            DetachedReasonerVerifier.Result reasoner = DetachedReasonerVerifier.check(reasonerFactory, snapshot);
            if (!isCurrent() || !selectedFingerprint.equals(fingerprint(corrected)))
                throw new IllegalStateException("Ontology or proposal changed during reverification.");
            return new Reverification(profile, reasoner, this, selectedFingerprint);
        }
    }

    public static Plan prepare(ChangeProposal original, VerificationReviewSession review,
                               int revision, List<Edit> edits) throws Exception {
        Objects.requireNonNull(original, "original proposal");
        Objects.requireNonNull(review, "review session");
        if (revision != review.revision() || !review.localCompleted())
            throw new IllegalStateException("Verification findings must be current and local checks completed.");
        if (edits == null || edits.isEmpty())
            throw new IllegalArgumentException("At least one explicit correction is required.");
        if (edits.size() > 100)
            throw new IllegalArgumentException("At most 100 correction rows are supported per review.");
        String stamp = fingerprint(original);
        String reviewedStamp = fingerprintReview(review);
        OWLOntology target = original.targetOntology();
        // Must use the selected proposal, never the current ontology alone.
        OWLOntology selectedSnapshot = DetachedOntologySnapshot.selectedProposal(original);
        Set<OWLAxiom> selectedAxioms = selectedSnapshot.getAxioms();
        Set<OWLAxiom> locallyAsserted = target.getAxioms();
        List<ProposedChange> rows = new ArrayList<>();
        for (ProposedChange row : original.changes()) {
            ProposedChange copy = new ProposedChange(row.kind(), row.summary(),
                    row.currentOntology(), row.proposedOntology(), row.formalSyntax(),
                    row.ontologyChanges());
            copy.setSelected(row.isSelected());
            rows.add(copy);
        }
        int correctionStart = rows.size();
        Set<OWLAxiom> seen = new HashSet<>();
        for (Edit edit : edits) {
            if (edit == null) throw new IllegalArgumentException("Null correction entry.");
            VerificationFinding finding = find(review, edit.findingCategory(), edit.findingCode());
            if (!finding.hardBlock()
                    && finding.decision() != VerificationFinding.Decision.NEEDS_CORRECTION)
                throw new IllegalStateException(
                        "Record NEEDS_CORRECTION with justification before proposing a correction.");
            if (!seen.add(edit.axiom()))
                throw new IllegalArgumentException("Conflicting or duplicate corrections to the same axiom.");
            List<OWLOntologyChange> changes = new ArrayList<>();
            ProposedChange.Kind kind;
            String summary;
            if (edit.operation() == Operation.ADD) {
                if (selectedAxioms.contains(edit.axiom()))
                    throw new IllegalArgumentException("Addition already exists in the selected snapshot.");
                kind = ProposedChange.Kind.ADD;
                summary = "Proposed correction: add axiom (" + edit.findingCode() + ")";
                changes.add(new AddAxiom(target, edit.axiom()));
            } else {
                if (!selectedAxioms.contains(edit.axiom()))
                    throw new IllegalArgumentException("Cannot remove an axiom absent from the selected snapshot.");
                if (!locallyAsserted.contains(edit.axiom()))
                    throw new IllegalArgumentException(
                            "Cannot remove imported or proposal-only axioms. Edit the owner or deselect its proposal row.");
                for (OWLOntology imported : target.getImportsClosure()) {
                    if (imported != target && imported.getAxioms().contains(edit.axiom()))
                        throw new IllegalArgumentException(
                                "Axiom is also asserted by an import; local removal cannot resolve the finding.");
                }
                kind = ProposedChange.Kind.REMOVE;
                summary = "Proposed correction: remove axiom (" + edit.findingCode() + ")";
                changes.add(new RemoveAxiom(target, edit.axiom()));
            }
            ProposedChange change = new ProposedChange(kind, summary,
                    edit.operation() == Operation.REMOVE ? edit.axiom().toString() : "Not asserted",
                    edit.operation() == Operation.ADD ? edit.axiom().toString() : "Not asserted",
                    "Finding: " + edit.findingCategory() + "/" + edit.findingCode()
                            + "\nRationale: " + edit.rationale()
                            + "\nOWL axiom: " + edit.axiom(), changes);
            change.setSelected(false); // MUST be consciously selected by a human reviewer.
            rows.add(change);
        }
        List<String> warnings = new ArrayList<>(original.validationWarnings());
        warnings.add("Candidate corrections are unchecked by default, not automatically applied. "
                + "Reverify OWL 2 DL, reasoner, CQ/OOPS!, and review decisions after selection.");
        ChangeProposal candidate = new ChangeProposal(
                original.title() + " — candidate corrections",
                original.explanation() + "\nCorrection candidates require explicit review and fresh verification.",
                original.provenance() + "\nPhase 5 candidate corrections linked to revision " + revision,
                original.method(), original.model(), target, rows,
                warnings, original.blockingIssues());
        if (!stamp.equals(fingerprint(original)) || !reviewedStamp.equals(fingerprintReview(review))
                || revision != review.revision())
            throw new IllegalStateException("Verification context changed during correction planning.");
        return new Plan(original, candidate, review, revision, stamp, reviewedStamp, correctionStart);
    }

    private static VerificationFinding find(VerificationReviewSession review, String category, String code) {
        VerificationFinding selected = null;
        for (VerificationFinding f : review.findings()) {
            if (!f.category().equals(category) || !f.code().equals(code)) continue;
            if (selected != null) throw new IllegalArgumentException("Ambiguous verification finding identity.");
            selected = f;
        }
        if (selected == null) throw new IllegalArgumentException("Finding not found in current review.");
        return selected;
    }

    /** Captures even direct edits that forgot to notify the review session. */
    private static String fingerprint(ChangeProposal proposal) {
        try {
            List<String> facts = new ArrayList<>();
            OWLOntology target = proposal.targetOntology();
            for (OWLOntology ontology : target.getImportsClosure()) {
                facts.add("ONTOLOGY " + System.identityHashCode(ontology));
                for (OWLAxiom axiom : ontology.getAxioms())
                    facts.add("AXIOM " + System.identityHashCode(ontology) + " " + axiom);
            }
            for (ProposedChange row : proposal.changes()) {
                facts.add("ROW " + row.isSelected() + " " + row.kind() + " " + row.summary());
                for (OWLOntologyChange change : row.ontologyChanges()) {
                    facts.add("CHANGE " + System.identityHashCode(change.getOntology()) + " "
                            + change.getClass().getName() + " " + change);
                    if (change instanceof AddAxiom) facts.add("ADD " + ((AddAxiom) change).getAxiom());
                    if (change instanceof RemoveAxiom) facts.add("REMOVE " + ((RemoveAxiom) change).getAxiom());
                }
            }
            return digest(facts);
        } catch (Exception ex) {
            throw new IllegalStateException("Could not fingerprint verification context", ex);
        }
    }

    private static String fingerprintReview(VerificationReviewSession review) {
        List<String> facts = new ArrayList<>();
        facts.add("REVISION " + review.revision());
        facts.add("LOCAL " + review.localCompleted());
        facts.add("OOPS " + review.oopsStatus() + " " + review.oopsDetail());
        for (VerificationFinding finding : review.findings()) {
            facts.add("FINDING " + finding.category() + " / " + finding.code()
                    + " / " + finding.title() + " / " + finding.detail()
                    + " / " + finding.hardBlock() + " / " + finding.needsExpert()
                    + " / " + finding.decision() + " / " + finding.justification());
        }
        return digest(facts);
    }

    private static String digest(List<String> facts) {
        try {
            Collections.sort(facts);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (String fact : facts) {
                md.update(fact.getBytes(StandardCharsets.UTF_8));
                md.update((byte) '\n');
            }
            byte[] bytes = md.digest();
            StringBuilder hex = new StringBuilder();
            for (byte b : bytes) hex.append(String.format("%02x", b & 0xff));
            return hex.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("Could not fingerprint review context", ex);
        }
    }

    private static String required(String text, String name) {
        if (text == null || text.trim().isEmpty())
            throw new IllegalArgumentException(name + " must be provided.");
        return text.trim();
    }
}
