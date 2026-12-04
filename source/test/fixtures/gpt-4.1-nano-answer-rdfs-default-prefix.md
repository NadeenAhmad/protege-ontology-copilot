@prefix : <http://www.w3.org/2000/01/rdf-schema#> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .
@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .

<http://www.ontologydesignpatterns.org/cp/owl/foodwebanimalwaterabsence.owl> a owl:Ontology ;
    rdfs:label "Animal Water Drinking Behavior Ontology" .

### Classes
:Animal a owl:Class ;
    rdfs:label "Animal" ;
    rdfs:comment "A living organism belonging to the kingdom Animalia, capable of voluntary movement and consuming resources." .

:Plant a owl:Class ;
    rdfs:label "Plant" ;
    rdfs:comment "A multicellular organism of the kingdom Plantae, capable of photosynthesis." .

:Habitat a owl:Class ;
    rdfs:label "Habitat" ;
    rdfs:comment "A natural environment where animals and plants live." .

:Country a owl:Class ;
    rdfs:label "Country" ;
    rdfs:comment "A nation with its own government, occupying a particular territory." .

:WaterBody a owl:Class ;
    rdfs:label "Water Body" ;
    rdfs:comment "A natural or artificial body of water such as lakes, rivers, or ponds." .

:EndangeredSpecies a owl:Class ;
    rdfs:label "Endangered Species" ;
    rdfs:comment "Species at risk of extinction." .

### Object Properties
:liveIn a owl:ObjectProperty ;
    rdfs:label "lives in" ;
    rdfs:comment "Relates an Animal or Plant to a Habitat." ;
    rdfs:domain owl:Thing ;
    rdfs:range :Habitat .

:locatedInCountry a owl:ObjectProperty ;
    rdfs:label "located in country" ;
    rdfs:comment "Relates an Animal, Plant, or Habitat to a Country." ;
    rdfs:domain owl:Thing ;
    rdfs:range :Country .

:liveInWaterBody a owl:ObjectProperty ;
    rdfs:label "lives in water body" ;
    rdfs:comment "Relates an Animal or Plant to a Water Body." ;
    rdfs:domain owl:Thing ;
    rdfs:range :WaterBody .

:eats a owl:ObjectProperty ;
    rdfs:label "eats" ;
    rdfs:comment "Relates an Animal to the resources it consumes, which can be Animals, Plants, or Plant Parts." ;
    rdfs:domain :Animal ;
    rdfs:range owl:Thing .

:preysOn a owl:ObjectProperty ;
    rdfs:label "preys on" ;
    rdfs:comment "Relates a Predator Animal to its prey Animal." ;
    rdfs:domain :Animal ;
    rdfs:range :Animal .

:isEndangered a owl:ObjectProperty ;
    rdfs:label "is endangered" ;
    rdfs:comment "Relates a Species to its Endangered status." ;
    rdfs:domain owl:Thing ;
    rdfs:range :EndangeredSpecies .

### Datatype Properties
:doesNotDrinkWater a owl:DatatypeProperty ;
    rdfs:label "does not drink water" ;
    rdfs:comment "Indicates whether an Animal does not drink water (true/false)." ;
    rdfs:domain :Animal ;
    rdfs:range xsd:boolean .

### Restrictions and Subclasses
:Animal a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :doesNotDrinkWater ;
        owl:hasValue true
    ] .

:Animal a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :liveInWaterBody ;
        owl:someValuesFrom owl:Thing
    ] .

:Animal a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :liveIn ;
        owl:someValuesFrom :Habitat
    ] .

:Animal a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :locatedInCountry ;
        owl:someValuesFrom :Country
    ] .

:Plant a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :liveIn ;
        owl:someValuesFrom :Habitat
    ] .

:Habitat a owl:Class ;
    rdfs:subClassOf [
        a owl:Restriction ;
        owl:onProperty :locatedInCountry ;
        owl:someValuesFrom :Country
    ] .

:EndangeredSpecies a owl:Class ;
    rdfs:subClassOf :Species .

:Species a owl:Class ;
    rdfs:label "Species" .

### Disjoint Classes
:Animal a owl:disjointWith :Plant .

### Final notes
# The ontology models animals and plants, their habitats, countries, and water bodies.
# It captures the key competency question: "Is there an animal that does not drink water?" by defining the property :doesNotDrinkWater and restricting Animal class to those with value true.
# It also models the living environments and prey relationships relevant for food web analysis and conservation decisions.