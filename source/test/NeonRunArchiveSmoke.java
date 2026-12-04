import com.example.protege.copilot.analysis.GeneratedDraftStore;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class NeonRunArchiveSmoke {
    public static void main(String[] args) throws Exception {
        String oldHome = System.getProperty("user.home");
        Path tmp = Files.createTempDirectory("neon-run-smoke-");
        System.setProperty("user.home", tmp.toString());
        try {
            String original = "@prefix : <http://bad> .\n:Example a owl:Class INVALID .";
            String trace = "# NeOn-GPT trace\n\n## 2. Generated CQs\nQ: Who manages a project?\n";
            GeneratedDraftStore.NeonRunFiles first = GeneratedDraftStore.archiveNeonRun(
                    original, trace, "Research Project Ontology");
            if (!Files.exists(first.original()) || !Files.exists(first.trace())) {
                throw new AssertionError("Original raw Turtle and stage trace must be saved before parsing");
            }
            if (!Files.readString(first.original()).equals(original)) {
                throw new AssertionError("Original raw Turtle must be preserved exactly");
            }
            if (Files.exists(Path.of(first.original().toString().replace(".ttl.original.txt", ".ttl")))) {
                throw new AssertionError("Invalid original must not be labeled as parsed TTL");
            }
            String repaired = "@prefix : <https://example.org/research#> .\n:ResearchProject a <http://www.w3.org/2002/07/owl#Class> .";
            Path finalTtl = first.saveParsed(repaired);
            first.record("Repair parsed successfully. Original retained.");
            if (!Files.readString(finalTtl).equals(repaired)) {
                throw new AssertionError("Parsed Turtle not written");
            }
            if (!Files.readString(first.original()).equals(original)) {
                throw new AssertionError("Repair overwrote original");
            }
            if (!Files.readString(first.trace()).contains("Original retained")) {
                throw new AssertionError("Repair status not recorded in trace");
            }
            if (!first.trace().toString().equals(finalTtl + ".neon-stages.md")) {
                throw new AssertionError("Trace filename must match final TTL filename");
            }
            GeneratedDraftStore.NeonRunFiles second = GeneratedDraftStore.archiveNeonRun(
                    original, trace, "Research Project Ontology");
            if (second.trace().equals(first.trace())) {
                throw new AssertionError("Separate runs must not overwrite each other");
            }
            System.out.println("NEON RUN ARCHIVING / REPAIR PRESERVATION PASSED");
        } finally {
            if (oldHome != null) System.setProperty("user.home", oldHome);
        }
    }
}
