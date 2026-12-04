# Third-party notices

Ontology Copilot is released under the MIT License (see `LICENSE`). This file lists material from other sources that the repository contains or adapts.

## Not bundled

Protégé, the OWL API, the reasoners (for example HermiT), and their dependencies are provided by Protégé at runtime. They are not part of the plugin JAR. The plugin compiles against the JARs of an installed Protégé (see `README.md`).

RDFLib is not bundled. `install.sh` can install it into a private Python environment, and the plugin calls it through `src/main/resources/verification/rdflib_validate.py`, which is part of this project.

## Bundled resources (`src/main/resources`)

| File | Content | Origin |
|---|---|---|
| `patterns/odpa-catalogue.tsv` | Names, intents, domains, competency questions, and file paths of 132 content patterns (no pattern files) | ODPA patterns repository, https://github.com/odpa/patterns-repository, commit `bab4d82`; see the source for its license terms |
| `reuse/common-vocabularies.tsv` | 47 terms with short paraphrased definitions | FOAF (CC BY 1.0), DCMI Metadata Terms (CC BY 4.0), schema.org (CC BY-SA 3.0), and the W3C vocabularies SKOS, PROV-O, ORG, OWL-Time, and Basic Geo (W3C Document License); terms and IRIs belong to these vocabularies |
| `images/ontology-copilot-logo*.png` | Ontology Copilot logo | This project (MIT) |
| `verification/rdflib_validate.py` | RDFLib syntax probe | This project (MIT) |
| `plugin.xml`, `viewconfig-copilottab.xml`, `META-INF/MANIFEST.MF` | Plugin descriptors | This project (MIT) |

## Adapted method prompts and processes

| Method | Source | Notes |
|---|---|---|
| NeOn-GPT (Extended NeOn-GPT) | https://github.com/NadeenAhmad/neon-gpt-extended (MIT) | Prompts and process adapted in Java; no Python source copied |
| Ontogenia | https://github.com/dersuchendee/Ontogenia | Published prompts used as written; included with the permission of its authors, who are co-authors of Ontology Copilot |
| RIGOR (as RIGOR-Lite) | https://github.com/NadeenAhmad/RIGOR | Process reimplemented in Java with lexical (BM25) retrieval; included with the permission of its authors, who are co-authors of Ontology Copilot |
| Single-prompt baseline | da Silva et al., ETFA 2024 | Prompt adapted for any domain |

## Test fixtures (`test/fixtures`)

| File | Origin |
|---|---|
| `ontogenia-patterns.csv`, `ontogenia-procedure.txt` | Ontogenia repository, https://github.com/dersuchendee/Ontogenia; included with the permission of its authors, who are co-authors of Ontology Copilot |
| `specieseat-pattern.owl` | SpeciesEat content pattern, http://www.ontologydesignpatterns.org/cp/owl/fsdas/specieseat.owl |
| `rigor/schema_chinook.json`, `rigor/chinook-direct-mapping.golden.txt` | Schema of the Chinook sample database, https://github.com/lerocha/chinook-database (schema only, no data); see the source for its license terms |
| `rigor/schema_rd.json`, `rigor/rd-direct-mapping.golden.txt` | Relational schema from the RIGOR evaluation (schema only, no data); included with the permission of the RIGOR authors, who are co-authors of Ontology Copilot |
| `oops-answer-sample.xml` | Example response of the OOPS! service, https://oops.linkeddata.es |
| `gpt-*.md` | Recorded LLM replies used as test input |
