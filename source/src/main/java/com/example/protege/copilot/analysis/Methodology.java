package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.InputType;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An LLM-based ontology generation method, described as a comparison card.
 *
 * The card fields are held in an insertion-ordered map so they render straight to a
 * Markdown table without a field-by-field template. The typed metadata beside it is
 * what {@link MethodRecommender} matches against: which inputs a method actually
 * requires is the thing that decides whether you can run it at all.
 */
public final class Methodology {

    /**
     * A kind of material a method can require.
     *
     * Wider than {@link InputType} because "domain info" is not an attachment - it
     * is prose the user types on the Requirements tab.
     */
    public enum Signal {
        DOMAIN_INFO("domain info"),
        COMPETENCY_QUESTIONS("competency questions"),
        ONTOLOGY_FRAGMENT("an ontology to reuse"),
        DB_SCHEMA("a relational schema"),
        DOMAIN_DOCUMENT("domain documentation"),
        USER_STORIES("user stories"),
        DESIGN_PATTERNS("ontology design patterns");

        private final String label;

        Signal(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** The attachment kind this signal corresponds to, or null for prose. */
        public InputType inputType() {
            switch (this) {
                case COMPETENCY_QUESTIONS: return InputType.COMPETENCY_QUESTIONS;
                case ONTOLOGY_FRAGMENT:    return InputType.ONTOLOGY_FRAGMENT;
                case DB_SCHEMA:            return InputType.DB_SCHEMA;
                case DOMAIN_DOCUMENT:      return InputType.DOMAIN_DOCUMENT;
                case USER_STORIES:         return InputType.USER_STORIES;
                case DESIGN_PATTERNS:      return InputType.DESIGN_PATTERNS;
                default:                   return null;
            }
        }
    }

    private final String name;
    /**
     * Requirements as a list of one-of groups, all of which must be met.
     *
     * A single list of signals cannot express OntoExtend's actual requirement -
     * a reference ontology <i>and</i> (competency questions <i>or</i> domain info) -
     * so each element here is an alternative set and the list is conjunctive.
     */
    private final List<Set<Signal>> requirementGroups;
    private final Set<Signal> optionalInputs;
    private final int specificity;
    private final String oneLiner;
    private final Map<String, String> card;
    private final String reference;
    private final String links;
    private final boolean executable;
    private final List<String> workflowSteps;

    private Methodology(Builder builder) {
        this.name = builder.name;
        this.requirementGroups = builder.requirementGroups;
        this.optionalInputs = builder.optionalInputs;
        this.specificity = builder.specificity;
        this.oneLiner = builder.oneLiner;
        this.card = builder.card;
        this.reference = builder.reference;
        this.links = builder.links;
        this.executable = builder.executable;
        this.workflowSteps = new ArrayList<>(builder.workflowSteps);
    }

    public String name() {
        return name;
    }

    /** Conjunctive list of one-of requirement groups. */
    public List<Set<Signal>> requirementGroups() {
        return requirementGroups;
    }

    public Set<Signal> optionalInputs() {
        return optionalInputs;
    }

    /** Human-readable summary of what this method needs, e.g. "A and (B or C)". */
    public String describeRequirements() {
        List<String> parts = new ArrayList<>();
        for (Set<Signal> group : requirementGroups) {
            List<String> alternatives = new ArrayList<>();
            for (Signal signal : group) {
                alternatives.add(signal.label());
            }
            parts.add(alternatives.size() == 1
                    ? alternatives.get(0)
                    : String.join(" or ", alternatives));
        }
        return String.join(", plus ", parts);
    }

    /**
     * How specialised the method is, 1-3. Used only to break ties: when two methods
     * are equally satisfied, the more specialised one is the better recommendation,
     * because it was built for exactly this input.
     */
    public int specificity() {
        return specificity;
    }

    public String oneLiner() {
        return oneLiner;
    }

    public Map<String, String> card() {
        return card;
    }

    public String reference() {
        return reference;
    }

    /** The papers behind the method, one citation per entry (NeOn-GPT has two). */
    public List<String> citations() {
        List<String> out = new ArrayList<>();
        for (String line : reference.split("\n")) {
            if (!line.trim().isEmpty()) out.add(line.trim());
        }
        return out;
    }

    public String links() {
        return links;
    }

    /** True only for generation methods that are actually integrated in this build. */
    public boolean executable() {
        return executable;
    }

    /** User-facing workflow labels shown after this method is approved. */
    public List<String> workflowSteps() {
        return new ArrayList<>(workflowSteps);
    }

    /** The full card as a Markdown table. */
    public String toMarkdownCard() {
        StringBuilder out = new StringBuilder();
        out.append("| Field | ").append(name).append(" |\n");
        out.append("| --- | --- |\n");
        for (Map.Entry<String, String> entry : card.entrySet()) {
            out.append("| ").append(entry.getKey()).append(" | ")
               .append(escapeCell(entry.getValue())).append(" |\n");
        }
        out.append("| Reference | ").append(escapeCell(reference));
        if (links != null && !links.isEmpty()) {
            out.append(" ").append(links);
        }
        out.append(" |\n");
        return out.toString();
    }

    /** Pipes would break the table; newlines become breaks. */
    private static String escapeCell(String value) {
        return value.replace("|", "\\|").replace("\n", "<br>");
    }

    // ------------------------------------------------------------------ builder

    private static final class Builder {
        private String name;
        private final List<Set<Signal>> requirementGroups = new ArrayList<>();
        private Set<Signal> optionalInputs = EnumSet.noneOf(Signal.class);
        private int specificity = 1;
        private String oneLiner = "";
        private final Map<String, String> card = new LinkedHashMap<>();
        private String reference = "";
        private String links = "";
        private boolean executable;
        private final List<String> workflowSteps = new ArrayList<>();

        Builder(String name) {
            this.name = name;
        }

        /** Adds one requirement. Several signals means any one of them satisfies it. */
        Builder require(Signal... alternatives) {
            requirementGroups.add(EnumSet.of(alternatives[0], alternatives));
            return this;
        }

        Builder optional(Signal... types) {
            optionalInputs = types.length == 0
                    ? EnumSet.noneOf(Signal.class) : EnumSet.of(types[0], types);
            return this;
        }

        Builder specificity(int value) {
            this.specificity = value;
            return this;
        }

        Builder oneLiner(String value) {
            this.oneLiner = value;
            return this;
        }

        Builder field(String label, String value) {
            card.put(label, value);
            return this;
        }

        Builder reference(String value, String linkText) {
            this.reference = value;
            this.links = linkText;
            return this;
        }

        Builder executable(boolean value) {
            this.executable = value;
            return this;
        }

        Builder workflow(String... steps) {
            for (String step : steps) {
                if (step != null && !step.trim().isEmpty()) {
                    workflowSteps.add(step.trim());
                }
            }
            return this;
        }

        Methodology build() {
            return new Methodology(this);
        }
    }

    // ------------------------------------------------------------------- cards

    /**
     * Phase-4 executable baseline. Inspired by da Silva et al. (ETFA 2024), who
     * generate capability ontologies from natural-language descriptions with a
     * single prompt; here applied to any domain and adapted to the current
     * Copilot architecture: one natural-language generation call returns Turtle,
     * which is parsed and routed through Change Preview rather than written
     * directly into Protégé.
     */
    public static final Methodology DIRECT_NL_OWL = new Builder("Direct NL→OWL")
            .require(Signal.DOMAIN_INFO)
            .optional(Signal.DOMAIN_DOCUMENT, Signal.USER_STORIES, Signal.COMPETENCY_QUESTIONS)
            .specificity(1)
            .executable(true)
            .workflow("1. Define generation request",
                    "2. Add optional context",
                    "3. Generate or edit ontology",
                    "4. Review changes")
            .oneLiner("A lightweight one-call baseline that turns a natural-language domain "
                    + "description into an OWL/Turtle draft for human review in Protégé.")
            .field("Best suited for", "A fast first ontology draft when the main input is a "
                    + "natural-language description of the domain")
            .field("Required inputs", "Domain description or intended purpose in natural language")
            .field("Optional/additional context", "Domain documentation, user stories, and "
                    + "competency questions can be included in the same prompt")
            .field("Generation/extension", "New ontology draft from natural-language input")
            .field("Generation granularity", "One ontology draft in one LLM generation call")
            .field("Reuse / ODP support", "No dedicated reuse or ODP workflow in this baseline")
            .field("Interaction level", "One model call followed by explicit Change Preview and "
                    + "human Apply/Discard in Protégé")
            .field("Validation/repair", "Generated Turtle must parse before it becomes a proposal; "
                    + "a syntax-repair call is available only if the user explicitly requests it")
            .field("Provenance", "The proposal records the user/project context, method and model")
            .field("Output", "OWL ontology draft represented as Turtle and converted to reviewable "
                    + "OWLAPI changes")
            .field("Suitable domains", "Domain-agnostic baseline")
            .field("Strengths", "Simple, fast, easy to demonstrate, and keeps the human in the loop")
            .field("Limitations", "Not a full ontology-engineering methodology; quality depends on "
                    + "the supplied description and the selected LLM")
            .field("Target user", "Ontology engineers/domain experts who want a quick first draft")
            .field("Expected expertise", "Enough domain/ontology knowledge to review the proposed axioms")
            .reference("da Silva, L. M. V., Köcher, A., Gehlhoff, F., & Fay, A. (2024). \"On the Use "
                    + "of Large Language Models to Generate Capability Ontologies.\" 2024 IEEE 29th "
                    + "International Conference on Emerging Technologies and Factory Automation "
                    + "(ETFA), pp. 1–8. IEEE. https://doi.org/10.1109/ETFA61755.2024.10710775",
                    "(This plugin applies the paper's single-prompt generation to any domain, not "
                    + "only capability ontologies.)")
            .build();

    public static final Methodology NEON_GPT = new Builder("NeOn-GPT")
            .require(Signal.DOMAIN_INFO)
            // Reuse favours NeOn-GPT. It generates its own CQs, so user CQs are not an input.
            .optional(Signal.ONTOLOGY_FRAGMENT, Signal.DOMAIN_DOCUMENT, Signal.USER_STORIES)
            .specificity(2)
            .executable(true)
            .workflow("1. Specify ontology requirements",
                    "2. Add optional context and reuse",
                    "3. Run staged NeOn-GPT generation",
                    "4. Review changes")
            .oneLiner("Methodology-guided multi-stage ontology generation from domain "
                    + "knowledge: model-generated competency questions that you review, optional "
                    + "reuse right after the requirements, and verification that explains its findings.")
            .field("Best suited for", "Domain-agnostic ontology generation from a "
                    + "natural-language domain specification")
            .field("Required inputs", "Natural-language domain description or domain "
                    + "requirements. Competency questions are generated by the LLM, not input")
            .field("Optional/additional context", "Curated domain keywords, domain-expert persona, "
                    + "few-shot EXAMPLES (\"Suggest from Purpose & scope…\" drafts all three), and ontology "
                    + "material to reuse: your own excerpts, terms found with \"Find terms to reuse…\" "
                    + "(LOV, OLS, common vocabularies), or a module of the terms you need. "
                    + "The model generates competency questions after requirements specification; "
                    + "user-supplied CQs are not needed or consumed by this method")
            .field("Generation/extension", "New ontology generation. Supports the reuse of "
                    + "existing ontology knowledge")
            .field("Generation granularity", "Requirements specification; model-generated CQs, "
                    + "paused for your review; reuse of the curated material right after the "
                    + "specification (NeOn methodology); conceptualization (entities, hierarchy, "
                    + "subject–predicate–object model); OWL serialization; formal enrichment; "
                    + "documentation")
            .field("Reuse / ODP support", "Reuse: Yes; dedicated ODP support: No")
            .field("Interaction level", "Sequential stages on a live stage list; the run pauses "
                    + "after the CQs so you can edit them (on by default); Stop keeps finished stages "
                    + "and the next run can resume; you describe the domain in Purpose & scope and, optionally, "
                    + "reuse material")
            .field("Validation/repair", "After generation the draft is checked with RDFLib "
                    + "(syntax, with the failing line), the OWL 2 DL profile (in plain words) and "
                    + "the reasoner selected in Protégé (with the axioms behind each problem); up "
                    + "to two automatic repair calls receive those reasons, as in the published "
                    + "method. With your yes, OOPS! lists common modelling mistakes in the review; "
                    + "on request, one more call fixes the critical ones. Every check and repair is "
                    + "shown in the Run report")
            .field("Provenance", "Each generated axiom records the stage that first produced "
                    + "it, the generated CQs it serves and any reused IRI (Explanation tab); stage "
                    + "outputs, repairs and an advisory CQ coverage are in the Run report and the "
                    + "saved stage trace")
            .field("Output", "Ontology in Turtle with classes, properties, hierarchy, axioms, "
                    + "metadata/documentation, and individuals")
            .field("Suitable domains", "Domain-agnostic; evaluated across multiple domains")
            .field("Strengths", "Methodology-guided; CQ review checkpoint; reuse at the NeOn "
                    + "methodology's place; verification that explains its findings; auditable "
                    + "stage trace and per-axiom provenance; common review boundary")
            .field("Limitations", "Requires 8 model calls (9 with reuse material), plus up to "
                    + "two compact retries and two repair calls; domain keywords and few-shot "
                    + "context must be grounded in supplied inputs. OOPS! findings are shown and, "
                    + "unlike the published verification loop, repaired only when you ask (critical ones, one call)")
            .field("Target user", "Ontology engineers/researchers and domain experts who want to "
                    + "generate an ontology from domain knowledge using a methodology-guided "
                    + "workflow")
            .field("Expected expertise", "Some understanding of the domain is necessary; "
                    + "knowledge of ontology engineering is helpful, especially for "
                    + "providing/curating reusable material and assessing the generated ontology")
            .reference("Fathallah, Nadeen, Arunav Das, Stefano De Giorgis, Andrea Poltronieri, "
                    + "Peter Haase, and Liubov Kovriguina. \"NeOn-GPT: A Large Language Model-Powered "
                    + "Pipeline for Ontology Learning.\" The Semantic Web: ESWC 2024 Satellite Events, "
                    + "LNCS 15344 (2025).\n"
                    + "Fathallah, Nadeen, et al. \"Extended NeOn-GPT: Advancing LLM-Powered "
                    + "Ontology Learning Through Ontology Reuse and Automated Verification.\" "
                    + "Semantic Web 17.4 (2026): 22104968261453138.", "")
            .build();

    public static final Methodology RIGOR = new Builder("RIGOR-Lite")
            .require(Signal.DB_SCHEMA)
            // Reuse favours OntoExtend and NeOn-GPT, not RIGOR.
            .optional(Signal.DOMAIN_DOCUMENT)
            .specificity(3)
            .executable(true)
            .workflow("1. Purpose & scope",
                    "2. Add schema and context",
                    "3. Generate or edit ontology",
                    "4. Review changes")
            .oneLiner("RIGOR-Lite: generates an ontology from a relational database schema, table by "
                    + "table in foreign-key order: a deterministic direct mapping, then LLM enrichment "
                    + "checked by RIGOR's rules and a Judge-LLM, with provenance to the schema.")
            .field("Best suited for", "Generating an ontology grounded in a relational database "
                    + "schema")
            .field("Required inputs", "Relational schema: RIGOR's JSON or SQL DDL (CREATE TABLE)")
            .field("Optional inputs/context", "Schema documentation, ontologies to reuse, the "
                    + "open ontology as seed")
            .field("Generation/extension", "Both — generate from scratch or extend the open ontology")
            .field("Generation granularity", "Incremental; processes tables in foreign-key order "
                    + "and builds the ontology table by table")
            .field("Reuse / ODP support", "Retrieves context from ontologies to reuse; no "
                    + "dedicated ODP mechanism")
            .field("Interaction level", "Automated per table; the Judge-LLM validates each "
                    + "fragment; every change is reviewed before Apply")
            .field("Validation/repair", "RIGOR's deterministic rules, then the Judge-LLM (on by "
                    + "default), at most two corrections per table; then the Quality check tab "
                    + "(syntax, OWL 2 DL, reasoner)")
            .field("Provenance", "Yes — every axiom records its table and how it was accepted")
            .field("Output", "OWL 2 DL ontology with labels, comments, restrictions, keys, "
                    + "hierarchies, alignments and provenance")
            .field("Suitable domains", "Any domain represented by a relational database; not "
                    + "intended for generic CQ/text-only ontology generation")
            .field("Strengths", "Full schema coverage; semantic enrichment; validated fragments; "
                    + "provenance; fast, no embedding model")
            .field("Limitations", "Lite version of RIGOR: lexical (BM25) retrieval instead of "
                    + "embeddings, Turtle instead of Manchester syntax deltas, no OOPS! and no "
                    + "knowledge-graph population")
            .field("Target user", "Database owners, domain experts, data engineers, or ontology "
                    + "engineers who want to derive a semantic ontology from an existing "
                    + "relational database")
            .field("Expected expertise", "Knowledge of the database and domain helps when "
                    + "reviewing the enriched fragments")
            .reference("Fathallah, Nadeen, et al. \"Retrieval-Augmented Generation of Ontologies "
                    + "from Relational Databases.\" ISWC (2026).", "https://github.com/NadeenAhmad/RIGOR")
            .build();

    public static final Methodology ONTOEXTEND = new Builder("OntoExtend")
            .require(Signal.ONTOLOGY_FRAGMENT)
            .require(Signal.COMPETENCY_QUESTIONS, Signal.DOMAIN_INFO)
            .optional(Signal.DOMAIN_DOCUMENT)
            .specificity(3)
            .oneLiner("Requirement-driven extension of an existing ontology: retrieves relevant "
                    + "classes, properties and shapes from your reference ontologies, then "
                    + "generates one fragment per competency question.")
            .field("Best suited for", "Requirement-driven extension of an existing ontology using "
                    + "competency questions. It can also support incremental ontology generation")
            .field("Required inputs", "One or more existing reference/seed ontologies in Turtle "
                    + "or OWL, plus and/or one or more competency questions")
            .field("Optional/additional context", "Previously generated fragments; SHACL shapes "
                    + "contained in the reference ontologies; configurable modeling instructions "
                    + "or prompt profiles; CQ identifiers for batch processing")
            .field("Generation/extension", "Primarily ontology extension. New ontology "
                    + "construction is possible")
            .field("Generation granularity", "One ontology fragment per competency question. In "
                    + "batch mode, fragments are generated sequentially and combined into an "
                    + "extended ontology; earlier fragments can be indexed and reused in later "
                    + "steps")
            .field("Reuse / ODP support", "Strong explicit reuse through retrieval of relevant "
                    + "classes, properties, axioms, restrictions, and SHACL shapes from the "
                    + "supplied ontologies. No dedicated ODP-selection mechanism, although ODP "
                    + "ontologies could be supplied as reference material")
            .field("Interaction level", "Mostly automated retrieval–generation–integration "
                    + "pipeline. Users provide the ontology, CQs, and modeling profile, then "
                    + "review the generated extensions")
            .field("Validation/repair", "Built-in Turtle syntax validation and configurable "
                    + "property/profile checks; invalid fragments are retried or flagged. The "
                    + "research evaluation also uses OOPS!, Pellet consistency checking, CQ "
                    + "verification, and expert review, but not all of these are implemented as "
                    + "automatic repair stages")
            .field("Provenance", "Limited operational traceability through CQ-specific fragment "
                    + "files, CQ identifiers, source grouping, and run logs. No formal, "
                    + "ontology-level provenance representation is reported")
            .field("Output", "CQ-specific OWL or SHACL TBox fragments in Turtle and, in batch "
                    + "mode, a combined ontology. Outputs may include classes, object and "
                    + "datatype properties, restrictions, hierarchies, annotations, and SHACL "
                    + "shapes, depending on the selected profile")
            .field("Suitable domains", "Potentially domain-agnostic wherever an existing ontology "
                    + "or reusable core model and CQs are available. Evaluated on "
                    + "circular-economy and industrial-manufacturing ontologies")
            .field("Strengths", "Explicit grounding and reuse; scalable retrieval from large "
                    + "ontologies; incremental generation; configurable OWL/SHACL modeling "
                    + "profiles; syntax checking; good requirement coverage in the reported "
                    + "evaluation")
            .field("Limitations", "Requires an existing reference or seed ontology; quality "
                    + "depends on CQ specificity and the modeling instructions; integration is "
                    + "mainly deduplication and concatenation; generated fragments can still "
                    + "contain weak naming, missing connections, or incorrect semantic "
                    + "restrictions and require expert review")
            .field("Target user", "Ontology engineers, domain experts, and organizations that "
                    + "want to maintain or incrementally construct an ontology from reusable "
                    + "core models and evolving requirements")
            .field("Expected expertise", "Domain knowledge is needed to formulate precise CQs. "
                    + "Ontology engineering expertise is helpful for selecting reference "
                    + "ontologies, configuring modeling profiles, and reviewing semantic "
                    + "correctness")
            .reference("Lippolis, Anna Sofia, et al. \"OntoExtend: A Framework for "
                    + "Requirement-driven and Scalable Ontology Extension with LLMs.\" "
                    + "Semantics (2026).", "")
            .build();

    public static final Methodology ONTOGENIA = new Builder("Ontogenia")
            .require(Signal.COMPETENCY_QUESTIONS)
            .require(Signal.DESIGN_PATTERNS)
            .optional(Signal.USER_STORIES)
            .specificity(3)
            .executable(true)
            .workflow("1. Purpose & scope",
                    "2. Add CQs and design patterns",
                    "3. Generate or edit ontology",
                    "4. Review changes")
            .oneLiner("Generates an ontology or module from competency questions using "
                    + "metacognitive prompting, the eXtreme Design methodology, and curated "
                    + "Content Ontology Design Patterns.")
            .field("Best suited for", "Generating an ontology or ontology module from competency "
                    + "questions using metacognitive prompting, the eXtreme Design methodology, "
                    + "and curated Ontology Design Patterns")
            .field("Required inputs", "One or more competency questions, and expert-selected "
                    + "Content Ontology Design Patterns in OWL. A user story is optional and "
                    + "becomes the scenario (otherwise the description in Purpose & scope is used). "
                    + "The metacognitive procedure and the ontology-element guidelines are "
                    + "built into the plugin")
            .field("Optional/additional context", "Thematic grouping of CQs (one Competency "
                    + "questions input per theme); in grouped mode the output of earlier groups "
                    + "is carried into later ones")
            .field("In this build", "Runs the published prompt verbatim, one model call per CQ "
                    + "(or per thematic group), asking for Turtle. Each answer is parsed without "
                    + "fetching owl:imports, merged into one draft, autosaved per step, and "
                    + "routed to Change Preview. Generation is blocked until CQs and at least "
                    + "one non-empty pattern are supplied")
            .field("Generation/extension", "New ontology generation. It incrementally develops a "
                    + "new ontology by carrying previously generated output into later "
                    + "CQ-processing steps; it is not presented as a general mechanism for "
                    + "extending a supplied mature ontology")
            .field("Generation granularity", "Full ontology or ontology module, constructed "
                    + "incrementally from individual or thematically grouped sets of CQs")
            .field("Reuse / ODP support", "Yes — dedicated ODP support. Selected Content ODPs are "
                    + "injected into the prompt and may be imported or adapted in the generated "
                    + "ontology. In the reported experiment, eight ODPs were selected manually "
                    + "by ontology experts")
            .field("Interaction level", "Automated generation after input preparation. Human "
                    + "participation is important for creating CQs, selecting relevant ODPs, "
                    + "designing or adapting the procedure, and evaluating the ontology")
            .field("Validation/repair", "The metacognitive prompt asks the LLM to reflect on its "
                    + "modeling decisions, assess confidence, and test the ontology using "
                    + "instances. Formal evaluation is performed afterward with OntoMetrics, "
                    + "OOPS!, and an ontology expert. No automatic syntax, reasoning-based "
                    + "consistency repair, or OOPS!-guided repair loop is reported")
            .field("Provenance", "No formal provenance support reported. Experiment logs record "
                    + "prompts, responses, and token usage, but generated entities are not "
                    + "linked formally to their source CQs or ODPs")
            .field("Output", "An OWL ontology saved as an .owl file, demonstrated primarily using "
                    + "RDF/XML. It may contain classes, object and datatype properties, "
                    + "hierarchies, restrictions, ODP imports, disjointness axioms, and example "
                    + "individuals used for testing")
            .field("Suitable domains", "Methodologically domain-agnostic when appropriate CQs and "
                    + "ODPs are available. The published evaluation covers only the African "
                    + "Wildlife Ontology use case")
            .field("Strengths", "Explicitly methodology-guided; genuine ODP support; iterative "
                    + "and incremental construction; metacognitive self-evaluation; produced "
                    + "richer formalization and more varied OWL axioms in the reported experiment")
            .field("Limitations", "Early research prototype evaluated on one domain and one GPT-4 "
                    + "model; ODP selection is manual; no automated formal repair; reported "
                    + "outputs contain missing annotations and property hierarchies, incorrect "
                    + "domain/range assignments, overly specific properties, and occasional "
                    + "incorrect use of pattern elements. The authors conclude that expert "
                    + "oversight remains necessary")
            .field("Target user", "Ontology engineers and researchers studying methodology-guided "
                    + "ontology generation, together with domain experts who can formulate "
                    + "requirements and help select suitable patterns")
            .field("Expected expertise", "Moderate to high ontology-engineering expertise is "
                    + "advisable, particularly for ODP selection, interpreting CQs, and detecting "
                    + "logical or domain-modeling errors in the generated ontology")
            .reference("Lippolis, Anna Sofia, Miguel Ceriani, Sara Zuppiroli, and Andrea "
                    + "Giovanni Nuzzolese. \"Ontogenia: Ontology Generation with Metacognitive "
                    + "Prompting in Large Language Models.\" The Semantic Web: ESWC 2024 "
                    + "Satellite Events, LNCS 15344, pp. 259–265 (2025).", "")
            .build();

    /** Every method the Copilot can recommend, in no particular order. */
    public static List<Methodology> all() {
        List<Methodology> methods = new ArrayList<>();
        methods.add(DIRECT_NL_OWL);
        methods.add(NEON_GPT);
        methods.add(RIGOR);
        methods.add(ONTOEXTEND);
        methods.add(ONTOGENIA);
        return methods;
    }

    public static Methodology findByName(String name) {
        if (name == null) {
            return null;
        }
        // Projects saved before v0.9.7 call RIGOR-Lite "RIGOR".
        String wanted = "RIGOR".equals(name) ? RIGOR.name() : name;
        for (Methodology method : all()) {
            if (method.name().equals(wanted)) {
                return method;
            }
        }
        return null;
    }
}

