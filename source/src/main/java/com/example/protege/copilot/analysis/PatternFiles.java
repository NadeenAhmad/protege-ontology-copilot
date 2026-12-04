package com.example.protege.copilot.analysis;

/** Whether a downloaded pattern file reads as OWL: some repository folders hold a saved web page. */
public final class PatternFiles {

    private PatternFiles() { }

    public static boolean readable(String text) {
        try {
            return OntologyGenerator.loadOffline(text).getAxiomCount() > 0;
        } catch (Exception e) {
            return false;
        }
    }
}
