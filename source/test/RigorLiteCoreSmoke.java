package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * RIGOR-Lite Phase A, real OWLAPI, no model: the Java direct mapping is compared line by line
 * with the output of RIGOR's own app.py (direct_mapping_graph_for_table and
 * traverse_schema_fk_order, run on the same schema files; see test/fixtures/rigor). Also the
 * validator rules, the SQL DDL reader and the lexical retriever.
 */
public final class RigorLiteCoreSmoke {
    private static int count;
    private static void check(boolean ok, String what) {
        count++;
        if (!ok) throw new AssertionError(what);
    }

    static final String NS = "http://example.org/ontology#";
    static final String ONTO = "http://example.org/ontology";

    public static void main(String[] args) throws Exception {
        Path fixtures = Paths.get(args[0]);
        for (String name : new String[]{"chinook", "rd"}) {
            RigorSchema schema = RigorSchema.parse(read(fixtures.resolve("schema_" + name + ".json")));
            List<String> golden = Files.readAllLines(fixtures.resolve(name + "-direct-mapping.golden.txt"), StandardCharsets.UTF_8);
            String goldenOrder = golden.get(0).substring("ORDER ".length());
            check(String.join(" ", RigorDirectMapping.order(schema)).equals(goldenOrder),
                    name + ": FK order differs from RIGOR's: " + RigorDirectMapping.order(schema));
            Set<String> expected = new TreeSet<>();
            for (String line : golden) {
                if (line.startsWith("ORDER ") || line.startsWith("VALID ")) continue;
                expected.add(line.startsWith("HASKEY ") ? sortedKey(line) : line);
            }
            OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
            OWLOntology mapped = manager.createOntology(
                    new RigorDirectMapping(manager.getOWLDataFactory(), NS, ONTO).all(schema));
            Set<String> actual = normalize(mapped);
            Set<String> missing = new TreeSet<>(expected);
            missing.removeAll(actual);
            Set<String> extra = new TreeSet<>(actual);
            extra.removeAll(expected);
            check(missing.isEmpty() && extra.isEmpty(), name + ": direct mapping differs from RIGOR's.\nMissing: "
                    + first(missing) + "\nExtra: " + first(extra));
            RigorValidator.Report report = RigorValidator.validate(mapped, schema, schema.tables().keySet(), NS, NS);
            check(report.ok(), name + ": RIGOR's own mapping must pass the validator: " + report.errors());
            System.out.println(name + ": " + expected.size() + " facts identical to RIGOR's direct mapping");
        }

        // Validator: each rule fires on a broken graph.
        RigorSchema chinook = RigorSchema.parse(read(fixtures.resolve("schema_chinook.json")));
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        Set<OWLAxiom> base = new RigorDirectMapping(df, NS, ONTO).all(chinook);
        OWLDataProperty title = df.getOWLDataProperty(IRI.create(NS + "Album_Title"));
        OWLObjectProperty hasArtist = df.getOWLObjectProperty(IRI.create(NS + "Album_hasArtist"));
        OWLClass album = df.getOWLClass(IRI.create(NS + "Album"));
        check(errors(m, chinook, without(base, df.getOWLDeclarationAxiom(title))).contains("Missing DatatypeProperty for non-FK column Album.Title"),
                "missing column property detected");
        check(errors(m, chinook, with(base, df.getOWLDataPropertyDomainAxiom(title, df.getOWLClass(IRI.create(NS + "Artist")))))
                .contains("Album_Title has 2 domains"), "second domain detected");
        check(errors(m, chinook, with(base, df.getOWLDeclarationAxiom(df.getOWLDataProperty(IRI.create(NS + "Album_ArtistId")))))
                .contains("FK column Album.ArtistId also appears as DatatypeProperty"), "FK as data property detected");
        check(errors(m, chinook, with(base, df.getOWLDeclarationAxiom(df.getOWLDataProperty(hasArtist.getIRI()))))
                .contains("is both owl:ObjectProperty and owl:DatatypeProperty"), "punned property detected");
        OWLObjectProperty loop = df.getOWLObjectProperty(IRI.create(NS + "Album_relatedAlbum"));
        Set<OWLAxiom> looped = with(base, df.getOWLDeclarationAxiom(loop));
        looped.add(df.getOWLObjectPropertyDomainAxiom(loop, album));
        looped.add(df.getOWLObjectPropertyRangeAxiom(loop, album));
        check(errors(m, chinook, looped).contains("self-referential without explicit recursive justification"),
                "unjustified self-reference detected");
        check(!errors(m, chinook, base).contains("Employee_ReportsTo"), "RIGOR's commented self-reference is accepted");
        Set<OWLAxiom> rangeless = with(base, df.getOWLDataPropertyRangeAxiom(title, df.getOWLDatatype(IRI.create("http://example.org/MyType"))));
        check(errors(m, chinook, rangeless).contains("Album_Title has 2 ranges"), "extra range detected");
        OWLOntology foreign = m.createOntology(with(base,
                df.getOWLDeclarationAxiom(df.getOWLDataProperty(IRI.create("http://other.org/x#p")))));
        check(RigorValidator.validate(foreign, chinook, chinook.tables().keySet(), NS, NS).ok(),
                "properties outside the namespace are not judged");
        RigorValidator.Report partial = RigorValidator.validate(m.createOntology(
                new RigorDirectMapping(df, NS, ONTO).forTable("Artist", chinook)), chinook, Arrays.asList("Artist"), NS, NS);
        check(partial.ok(), "only processed tables are required: " + partial.errors());

        // SQL DDL.
        String ddl = "-- Chinook subset\n"
                + "CREATE TABLE \"Artist\" (\n  \"ArtistId\" INTEGER NOT NULL,\n  \"Name\" NVARCHAR(120),\n"
                + "  CONSTRAINT \"PK_Artist\" PRIMARY KEY (\"ArtistId\")\n);\n"
                + "CREATE TABLE IF NOT EXISTS dbo.[Album] (\n  [AlbumId] INT IDENTITY(1,1) PRIMARY KEY,\n"
                + "  [Title] NVARCHAR(160) NOT NULL,\n  [ArtistId] INT NOT NULL REFERENCES [Artist]([ArtistId]),\n"
                + "  [ReleaseDate] VARCHAR(10), s_GUID CHAR(36)\n);\n"
                + "CREATE TABLE `Employee` (\n  `EmployeeId` INTEGER, `ReportsTo` INTEGER, `Email` VARCHAR(60) UNIQUE,\n"
                + "  `Salary` NUMERIC(10,2) DEFAULT 0 CHECK (Salary >= 0),\n  PRIMARY KEY (`EmployeeId`)\n);\n"
                + "ALTER TABLE Employee ADD CONSTRAINT fk_mgr FOREIGN KEY (ReportsTo) REFERENCES Employee (EmployeeId);\n"
                + "CREATE INDEX idx_album ON Album(Title);\n";
        RigorSchema parsed = RigorSchema.parse(ddl);
        check(parsed.format().equals("SQL DDL") && parsed.tables().keySet().equals(new LinkedHashSet<>(Arrays.asList("Artist", "Album", "Employee"))),
                "DDL tables read, quoting and schema prefixes removed: " + parsed.tables().keySet());
        RigorSchema.Table albumTable = parsed.tables().get("Album");
        check(albumTable.columns().get("AlbumId").primaryKey() && albumTable.columns().get("Title").nullable() == Boolean.FALSE,
                "inline PRIMARY KEY and NOT NULL read");
        check(!albumTable.columns().containsKey("s_GUID"), "ETL columns dropped, as in RIGOR");
        check(albumTable.columns().get("ReleaseDate").xsdType().equals(RigorSchema.XSD + "date"),
                "RIGOR's date fix applies to DDL columns");
        check(albumTable.foreignKeys().size() == 1 && albumTable.foreignKeys().get(0).referencesTable().equals("Artist"),
                "inline REFERENCES read");
        RigorSchema.Table employee = parsed.tables().get("Employee");
        check(employee.columns().get("EmployeeId").primaryKey() && employee.columns().get("Email").unique(),
                "table-level PRIMARY KEY and column UNIQUE read");
        check(employee.columns().get("Salary").xsdType().equals(RigorSchema.XSD + "decimal"), "NUMERIC → xsd:decimal");
        check(employee.foreignKeys().size() == 1 && employee.foreignKeys().get(0).referencesTable().equals("Employee"),
                "ALTER TABLE … FOREIGN KEY read");
        check(parsed.tables().get("Artist").columns().get("ArtistId").primaryKey(), "CONSTRAINT … PRIMARY KEY read");
        check(parsed.warnings().size() == 1 && parsed.warnings().get(0).contains("CREATE INDEX"),
                "unread statements are reported: " + parsed.warnings());
        OWLOntology fromDdl = m.createOntology(new RigorDirectMapping(df, NS, ONTO).all(parsed));
        check(fromDdl.containsObjectPropertyInSignature(IRI.create(NS + "Album_hasArtist"))
                && fromDdl.containsObjectPropertyInSignature(IRI.create(NS + "Employee_ReportsTo"))
                && fromDdl.containsDataPropertyInSignature(IRI.create(NS + "Album_Title")), "DDL feeds the same mapping");
        check(RigorValidator.validate(fromDdl, parsed, parsed.tables().keySet(), NS, NS).ok(), "DDL mapping validates");
        check(String.join(" ", RigorDirectMapping.order(parsed)).equals("Artist Employee Album"), "DDL FK order");
        RigorSchema dangling = RigorSchema.parse("CREATE TABLE Track (TrackId INT PRIMARY KEY, GenreId INT REFERENCES Genre(GenreId));");
        check(dangling.warnings().get(0).contains("not in the schema"), "FK to a missing table is reported");
        boolean refused = false;
        try { RigorSchema.parse("SELECT 1;"); } catch (IllegalArgumentException e) { refused = e.getMessage().contains("CREATE TABLE"); }
        check(refused, "text without tables is refused");

        // Retrieval (replaces the embedding model).
        check(LexicalRetriever.chunk("abcdefghij", 4, 1).equals(Arrays.asList("abcd", "defg", "ghij")),
                "RIGOR's overlapping chunks");
        LexicalRetriever docs = new LexicalRetriever(Arrays.asList(
                "Invoices record what a customer bought and when.",
                "An album is a collection of tracks released by an artist.",
                "Media types describe file formats such as MPEG audio."));
        String query = LexicalRetriever.query("Album", chinook);
        check(query.startsWith("Album Album AlbumId Title ArtistId Artist"), "RIGOR's retrieval query: " + query);
        check(docs.top(query, 1).get(0).startsWith("An album"), "the relevant document ranks first");
        check(docs.top("zebra", 3).isEmpty(), "unrelated chunks are not returned");
        List<String> cards = LexicalRetriever.cards(mapped(m, chinook), "");
        check(cards.stream().anyMatch(c -> c.startsWith("Class: Album IRI: " + NS + "Album Label: Album")),
                "core cards in RIGOR's format: " + cards.get(0));
        check(cards.stream().anyMatch(c -> c.startsWith("Property: Album_hasArtist") && c.endsWith("Range: " + NS + "Artist")),
                "property cards carry their range");
        loop();
        System.out.println("RIGOR-LITE CORE (real OWLAPI): " + count + " assertions passed");
    }

    /** A scripted model: per table, a queue of Gen answers and Judge answers. */
    static class Script implements com.example.protege.copilot.llm.LlmClient {
        final Map<String, Deque<String>> gen = new HashMap<>();
        final Map<String, Deque<String>> judge = new HashMap<>();
        final List<String> calls = new ArrayList<>();
        String failOn = "";
        Script gen(String table, String... answers) { gen.computeIfAbsent(table, k -> new ArrayDeque<>()).addAll(Arrays.asList(answers)); return this; }
        Script judge(String table, String... answers) { judge.computeIfAbsent(table, k -> new ArrayDeque<>()).addAll(Arrays.asList(answers)); return this; }
        @Override public String complete(String system, String user) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("table '([^']+)'").matcher(user);
            String table = m.find() ? m.group(1) : "?";
            boolean isJudge = system.contains("validation expert");
            calls.add((isJudge ? "judge:" : "gen:") + table);
            if (table.equals(failOn)) throw new IllegalStateException("provider down");
            Deque<String> queue = (isJudge ? judge : gen).get(table);
            if (queue == null || queue.isEmpty()) return isJudge ? APPROVED : enrich(table);
            return queue.poll();
        }
        @Override public String previewRequestBody(String a, String b) { return b; }
        @Override public String describeDestination() { return "script"; }
    }

    static final String APPROVED = "Decision: APPROVED\nCritical issues (must fix before merging): none\n"
            + "Important issues (should fix before merging): none\nMinor issues (can fix in a later pass): none\n"
            + "Corrected fragment: N/A";

    static String enrich(String table) {
        return ":" + table + " rdfs:comment \"" + table + " enriched by the Gen-LLM.\"@en ;\n"
                + "    prov:wasDerivedFrom <" + ONTO + "/provenance/" + table + "> .\n";
    }

    static RigorLiteGenerator.Result run(RigorSchema schema, Script model, boolean judge, Map<String, String> resume,
                                         OWLOntology seed, Map<String, String> saved) {
        return RigorLiteGenerator.run(schema, NS, ONTO, seed, Collections.singletonList("docs: An album has tracks by an artist."),
                Collections.<String>emptyList(), model, new RigorLiteGenerator.Progress() {
                    @Override public void onTable(int i, int n, String t, String step) { }
                    @Override public void onTableDone(int i, int n, RigorLiteGenerator.TableRecord r, String delta, boolean reused) {
                        if (saved != null) saved.put(r.table(), delta);
                    }
                }, new RigorLiteGenerator.Options(judge, resume));
    }

    static void loop() throws Exception {
        RigorSchema schema = RigorSchema.parse("CREATE TABLE Artist (ArtistId INT PRIMARY KEY, Name VARCHAR(120));\n"
                + "CREATE TABLE Album (AlbumId INT PRIMARY KEY, Title VARCHAR(160) NOT NULL, ArtistId INT REFERENCES Artist(ArtistId));");
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLAnnotationAssertionAxiom albumComment = df.getOWLAnnotationAssertionAxiom(IRI.create(NS + "Album"),
                df.getOWLAnnotation(df.getRDFSComment(), df.getOWLLiteral("Album enriched by the Gen-LLM.", "en")));

        // Approved on the first attempt: 2 calls per table, both tables enriched.
        Script ok = new Script();
        RigorLiteGenerator.Result r = run(schema, ok, true, null, null, null);
        check(ok.calls.equals(Arrays.asList("gen:Artist", "judge:Artist", "gen:Album", "judge:Album")),
                "Gen then Judge, per table, in FK order: " + ok.calls);
        check(r.calls() == 4 && r.tables().get(1).outcome().equals("enriched (Judge: APPROVED)"), "approved enrichment kept");
        check(r.axioms().contains(albumComment), "the enrichment is in the result");
        check(r.origins().get(albumComment).contains("table Album · Gen-LLM enrichment · Judge: APPROVED"), "origin of an enrichment axiom");
        OWLAxiom mappedDomain = df.getOWLObjectPropertyDomainAxiom(df.getOWLObjectProperty(IRI.create(NS + "Album_hasArtist")),
                df.getOWLClass(IRI.create(NS + "Album")));
        check(r.origins().get(mappedDomain).contains("direct mapping (deterministic)"), "origin of a mapped axiom");
        check(RigorValidator.validate(m.createOntology(r.axioms()), schema, schema.tables().keySet(), NS, NS).ok(),
                "the result satisfies RIGOR's rules");
        RigorSchema dated = RigorSchema.parse("CREATE TABLE Album (AlbumId INT PRIMARY KEY, ReleaseDate DATE);");
        RigorLiteGenerator.Result datedResult = run(dated, new Script(), false, null, null, null);
        OWLAxiom dateDeclaration = df.getOWLDeclarationAxiom(df.getOWLDatatype(IRI.create(RigorSchema.XSD + "date")));
        check(datedResult.axioms().contains(dateDeclaration)
                && datedResult.origins().get(dateDeclaration).contains("OWL 2 DL needs it declared"),
                "xsd:date is declared, with an origin that says why");
        check(com.example.protege.copilot.verification.Owl2DlProfileVerifier.check(m.createOntology(datedResult.axioms())).passed(),
                "the result is OWL 2 DL");

        // Broken Turtle, then a rule violation, then valid: errors go back, no Judge call for broken fragments.
        Script fixes = new Script().gen("Album", ":Album rdfs:comment \"unterminated .",
                ":Album_ArtistId a owl:DatatypeProperty ; rdfs:domain :Album ; rdfs:range xsd:integer .",
                enrich("Album"));
        List<String> prompts = new ArrayList<>();
        Script spying = new Script() {
            @Override public String complete(String system, String user) { prompts.add(user); return fixes.complete(system, user); }
        };
        r = run(schema, spying, true, null, null, null);
        check(fixes.calls.equals(Arrays.asList("gen:Artist", "judge:Artist", "gen:Album", "gen:Album", "gen:Album", "judge:Album")),
                "broken and rule-violating fragments are retried without a Judge call: " + fixes.calls);
        check(prompts.get(3).contains("was not valid Turtle") && prompts.get(3).contains("→"), "parse error and its line go back");
        check(prompts.get(4).contains("also appears as DatatypeProperty"), "RIGOR's rule errors go back");
        check(r.tables().get(1).attempts().size() == 3 && r.tables().get(1).outcome().contains("Judge: APPROVED (attempt 3)"),
                "three attempts recorded: " + r.tables().get(1).attempts());
        // v0.9.8: line numbers count from the model's own answer; rejected fragments are kept for the report.
        check(r.tables().get(1).attempts().get(0).contains("line 1"),
                "parse error located in the model's answer, not the added prefixes: " + r.tables().get(1).attempts().get(0));
        check(prompts.get(3).contains("→ 1 | :Album rdfs:comment"), "the failing line of the answer goes back: " + prompts.get(3));
        List<String> rejectedFragments = r.tables().get(1).rejectedFragments();
        check(rejectedFragments.size() == 2 && rejectedFragments.get(0).startsWith("Attempt 1 (did not parse at line 1")
                && rejectedFragments.get(0).contains(":Album rdfs:comment \"unterminated .")
                && rejectedFragments.get(1).startsWith("Attempt 2 (RIGOR's rules failed)")
                && rejectedFragments.get(1).contains(":Album_ArtistId a owl:DatatypeProperty"),
                "each rejected fragment is kept with its reason: " + rejectedFragments);
        check(r.tables().get(0).rejectedFragments().isEmpty(), "accepted fragments are not listed as rejected");
        check(RigorLiteGenerator.relocate("Encountered \" at line 9, column 21.", 7).contains("line 2, column 21"),
                "line numbers shifted back by the added prefix lines");

        // Judge corrections replace the fragment; rejections are retried; three rejections keep the mapping only.
        String corrected = "Decision: APPROVED_WITH_CORRECTIONS\nCritical issues: none\nImportant issues:\n- comment too vague\n"
                + "Minor issues: none\nCorrected fragment:\n```turtle\n:Artist rdfs:comment \"CORRECTED_BY_JUDGE\"@en .\n```";
        String rejected = "**Decision:** REJECTED\nCritical issues (must fix before merging):\n- invents a column\n"
                + "Important issues: none\nMinor issues: none\nCorrected fragment: N/A";
        Script judged = new Script().judge("Artist", corrected).judge("Album", rejected, rejected, rejected);
        r = run(schema, judged, true, null, null, null);
        check(r.axioms().stream().anyMatch(a -> a.toString().contains("CORRECTED_BY_JUDGE"))
                && r.axioms().stream().noneMatch(a -> a.toString().contains("Artist enriched by the Gen-LLM")),
                "the Judge's corrected fragment is used instead of the original");
        check(r.tables().get(0).outcome().contains("APPROVED_WITH_CORRECTIONS"), "correction recorded");
        check(r.tables().get(1).outcome().startsWith("direct mapping only") && !r.axioms().contains(albumComment),
                "three rejections keep the direct mapping only");
        check(r.tables().get(1).attempts().get(0).contains("invents a column"), "the Judge's issues are recorded");
        check(r.tables().get(1).rejectedFragments().size() == 3
                && r.tables().get(1).rejectedFragments().get(2).contains("Album enriched by the Gen-LLM"),
                "the fragments the Judge rejected are kept");
        check(judged.calls.size() == 2 + 6, "at most three Gen/Judge rounds per table: " + judged.calls);

        // Judge off: one call per table.
        Script fast = new Script();
        r = run(schema, fast, false, null, null, null);
        check(fast.calls.size() == 2 && r.tables().get(0).outcome().contains("Judge off"), "Judge off halves the calls");

        // Stop/failure and resume: finished tables are kept, only the rest is called.
        Map<String, String> saved = new LinkedHashMap<>();
        Script down = new Script();
        down.failOn = "Album";
        boolean failed = false;
        try { run(schema, down, true, null, null, saved); } catch (RigorLiteGenerator.TableFailure e) { failed = e.table().equals("Album"); }
        check(failed && saved.keySet().equals(Collections.singleton("Artist")), "a failure names its table; finished tables were reported");
        Script resumed = new Script();
        r = run(schema, resumed, true, saved, null, null);
        check(resumed.calls.equals(Arrays.asList("gen:Album", "judge:Album")), "resume calls only the remaining table: " + resumed.calls);
        check(r.tables().get(0).outcome().equals("kept from the stopped run")
                && r.axioms().stream().anyMatch(a -> a.toString().contains("Artist enriched by the Gen-LLM")),
                "the saved enrichment is kept");

        // The open ontology is the seed: used as context, never re-proposed.
        OWLAxiom seedAxiom = df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create(NS + "MusicWork")));
        OWLOntology seed = m.createOntology(Collections.singleton(seedAxiom));
        r = run(schema, new Script(), true, null, seed, null);
        check(!r.axioms().contains(seedAxiom), "seed axioms are not proposed again");

        // Prompts follow RIGOR's wording, in Turtle.
        String prompt = RigorLiteGenerator.genPromptPreview(schema, "Album", NS);
        check(prompt.contains("[DIRECT MAPPING FOR THIS TABLE]") && prompt.contains("Album_hasArtist")
                && prompt.contains("[MANDATORY TASKS]") && prompt.contains("Output only Turtle"), "Gen prompt");
        check(prompt.contains("\"references_table\": \"Artist\""), "schema JSON with FK targets");
    }

    static OWLOntology mapped(OWLOntologyManager m, RigorSchema schema) throws Exception {
        return m.createOntology(new RigorDirectMapping(m.getOWLDataFactory(), NS, ONTO).all(schema));
    }

    static String errors(OWLOntologyManager m, RigorSchema schema, Set<OWLAxiom> axioms) throws Exception {
        OWLOntology o = m.createOntology(axioms);
        String text = String.join("\n", RigorValidator.validate(o, schema, schema.tables().keySet(), NS, NS).errors());
        m.removeOntology(o);
        return text;
    }

    static Set<OWLAxiom> with(Set<OWLAxiom> base, OWLAxiom extra) {
        Set<OWLAxiom> out = new LinkedHashSet<>(base);
        out.add(extra);
        return out;
    }

    static Set<OWLAxiom> without(Set<OWLAxiom> base, OWLAxiom gone) {
        Set<OWLAxiom> out = new LinkedHashSet<>(base);
        out.remove(gone);
        return out;
    }

    /** The same normalized facts the golden file was written with (test/fixtures/rigor). */
    static Set<String> normalize(OWLOntology o) {
        Set<String> out = new TreeSet<>();
        for (OWLClass c : o.getClassesInSignature()) if (o.isDeclared(c)) out.add("CLASS " + c.getIRI());
        for (OWLObjectProperty p : o.getObjectPropertiesInSignature()) {
            out.add("OBJPROP " + p.getIRI() + " " + joined(o.getObjectPropertyDomainAxioms(p), true) + " "
                    + joined(o.getObjectPropertyRangeAxioms(p), false));
        }
        for (OWLDataProperty p : o.getDataPropertiesInSignature()) {
            out.add("DATAPROP " + p.getIRI() + " " + joined(o.getDataPropertyDomainAxioms(p), true) + " "
                    + joined(o.getDataPropertyRangeAxioms(p), false));
        }
        for (OWLAnnotationAssertionAxiom a : o.getAxioms(AxiomType.ANNOTATION_ASSERTION)) {
            String subject = a.getSubject().toString().replaceAll("^<|>$", "");
            OWLAnnotationValue v = a.getValue();
            if (a.getProperty().isLabel()) {
                OWLLiteral l = (OWLLiteral) v;
                out.add("LABEL " + subject + " " + l.getLiteral() + "@" + l.getLang());
            } else if (a.getProperty().isComment()) {
                out.add("COMMENT " + subject + " " + ((OWLLiteral) v).getLiteral());
            } else if (a.getProperty().getIRI().toString().equals(RigorDirectMapping.PROV + "wasDerivedFrom")) {
                out.add("PROV " + subject + " " + v.toString().replaceAll("^<|>$", ""));
            }
        }
        for (OWLSubClassOfAxiom ax : o.getAxioms(AxiomType.SUBCLASS_OF)) {
            OWLClassExpression sup = ax.getSuperClass();
            String c = ax.getSubClass().asOWLClass().getIRI().toString();
            if (sup instanceof OWLQuantifiedRestriction) {
                OWLQuantifiedRestriction<?> r = (OWLQuantifiedRestriction<?>) sup;
                boolean some = sup instanceof OWLObjectSomeValuesFrom || sup instanceof OWLDataSomeValuesFrom;
                String prop = ((OWLEntity) r.getProperty()).getIRI().toString();
                String filler = ((OWLEntity) r.getFiller()).getIRI().toString();
                out.add((some ? "SOME " : "ONLY ") + c + " " + prop + " " + filler);
            }
        }
        for (OWLHasKeyAxiom k : o.getAxioms(AxiomType.HAS_KEY)) {
            List<String> items = new ArrayList<>();
            for (OWLPropertyExpression p : k.getPropertyExpressions()) items.add(((OWLEntity) p).getIRI().toString());
            Collections.sort(items);
            out.add("HASKEY " + k.getClassExpression().asOWLClass().getIRI() + " " + String.join(" ", items));
        }
        return out;
    }

    private static String joined(Set<? extends OWLAxiom> axioms, boolean domain) {
        List<String> out = new ArrayList<>();
        for (OWLAxiom a : axioms) {
            Object value = domain ? ((OWLPropertyDomainAxiom<?>) a).getDomain() : ((OWLPropertyRangeAxiom<?, ?>) a).getRange();
            out.add(((OWLEntity) value).getIRI().toString());
        }
        Collections.sort(out);
        return String.join("|", out);
    }

    static String sortedKey(String line) {
        String[] parts = line.split(" ");
        List<String> items = new ArrayList<>(Arrays.asList(parts).subList(2, parts.length));
        Collections.sort(items);
        return parts[0] + " " + parts[1] + " " + String.join(" ", items);
    }

    static String first(Set<String> lines) {
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (String line : lines) {
            if (n++ == 8) { out.append("\n  … ").append(lines.size() - 8).append(" more"); break; }
            out.append("\n  ").append(line);
        }
        return out.toString();
    }

    static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
}
