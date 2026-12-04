package org.protege.editor.owl.model;
/** Test double only, not shipped in plugin. */
public final class OWLModelManager {
 private final Object reasonerManager;
 public OWLModelManager(Object manager) { reasonerManager=manager; }
 public Object getOWLReasonerManager() {return reasonerManager;}
}
