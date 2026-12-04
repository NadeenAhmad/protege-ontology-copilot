<!-- Ontogenia step 2: Are horses carnivore? -->

```turtle
@prefix : <http://www.ontologydesignpatterns.org/cp/owl/fsdas/specieseat.owl#> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .
@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
@prefix cpannotationschema: <http://www.ontologydesignpatterns.org/schemas/cpannotationschema.owl#> .

<http://www.ontologydesignpatterns.org/cp/owl/fsdas/specieseat.owl> a owl:Ontology ;
    owl:versionInfo "1.0"^^xsd:string ;
    cpannotationschema:coversRequirements "Are horses carnivore?" ;
    cpannotationschema:hasIntent "The pattern intends to model the dietary classification of species, specifically determining if horses are carnivores." ;
    cpannotationschema:hasUnitTest "SELECT ?x WHERE {?x a :Carnivore. ?x :feedsUpon :Animal.}" ;
    cpannotationschema:scenarios "Determine if horses are classified as carnivores based on their feeding habits." .

:Species a owl:Class ;
    rdfs:label "Species" .

:Food a owl:Class ;
    rdfs:label "Food" .

:feedsUpon a owl:ObjectProperty ;
    rdfs:domain :Species ;
    rdfs:range :Food ;
    rdfs:label "feeds upon" .

:isFoodOf a owl:ObjectProperty ;
    owl:inverseOf :feedsUpon ;
    rdfs:domain :Food ;
    rdfs:range :Species ;
    rdfs:label "is food of" .

:Herbivore a owl:Class ;
    rdfs:subClassOf :Species ;
    owl:equivalentClass [ a owl:Class ;
            owl:intersectionOf ( :Species
                    [ a owl:Restriction ;
                        owl:onProperty :feedsUpon ;
                        owl:allValuesFrom :Plant
                    ]
                )
        ] ;
    rdfs:label "Herbivore" .

:Carnivore a owl:Class ;
    rdfs:subClassOf :Species ;
    owl:equivalentClass [ a owl:Class ;
            owl:intersectionOf ( :Species
                    [ a owl:Restriction ;
                        owl:onProperty :feedsUpon ;
                        owl:someValuesFrom :Animal
                    ]
                )
        ] ;
    rdfs:label "Carnivore" .

:Omnivore a owl:Class ;
    rdfs:subClassOf :Species ;
    owl:equivalentClass [ a owl:Class ;
            owl:intersectionOf ( :Species
                    [ a owl:Restriction ;
                        owl:onProperty :feedsUpon ;
                        owl:someValuesFrom :Food
                    ]
                )
        ] ;
    rdfs:label "Omnivore" .

:Plant a owl:Class ;
    rdfs:subClassOf :Food ;
    rdfs:label "Plant" .

:Animal a owl:Class ;
    rdfs:subClassOf :Food ;
    rdfs:label "Animal" .

:preyesUpon a owl:ObjectProperty ;
    rdfs:domain :Species ;
    rdfs:range :Species ;
    rdfs:label "preyes upon" .

:isPreyedUponBy a owl:ObjectProperty ;
    owl:inverseOf :preyesUpon ;
    rdfs:domain :Species ;
    rdfs:range :Species ;
    rdfs:label "is preyed upon by" .

:Horse a owl:Class ;
    rdfs:subClassOf :Species ;
    owl:equivalentClass [ a owl:Class ;
            owl:intersectionOf ( :Species
                    [ a owl:Restriction ;
                        owl:onProperty :feedsUpon ;
                        owl:allValuesFrom :Plant
                    ]
                )
        ] ;
    rdfs:label "Horse" .

```