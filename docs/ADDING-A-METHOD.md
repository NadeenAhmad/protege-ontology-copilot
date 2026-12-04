# Adding a generation method

Ontology Copilot is meant to grow with the community's methods. This guide is for authors of an ontology generation method who want to add theirs. Once a method is added, users get it in step 1 with its card and paper, the recommender can suggest it, and its drafts go through the same review, quality checks, Apply and Undo as every other method.

## Which methods can be added

- The method is described in a **peer-reviewed publication**. Its card cites the paper, and the recommendation shows that citation to users.
- It turns the user's inputs into an **ontology draft in Turtle** (or another syntax the OWL API reads), with one or more LLM calls.
- It calls the LLM **through Ontology Copilot's LLM gateway**, so it runs with every provider users can choose, including a local LLM.

## What to add

The source code is in [`source/`](../source/); paths below are under `source/src/main/java/com/example/protege/copilot/`.

1. **The method card** in `analysis/Methodology.java`. Create it with `new Builder("<name>")`:
   - `require(...)`: the inputs the method cannot run without. Several signals in one call mean "any one of them"; several calls must all be met.
   - `optional(...)`: the inputs it can also use.
   - `specificity(1–3)`: breaks ties in the recommender; the more specialized method wins.
   - `oneLiner(...)` and `field(label, value)`: the card users see. Use the same fields as the other cards: Best suited for, Required inputs, Optional/additional context, Generation/extension, Generation granularity, Reuse / ODP support, Interaction level, Validation/repair, Provenance, Output, Suitable domains, Strengths, Limitations, Target user, Expected expertise.
   - `reference(...)`: the full citation of the paper, and a link to its code if there is one.
   - `workflow(...)`: the steps of a run, as users see them.
   - `executable(true)` once the adapter runs. Until then, the card is neither recommended nor shown.
   - Add the card to `Methodology.all()`.

2. **The adapter**, a class in `analysis/` that builds the prompts from the project (`model/CopilotProject`: step 1's requirements and step 2's inputs) and returns Turtle. `DirectNlOwlGenerator` is the simplest example (one call); `NeonGptGenerator`, `OntogeniaGenerator` and `RigorLiteGenerator` show staged runs.
   - Call the LLM only through the gateway (`context.llm()`), never with your own HTTP client. Then the API key never reaches your code, and the method works with every provider.
   - Before the first call, pass the prompts to `PayloadGate.confirmAndCheck(...)`. It refuses unsafe endpoints and, if users ask for it in *Model & Settings*, shows them what will be sent and where before anything leaves their machine.
   - Add step 1's label language to the system prompt with `LabelLanguage.withRule(...)`.

3. **The run**, in `ui/AnalysisPanel.java`. In `generateOntology()`, branch on the method's name like the other methods, give the run button its text, log the run with `context.log("<method>_run", ...)`, parse the reply with `OntologyGenerator.parse(...)`, and hand the result to `showGeneratedTurtle(...)`. From there, the draft is saved as a Turtle file and becomes a change set in *Review & apply*. Never change the active ontology yourself.

4. **The inputs of step 2**: list the kinds of input the method reads in `ui/InputsPanel.kindsFor(...)`.

5. **Quality checks.** The structure check runs on every draft. If the method's paper validates with a syntax check, the OWL 2 DL profile and a reasoner, add the method to `verificationApplies()` in `ui/CopilotWorkspace.java`; if it uses OOPS!, add it to `OopsCheck.appliesTo(...)`.

6. **The recommender**, in `analysis/MethodRecommender.java`. From the card alone, `score(...)` already ranks the method by its required and optional inputs. Add a rule only when an input or a methodology should decide for it: `decidedByMaterial(...)` for inputs, `preferences(...)` for the methodology chosen in step 1. Also extend the per-method texts and lists in `tagline(...)`, `reads(...)` and `otherUser(...)`.

7. **Tests and documentation.** In `source/`, `PROTEGE_APP=/path/to/Protégé.app bash build.sh` compiles against the bundles of that Protégé and runs the tests; add a test for the adapter under `source/test/` (a fixed LLM reply is enough, so the test needs no key). Add the method, its paper and any new rule to [`RECOMMENDER.md`](RECOMMENDER.md), and the method to the README.

## The pull request

- One pull request per method, from a branch named after it.
- In the description: the paper with its DOI; what was adapted for Ontology Copilot and why (for example, Java instead of Python, or lexical instead of embedding-based retrieval); and the LLMs you tried.
- Attach a sample input and the draft it produced.

The maintainers review the card, the adapter and the recommender rule. After the merge, the method is part of the next release, which Protégé's plugin installer offers to everyone who installed Ontology Copilot.
