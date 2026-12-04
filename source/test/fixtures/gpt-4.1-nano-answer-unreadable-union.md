@prefix : <http://www.ontologydesignpatterns.org/cp/owl/foodweb#> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .

<http://www.ontologydesignpatterns.org/cp/owl/foodweb> a owl:Ontology ;
    rdfs:label "Food Web Ontology" .

### Classes
:Animal a owl:Class ;
    rdfs:label "Animal" ;
    rdfs:comment "A class representing animal species or individual animals." .

:Plant a owl:Class ;
    rdfs:label "Plant" ;
    rdfs:comment "A class representing plant species or individual plants." .

:PlantPart a owl:Class ;
    rdfs:label "Plant Part" ;
    rdfs:comment "A class representing parts of plants, e.g., leaves, stems." .

:Species a owl:Class ;
    rdfs:label "Species" ;
    rdfs:comment "A class representing biological species." .

:EndangeredSpecies a owl:Class ;
    rdfs:label "Endangered Species" ;
    rdfs:comment "A subclass of Species representing species at risk." ;
    rdfs:subClassOf :Species ;
    owl:disjointWith :Species .

### Object Properties
:preysOn a owl:ObjectProperty ;
    rdfs:label "preys on" ;
    rdfs:comment "Indicates that an animal preys upon another species or entity." ;
    rdfs:domain :Animal ;
    rdfs:range :Species ;
    owl:inverseOf :isPreyedUponBy .

:isPreyedUponBy a owl:ObjectProperty ;
    rdfs:label "is preyed upon by" ;
    rdfs:comment "Indicates that a species or entity is preyed upon by another." ;
    rdfs:domain :Species ;
    rdfs:range :Animal ;
    owl:inverseOf :preysOn .

:eats a owl:ObjectProperty ;
    rdfs:label "eats" ;
    rdfs:comment "Indicates that an animal consumes another species or entity." ;
    rdfs:domain :Animal ;
    rdfs:range ( :Animal :Plant :PlantPart ) ;
    owl:inverseOf :isEatenBy .

:isEatenBy a owl:ObjectProperty ;
    rdfs:label "is eaten by" ;
    rdfs:comment "Indicates that a species or entity is eaten by another." ;
    rdfs:domain ( :Animal :Plant :PlantPart ) ;
    rdfs:range :Animal ;
    owl:inverseOf :eats .

### Datatype Properties
:hasDiet a owl:DatatypeProperty ;
    rdfs:label "has diet" ;
    rdfs:comment "Specifies the diet type of an animal, e.g., herbivore, carnivore, omnivore." ;
    rdfs:domain :Animal ;
    rdfs:range xsd:string .

:speciesName a owl:DatatypeProperty ;
    rdfs:label "species name" ;
    rdfs:comment "The scientific name of the species." ;
    rdfs:domain :Species ;
    rdfs:range xsd:string .

:status a owl:DatatypeProperty ;
    rdfs:label "status" ;
    rdfs:comment "The conservation status of a species, e.g., Endangered, Vulnerable." ;
    rdfs:domain :EndangeredSpecies ;
    rdfs:range xsd:string .

### Restrictions and Subclasses
:Animal a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :preysOn ;
        owl:someValuesFrom :Species
    ] .

:Plant a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :eats ;
        owl:someValuesFrom :PlantPart
    ] .

:EndangeredSpecies a owl:Class ;
    rdfs:subClassOf :Species ;
    owl:disjointWith :Species ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :status ;
        owl:hasValue "Endangered"
    ] .

### Final notes
# The ontology models animals, plants, plant parts, species, and endangered species.
# It captures predation and eating relationships with inverse properties.
# Restrictions specify that animals prey on species and eat plant parts.
# Endangered species are a subclass of species with a status property indicating their conservation status.