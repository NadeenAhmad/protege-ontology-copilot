# Ontology Copilot: source code

Ontology Copilot is a Protégé plugin for LLM-assisted ontology development. It integrates four peer-reviewed ontology generation methods (NeOn-GPT, Ontogenia, RIGOR-Lite, and a single-prompt baseline), recommends a method for the user's material, and offers a chat that explains and edits the active ontology. Every proposed change arrives as a change set that the user reviews, with the findings of quality checks, before applying it through Protégé.

This folder contains the source code. To install and use the plugin, see the user documentation at **https://github.com/NadeenAhmad/protege-ontology-copilot**.

## Requirements

- Protégé 5.6.7 or a later 5.6 release. The build compiles against the JARs inside your Protégé installation.
- JDK 11 or later, with `javac`, `jar`, `javap`, and `jdeps` on the `PATH` (sources are compiled with `--release 11`).
- `bash`, `unzip`, and `python3` (used by build checks). The Ontogenia tests need `pandas` in that `python3`.
- Python with RDFLib for the syntax check. `install.sh` offers to set it up for the plugin; for the tests, set `COPILOT_PYTHON` to a Python that has RDFLib.
- Optional: an LLM provider (OpenAI, OpenRouter, Anthropic, Google Gemini) or a local LLM through Ollama, to run the methods and the chat.

The scripts expect the macOS layout of `Protégé.app` (`Contents/bundles`, `Contents/plugins`). On Windows or Linux, use the released JAR from the user documentation, or adapt the paths in the scripts.

## Build and install

```bash
# Build the JAR and run the offline tests (nothing is installed)
COPILOT_PYTHON="/path/to/python-with-rdflib" PROTEGE_APP="/path/to/Protégé.app" bash build.sh

# Quit Protégé, then install the JAR into that Protégé
PROTEGE_APP="/path/to/Protégé.app" bash install.sh
```

`build.sh` writes `target/protege-ontology-copilot-<version>.jar` and stops at the first failing check. `install.sh` backs up any earlier Ontology Copilot JAR before replacing it, and offers to install RDFLib into a private Python environment.

In Protégé, open **Window ▸ Tabs ▸ Ontology Copilot**.

## Tests

`build.sh` runs the offline test suites after packaging, against the OWL API of your Protégé. To run the full verification without installing anything:

```bash
bash verify-on-mac.sh "/path/to/Protégé.app"
```

Some tests are opt-in because they need a running service or more time:

- `bash test/run-tests.sh` also runs a live test when an Ollama server is running on `127.0.0.1:11434`.
- `RIGOR_E2E_TEST=1 bash verify-on-mac.sh …` adds the end-to-end RIGOR-Lite run.

The offline tests need no API key: tests of LLM behavior use recorded replies in `test/fixtures` or local fakes, and only the opt-in tests above call a local Ollama server.

## Code map

All sources are under `src/main/java/com/example/protege/copilot/`.

| Package | What it contains |
|---|---|
| `analysis` | The methods (`NeonGptGenerator`, `OntogeniaGenerator`, `RigorLiteGenerator`, `DirectNlOwlGenerator`), method cards (`Methodology`), the method recommender (`MethodRecommender`), the chat's edit planner (`DirectEditPlanner`, `DirectEditProposalBuilder`), reuse search, and design pattern search |
| `verification` | Quality checks: RDFLib syntax check, OWL 2 DL profile check, reasoner check on a detached copy, OOPS! client, and competency-question screening |
| `llm` | The LLM gateway and the provider clients |
| `model` | The project, its inputs, and change sets (`ChangeProposal`, `ProposedChange`) |
| `ui` | The Protégé tab and its steps (Purpose & scope, Inputs, Generate, Review & apply), Change Preview, the Checks tab, and the chat |
| `activity` | The local activity log |

Resources (plugin descriptors, the design pattern catalogue, common vocabularies, the RDFLib probe, and the logo) are under `src/main/resources/`.

## Adding a method

Authors of peer-reviewed ontology generation methods can add their method with a method card, an adapter that returns a draft, and a rule for the method recommender. Review, quality checks, Apply, and Undo then work for it as for the other methods. See the guide: https://github.com/NadeenAhmad/protege-ontology-copilot/blob/main/docs/ADDING-A-METHOD.md

## Privacy

API keys are never stored in the source tree, the plugin JAR, or the plugin's settings. They come from the operating system's key store, an environment variable, or the current session only. The activity log stays on the user's machine.

## License

MIT, see `LICENSE`. Material from other sources is listed in `THIRD-PARTY-NOTICES.md`. Changes per version are in `CHANGELOG.md`; contributions are welcome, see `CONTRIBUTING.md`.
