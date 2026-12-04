# Changelog

Changes to Ontology Copilot, newest first. Version 0.9.24 was the first public release; earlier versions were development builds.

The single-prompt baseline is called **Direct NL→OWL** in the plugin.

## 0.9.39
- The single-prompt baseline now cites the paper it adapts: da Silva, Köcher, Gehlhoff, and Fay (ETFA 2024).

## 0.9.38
- Every text box that users fill in can scroll, in Purpose & scope, Inputs, and the chat.

## 0.9.37
- The chat can move a class to another parent; the old parent link is removed.
- Rejected chat edits are recorded in the activity log.

## 0.9.36
- The chat adds a new class under `owl:Thing` when the request names no parent.

## 0.9.35
- Ontogenia shows its progress with elapsed time, like the other methods.
- Installing RDFLib checks the draft under review again, for every method.
- Purpose & scope: a plainer warning when both design patterns and ontologies to reuse are ticked.

## 0.9.34
- The method recommendation follows changes on the Purpose & scope page.
- It says when the recommended method does not follow the chosen ontology engineering methodology.
- Smaller wording fixes in the recommendation.

## 0.9.33
- Purpose & scope asks "What do you already have?". Ticked inputs count for the recommendation, which checks a database schema first (RIGOR-Lite), then design patterns (Ontogenia), then ontologies to reuse (NeOn-GPT).
- Optional fields are marked, and Next shows in red what is still missing.
- Every method uses the label language chosen in Purpose & scope.
- "Find terms to reuse…" sits next to the other input actions, and info windows open at full size.

## 0.9.32
- Chat: example requests that can be clicked, Enter to send, a built-in answer to "What can I ask?", and translated labels shown right after Apply.
- The settings window is called **Model & Settings**, and each quality check has one name.
- The Run NeOn-GPT window always shows both optional checks.
- How Ontogenia suggests design patterns is chosen in the Inputs step.
- Protégé tab layouts saved by older versions are repaired at start.

## 0.9.31
- Default LLM: GPT-5.6 Luna through OpenRouter. The model set-up bar appears at every start.
- The Inputs step offers only the input kinds that the chosen method reads.
- Start over saves the current ontology and opens a new one.
- Fixes: the box for Ontogenia's competency questions was too small; the single-prompt baseline stopped when users switched steps during a run.

## 0.9.30
- A "Set up your AI model first" bar while no LLM is ready.
- Output limit of 16,000 tokens for OpenRouter.
- The method description follows the method that the user picks.
- Clearer tab names in the review, such as "CQs".

## 0.9.29
- Step 1 is called **Purpose & scope**, with plainer names throughout.
- Slow actions show "Working on your request…" with changing words and a timer; chat replies carry the Copilot mark.
- The fix for critical OOPS! pitfalls also works after Apply.
- Fixes: NeOn-GPT kept a broken draft when RDFLib was missing; the reasoner check waited forever after Apply; the small-model warning appeared for hosted LLMs behind a local relay.

## 0.9.28
- OOPS! pitfall check for NeOn-GPT and Ontogenia drafts. The plugin asks once before sending a draft to the OOPS! service.
- One-click repair of critical pitfalls in NeOn-GPT drafts.
- The **Checks** tab replaces the Verification and Pitfalls tabs; draft problems are shown with plain causes and one-click fixes.

## 0.9.27
- Every pop-up can be resized.
- The graph view can zoom, fit, and open in its own window.
- Run progress keeps its place while it updates.

## 0.9.26
- The plugin has its own Protégé tab (Window ▸ Tabs ▸ Ontology Copilot).
- Named steps with Back and Next; the chat is always on the right; Tutorial, Settings, and Start over sit in the top bar.
- Apply waits for the quality checks and lists their findings once; the Applied screen has Undo.
- Apply no longer freezes while the key store is read.

## 0.9.25
- Primary buttons are filled blue on Windows and Linux too.

## 0.9.24
- First public release.
- The local activity log also records the guided tour and the Run report.
- The tour's welcome card shows the Ontology Copilot logo.

## 0.9.23
- `install.sh` offers to set up RDFLib in a private Python environment.
- The plugin says when the RDFLib syntax check could not run.

## 0.9.22
- NeOn-GPT's repair prompt is the same on every run.
- Property characteristics written without `a` are detected, and saved drafts are checked as strict Turtle.
- RIGOR-Lite asks for a long table in groups of columns when the output limit cuts it off.

## 0.9.21
- Very large drafts no longer crash the prefix check.

## 0.9.20
- The same inputs give the same requests and drafts on every run (stable names, sorted output).

## 0.9.19
- Default LLM timeout of 600 s.
- RIGOR-Lite retries once with twice the output limit; a cut-off Ontogenia answer no longer stops the run.
- The chat lists up to 1,200 classes to the LLM.

## 0.9.18
- Chat: accepts a single edit operation written without a list, adds a new superclass in one proposal, and keeps the language tag of a requested label.

## 0.9.17
- The guided tour is called Quickstart.
- Ontogenia always uses its revised prompt, names competency questions without a pattern suggestion, and models them more faithfully.

## 0.9.16
- A guided tour of the Copilot view.

## 0.9.15
- Default local LLM: `qwen2.5:14b` through Ollama.

## 0.9.14
- A warning for small local LLMs (8B parameters or fewer) in the chat.

## 0.9.13
- Chat: a new superclass above existing classes, domain and range changes, Undo from the chat, and the selected property as context.

## 0.9.12
- Methodology option "None — quick first draft".

## 0.9.11
- Method recommendation rules for four executable methods.
- Apply, Review, and Discard under chat replies.

## 0.9.10
- A Run report for the single-prompt baseline.
- The paper behind each method is shown under its description.

## 0.9.9
- Corrected NeOn-GPT method card, reuse tools hidden for Ontogenia, and a corrected RIGOR-Lite note in the recommender.

## 0.9.8
- RIGOR-Lite checked end to end; rejected fragments are kept in the Run report.

## 0.9.7
- **RIGOR-Lite**: an ontology from a relational database schema, table by table.

## 0.9.6
- NeOn-GPT searches for terms to reuse after the requirements specification, as in the NeOn methodology.
- "Find terms to reuse…" searches LOV, OLS, and built-in vocabularies.
- Provenance for each axiom in a NeOn-GPT draft.

## 0.9.5
- NeOn-GPT: each check explains its result, a run summary, and clearer setup fields.
- The build checks that the OSGi manifest imports every package the plugin uses.

## 0.9.4
- Ontogenia: search the ODPA design pattern repository; reuse patterns instead of duplicating them.
- Anthropic and Google Gemini as LLM providers.
- The chat works with a fixed set of edit operations and keeps the conversation.
- The Explanation tab lists a change's assumptions; the graph preview shows the affected part of the hierarchy; the sidebar can be folded.

## 0.9.3
- Apply and Discard at the top of Change Preview.
- The Explanation tab explains a single change with one LLM call.

## 0.9.2
- A Run button for each method, method recommendation rules, and one-line screen headers.

## 0.9.0 and 0.9.1
- NeOn-GPT (the stages of Extended NeOn-GPT) and Ontogenia in one plugin.
- Quality checks on a copy of each draft: RDFLib syntax check, OWL 2 DL profile check, reasoner check, optional OOPS! check, and an advisory review of competency questions.
- NeOn-GPT repairs a failing draft with at most two LLM calls, and replies cut off by the output limit are detected.
- Installer and OSGi class-loading fixes.

## 0.8.x
- Drafts are saved as Turtle files before review.
- Colors for added, removed, and changed rows in Change Preview.
- The chat can remove a single subclass link, with confirmation.
- Ontogenia can be run.
- A clearer Inputs step and more reliable NeOn-GPT runs (provenance, output limits).

## 0.6 and 0.7
- One review step, Change Preview, for every change to the active ontology.
- The chat turns edit requests into validated edit plans.
- The single-prompt baseline and the first method recommendation.
- Compatibility fixes for Protégé 5.6.7.
