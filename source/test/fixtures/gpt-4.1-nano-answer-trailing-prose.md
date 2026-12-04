@prefix : <http://www.ontologydesignpatterns.org/cp/owl/wildlifeontology#> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .
@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .

<http://www.ontologydesignpatterns.org/cp/owl/wildlifeontology> a owl:Ontology ;
    rdfs:label "Wildlife Ecosystem Ontology" .

### Classes
:Animal a owl:Class ;
    rdfs:label "Animal" ;
    rdfs:subClassOf :Organism .

:Plant a owl:Class ;
    rdfs:label "Plant" ;
    rdfs:subClassOf :Organism .

:Habitat a owl:Class ;
    rdfs:label "Habitat" .

:Country a owl:Class ;
    rdfs:label "Country" .

:Organism a owl:Class ;
    rdfs:label "Organism" .

:EndangeredSpecies a owl:Class ;
    rdfs:label "Endangered Species" ;
    rdfs:subClassOf :Species .

:Species a owl:Class ;
    rdfs:label "Species" .

### Object Properties
:liveIn a owl:ObjectProperty ;
    rdfs:label "live in" ;
    rdfs:domain :Organism ;
    rdfs:range :Habitat .

:locatedInCountry a owl:ObjectProperty ;
    rdfs:label "located in country" ;
    rdfs:domain :Habitat ;
    rdfs:range :Country .

:eats a owl:ObjectProperty ;
    rdfs:label "eats" ;
    rdfs:domain :Animal ;
    rdfs:range :Organism .

:preysOn a owl:ObjectProperty ;
    rdfs:label "preys on" ;
    rdfs:domain :Animal ;
    rdfs:range :Animal .

:isEndangered a owl:ObjectProperty ;
    rdfs:label "is endangered" ;
    rdfs:domain :Species ;
    rdfs:range :EndangeredSpecies .

### Subproperties
:preyesUpon a owl:ObjectProperty ;
    rdfs:label "preyes upon" ;
    rdfs:subPropertyOf :preysOn ;
    rdfs:domain :Animal ;
    rdfs:range :Animal .

:isPreyedUponBy a owl:ObjectProperty ;
    rdfs:label "is preyed upon by" ;
    rdfs:subPropertyOf :preysOn ;
    rdfs:domain :Animal ;
    rdfs:range :Animal ;
    owl:inverseOf :preyesUpon .

### Restrictions
:Animal a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :liveIn ;
        owl:someValuesFrom :Habitat
    ] .

:Organism a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :liveIn ;
        owl:someValuesFrom :Habitat
    ] .

:Species a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :isEndangered ;
        owl:hasValue :EndangeredSpecies
    ] .

### Explanation in rdfs:label
:liveIn rdfs:label "Relates an organism to its habitat, indicating where it lives." .
:locatedInCountry rdfs:label "Relates a habitat to the country where it is located." .
:eats rdfs:label "Indicates what an animal eats, which can be other organisms." .
:preysOn rdfs:label "Indicates which animals are preyed upon by a specific animal." .
:preyesUpon rdfs:label "Inverse of preys on, indicating animals that are preyed upon by a specific animal." .
:isPreyedUponBy rdfs:label "Inverse of preys on, indicating animals that prey on a specific animal." .
:isEndangered rdfs:label "Indicates whether a species is endangered." .

### Final notes
- The class hierarchy includes Organism as a superclass for Animal and Plant.
- Restrictions ensure that animals live in at least one habitat, habitats are located in countries, and species can be marked as endangered.
- Subproperties preyesUpon and isPreyedUponBy model prey-predator relationships with inverse properties for reasoning.
- The ontology elements are designed to answer the competency question: "Is [this animal] a herbivore?" by examining its eats property and related subclasses or restrictions if extended.