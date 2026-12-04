"""Reference prompts for OntogeniaSmokeTest, built the way Ontogenia's Python does.

The f-strings below are the published Ontogenia templates, unchanged. The only
departures are the two the plugin makes on purpose, both noted inline:
patterns with an empty Pattern_owl are left out (pandas would send NaN), and a
thematic group of CQs is rendered as "1. q 2. q" rather than a Python list repr.

Usage: python3 -I ontogenia_reference.py <fixtures dir> <output dir>
"""
import json
import os
import sys

import pandas as pd

fixtures, out = sys.argv[1], sys.argv[2]


def read_procedure(file_path):
    with open(file_path, 'r') as file:
        return file.read()


procedure = read_procedure(os.path.join(fixtures, 'ontogenia-procedure.txt'))

ontology_elements = "Classes, Object Properties, Datatype Properties. Object properties need to have domain and range. All of them need to have an explanation in the rdfs:label. You also need to add restrictions, and subclasses for both classes and object properties when applicable."

data = pd.read_csv(os.path.join(fixtures, 'ontogenia-patterns.csv'))
data = data[data['Pattern_owl'].notna()]  # plugin skips empty patterns
patterns_json = json.dumps({row['Name']: row['Pattern_owl'] for _, row in data.iterrows()})

scenario = "As a zoologist I want to know which animals eat which, so that I can study food webs. Café test."
CQ = "Which animal eats which other animal?"
group = ["Are there [these animals] in [this country]?", "Which animals are endangered?"]
group_cq = " ".join(f"{i + 1}. {q}" for i, q in enumerate(group))  # plugin rendering
previous_output = "@prefix ex: <http://example.org/awo#> .\nex:Animal a <http://www.w3.org/2002/07/owl#Class> ."


def single_prompt(patterns_json, CQ, scenario, procedure, ontology_elements):
    return (
        f"Read the following instructions: '{procedure}'. Based on the scenario: '{scenario}', design an ontology module that comprehensively answers the following competency question: '{CQ}'. You can use the following ontology design patterns in OWL format: {patterns_json}. Remember what are the ontology elements: {ontology_elements}. When you're done send me only the whole ontology you've designed in Turtle (.ttl) format, do not comment."
    )


def grouped_prompt(patterns_json, CQ, scenario, procedure, ontology_elements, previous_output=""):
    return (
        f"Following the previous output: '{previous_output}' Read the following instructions: '{procedure}'. Based on the scenario: '{scenario}', design an ontology module that comprehensively answers the following competency question: '{CQ}'. You can use the following ontology design patterns in OWL format: {patterns_json}. Remember what are the ontology elements: {ontology_elements}. When you're done send me only the whole ontology you've designed in Turtle (.ttl) format, do not comment."
    )


outputs = {
    'expected-patterns.json': patterns_json,
    'expected-single.txt': single_prompt(patterns_json, CQ, scenario, procedure, ontology_elements),
    'expected-grouped.txt': grouped_prompt(patterns_json, group_cq, scenario, procedure,
                                           ontology_elements, previous_output),
    'expected-pattern-names.txt': "\n".join(data['Name']),
}
os.makedirs(out, exist_ok=True)
for name, text in outputs.items():
    with open(os.path.join(out, name), 'w', encoding='utf-8', newline='') as handle:
        handle.write(text)
print("reference prompts written:", ", ".join(sorted(outputs)))
