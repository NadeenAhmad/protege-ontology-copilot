package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;
import com.example.protege.copilot.model.ProjectRequirements;
import com.example.protege.copilot.model.ProposedChange;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.AxiomType;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClassAssertionAxiom;
import org.semanticweb.owlapi.model.OWLClassExpression;
import org.semanticweb.owlapi.model.OWLDataPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLDataPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObjectPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLObjectPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.OWLSubClassOfAxiom;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Explains one Change Preview row.
 *
 * <p>The context is built here, deterministically, from the target ontology and the
 * proposal: what the change adds, where its entities sit in the hierarchy, which
 * existing entities have similar names, which other rows depend on it and where it
 * came from. The model only interprets that context. The Explanation tab shows the
 * same text under the answer, so the reviewer can see what the explanation rests on.</p>
 */
public final class ChangeExplainer {

    /** Explanatory levels, not evaluation dimensions: what kind of statement the change makes. */
    public static final String LEXICAL = "Lexical";
    public static final String STRUCTURAL = "Structural";
    public static final String SEMANTIC = "Semantic";
    public static final String EPISTEMOLOGICAL = "Epistemological";

    public static final String SYSTEM_PROMPT =
            "You explain one proposed change to an OWL ontology to the ontology engineer who is "
            + "reviewing it in Protégé. Base everything on the context you are given: name this "
            + "ontology's own classes and properties, and when the context does not tell you "
            + "something, say so instead of guessing.\n\n"
            + "Answer in Markdown with these five headings, at most 250 words in total:\n\n"
            + "### What it means here\n"
            + "One or two sentences on what the change states about the domain, in terms of "
            + "this ontology: its parent and siblings, or the classes a property connects.\n\n"
            + "### Level\n"
            + "One bullet per level that applies, each with a one-sentence reason:\n"
            + "- Lexical: naming, labels, comments.\n"
            + "- Structural: where it sits in the class or property hierarchy.\n"
            + "- Semantic: what it constrains and what a reasoner can now infer.\n"
            + "- Epistemological: the modelling choice itself, e.g. a class rather than a "
            + "property, an individual or a data value, an n-ary relation, a reused pattern.\n"
            + "The context lists the levels the axiom types suggest; confirm or correct them.\n\n"
            + "### Why it was proposed\n"
            + "The competency question, pattern or request it serves, from the origin notes or "
            + "the project's competency questions; write \"Not recorded\" if neither says. If the "
            + "context lists entities with similar names, add why this one is still needed next "
            + "to them, or say that the existing one should be reused instead. If none are "
            + "listed, do not mention similar entities at all.\n\n"
            + "### Assumptions\n"
            + "The assumptions behind this modelling choice, as short bullets: what it takes for "
            + "granted about the domain (e.g. that every instance of the class is also an instance "
            + "of its parent, that a relation holds for all instances, that a value never changes, "
            + "that something is a thing rather than a role or an event). Mark with \"(not in the "
            + "context)\" any assumption that the context does not support.\n\n"
            + "### Check before applying\n"
            + "At most two concrete things to check, e.g. a missing domain, an axiom stronger "
            + "than the competency question needs, or a row it depends on.";

    private static final int MAX_LISTED = 8;
    private static final int MAX_SIMILAR = 5;
    private static final double SIMILAR_THRESHOLD = 0.6;

    private ChangeExplainer() { }

    public static String userPrompt(String context) {
        return "Explain this proposed change.\n\n" + context;
    }

    /** The context block for one row of {@code proposal}. */
    public static String context(ChangeProposal proposal, ProposedChange row, CopilotProject project) {
        Index index = new Index(proposal);
        StringBuilder out = new StringBuilder();

        out.append("CHANGE UNDER REVIEW\n");
        out.append("- Kind: ").append(kindLabel(row.kind()))
                .append(row.isSelected() ? "" : " (currently unticked)").append('\n');
        out.append("- Summary: ").append(row.summary()).append('\n');
        String syntax = shortenIris(row.formalSyntax().isEmpty() ? row.proposedOntology() : row.formalSyntax());
        out.append("- Manchester syntax:\n");
        for (String line : syntax.split("\\R")) {
            if (!line.trim().isEmpty()) {
                out.append("    ").append(line.trim()).append('\n');
            }
        }
        out.append("- Axiom types: ").append(String.join(", ", axiomTypes(row))).append('\n');
        out.append("- Levels the axiom types suggest: ").append(String.join(", ", levels(row))).append('\n');

        Set<OWLEntity> entities = new LinkedHashSet<>(SelectionDependencies.declared(row));
        entities.addAll(SelectionDependencies.used(row));
        out.append("\nENTITIES\n");
        if (entities.isEmpty()) {
            out.append("- None besides built-in vocabulary.\n");
        }
        for (OWLEntity entity : entities) {
            out.append(index.describe(entity, row)).append('\n');
        }

        // Only when there are some: the explanation then says why this entity is still needed.
        List<String> similar = new ArrayList<>();
        for (OWLEntity entity : SelectionDependencies.declared(row)) {
            similar.addAll(index.similarTo(entity));
        }
        if (!similar.isEmpty()) {
            out.append("\nENTITIES WITH SIMILAR NAMES\n");
            for (String line : similar) {
                out.append(line).append('\n');
            }
        }

        out.append("\nWHERE IT CAME FROM\n");
        List<String> origins = row.origins();
        if (origins.isEmpty()) {
            out.append("- No per-change origin recorded. Method: ")
                    .append(proposal.method().isEmpty() ? "not stated" : proposal.method())
                    .append(proposal.model().isEmpty() ? "" : ", model " + proposal.model())
                    .append(".\n");
        }
        for (String origin : origins) {
            out.append("- ").append(origin.replace("\n", "\n    ")).append('\n');
        }

        out.append("\nONTOLOGY AND PROJECT\n");
        out.append("- Target ontology: ").append(index.ontologyLine()).append('\n');
        if (project != null) {
            ProjectRequirements brief = project.requirements();
            if (!brief.title().trim().isEmpty()) out.append("- Project: ").append(brief.title().trim()).append('\n');
            if (!brief.domain().trim().isEmpty()) out.append("- Domain: ").append(brief.domain().trim()).append('\n');
            if (!brief.description().trim().isEmpty()) {
                out.append("- Description: ").append(shorten(brief.description(), 300)).append('\n');
            }
            List<String> cqs = competencyQuestions(project);
            if (!cqs.isEmpty()) {
                out.append("- Competency questions (").append(cqs.size() > 12 ? "first 12 of " : "")
                        .append(cqs.size()).append("):\n");
                for (int i = 0; i < cqs.size() && i < 12; i++) {
                    out.append("    ").append(cqs.get(i)).append('\n');
                }
            }
        }
        return out.toString().trim();
    }

    /**
     * Gives each row the distinct origin notes of its axioms, e.g. which Ontogenia step
     * (and so which CQs) produced them.
     */
    public static void attachOrigins(List<ProposedChange> rows, Map<OWLAxiom, String> origins) {
        if (origins == null || origins.isEmpty()) return;
        for (ProposedChange row : rows) {
            Set<String> notes = new LinkedHashSet<>();
            for (OWLAxiom axiom : addedOrRemoved(row)) {
                String note = origins.get(axiom);
                if (note != null) notes.add(note);
            }
            row.setOrigins(new ArrayList<>(notes));
        }
    }

    /** The levels suggested by a row's axiom types alone; the model confirms or corrects them. */
    public static Set<String> levels(ProposedChange row) {
        Set<String> levels = new LinkedHashSet<>();
        for (OWLAxiom axiom : addedOrRemoved(row)) {
            AxiomType<?> type = axiom.getAxiomType();
            if (type == AxiomType.DECLARATION) {
                levels.add(EPISTEMOLOGICAL);
            } else if (type == AxiomType.ANNOTATION_ASSERTION) {
                levels.add(LEXICAL);
            } else if (type == AxiomType.SUBCLASS_OF) {
                OWLSubClassOfAxiom sub = (OWLSubClassOfAxiom) axiom;
                levels.add(sub.getSuperClass().isAnonymous() || sub.getSubClass().isAnonymous()
                        ? SEMANTIC : STRUCTURAL);
            } else if (type == AxiomType.SUB_OBJECT_PROPERTY || type == AxiomType.SUB_DATA_PROPERTY
                    || type == AxiomType.SUB_ANNOTATION_PROPERTY_OF || type == AxiomType.CLASS_ASSERTION
                    || type == AxiomType.OBJECT_PROPERTY_ASSERTION
                    || type == AxiomType.DATA_PROPERTY_ASSERTION) {
                levels.add(STRUCTURAL);
            } else if (type == AxiomType.EQUIVALENT_CLASSES) {
                levels.add(STRUCTURAL);
                for (OWLClassExpression expression : ((org.semanticweb.owlapi.model.OWLEquivalentClassesAxiom) axiom)
                        .getClassExpressions()) {
                    if (expression.isAnonymous()) levels.add(SEMANTIC);
                }
            } else if (type.isLogical()) {
                // Domain/range, restrictions, characteristics, disjointness, inverses, keys.
                levels.add(SEMANTIC);
            }
        }
        if (levels.isEmpty()) {
            levels.add(LEXICAL);
        }
        return levels;
    }

    private static List<String> axiomTypes(ProposedChange row) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (OWLAxiom axiom : addedOrRemoved(row)) {
            counts.merge(axiom.getAxiomType().getName(), 1, Integer::sum);
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            out.add(entry.getKey() + (entry.getValue() > 1 ? " ×" + entry.getValue() : ""));
        }
        return out;
    }

    private static List<OWLAxiom> addedOrRemoved(ProposedChange row) {
        List<OWLAxiom> axioms = new ArrayList<>();
        for (OWLOntologyChange change : row.ontologyChanges()) {
            if (change.isAxiomChange()) {
                axioms.add(change.getAxiom());
            }
        }
        return axioms;
    }

    private static String kindLabel(ProposedChange.Kind kind) {
        switch (kind) {
            case ADD: return "addition";
            case REMOVE: return "deletion";
            default: return "modification";
        }
    }

    private static List<String> competencyQuestions(CopilotProject project) {
        List<String> questions = new ArrayList<>();
        for (InputArtifact artifact : project.inputsOfType(InputType.COMPETENCY_QUESTIONS)) {
            for (String line : artifact.content().split("\\R")) {
                String question = InputArtifact.stripListMarker(line);
                if (!question.isEmpty()) questions.add(question);
            }
        }
        return questions;
    }

    static String shorten(String text, int max) {
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() > max ? flat.substring(0, max) + "…" : flat;
    }

    // ------------------------------------------------------------------ similarity

    /** Lower-case words of a name: camelCase, snake_case, kebab-case and spaces; plural s dropped. */
    static List<String> words(String name) {
        List<String> words = new ArrayList<>();
        String spaced = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2")
                .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2");
        for (String word : spaced.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (word.isEmpty()) continue;
            if (word.length() > 3 && word.endsWith("s") && !word.endsWith("ss")) {
                word = word.substring(0, word.length() - 1);
            }
            words.add(word);
        }
        return words;
    }

    /** 0..1: the better of edit-distance similarity of the joined words and word overlap. */
    public static double similarity(String a, String b) {
        List<String> wa = words(a);
        List<String> wb = words(b);
        if (wa.isEmpty() || wb.isEmpty()) return 0;
        String ja = String.join(" ", wa);
        String jb = String.join(" ", wb);
        if (ja.equals(jb)) return 1;
        int distance = levenshtein(ja, jb);
        double edit = 1.0 - (double) distance / Math.max(ja.length(), jb.length());
        Set<String> sa = new HashSet<>(wa);
        Set<String> sb = new HashSet<>(wb);
        Set<String> shared = new HashSet<>(sa);
        shared.retainAll(sb);
        Set<String> union = new HashSet<>(sa);
        union.addAll(sb);
        double overlap = (double) shared.size() / union.size();
        // One name inside the other (Water / WaterBody): a broader or narrower candidate.
        boolean contained = shared.size() == Math.min(sa.size(), sb.size());
        boolean meaningful = false;
        for (String word : shared) meaningful |= word.length() >= 4;
        if (contained && meaningful) overlap = Math.max(overlap, SIMILAR_THRESHOLD);
        return Math.max(edit, overlap);
    }

    private static int levenshtein(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1),
                        previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    // ------------------------------------------------------------------ index

    /** Labels, hierarchy and domains/ranges of the target ontology (with imports) plus the proposal. */
    private static final class Index {
        private final OWLOntology target;
        private final ChangeProposal proposal;
        private final Set<OWLEntity> existing = new LinkedHashSet<>();
        private final Set<OWLEntity> proposed = new LinkedHashSet<>();
        private final Map<IRI, String> labels = new HashMap<>();
        private final Map<IRI, String> comments = new HashMap<>();
        private final Map<OWLEntity, Set<OWLEntity>> parents = new HashMap<>();
        private final Map<OWLEntity, Set<OWLEntity>> children = new HashMap<>();
        private final Map<OWLEntity, Set<String>> domains = new HashMap<>();
        private final Map<OWLEntity, Set<String>> ranges = new HashMap<>();
        private final Map<OWLEntity, Set<OWLEntity>> types = new HashMap<>();
        private int targetAxioms;

        Index(ChangeProposal proposal) {
            this.proposal = proposal;
            this.target = proposal.targetOntology();
            for (OWLOntology ontology : target.getImportsClosure()) {
                existing.addAll(ontology.getSignature());
                for (OWLAxiom axiom : ontology.getAxioms()) {
                    targetAxioms++;
                    read(axiom);
                }
            }
            for (ProposedChange row : proposal.changes()) {
                proposed.addAll(SelectionDependencies.declared(row));
                for (OWLOntologyChange change : row.ontologyChanges()) {
                    if (change instanceof AddAxiom) read(change.getAxiom());
                }
            }
            proposed.removeAll(existing);
        }

        private void read(OWLAxiom axiom) {
            if (axiom instanceof OWLAnnotationAssertionAxiom) {
                OWLAnnotationAssertionAxiom annotation = (OWLAnnotationAssertionAxiom) axiom;
                if (!(annotation.getSubject() instanceof IRI)) return;
                IRI subject = (IRI) annotation.getSubject();
                String text = annotation.getValue().asLiteral().transform(OWLLiteral::getLiteral).or("");
                if (text.isEmpty()) return;
                if (annotation.getProperty().isLabel()) labels.putIfAbsent(subject, text);
                else if (annotation.getProperty().isComment()) comments.putIfAbsent(subject, text);
            } else if (axiom instanceof OWLSubClassOfAxiom) {
                OWLSubClassOfAxiom sub = (OWLSubClassOfAxiom) axiom;
                if (!sub.getSubClass().isAnonymous() && !sub.getSuperClass().isAnonymous()) {
                    link(sub.getSubClass().asOWLClass(), sub.getSuperClass().asOWLClass());
                }
            } else if (axiom.getAxiomType() == AxiomType.SUB_OBJECT_PROPERTY) {
                org.semanticweb.owlapi.model.OWLSubObjectPropertyOfAxiom sub =
                        (org.semanticweb.owlapi.model.OWLSubObjectPropertyOfAxiom) axiom;
                if (!sub.getSubProperty().isAnonymous() && !sub.getSuperProperty().isAnonymous()) {
                    link(sub.getSubProperty().asOWLObjectProperty(), sub.getSuperProperty().asOWLObjectProperty());
                }
            } else if (axiom instanceof OWLObjectPropertyDomainAxiom) {
                OWLObjectPropertyDomainAxiom d = (OWLObjectPropertyDomainAxiom) axiom;
                if (!d.getProperty().isAnonymous()) add(domains, d.getProperty().asOWLObjectProperty(), render(d.getDomain()));
            } else if (axiom instanceof OWLObjectPropertyRangeAxiom) {
                OWLObjectPropertyRangeAxiom r = (OWLObjectPropertyRangeAxiom) axiom;
                if (!r.getProperty().isAnonymous()) add(ranges, r.getProperty().asOWLObjectProperty(), render(r.getRange()));
            } else if (axiom instanceof OWLDataPropertyDomainAxiom) {
                OWLDataPropertyDomainAxiom d = (OWLDataPropertyDomainAxiom) axiom;
                if (!d.getProperty().isAnonymous()) add(domains, d.getProperty().asOWLDataProperty(), render(d.getDomain()));
            } else if (axiom instanceof OWLDataPropertyRangeAxiom) {
                OWLDataPropertyRangeAxiom r = (OWLDataPropertyRangeAxiom) axiom;
                if (!r.getProperty().isAnonymous()) {
                    add(ranges, r.getProperty().asOWLDataProperty(),
                            r.getRange().isDatatype() ? shortName(r.getRange().asOWLDatatype().getIRI()) : "a data range");
                }
            } else if (axiom instanceof OWLClassAssertionAxiom) {
                OWLClassAssertionAxiom assertion = (OWLClassAssertionAxiom) axiom;
                if (assertion.getIndividual().isNamed() && !assertion.getClassExpression().isAnonymous()) {
                    types.computeIfAbsent(assertion.getIndividual().asOWLNamedIndividual(), k -> new LinkedHashSet<>())
                            .add(assertion.getClassExpression().asOWLClass());
                }
            }
        }

        private void link(OWLEntity child, OWLEntity parent) {
            parents.computeIfAbsent(child, k -> new LinkedHashSet<>()).add(parent);
            children.computeIfAbsent(parent, k -> new LinkedHashSet<>()).add(child);
        }

        private static void add(Map<OWLEntity, Set<String>> map, OWLEntity key, String value) {
            map.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(value);
        }

        private String render(OWLClassExpression expression) {
            return expression.isAnonymous() ? "a class expression" : name(expression.asOWLClass());
        }

        String name(OWLEntity entity) {
            String local = shortName(entity.getIRI());
            String label = labels.get(entity.getIRI());
            return label == null || label.replace(" ", "").equalsIgnoreCase(local)
                    ? local : local + " (\"" + label + "\")";
        }

        String describe(OWLEntity entity, ProposedChange row) {
            boolean isNew = !existing.contains(entity);
            StringBuilder line = new StringBuilder("- ").append(name(entity)).append(" — ")
                    .append(entity.getEntityType().getPrintName().toLowerCase(Locale.ROOT))
                    .append(isNew ? ", new in this proposal" : ", already in the ontology")
                    .append(SelectionDependencies.declared(row).contains(entity) ? ", declared by this change" : "");
            String comment = comments.get(entity.getIRI());
            if (comment != null) line.append("\n    comment: ").append(shorten(comment, 200));
            if (entity.isOWLClass() || entity.isOWLObjectProperty() || entity.isOWLDataProperty()) {
                Set<OWLEntity> up = parents.getOrDefault(entity, new LinkedHashSet<>());
                line.append("\n    parents: ").append(list(up));
                Set<OWLEntity> siblings = new LinkedHashSet<>();
                for (OWLEntity parent : up) siblings.addAll(children.getOrDefault(parent, new LinkedHashSet<>()));
                siblings.remove(entity);
                if (!siblings.isEmpty()) line.append("; siblings: ").append(list(siblings));
                Set<OWLEntity> down = children.get(entity);
                if (down != null) line.append("; children: ").append(list(down));
            }
            if (domains.containsKey(entity)) line.append("\n    domain: ").append(String.join(", ", domains.get(entity)));
            if (ranges.containsKey(entity)) line.append(domains.containsKey(entity) ? "; range: " : "\n    range: ")
                    .append(String.join(", ", ranges.get(entity)));
            if (types.containsKey(entity)) line.append("\n    types: ").append(list(types.get(entity)));
            int users = 0;
            for (ProposedChange other : proposal.changes()) {
                if (other != row && SelectionDependencies.used(other).contains(entity)) users++;
            }
            line.append("\n    used by ").append(users).append(" other proposed change(s)");
            if (!isNew) {
                int references = 0;
                for (OWLOntology ontology : target.getImportsClosure()) {
                    references += OwlApiCompat.referencingAxioms(ontology, entity).size();
                }
                line.append(" and ").append(references).append(" axiom(s) of the ontology");
            }
            return line.toString();
        }

        private String list(Collection<OWLEntity> entities) {
            if (entities.isEmpty()) return "none (top level)";
            List<String> names = new ArrayList<>();
            for (OWLEntity entity : entities) {
                if (names.size() == MAX_LISTED) {
                    names.add("… " + (entities.size() - MAX_LISTED) + " more");
                    break;
                }
                names.add(name(entity));
            }
            return String.join(", ", names);
        }

        List<String> similarTo(OWLEntity entity) {
            List<String> own = namesOf(entity);
            List<Object[]> scored = new ArrayList<>();
            Set<OWLEntity> candidates = new LinkedHashSet<>(existing);
            candidates.addAll(proposed);
            for (OWLEntity candidate : candidates) {
                if (candidate.equals(entity) || candidate.isBuiltIn()
                        || candidate.getEntityType() != entity.getEntityType()) continue;
                double best = 0;
                for (String a : own) {
                    for (String b : namesOf(candidate)) best = Math.max(best, similarity(a, b));
                }
                if (best >= SIMILAR_THRESHOLD) scored.add(new Object[]{candidate, best});
            }
            scored.sort((x, y) -> Double.compare((double) y[1], (double) x[1]));
            List<String> lines = new ArrayList<>();
            for (int i = 0; i < scored.size() && i < MAX_SIMILAR; i++) {
                OWLEntity candidate = (OWLEntity) scored.get(i)[0];
                StringBuilder line = new StringBuilder("- ").append(name(entity)).append(" ~ ")
                        .append(name(candidate)).append(" — ")
                        .append(existing.contains(candidate) ? "already in the ontology" : "elsewhere in this proposal");
                Set<OWLEntity> up = parents.get(candidate);
                if (up != null) line.append(", parents: ").append(list(up));
                String comment = comments.get(candidate.getIRI());
                if (comment != null) line.append("\n    its comment: ").append(shorten(comment, 160));
                lines.add(line.toString());
            }
            return lines;
        }

        private List<String> namesOf(OWLEntity entity) {
            List<String> names = new ArrayList<>();
            names.add(shortName(entity.getIRI()));
            String label = labels.get(entity.getIRI());
            if (label != null) names.add(label);
            return names;
        }

        String ontologyLine() {
            String iri = target.getOntologyID().getOntologyIRI().transform(IRI::toString).or("(anonymous)");
            int classes = 0;
            int properties = 0;
            for (OWLEntity entity : existing) {
                if (entity.isBuiltIn()) continue;
                if (entity.isOWLClass()) classes++;
                else if (entity.isOWLObjectProperty() || entity.isOWLDataProperty()) properties++;
            }
            return iri + " — " + classes + " class(es), " + properties + " object/data propert(ies), "
                    + targetAxioms + " axiom(s) including imports";
        }
    }

    /** {@code <http://…#Plant>} becomes {@code Plant}: the model and the reader need the name. */
    static String shortenIris(String text) {
        java.util.regex.Matcher iri = java.util.regex.Pattern.compile("<(https?://[^>\\s]+|urn:[^>\\s]+)>").matcher(text);
        StringBuffer out = new StringBuffer();
        while (iri.find()) {
            iri.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(shortName(IRI.create(iri.group(1)))));
        }
        iri.appendTail(out);
        return out.toString();
    }

    static String shortName(IRI iri) {
        String text = iri.toString();
        int cut = Math.max(text.lastIndexOf('#'), text.lastIndexOf('/'));
        return cut >= 0 && cut < text.length() - 1 ? text.substring(cut + 1) : text;
    }
}
