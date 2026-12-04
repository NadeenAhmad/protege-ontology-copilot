package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;
import com.example.protege.copilot.ui.ManchesterRenderer;

import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAnnotationProperty;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLSubClassOfAxiom;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLDataProperty;
import org.semanticweb.owlapi.model.OWLDatatype;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.RemoveAxiom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.HashSet;
import java.util.Set;

/** Converts the constrained LLM edit plan into reviewable OWLAPI changes. */
public final class DirectEditProposalBuilder {

    private DirectEditProposalBuilder() {
    }

    /** Since 0.9.33: the language tag for labels and comments of new entities ("" = none), for one build. */
    private static final ThreadLocal<String> NEW_LABEL_LANGUAGE = ThreadLocal.withInitial(() -> "");

    /**
     * Since 0.9.33: as {@link #build(DirectEditPlanner.Plan, OWLOntology, OWLDataFactory, String, String, String,
     * String)}, with step 1's label language ("de"): labels and comments of new classes and properties get that tag.
     */
    public static ChangeProposal build(DirectEditPlanner.Plan plan, OWLOntology ontology, OWLDataFactory factory,
                                       String namespace, String model, String userRequest, String selectedClassIri,
                                       String newLabelLanguage) {
        NEW_LABEL_LANGUAGE.set(newLabelLanguage == null || "en".equals(newLabelLanguage) ? "" : newLabelLanguage);
        try {
            return build(plan, ontology, factory, namespace, model, userRequest, selectedClassIri);
        } finally {
            NEW_LABEL_LANGUAGE.remove();
        }
    }

    /** A label or comment of a new entity, with the label language when one is set. */
    private static org.semanticweb.owlapi.model.OWLLiteral newText(OWLDataFactory factory, String text) {
        String lang = NEW_LABEL_LANGUAGE.get();
        return lang.isEmpty() ? factory.getOWLLiteral(text) : factory.getOWLLiteral(text, lang);
    }

    public static ChangeProposal build(DirectEditPlanner.Plan plan,
                                       OWLOntology ontology,
                                       OWLDataFactory factory,
                                       String namespace,
                                       String model,
                                       String userRequest,
                                       String selectedClassIri) {
        List<ProposedChange> rows = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        Set<String> plannedNewEntities = new HashSet<>();

        for (DirectEditPlanner.Operation rawOp : prepare(plan.operations(), ontology, namespace, userRequest)) {
            try {
                DirectEditPlanner.Operation op = normaliseOperation(
                        rawOp, ontology, factory, userRequest, selectedClassIri);
                validatePlanLevel(op, namespace, plannedNewEntities);
                ProposedChange row = translate(op, ontology, factory, namespace,
                        userRequest, selectedClassIri);
                if (row != null) {
                    rows.add(row);
                } else {
                    rejected.add(op.type() + ": no effective change");
                }
            } catch (IllegalArgumentException e) {
                rejected.add(rawOp.type() + ": " + e.getMessage());
            }
        }

        // Conversational edits are treated as one requested plan. Applying a partial plan
        // (for example 2 of 3 requested subclasses) can silently change the user's intent,
        // so fail the whole proposal if any operation is unsafe or ineffective.
        if (!rejected.isEmpty()) {
            throw new IllegalArgumentException("I couldn't do all of that safely:\n• "
                    + String.join("\n• ", rejected)
                    + "\n\nTell me a bit more (for example which class you mean) and I'll try again.");
        }
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("The model proposed no supported ontology changes.");
        }

        StringBuilder explanation = new StringBuilder();
        if (!plan.summary().isEmpty()) {
            explanation.append(plan.summary()).append("\n\n");
        }
        explanation.append("From the conversation: the model chose operations from the allowed set "
                + "(additions, deletions, labels and translations, comments, property domains and "
                + "ranges) and the Copilot turned "
                + "them into these changes. Nothing has been applied yet.");

        String provenance = "Direct conversational edit\nUser request: " + userRequest;
        return new ChangeProposal(
                "Conversational ontology changes",
                explanation.toString(),
                provenance,
                "Direct edit",
                model,
                ontology,
                rows);
    }


    // ------------------------------------------------------------------ v0.9.17: plan preparation

    /**
     * Makes a plan's references robust before each operation is checked on its own:
     * <ul>
     *   <li>a class written as a plain name (or an invented IRI) that matches exactly one existing class,
     *       by local name or label, is read as that class;</li>
     *   <li>a reference to a class created by an earlier add_class in the same plan points at that new class;
     *       "add_subclass child → new class" folds into the new class's childIris, so the existing
     *       insert-between logic moves the child and removes its old direct link, and a matching
     *       remove_subclass of that old link is dropped as already covered;</li>
     *   <li>a label or comment without a language tag takes the language the request names
     *       ("Add the English label …"), ignoring text in quotes.</li>
     * </ul>
     */
    static List<DirectEditPlanner.Operation> prepare(List<DirectEditPlanner.Operation> raw, OWLOntology ontology,
                                                     String namespace, String userRequest) {
        java.util.Map<String, Integer> newClass = new java.util.HashMap<>();
        java.util.Map<String, String> canonical = new java.util.HashMap<>();
        for (int i = 0; i < raw.size(); i++) {
            DirectEditPlanner.Operation op = raw.get(i);
            if ("add_class".equals(op.type()) && !op.name().trim().isEmpty()) {
                try {
                    String local = safeLocalName(op.name());
                    newClass.put(local.toLowerCase(Locale.ROOT), i);
                    canonical.put(local.toLowerCase(Locale.ROOT), local);
                } catch (IllegalArgumentException ignored) {
                    // left for the normal checks to report
                }
            }
        }
        List<String[]> fields = new ArrayList<>();
        List<List<String>> children = new ArrayList<>();
        for (DirectEditPlanner.Operation op : raw) {
            fields.add(new String[]{classRef(op.parentIri(), ontology, namespace, canonical),
                    classRef(op.subClassIri(), ontology, namespace, canonical),
                    classRef(op.superClassIri(), ontology, namespace, canonical)});
            List<String> kids = new ArrayList<>();
            for (String c : op.childIris()) kids.add(classRef(c, ontology, namespace, canonical));
            children.add(kids);
        }
        boolean[] drop = new boolean[raw.size()];
        for (int i = 0; i < raw.size(); i++) {
            DirectEditPlanner.Operation op = raw.get(i);
            if (!"add_subclass".equals(op.type())) continue;
            Integer target = newClassIndex(fields.get(i)[2], namespace, newClass);
            if (target != null && target != i && newClassIndex(fields.get(i)[1], namespace, newClass) == null
                    && !fields.get(i)[1].isEmpty()) {
                if (!children.get(target).contains(fields.get(i)[1])) children.get(target).add(fields.get(i)[1]);
                drop[i] = true;
            }
        }
        for (int i = 0; i < raw.size(); i++) {
            DirectEditPlanner.Operation op = raw.get(i);
            if (!"remove_subclass".equals(op.type())) continue;
            for (Integer t : newClass.values()) {
                if (fields.get(t)[0].equals(fields.get(i)[2]) && children.get(t).contains(fields.get(i)[1])) drop[i] = true;
            }
        }
        String lang = requestedLanguage(userRequest);
        List<DirectEditPlanner.Operation> out = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            if (drop[i]) continue;
            DirectEditPlanner.Operation op = raw.get(i);
            boolean annotation = op.type().equals("add_label") || op.type().equals("set_label")
                    || op.type().equals("add_comment") || op.type().equals("set_comment");
            String opLang = annotation && op.lang().isEmpty() ? lang : op.lang();
            out.add(new DirectEditPlanner.Operation(op.type(), op.name(), op.label(), op.comment(),
                    fields.get(i)[0], fields.get(i)[1], fields.get(i)[2], op.domainIri(), op.rangeIri(),
                    op.datatypeIri(), op.entityIri(), opLang, children.get(i)));
        }
        return out;
    }

    private static Integer newClassIndex(String iri, String namespace, java.util.Map<String, Integer> newClass) {
        if (iri == null || !iri.startsWith(namespace)) return null;
        return newClass.get(iri.substring(namespace.length()).toLowerCase(Locale.ROOT));
    }

    /** A class reference as the builder needs it; unchanged when it is already fine or cannot be resolved safely. */
    private static String classRef(String ref, OWLOntology ontology, String namespace, java.util.Map<String, String> canonical) {
        String text = ref == null ? "" : ref.trim();
        if (text.isEmpty()) return text;
        boolean absolute = text.startsWith("http://") || text.startsWith("https://") || text.startsWith("urn:");
        if (absolute) {
            for (OWLOntology o : importsClosure(ontology)) {
                for (OWLClass c : o.getClassesInSignature()) if (c.getIRI().toString().equals(text)) return text;
            }
        }
        String local;
        try {
            local = absolute ? localNameFromIri(text) : safeLocalName(text);
        } catch (IllegalArgumentException e) {
            return text;
        }
        String newLocal = canonical.get(local.toLowerCase(Locale.ROOT));
        if (newLocal != null) return namespace + newLocal;
        String want = local.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        OWLClass match = null;
        int found = 0;
        for (OWLOntology o : importsClosure(ontology)) {
            for (OWLClass c : o.getClassesInSignature()) {
                boolean same = rawIriFragment(c.getIRI().toString()).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "").equals(want);
                if (!same) {
                    for (OWLAnnotationAssertionAxiom ax : OwlApiCompat.annotationAssertions(o, c.getIRI())) {
                        if (ax.getProperty().isLabel() && ax.getValue() instanceof OWLLiteral
                                && ((OWLLiteral) ax.getValue()).getLiteral().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "").equals(want)) {
                            same = true;
                        }
                    }
                }
                if (same && !c.equals(match)) {
                    match = c;
                    found++;
                }
            }
        }
        return found == 1 ? match.getIRI().toString() : text;
    }

    private static final String[][] LANGUAGES = {{"english", "en"}, {"german", "de"}, {"portuguese", "pt"},
            {"french", "fr"}, {"italian", "it"}, {"spanish", "es"}, {"dutch", "nl"}, {"arabic", "ar"},
            {"chinese", "zh"}, {"japanese", "ja"}, {"russian", "ru"}, {"turkish", "tr"}, {"greek", "el"}, {"polish", "pl"}};

    /** The language a request asks for ("into German" wins; otherwise the only language named), or "". */
    static String requestedLanguage(String request) {
        if (request == null) return "";
        String text = request.toLowerCase(Locale.ROOT).replaceAll("\"[^\"]*\"|“[^”]*”|'[^']*'", " ");
        for (String[] l : LANGUAGES) {
            if (java.util.regex.Pattern.compile("\\b(into|in|to)\\s+" + l[0] + "\\b").matcher(text).find()) return l[1];
        }
        String only = "";
        for (String[] l : LANGUAGES) {
            if (java.util.regex.Pattern.compile("\\b" + l[0] + "\\b").matcher(text).find()) {
                if (!only.isEmpty()) return "";
                only = l[1];
            }
        }
        return only;
    }

    /**
     * Be forgiving about a common small-model schema mistake: when the model uses
     * add_subclass for a child IRI that does not exist yet, reinterpret it as
     * "create this new class under the existing parent".  The active ontology
     * namespace is still chosen later by addClass(), so an invented external IRI
     * never gets written directly into Protégé.
     */
    private static DirectEditPlanner.Operation normaliseOperation(
            DirectEditPlanner.Operation op,
            OWLOntology ontology,
            OWLDataFactory factory,
            String userRequest,
            String selectedClassIri) {
        if (!"add_subclass".equals(op.type()) || op.subClassIri().isEmpty()
                || op.superClassIri().isEmpty()) {
            return op;
        }

        IRI childIri = absoluteIri(op.subClassIri(), "subClassIri");
        OWLClass child = factory.getOWLClass(childIri);

        // Existing-to-existing links remain true add_subclass operations.
        if (isKnownClass(child, ontology)) {
            return op;
        }

        // If the user explicitly referred to Protégé's selected class, that
        // selection is authoritative. Do not trust a small model to reproduce
        // the parent IRI correctly.
        IRI parentIri = null;
        if (requestTargetsSelectedClass(userRequest)
                && selectedClassIri != null && !selectedClassIri.trim().isEmpty()) {
            IRI selectedIri = absoluteIri(selectedClassIri, "selectedClassIri");
            OWLClass selectedParent = factory.getOWLClass(selectedIri);
            if (isKnownClass(selectedParent, ontology)) {
                parentIri = selectedIri;
            }
        }

        // Otherwise use the parent proposed by the model, but only if it is
        // genuinely known in the active ontology or its imports closure.
        if (parentIri == null) {
            IRI proposedParentIri = absoluteIri(op.superClassIri(), "superClassIri");
            OWLClass proposedParent = factory.getOWLClass(proposedParentIri);
            if (isKnownClass(proposedParent, ontology)) {
                parentIri = proposedParentIri;
            }
        }

        if (parentIri == null) {
            return op;
        }

        String local = localNameFromIri(op.subClassIri());
        rejectPlaceholder(local, "new subclass name");
        return new DirectEditPlanner.Operation(
                "add_class",
                local,
                humanise(local),
                "",
                parentIri.toString(),
                "",
                "",
                "",
                "",
                "",
                "",
                "");
    }

    private static boolean requestTargetsSelectedClass(String request) {
        String lower = request == null ? "" : request.toLowerCase(Locale.ROOT);
        return lower.contains("selected class") || lower.contains("this class")
                || lower.contains("current class") || lower.contains("currently selected");
    }

    private static boolean isKnownClass(OWLClass cls, OWLOntology ontology) {
        // Since 0.9.36: Thing, Protégé's top class and its default selection, never appears in an
        // ontology's own axioms, so "add a subclass of the selected class / of Thing" was refused, even in an empty
        // ontology.
        if (cls.isOWLThing()) return true;
        for (OWLOntology candidate : importsClosure(ontology)) {
            if (candidate.getClassesInSignature().contains(cls)
                    || !OwlApiCompat.referencingAxioms(candidate, cls).isEmpty()
                    || !OwlApiCompat.annotationAssertions(candidate, cls.getIRI()).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static Set<OWLOntology> importsClosure(OWLOntology ontology) {
        try {
            Set<OWLOntology> closure = ontology.getOWLOntologyManager().getImportsClosure(ontology);
            return closure == null || closure.isEmpty()
                    ? Collections.singleton(ontology) : closure;
        } catch (RuntimeException e) {
            return Collections.singleton(ontology);
        }
    }

    private static String localNameFromIri(String iri) {
        String text = required(iri, "subClassIri");
        int hash = text.lastIndexOf('#');
        int slash = text.lastIndexOf('/');
        int colon = text.lastIndexOf(':');
        int cut = Math.max(hash, Math.max(slash, colon));
        String local = cut >= 0 && cut + 1 < text.length() ? text.substring(cut + 1) : text;
        return safeLocalName(required(local, "new subclass local name"));
    }

    private static ProposedChange translate(DirectEditPlanner.Operation op,
                                            OWLOntology ontology,
                                            OWLDataFactory factory,
                                            String namespace,
                                            String userRequest,
                                            String selectedClassIri) {
        switch (op.type()) {
            case "add_class":
                return addClass(op, ontology, factory, namespace);
            case "add_subclass":
                return addSubclass(op, ontology, factory);
            case "remove_subclass":
                return removeSubclass(op, ontology, factory, userRequest, selectedClassIri);
            case "move_class":
                return moveClass(op, ontology, factory, userRequest, selectedClassIri);
            case "add_object_property":
                return addObjectProperty(op, ontology, factory, namespace);
            case "add_data_property":
                return addDataProperty(op, ontology, factory, namespace);
            case "delete_entity":
                return deleteEntity(op, ontology, factory);
            case "set_domain_range":
                return setDomainRange(op, ontology, factory);
            case "set_label":
                return setAnnotation(op.entityIri(), op.label(), "label", op.lang(), true, ontology, factory);
            case "add_label":
                return setAnnotation(op.entityIri(), op.label(), "label", op.lang(), false, ontology, factory);
            case "set_comment":
                return setAnnotation(op.entityIri(), op.comment(), "comment", op.lang(), true, ontology, factory);
            case "add_comment":
                return setAnnotation(op.entityIri(), op.comment(), "comment", op.lang(), false, ontology, factory);
            default:
                throw new IllegalArgumentException("unsupported operation type");
        }
    }

    private static ProposedChange addClass(DirectEditPlanner.Operation op,
                                           OWLOntology ontology,
                                           OWLDataFactory factory,
                                           String namespace) {
        String local = safeLocalName(required(op.name(), "class name"));
        String label = op.label().isEmpty() ? humanise(local) : op.label();
        rejectPlaceholder(local, "class name");
        rejectPlaceholder(label, "class label");
        OWLClass cls = factory.getOWLClass(IRI.create(namespace + local));
        if (ontology.getClassesInSignature().contains(cls)) {
            throw new IllegalArgumentException("class already exists at " + cls.getIRI());
        }
        List<OWLOntologyChange> changes = new ArrayList<>();
        List<OWLAxiom> formalAxioms = new ArrayList<>();

        OWLAxiom declaration = factory.getOWLDeclarationAxiom(cls);
        changes.add(new AddAxiom(ontology, declaration));
        formalAxioms.add(declaration);

        OWLAxiom labelAxiom = factory.getOWLAnnotationAssertionAxiom(
                factory.getRDFSLabel(), cls.getIRI(), newText(factory, label));
        changes.add(new AddAxiom(ontology, labelAxiom));
        formalAxioms.add(labelAxiom);

        if (!op.comment().isEmpty()) {
            OWLAxiom comment = factory.getOWLAnnotationAssertionAxiom(
                    factory.getRDFSComment(), cls.getIRI(), newText(factory, op.comment()));
            changes.add(new AddAxiom(ontology, comment));
            formalAxioms.add(comment);
        }

        String proposed = "Class: " + label + "\nIRI: " + cls.getIRI();
        OWLClass parent = null;
        // Since 0.9.36: a new class "under Thing" is a top-level class (no redundant SubClassOf Thing).
        boolean underThing = !op.parentIri().isEmpty()
                && factory.getOWLClass(absoluteIri(op.parentIri(), "parentIri")).isOWLThing();
        if (!op.parentIri().isEmpty() && !underThing) {
            parent = factory.getOWLClass(absoluteIri(op.parentIri(), "parentIri"));
            requireKnownClass(parent, ontology, "parentIri");
            OWLAxiom subclass = factory.getOWLSubClassOfAxiom(cls, parent);
            changes.add(new AddAxiom(ontology, subclass));
            formalAxioms.add(subclass);
            proposed += "\nSubClassOf: " + parent.getIRI();
        }
        // A new superclass: existing classes go under it. When the new class takes a child's
        // parent, it sits between them, so the child's direct link to that parent is moved.
        List<OWLAxiom> moved = new ArrayList<>();
        for (String rawChild : op.childIris()) {
            OWLClass child = factory.getOWLClass(absoluteIri(rawChild, "childIris"));
            requireKnownClass(child, ontology, "childIris");
            if (child.equals(cls) || child.equals(parent)) {
                throw new IllegalArgumentException("a class cannot be its own superclass: " + child.getIRI());
            }
            OWLAxiom link = factory.getOWLSubClassOfAxiom(child, cls);
            changes.add(new AddAxiom(ontology, link));
            formalAxioms.add(link);
            String line = "\nSuperclass of: " + child.getIRI();
            if (parent != null) {
                for (OWLSubClassOfAxiom old : assertedNamedLink(ontology, child, parent)) {
                    changes.add(new RemoveAxiom(ontology, old));
                    moved.add(old);
                    line = "\nSuperclass of: " + child.getIRI() + " (moved from directly under "
                            + rawIriFragment(parent.getIRI().toString()) + ")";
                }
            }
            proposed += line;
        }
        String formal = renderAll(formalAxioms)
                + (moved.isEmpty() ? "" : "\nRemove axiom(s):\n" + renderAll(moved));
        return new ProposedChange(moved.isEmpty() ? ProposedChange.Kind.ADD : ProposedChange.Kind.MODIFY,
                op.childIris().isEmpty() ? "Class " + label : "Superclass " + label,
                moved.isEmpty() ? "" : "Directly under " + rawIriFragment(parent.getIRI().toString()),
                proposed,
                formal,
                changes);
    }

    private static ProposedChange addSubclass(DirectEditPlanner.Operation op,
                                              OWLOntology ontology,
                                              OWLDataFactory factory) {
        OWLClass child = factory.getOWLClass(absoluteIri(op.subClassIri(), "subClassIri"));
        OWLClass parent = factory.getOWLClass(absoluteIri(op.superClassIri(), "superClassIri"));
        requireKnownClass(child, ontology, "subClassIri");
        requireKnownClass(parent, ontology, "superClassIri");
        OWLAxiom axiom = factory.getOWLSubClassOfAxiom(child, parent);
        return oneAxiom(ProposedChange.Kind.ADD,
                "Subclass relationship",
                child.getIRI() + " SubClassOf " + parent.getIRI(),
                ontology,
                axiom);
    }

    /**
     * Remove one asserted named-class SubClassOf link from the ACTIVE ontology.
     * Imported, inferred, and anonymous-expression relationships are never edited.
     * Retain the precise OWLAPI axiom (including axiom annotations) for undo.
     * Neither named class, its declaration, nor its annotation axioms are removed.
     */
    private static ProposedChange removeSubclass(DirectEditPlanner.Operation op,
                                                 OWLOntology ontology,
                                                 OWLDataFactory factory,
                                                 String userRequest,
                                                 String selectedClassIri) {
        OWLClass child = factory.getOWLClass(absoluteIri(op.subClassIri(), "subClassIri"));
        OWLClass parent = factory.getOWLClass(absoluteIri(op.superClassIri(), "superClassIri"));
        requireKnownClass(child, ontology, "subClassIri");
        requireKnownClass(parent, ontology, "superClassIri");
        if (child.equals(parent)) {
            throw new IllegalArgumentException("child and parent cannot be the same class");
        }
        // The LLM may return a valid-looking pair of unrelated classes. Require
        // an unambiguous mention of both targets in the ORIGINAL user request.
        // "selected class" is allowed only when the current selection is the parent.
        boolean childMentioned = referencesEntity(userRequest, child, ontology);
        boolean parentMentioned = referencesEntity(userRequest, parent, ontology)
                || (requestTargetsSelectedClass(userRequest)
                    && parent.getIRI().toString().equals(selectedClassIri));
        if (!childMentioned || !parentMentioned) {
            throw new IllegalArgumentException("which link should I remove? Name the child and the "
                    + "parent, e.g. \"remove " + rawIriFragment(child.getIRI().toString()) + " from "
                    + rawIriFragment(parent.getIRI().toString()) + "\". To delete a whole class, say "
                    + "\"delete the class " + rawIriFragment(child.getIRI().toString()) + "\".");
        }

        // Compare actual asserted axioms, NOT the inferred class hierarchy.
        List<OWLSubClassOfAxiom> asserted = assertedNamedLink(ontology, child, parent);
        if (asserted.isEmpty()) {
            for (OWLOntology imported : importsClosure(ontology)) {
                if (imported != ontology && !assertedNamedLink(imported, child, parent).isEmpty()) {
                    throw new IllegalArgumentException("This SubClassOf link is asserted only in an imported "
                            + "ontology. Copilot cannot remove imported axioms from the active ontology: "
                            + child.getIRI() + " -> " + parent.getIRI());
                }
            }
            throw new IllegalArgumentException("No matching ASSERTED SubClassOf axiom exists in "
                    + "the active ontology (an inferred relationship cannot be deleted this way): "
                    + child.getIRI() + " -> " + parent.getIRI());
        }

        List<OWLOntologyChange> removals = new ArrayList<>();
        List<OWLAxiom> formal = new ArrayList<>();
        for (OWLSubClassOfAxiom assertedAxiom : asserted) {
            removals.add(new RemoveAxiom(ontology, assertedAxiom));
            formal.add(assertedAxiom);
        }
        return new ProposedChange(ProposedChange.Kind.REMOVE,
                "Subclass relationship: " + rawIriFragment(child.getIRI().toString())
                        + " -> " + rawIriFragment(parent.getIRI().toString()),
                child.getIRI() + " SubClassOf " + parent.getIRI(),
                "Remove asserted SubClassOf link only; both classes remain.",
                "Remove asserted axiom(s):\n" + renderAll(formal),
                removals);
    }

    /** Confirm both target class names/IRIs occur in the user request (not just in LLM output). */
    private static boolean referencesEntity(String request, OWLClass cls, OWLOntology ontology) {
        if (request == null || request.trim().isEmpty()) {
            return false;
        }
        String iri = cls.getIRI().toString();
        if (request.contains(iri)) {
            return true; // Fully qualified IRI disambiguates duplicate names.
        }
        if (mentionsWholeName(request, rawIriFragment(iri))
                && uniqueMentionTarget(rawIriFragment(iri), cls, ontology, false)) {
            return true;
        }
        for (OWLOntology source : importsClosure(ontology)) {
            for (OWLAnnotationAssertionAxiom annotation :
                    OwlApiCompat.annotationAssertions(source, cls.getIRI())) {
                if (annotation.getProperty().getIRI().toString().equals(
                        "http://www.w3.org/2000/01/rdf-schema#label")
                        && annotation.getValue() instanceof OWLLiteral) {
                    String label = ((OWLLiteral) annotation.getValue()).getLiteral();
                    if (mentionsWholeName(request, label)
                            && uniqueMentionTarget(label, cls, ontology, true)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static String rawIriFragment(String iri) {
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 && cut + 1 < iri.length() ? iri.substring(cut + 1) : iri;
    }

    /** Ambiguous display names must be disambiguated by an explicit full IRI. */
    private static boolean uniqueMentionTarget(String name, OWLClass wanted,
                                               OWLOntology ontology, boolean label) {
        Set<IRI> matching = new HashSet<>();
        for (OWLOntology source : importsClosure(ontology)) {
            for (OWLClass candidate : source.getClassesInSignature()) {
                if (!label) {
                    if (rawIriFragment(candidate.getIRI().toString()).equalsIgnoreCase(name)) {
                        matching.add(candidate.getIRI());
                    }
                } else {
                    for (OWLAnnotationAssertionAxiom ann :
                            OwlApiCompat.annotationAssertions(source, candidate.getIRI())) {
                        if (ann.getProperty().getIRI().toString().equals(
                                "http://www.w3.org/2000/01/rdf-schema#label")
                                && ann.getValue() instanceof OWLLiteral
                                && ((OWLLiteral) ann.getValue()).getLiteral().equalsIgnoreCase(name)) {
                            matching.add(candidate.getIRI());
                        }
                    }
                }
            }
        }
        return matching.size() == 1 && matching.contains(wanted.getIRI());
    }

    private static boolean mentionsWholeName(String text, String name) {
        if (name == null || name.trim().isEmpty()) {
            return false;
        }
        String lowerText = text.toLowerCase(Locale.ROOT);
        String lowerName = name.trim().toLowerCase(Locale.ROOT);
        int from = 0;
        int index;
        while ((index = lowerText.indexOf(lowerName, from)) >= 0) {
            int end = index + lowerName.length();
            boolean left = index == 0 || !Character.isLetterOrDigit(lowerText.charAt(index - 1));
            boolean right = end == lowerText.length() || !Character.isLetterOrDigit(lowerText.charAt(end));
            if (left && right) {
                return true;
            }
            from = index + 1;
        }
        return false;
    }

    /**
     * Since 0.9.37: moves an existing class under another one. Its asserted links to named parents
     * in the ACTIVE ontology are removed (the plugin finds them; the model doesn't have to name them) and one link to
     * the new parent is added (none for Thing: the class goes to the top level). Imported and inferred links are
     * never edited. Refused: moving Thing, a class under itself, or under one of its own subclasses (a loop).
     */
    private static ProposedChange moveClass(DirectEditPlanner.Operation op, OWLOntology ontology, OWLDataFactory factory,
                                            String userRequest, String selectedClassIri) {
        OWLClass child = factory.getOWLClass(absoluteIri(op.subClassIri(), "subClassIri"));
        OWLClass parent = factory.getOWLClass(absoluteIri(op.superClassIri(), "superClassIri"));
        requireKnownClass(child, ontology, "subClassIri");
        requireKnownClass(parent, ontology, "superClassIri");
        String childName = rawIriFragment(child.getIRI().toString());
        String parentName = parent.isOWLThing() ? "Thing" : rawIriFragment(parent.getIRI().toString());
        if (child.isOWLThing()) throw new IllegalArgumentException("Thing is the top class and can't be moved");
        // As for removing a link: what moves and where to must be in the user's words (earlier messages count, and
        // "the selected class"), so a model's guess never moves an unrelated class. The old parent needn't be named.
        boolean selectedMeant = requestTargetsSelectedClass(userRequest);
        boolean childMentioned = referencesEntity(userRequest, child, ontology)
                || (selectedMeant && child.getIRI().toString().equals(selectedClassIri));
        boolean parentMentioned = parent.isOWLThing() || referencesEntity(userRequest, parent, ontology)
                || (selectedMeant && parent.getIRI().toString().equals(selectedClassIri));
        if (!childMentioned || !parentMentioned) {
            throw new IllegalArgumentException("which class should I move, and under which class? Name both, e.g. "
                    + "\"move " + childName + " under " + parentName + "\".");
        }
        if (child.equals(parent)) throw new IllegalArgumentException("a class can't go under itself");
        if (isBelow(parent, child, ontology)) {
            throw new IllegalArgumentException(parentName + " is below " + childName + ", so " + childName
                    + " can't go under it (that would make a loop)");
        }
        List<OWLOntologyChange> changes = new ArrayList<>();
        List<OWLAxiom> removed = new ArrayList<>();
        List<OWLAxiom> added = new ArrayList<>();
        boolean alreadyThere = false;
        for (OWLAxiom axiom : ontology.getAxioms()) {
            if (!(axiom instanceof OWLSubClassOfAxiom)) continue;
            OWLSubClassOfAxiom link = (OWLSubClassOfAxiom) axiom;
            if (!child.equals(link.getSubClass()) || link.getSuperClass().isAnonymous()) continue;
            if (link.getSuperClass().equals(parent)) {
                alreadyThere = true;
                continue;
            }
            changes.add(new RemoveAxiom(ontology, link));
            removed.add(link);
        }
        if (!parent.isOWLThing() && !alreadyThere) {
            OWLAxiom link = factory.getOWLSubClassOfAxiom(child, parent);
            changes.add(new AddAxiom(ontology, link));
            added.add(link);
        }
        if (changes.isEmpty()) {
            throw new IllegalArgumentException(childName + " is already only under " + parentName);
        }
        List<OWLAxiom> all = new ArrayList<>(removed);
        all.addAll(added);
        return new ProposedChange(ProposedChange.Kind.MODIFY,
                "Move " + childName + " under " + parentName,
                removed.isEmpty() ? "(no named parent)" : renderAll(removed),
                parent.isOWLThing() ? childName + " at the top level" : child.getIRI() + " SubClassOf " + parent.getIRI(),
                "Move: remove " + removed.size() + " parent link(s), add " + added.size() + ":\n" + renderAll(all),
                changes);
    }

    /** True when {@code lower} is (asserted, transitively) a subclass of {@code upper}. */
    private static boolean isBelow(OWLClass lower, OWLClass upper, OWLOntology ontology) {
        java.util.Deque<OWLClass> todo = new java.util.ArrayDeque<>();
        Set<OWLClass> seen = new HashSet<>();
        todo.add(upper);
        while (!todo.isEmpty()) {
            OWLClass current = todo.poll();
            if (!seen.add(current)) continue;
            for (OWLOntology candidate : importsClosure(ontology)) {
                for (OWLAxiom axiom : candidate.getAxioms()) {
                    if (!(axiom instanceof OWLSubClassOfAxiom)) continue;
                    OWLSubClassOfAxiom link = (OWLSubClassOfAxiom) axiom;
                    if (link.getSuperClass().equals(current) && !link.getSubClass().isAnonymous()) {
                        OWLClass sub = link.getSubClass().asOWLClass();
                        if (sub.equals(lower)) return true;
                        todo.add(sub);
                    }
                }
            }
        }
        return false;
    }

    private static List<OWLSubClassOfAxiom> assertedNamedLink(
            OWLOntology ontology, OWLClass child, OWLClass parent) {
        List<OWLSubClassOfAxiom> result = new ArrayList<>();
        for (OWLAxiom axiom : ontology.getAxioms()) {
            if (axiom instanceof OWLSubClassOfAxiom) {
                OWLSubClassOfAxiom subclass = (OWLSubClassOfAxiom) axiom;
                if (child.equals(subclass.getSubClass()) && parent.equals(subclass.getSuperClass())) {
                    result.add(subclass);
                }
            }
        }
        return result;
    }

    private static ProposedChange addObjectProperty(DirectEditPlanner.Operation op,
                                                    OWLOntology ontology,
                                                    OWLDataFactory factory,
                                                    String namespace) {
        String local = safeLocalName(required(op.name(), "property name"));
        String label = op.label().isEmpty() ? humanise(local) : op.label();
        rejectPlaceholder(local, "property name");
        rejectPlaceholder(label, "property label");
        OWLObjectProperty property = factory.getOWLObjectProperty(IRI.create(namespace + local));
        if (ontology.getObjectPropertiesInSignature().contains(property)) {
            throw new IllegalArgumentException("object property already exists at " + property.getIRI());
        }
        OWLClass domain = factory.getOWLClass(absoluteIri(op.domainIri(), "domainIri"));
        OWLClass range = factory.getOWLClass(absoluteIri(op.rangeIri(), "rangeIri"));
        requireKnownClass(domain, ontology, "domainIri");
        requireKnownClass(range, ontology, "rangeIri");
        List<OWLAxiom> axioms = new ArrayList<>();
        axioms.add(factory.getOWLDeclarationAxiom(property));
        axioms.add(factory.getOWLAnnotationAssertionAxiom(
                factory.getRDFSLabel(), property.getIRI(), newText(factory, label)));
        axioms.add(factory.getOWLObjectPropertyDomainAxiom(property, domain));
        axioms.add(factory.getOWLObjectPropertyRangeAxiom(property, range));
        return multiAxiom(ProposedChange.Kind.ADD,
                "Object property " + label,
                "Object property: " + label + "\nIRI: " + property.getIRI()
                        + "\nDomain: " + domain.getIRI() + "\nRange: " + range.getIRI(),
                ontology, axioms);
    }

    private static ProposedChange addDataProperty(DirectEditPlanner.Operation op,
                                                  OWLOntology ontology,
                                                  OWLDataFactory factory,
                                                  String namespace) {
        String local = safeLocalName(required(op.name(), "property name"));
        String label = op.label().isEmpty() ? humanise(local) : op.label();
        rejectPlaceholder(local, "property name");
        rejectPlaceholder(label, "property label");
        OWLDataProperty property = factory.getOWLDataProperty(IRI.create(namespace + local));
        if (ontology.getDataPropertiesInSignature().contains(property)) {
            throw new IllegalArgumentException("data property already exists at " + property.getIRI());
        }
        OWLClass domain = factory.getOWLClass(absoluteIri(op.domainIri(), "domainIri"));
        requireKnownClass(domain, ontology, "domainIri");
        String datatypeIri = op.datatypeIri().isEmpty()
                ? "http://www.w3.org/2001/XMLSchema#string"
                : op.datatypeIri();
        OWLDatatype datatype = factory.getOWLDatatype(absoluteIri(datatypeIri, "datatypeIri"));
        List<OWLAxiom> axioms = new ArrayList<>();
        axioms.add(factory.getOWLDeclarationAxiom(property));
        axioms.add(factory.getOWLAnnotationAssertionAxiom(
                factory.getRDFSLabel(), property.getIRI(), newText(factory, label)));
        axioms.add(factory.getOWLDataPropertyDomainAxiom(property, domain));
        axioms.add(factory.getOWLDataPropertyRangeAxiom(property, datatype));
        return multiAxiom(ProposedChange.Kind.ADD,
                "Data property " + label,
                "Data property: " + label + "\nIRI: " + property.getIRI()
                        + "\nDomain: " + domain.getIRI() + "\nRange: " + datatype.getIRI(),
                ontology, axioms);
    }

    /**
     * Labels and comments, per language. {@code replace} (rename, set_comment) swaps the
     * values in that language; otherwise (translation, add_comment) the value is added and
     * the others are kept.
     */
    private static ProposedChange setAnnotation(String rawIri, String value, String which,
                                                String lang, boolean replace,
                                                OWLOntology ontology, OWLDataFactory factory) {
        IRI iri = absoluteIri(rawIri, "entityIri");
        requireKnownEntity(iri, ontology, "entityIri");
        String wanted = required(value, which);
        String language = lang == null ? "" : lang.trim();
        OWLAnnotationProperty property = "comment".equals(which)
                ? factory.getRDFSComment() : factory.getRDFSLabel();
        List<OWLOntologyChange> changes = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean already = false;
        for (OWLAnnotationAssertionAxiom axiom : OwlApiCompat.annotationAssertions(ontology, iri)) {
            if (!axiom.getProperty().equals(property) || !(axiom.getValue() instanceof OWLLiteral)) {
                continue;
            }
            OWLLiteral literal = (OWLLiteral) axiom.getValue();
            boolean sameLanguage = literal.getLang().equalsIgnoreCase(language);
            if (current.length() > 0) {
                current.append("; ");
            }
            current.append(literal.getLiteral())
                    .append(literal.getLang().isEmpty() ? "" : "@" + literal.getLang());
            if (sameLanguage && wanted.equals(literal.getLiteral())) {
                already = true;
            } else if (replace && sameLanguage) {
                changes.add(new RemoveAxiom(ontology, axiom));
            }
        }
        if (!already) {
            changes.add(new AddAxiom(ontology, factory.getOWLAnnotationAssertionAxiom(
                    property, iri, language.isEmpty()
                            ? factory.getOWLLiteral(wanted) : factory.getOWLLiteral(wanted, language))));
        }
        if (changes.isEmpty()) {
            return null;
        }
        String tagged = "\"" + escape(wanted) + "\"" + (language.isEmpty() ? "" : "@" + language);
        String formal = ("comment".equals(which) ? "Annotation: rdfs:comment " : "Annotation: rdfs:label ")
                + "<" + iri + "> " + tagged;
        String name = rawIriFragment(iri.toString());
        String summary = "comment".equals(which)
                ? (replace ? "Update comment of " : "Add comment to ") + name
                : replace ? "Rename " + name + (language.isEmpty() ? "" : " (" + language + ")")
                : "Add " + language + " label to " + name;
        return new ProposedChange(replace || changes.size() > 1 ? ProposedChange.Kind.MODIFY
                        : ProposedChange.Kind.ADD,
                summary,
                current.length() == 0 ? "No existing " + which : current.toString(),
                tagged,
                formal,
                changes);
    }

    /**
     * Deletes an entity the way Protégé's own Delete does: every axiom of the active
     * ontology that mentions it, and the annotations about it. Subclasses and other
     * entities stay; only their links to it go.
     */
    private static ProposedChange deleteEntity(DirectEditPlanner.Operation op,
                                               OWLOntology ontology, OWLDataFactory factory) {
        IRI iri = absoluteIri(op.entityIri(), "entityIri");
        List<OWLEntity> entities = new ArrayList<>();
        for (OWLEntity entity : ontology.getSignature()) {
            if (entity.getIRI().equals(iri) && !entity.isBuiltIn()) {
                entities.add(entity);
            }
        }
        if (entities.isEmpty()) {
            for (OWLOntology imported : importsClosure(ontology)) {
                for (OWLEntity entity : imported.getSignature()) {
                    if (entity.getIRI().equals(iri)) {
                        throw new IllegalArgumentException(rawIriFragment(iri.toString())
                                + " comes from an imported ontology, so it can't be deleted here.");
                    }
                }
            }
            throw new IllegalArgumentException("there is no " + rawIriFragment(iri.toString())
                    + " in the active ontology.");
        }
        Set<OWLAxiom> axioms = new java.util.LinkedHashSet<>();
        for (OWLEntity entity : entities) {
            axioms.addAll(OwlApiCompat.referencingAxioms(ontology, entity));
        }
        axioms.addAll(OwlApiCompat.annotationAssertions(ontology, iri));
        List<OWLOntologyChange> removals = new ArrayList<>();
        List<OWLAxiom> formal = new ArrayList<>(axioms);
        Set<String> others = new java.util.TreeSet<>();
        for (OWLAxiom axiom : axioms) {
            removals.add(new RemoveAxiom(ontology, axiom));
            if (axiom instanceof OWLSubClassOfAxiom) {
                OWLSubClassOfAxiom sub = (OWLSubClassOfAxiom) axiom;
                if (!sub.getSubClass().isAnonymous() && !sub.getSuperClass().isAnonymous()
                        && sub.getSuperClass().asOWLClass().getIRI().equals(iri)) {
                    others.add(rawIriFragment(sub.getSubClass().asOWLClass().getIRI().toString()));
                }
            }
        }
        String name = rawIriFragment(iri.toString());
        String kind = entities.get(0).getEntityType().getPrintName().toLowerCase(Locale.ROOT);
        return new ProposedChange(ProposedChange.Kind.REMOVE,
                "Delete " + kind + " " + name,
                name + ": " + axioms.size() + " axiom(s) in the active ontology",
                others.isEmpty() ? "Deleted" : "Deleted; " + String.join(", ", others)
                        + " stay" + (others.size() == 1 ? "s" : "") + " without " + name + " as parent",
                "Remove axiom(s):\n" + renderAll(formal),
                removals);
    }

    /**
     * Replaces a property's domain and/or range in the active ontology (F14). Only asserted
     * domain/range axioms of the active ontology are removed; an empty field keeps what is there.
     */
    private static ProposedChange setDomainRange(DirectEditPlanner.Operation op,
                                                 OWLOntology ontology,
                                                 OWLDataFactory factory) {
        IRI iri = absoluteIri(op.entityIri(), "entityIri");
        boolean object = false;
        boolean data = false;
        for (OWLOntology candidate : importsClosure(ontology)) {
            object |= candidate.containsObjectPropertyInSignature(iri);
            data |= candidate.containsDataPropertyInSignature(iri);
        }
        if (!object && !data) {
            throw new IllegalArgumentException("entityIri must be an existing object or data property: " + iri);
        }
        if (op.domainIri().isEmpty() && op.rangeIri().isEmpty() && op.datatypeIri().isEmpty()) {
            throw new IllegalArgumentException("say which domain or range the property should have");
        }
        List<OWLOntologyChange> changes = new ArrayList<>();
        List<OWLAxiom> added = new ArrayList<>();
        List<OWLAxiom> removed = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        StringBuilder proposed = new StringBuilder();
        if (object) {
            OWLObjectProperty property = factory.getOWLObjectProperty(iri);
            if (!op.domainIri().isEmpty()) {
                OWLClass domain = factory.getOWLClass(absoluteIri(op.domainIri(), "domainIri"));
                requireKnownClass(domain, ontology, "domainIri");
                replace(ontology, new ArrayList<OWLAxiom>(ontology.getObjectPropertyDomainAxioms(property)),
                        factory.getOWLObjectPropertyDomainAxiom(property, domain), changes, added, removed);
                proposed.append("Domain: ").append(rawIriFragment(domain.getIRI().toString())).append('\n');
            }
            if (!op.rangeIri().isEmpty()) {
                OWLClass range = factory.getOWLClass(absoluteIri(op.rangeIri(), "rangeIri"));
                requireKnownClass(range, ontology, "rangeIri");
                replace(ontology, new ArrayList<OWLAxiom>(ontology.getObjectPropertyRangeAxioms(property)),
                        factory.getOWLObjectPropertyRangeAxiom(property, range), changes, added, removed);
                proposed.append("Range: ").append(rawIriFragment(range.getIRI().toString())).append('\n');
            }
        } else {
            OWLDataProperty property = factory.getOWLDataProperty(iri);
            if (!op.domainIri().isEmpty()) {
                OWLClass domain = factory.getOWLClass(absoluteIri(op.domainIri(), "domainIri"));
                requireKnownClass(domain, ontology, "domainIri");
                replace(ontology, new ArrayList<OWLAxiom>(ontology.getDataPropertyDomainAxioms(property)),
                        factory.getOWLDataPropertyDomainAxiom(property, domain), changes, added, removed);
                proposed.append("Domain: ").append(rawIriFragment(domain.getIRI().toString())).append('\n');
            }
            String rawType = !op.datatypeIri().isEmpty() ? op.datatypeIri() : op.rangeIri();
            if (!rawType.isEmpty()) {
                IRI typeIri = absoluteIri(rawType, "datatypeIri");
                if (!typeIri.toString().startsWith("http://www.w3.org/2001/XMLSchema#")
                        && !typeIri.toString().startsWith("http://www.w3.org/1999/02/22-rdf-syntax-ns#")
                        && !typeIri.toString().startsWith("http://www.w3.org/2000/01/rdf-schema#")) {
                    throw new IllegalArgumentException("a data property's range must be a datatype such as xsd:string: " + typeIri);
                }
                OWLDatatype datatype = factory.getOWLDatatype(typeIri);
                replace(ontology, new ArrayList<OWLAxiom>(ontology.getDataPropertyRangeAxioms(property)),
                        factory.getOWLDataPropertyRangeAxiom(property, datatype), changes, added, removed);
                proposed.append("Range: ").append(rawIriFragment(typeIri.toString())).append('\n');
            }
        }
        if (changes.isEmpty()) {
            return null;
        }
        for (OWLAxiom axiom : removed) {
            if (current.length() > 0) current.append('\n');
            current.append(ManchesterRenderer.render(axiom));
        }
        return new ProposedChange(ProposedChange.Kind.MODIFY,
                "Domain/range of " + rawIriFragment(iri.toString()),
                current.length() == 0 ? "No domain/range asserted for this in the active ontology" : current.toString(),
                proposed.toString().trim(),
                renderAll(added) + (removed.isEmpty() ? "" : "\nRemove axiom(s):\n" + renderAll(removed)),
                changes);
    }

    /** Swaps the asserted axioms of one kind for the wanted one; nothing when it is already the only one. */
    private static void replace(OWLOntology ontology, List<OWLAxiom> existing, OWLAxiom wanted,
                                List<OWLOntologyChange> changes, List<OWLAxiom> added, List<OWLAxiom> removed) {
        if (existing.size() == 1 && existing.get(0).equalsIgnoreAnnotations(wanted)) {
            return;
        }
        for (OWLAxiom old : existing) {
            if (!old.equalsIgnoreAnnotations(wanted)) {
                changes.add(new RemoveAxiom(ontology, old));
                removed.add(old);
            }
        }
        boolean present = false;
        for (OWLAxiom old : existing) present |= old.equalsIgnoreAnnotations(wanted);
        if (!present) {
            changes.add(new AddAxiom(ontology, wanted));
            added.add(wanted);
        }
    }

    private static ProposedChange oneAxiom(ProposedChange.Kind kind, String summary,
                                           String proposed, OWLOntology ontology, OWLAxiom axiom) {
        return new ProposedChange(kind, summary, "", proposed,
                ManchesterRenderer.render(axiom),
                Collections.singletonList(new AddAxiom(ontology, axiom)));
    }

    private static ProposedChange multiAxiom(ProposedChange.Kind kind, String summary,
                                             String proposed, OWLOntology ontology,
                                             List<OWLAxiom> axioms) {
        List<OWLOntologyChange> changes = new ArrayList<>();
        for (OWLAxiom axiom : axioms) {
            changes.add(new AddAxiom(ontology, axiom));
        }
        return new ProposedChange(kind, summary, "", proposed, renderAll(axioms), changes);
    }

    private static String renderAll(List<OWLAxiom> axioms) {
        StringBuilder out = new StringBuilder();
        for (OWLAxiom axiom : axioms) {
            if (out.length() > 0) {
                out.append("\n");
            }
            out.append(ManchesterRenderer.render(axiom));
        }
        return out.toString();
    }

    private static IRI absoluteIri(String value, String field) {
        String text = required(value, field);
        if (!(text.startsWith("http://") || text.startsWith("https://") || text.startsWith("urn:"))) {
            throw new IllegalArgumentException(field + " must be an absolute IRI");
        }
        return IRI.create(text);
    }

    private static String required(String value, String field) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return text;
    }

    private static void validatePlanLevel(DirectEditPlanner.Operation op,
                                          String namespace,
                                          Set<String> plannedNewEntities) {
        if ("add_class".equals(op.type()) || "add_object_property".equals(op.type())
                || "add_data_property".equals(op.type())) {
            String local = safeLocalName(required(op.name(), "new entity name"));
            rejectPlaceholder(local, "new entity name");
            String key = namespace + local;
            if (!plannedNewEntities.add(key)) {
                throw new IllegalArgumentException("duplicate new entity in the same plan: " + key);
            }
        }
    }

    private static void requireKnownClass(OWLClass cls, OWLOntology ontology, String field) {
        if (!isKnownClass(cls, ontology)) {
            throw new IllegalArgumentException(field + " must refer to an existing class. "
                    + "For a NEW subclass use add_class with parentIri instead of add_subclass: "
                    + cls.getIRI());
        }
    }

    private static void requireKnownEntity(IRI iri, OWLOntology ontology, String field) {
        boolean known = false;
        for (OWLOntology candidate : importsClosure(ontology)) {
            known = candidate.getClassesInSignature().stream().anyMatch(e -> e.getIRI().equals(iri))
                    || candidate.getObjectPropertiesInSignature().stream().anyMatch(e -> e.getIRI().equals(iri))
                    || candidate.getDataPropertiesInSignature().stream().anyMatch(e -> e.getIRI().equals(iri))
                    || !OwlApiCompat.annotationAssertions(candidate, iri).isEmpty();
            if (known) {
                break;
            }
        }
        if (!known) {
            throw new IllegalArgumentException(field + " must refer to an existing ontology entity: " + iri);
        }
    }

    static boolean isPlaceholderName(String raw) {
        if (raw == null) {
            return false;
        }
        String compact = raw.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]", "");
        return compact.matches("(?:subclass|class|newclass|exampleclass|child|concept|entity|item|thing)"
                + "(?:[0-9]+|[a-z])?")
                || compact.matches("(?:subclass|class|child|concept|entity|item|thing)"
                + "(?:one|two|three|four|five|six|seven|eight|nine|ten)");
    }

    private static void rejectPlaceholder(String value, String field) {
        if (isPlaceholderName(value)) {
            throw new IllegalArgumentException(field + " is a generic placeholder ('" + value
                    + "'). Propose a meaningful domain-specific name or ask the user for clarification.");
        }
    }

    private static String safeLocalName(String raw) {
        String compact = raw.trim().replaceAll("\\s+", "_")
                .replaceAll("[^A-Za-z0-9_\\-]", "_")
                .replaceAll("_+", "_");
        if (compact.isEmpty()) {
            throw new IllegalArgumentException("new entity name is empty after sanitising");
        }
        if (Character.isDigit(compact.charAt(0))) {
            compact = "_" + compact;
        }
        return compact;
    }

    private static String humanise(String local) {
        return local.replace('_', ' ').replace('-', ' ');
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
