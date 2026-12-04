# Contributing

Thank you for helping improve Ontology Copilot.

## Issues

Report bugs and ideas as GitHub issues. For a bug, include the Ontology Copilot and Protégé versions, your operating system, the method or chat request involved, and what you expected. Do not include API keys. If the activity log helps, remove any content you do not want to share before attaching it.

## Pull requests

1. Keep each pull request focused on one change.
2. Build and test before you open it: `PROTEGE_APP="/path/to/Protégé.app" bash build.sh` must pass.
3. Add or update tests for the behavior you change.
4. Describe the change and how you tested it.

## New methods

Ontology Copilot integrates only ontology generation methods published in peer-reviewed venues, so that what users run can be traced to published, evaluated work. A new method needs a method card, an adapter that returns a draft, a rule for the method recommender, and tests. Follow the guide: https://github.com/NadeenAhmad/protege-ontology-copilot/blob/main/docs/ADDING-A-METHOD.md

## Privacy

Never commit API keys, ontologies you may not share, or activity logs.
