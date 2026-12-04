#!/usr/bin/env python3
"""Isolated RDFLib syntax-only Turtle probe invoked by RdflibSyntaxValidator.

Protocol: exit 0 = parsed; 10 = invalid Turtle; 20 = missing RDFLib;
30 = internal/tool failure; 40 = oversized input. No ontology is edited.
"""
import pathlib
import sys

MAX_BYTES = 3_000_000


def location(exc):
    """Structured lines after the message: line=, column=, why=. Best effort only."""
    try:
        lines = getattr(exc, "lines", None)
        if isinstance(lines, int):
            print("line=" + str(lines + 1), file=sys.stderr)
        raw = getattr(exc, "_str", None)
        index = getattr(exc, "_i", None)
        if isinstance(raw, bytes):
            raw = raw.decode("utf-8", "replace")
        if isinstance(raw, str) and isinstance(index, int) and 0 <= index <= len(raw):
            print("column=" + str(index - raw.rfind("\n", 0, index)), file=sys.stderr)
        why = getattr(exc, "_why", None)
        if why:
            print("why=" + str(why).replace("\n", " ")[:300], file=sys.stderr)
    except Exception:  # never let the location report hide the syntax error itself
        pass


def main():
    if len(sys.argv) != 2:
        print("Expected exactly one Turtle file argument", file=sys.stderr)
        return 30
    source = pathlib.Path(sys.argv[1])
    try:
        if source.stat().st_size > MAX_BYTES:
            print("Turtle input exceeds 3 MB limit", file=sys.stderr)
            return 40
        text = source.read_text(encoding="utf-8")
    except (OSError, UnicodeError) as exc:
        print("Input read failed: " + str(exc)[:300], file=sys.stderr)
        return 30
    try:
        from rdflib import Graph
        from rdflib.exceptions import ParserError
        from rdflib.plugins.parsers.notation3 import BadSyntax
    except ImportError:
        print("RDFLib is not available in the configured Python environment", file=sys.stderr)
        return 20
    try:
        graph = Graph()
        graph.parse(data=text, format="turtle", publicID="urn:copilot:verification:")
    except BadSyntax as exc:
        print("Invalid Turtle: " + str(exc).replace("\n", " ")[:800], file=sys.stderr)
        location(exc)
        return 10
    except (ParserError, SyntaxError, ValueError) as exc:
        print("Invalid Turtle: " + str(exc).replace("\n", " ")[:800], file=sys.stderr)
        return 10
    except IndexError as exc:
        # RDFLib's N3/Turtle reader indexes past the end of a document that stops in the
        # middle of a statement (for example a cut-off model answer). That is a syntax
        # error in the input, not a failure of the tool.
        print("Invalid Turtle: unexpected end of input; a statement, bracket or string "
              "is not closed (RDFLib IndexError: " + str(exc)[:200] + ")", file=sys.stderr)
        print("line=" + str(max(1, text.count("\n") + (0 if text.endswith("\n") else 1))),
              file=sys.stderr)
        return 10
    except Exception as exc:
        print("RDFLib parse tool failure: " + type(exc).__name__ + ": " + str(exc)[:500], file=sys.stderr)
        return 30
    print("triples=" + str(len(graph)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
