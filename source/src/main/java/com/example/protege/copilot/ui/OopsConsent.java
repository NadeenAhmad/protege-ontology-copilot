package com.example.protege.copilot.ui;

import java.util.prefs.Preferences;

/**
 * Since 0.9.28: whether the user agreed to send drafts to the OOPS! service. Asked once, the first time a
 * NeOn-GPT or Ontogenia draft is ready; the answer is kept between Protégé sessions and can be changed in
 * Settings ▸ Checks. Nothing is ever sent without a "yes".
 *
 * <p>Tests and headless runs never read or write the saved answer: they set {@link #forTests}, and without it a
 * headless run counts as "no", so the automatic tests and the evaluation harness never reach the service.</p>
 */
final class OopsConsent {
    enum Answer { YES, NO, NOT_ASKED }

    private static final String NODE = "ontology-copilot/checks";
    private static final String KEY = "oops";

    /** Set by tests: used instead of the saved answer, and {@link #set} changes only this. */
    static volatile Answer forTests;
    /** The answer given in this session, so it holds even when the preferences cannot be written. */
    private static volatile Answer session;

    private OopsConsent() { }

    static Answer get() {
        Answer test = forTests;
        if (test != null) return test;
        if (java.awt.GraphicsEnvironment.isHeadless()) return Answer.NO;
        if (session != null) return session;
        try {
            String saved = Preferences.userRoot().node(NODE).get(KEY, "");
            return "yes".equals(saved) ? Answer.YES : "no".equals(saved) ? Answer.NO : Answer.NOT_ASKED;
        } catch (RuntimeException e) {
            return Answer.NOT_ASKED;
        }
    }

    static boolean allowed() {
        return get() == Answer.YES;
    }

    static void set(boolean yes) {
        if (forTests != null || java.awt.GraphicsEnvironment.isHeadless()) {
            forTests = yes ? Answer.YES : Answer.NO;
            return;
        }
        session = yes ? Answer.YES : Answer.NO;
        try {
            Preferences node = Preferences.userRoot().node(NODE);
            node.put(KEY, yes ? "yes" : "no");
            node.flush();
        } catch (RuntimeException | java.util.prefs.BackingStoreException ignored) {
            // Not saved: the answer still holds for this session.
        }
    }
}
