import com.example.protege.copilot.verification.RdflibSyntaxValidator;
import com.example.protege.copilot.verification.RdflibSyntaxValidator.Result;
import com.example.protege.copilot.verification.RdflibSyntaxValidator.Status;

public final class RdflibSyntaxSmoke {
    private static int count;
    private static void check(boolean ok, String message) {
        count++;
        if (!ok) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        if (args.length == 1 && "unavailable".equals(args[0])) {
            Result r = RdflibSyntaxValidator.validate("<urn:a> <urn:b> <urn:c> .");
            check(r.status() == Status.UNAVAILABLE, "Missing Python is NOT a pass: " + r.detail());
            System.out.println("RDFLIB MISSING-PYTHON CASE PASS");
            return;
        }
        Result valid = RdflibSyntaxValidator.validate(
                "@prefix : <https://example.org/> .\n:alice :enrolledIn :course .\n");
        check(valid.passed(), "Valid Turtle failed: " + valid.status() + " " + valid.detail());
        check(valid.triples() == 1, "Incorrect triple count");
        Result malformed = RdflibSyntaxValidator.validate("@prefix : <https://example.org/> .\n:alice :enrolledIn .");
        check(malformed.status() == Status.INVALID_TURTLE, "Malformed Turtle not rejected: " + malformed.status());
        check(!malformed.passed(), "Invalid Turtle must not pass");
        Result noPrefix = RdflibSyntaxValidator.validate("x:alice x:has x:course .");
        check(noPrefix.status() == Status.INVALID_TURTLE, "Undeclared prefix not rejected");
        Result empty = RdflibSyntaxValidator.validate("");
        check(empty.passed() && empty.triples() == 0, "Valid empty Turtle should parse as zero triples");
        Result unicode = RdflibSyntaxValidator.validate("<urn:a> <urn:label> \"Université 🎓\"@fr .");
        check(unicode.passed() && unicode.triples() == 1, "UTF-8 handling failed");
        Result missing = RdflibSyntaxValidator.validate(null);
        check(missing.status() == Status.INVALID_TURTLE, "Null input unexpectedly passed");
        Result huge = RdflibSyntaxValidator.validate("x".repeat(3_000_001));
        check(huge.status() == Status.INPUT_TOO_LARGE, "Oversized Turtle unexpectedly processed");
        // v0.9.5: the reason is shown with its line, column and the surrounding Turtle.
        String unbound = "@prefix : <https://example.org/> .\n:alice :knows :bob .\n:alice a foo:Person .\n";
        Result prefix = RdflibSyntaxValidator.validate(unbound);
        com.example.protege.copilot.verification.SyntaxErrorLocation at = prefix.location(unbound);
        check(prefix.status() == Status.INVALID_TURTLE, "Unbound prefix not rejected");
        check(at.line() == 3, "RDFLib line not reported: " + prefix.diagnostic());
        check(at.column() == 10, "RDFLib column not reported: " + prefix.diagnostic());
        check(at.excerpt().contains("→ 3 | :alice a foo:Person ."), "Excerpt misses the failing line: " + at.excerpt());
        check(at.plainExplanation().contains("@prefix"), "Unbound prefix not explained: " + at.plainExplanation());
        String cut = "@prefix : <https://example.org/> .\n:alice :knows :bob ;\n:likes :carol .\n:dave a :Person";
        Result truncated = RdflibSyntaxValidator.validate(cut);
        check(truncated.status() == Status.INVALID_TURTLE,
                "A cut-off document must be invalid Turtle, not a tool error: " + truncated.status() + " " + truncated.detail());
        check(truncated.location(cut).line() == 4, "Cut-off document should point at its last line: " + truncated.diagnostic());
        check(!RdflibSyntaxValidator.installCommand().isEmpty() && RdflibSyntaxValidator.installCommand().contains("pip install rdflib"),
                "Install command missing");
        System.out.println("RDFLIB JAVA BRIDGE PASS: " + count + " assertions");
    }
}
