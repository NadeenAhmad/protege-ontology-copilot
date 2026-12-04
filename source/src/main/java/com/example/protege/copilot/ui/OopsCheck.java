package com.example.protege.copilot.ui;

import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.verification.OopsDraftScan;
import com.example.protege.copilot.verification.OopsPitfall;
import com.example.protege.copilot.verification.OopsVerificationClient;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import javax.swing.SwingWorker;
import javax.swing.Timer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/**
 * Since 0.9.28: OOPS! for the draft under review (NeOn-GPT and Ontogenia).
 *
 * <ul>
 *   <li>Starts by itself shortly after the draft arrives or its ticks change, only with the user's yes
 *       ({@link OopsConsent}) or a click on "Check now".</li>
 *   <li>Runs off the Swing thread, one request at a time; a newer draft stops the older request.</li>
 *   <li>Never sends the same draft twice: answers are kept by the SHA-256 of what was sent.</li>
 *   <li>Skip stops the request at once; without an answer after 5 minutes it gives up. Either way Apply goes on.</li>
 * </ul>
 */
final class OopsCheck {
    enum State {
        /** No draft for OOPS!, or nothing ticked. */
        IDLE,
        /** The user said no (Settings ▸ Checks or the first question). */
        OFF,
        /** About to start (waits a moment after the ticks change). */
        WAITING,
        RUNNING,
        DONE,
        /** No usable answer (no internet, the service is down, no answer within 5 minutes). */
        FAILED,
        /** The user clicked Skip. */
        SKIPPED,
        /** Larger than OOPS! accepts. */
        TOO_LARGE
    }

    /** How long OOPS! may take to answer before the plugin gives up. */
    static final int ANSWER_LIMIT_MS = 300_000;
    /** The pause after a tick changes before the draft is sent, so quick clicks send one request. */
    static final int START_DELAY_MS = 700;

    /** Tests replace the service with a fake; null means the real OOPS! service. */
    static volatile Supplier<OopsVerificationClient.Transport> transportForTests;

    private final CopilotContext context;
    private final Runnable changed;
    private final Timer delay = new Timer(START_DELAY_MS, event -> start());
    private final Timer clock = new Timer(1000, event -> fire());
    private final Map<String, Answer> answers = Collections.synchronizedMap(new LinkedHashMap<String, Answer>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Answer> eldest) {
            return size() > 6;
        }
    });

    private ChangeProposal proposal;
    private int generation;
    private boolean once;
    private State state = State.IDLE;
    private OopsVerificationClient.Call call;
    private long startedAt;
    private long finishedAt;
    private OopsDraftScan.Payload payload;
    private List<OopsPitfall> pitfalls = Collections.emptyList();
    private int hiddenElsewhere;
    private String failure = "";
    private boolean fromCache;

    OopsCheck(CopilotContext context, Runnable changed) {
        this.context = context;
        this.changed = changed == null ? () -> { } : changed;
        delay.setRepeats(false);
    }

    /** The methods whose drafts OOPS! checks. */
    static boolean appliesTo(ChangeProposal proposal) {
        if (proposal == null) return false;
        String method = proposal.method();
        return com.example.protege.copilot.analysis.Methodology.NEON_GPT.name().equals(method)
                || com.example.protege.copilot.analysis.Methodology.ONTOGENIA.name().equals(method);
    }

    /** A new draft, other ticks, or an edited ontology: check (again) shortly, if the user agreed. */
    void request(ChangeProposal next) {
        reset(next);
        if (next == null || !appliesTo(next) || next.selectedOwlChangeCount() == 0) {
            state = State.IDLE;
        } else if (!OopsConsent.allowed() && !once) {
            state = State.OFF;
        } else {
            state = State.WAITING;
            delay.restart();
        }
        fire();
    }

    /** "Check now" / "Try again": this draft only, also when the check is off in Settings. */
    void checkNow() {
        if (proposal == null) return;
        once = true;
        ChangeProposal current = proposal;
        reset(current);
        once = true;
        if (current.selectedOwlChangeCount() == 0) {
            state = State.IDLE;
        } else {
            state = State.WAITING;
            delay.restart();
        }
        context.log("oops_check_now");
        fire();
    }

    /** Skip: stops the request at once; Apply goes on without OOPS!. */
    void skip() {
        if (state != State.RUNNING && state != State.WAITING) return;
        long seconds = seconds();
        generation++;
        stopRequest();
        state = State.SKIPPED;
        finishedAt = System.currentTimeMillis();
        context.log("oops_skip", "seconds", seconds, "large", payload != null && payload.large());
        fire();
    }

    /** No draft any more (discarded, Start over, the view closes). */
    void stop() {
        request(null);
    }

    private void reset(ChangeProposal next) {
        if (next != proposal) once = false;
        proposal = next;
        generation++;
        stopRequest();
        payload = null;
        pitfalls = Collections.emptyList();
        hiddenElsewhere = 0;
        failure = "";
        fromCache = false;
    }

    private void stopRequest() {
        delay.stop();
        clock.stop();
        OopsVerificationClient.Call running = call;
        call = null;
        if (running != null) running.cancel();
    }

    private void start() {
        if (state != State.WAITING || proposal == null) return;
        final int mine = generation;
        final ChangeProposal checked = proposal;
        final OWLOntology target = checked.targetOntology();
        final List<OWLOntologyChange> changes = new ArrayList<>(checked.selectedOntologyChanges());
        final OopsVerificationClient.Call request = new OopsVerificationClient.Call(ANSWER_LIMIT_MS);
        final Supplier<OopsVerificationClient.Transport> fake = transportForTests;
        call = request;
        state = State.RUNNING;
        startedAt = System.currentTimeMillis();
        clock.restart();
        fire();
        new SwingWorker<Answer, OopsDraftScan.Payload>() {
            @Override
            protected Answer doInBackground() throws Exception {
                OopsDraftScan.Payload built = OopsDraftScan.build(target, changes);
                publish(built);
                if (built.tooLarge()) return new Answer(built, null);
                Answer known = answers.get(built.key());
                if (known != null) return known.cachedFor(built);
                OopsVerificationClient.Transport transport = fake == null ? request : cancellable(fake.get(), request);
                return new Answer(built, OopsVerificationClient.scanPitfalls(built.rdfXml(), transport));
            }

            @Override
            protected void process(List<OopsDraftScan.Payload> chunks) {
                if (mine != generation || chunks.isEmpty()) return;
                payload = chunks.get(chunks.size() - 1);
                fire();
            }

            @Override
            protected void done() {
                if (mine != generation) return;
                clock.stop();
                call = null;
                finishedAt = System.currentTimeMillis();
                try {
                    Answer answer = get();
                    payload = answer.payload;
                    if (answer.all == null) {
                        state = State.TOO_LARGE;
                    } else {
                        answers.put(answer.payload.key(), answer);
                        fromCache = answer.fromCache;
                        keepDraftPitfalls(answer);
                        state = State.DONE;
                    }
                } catch (Exception e) {
                    Throwable cause = e instanceof java.util.concurrent.ExecutionException && e.getCause() != null
                            ? e.getCause() : e;
                    if (cause instanceof CancellationException) {
                        state = State.SKIPPED;
                    } else {
                        state = State.FAILED;
                        failure = plainFailure(cause);
                    }
                }
                log();
                fire();
            }
        }.execute();
    }

    /** A test's fake service that still stops on Skip, like the real request. */
    private static OopsVerificationClient.Transport cancellable(OopsVerificationClient.Transport fake,
                                                                OopsVerificationClient.Call request) {
        return (url, body) -> {
            if (request.cancelled()) throw new CancellationException("Skipped.");
            String answer = fake.postXml(url, body);
            if (request.cancelled()) throw new CancellationException("Skipped.");
            return answer;
        };
    }

    private void keepDraftPitfalls(Answer answer) {
        List<OopsPitfall> kept = new ArrayList<>();
        int elsewhere = 0;
        for (OopsPitfall pitfall : answer.all) {
            OopsPitfall touching = pitfall.onlyTouching(answer.payload.draftElements());
            if (touching == null) elsewhere++;
            else kept.add(touching);
        }
        kept.sort((a, b) -> a.importance().compareTo(b.importance()));
        pitfalls = Collections.unmodifiableList(kept);
        hiddenElsewhere = elsewhere;
    }

    /** One short, plain reason; never the ontology or the service's page. */
    static String plainFailure(Throwable cause) {
        if (cause instanceof java.net.SocketTimeoutException) {
            String m = String.valueOf(cause.getMessage()).toLowerCase(java.util.Locale.ROOT);
            return m.contains("connect") ? "the OOPS! service can't be reached" : "OOPS! didn't answer within 5 minutes";
        }
        if (cause instanceof java.net.UnknownHostException || cause instanceof java.net.ConnectException
                || cause instanceof java.net.NoRouteToHostException) {
            return "the OOPS! service can't be reached (no internet, or the service is down)";
        }
        if (cause instanceof IllegalArgumentException && String.valueOf(cause.getMessage()).contains("3 MB")) {
            return "the ontology is too large for OOPS!";
        }
        String message = String.valueOf(cause.getMessage());
        if (message.startsWith("OOPS! HTTP")) {
            int end = message.indexOf(' ', "OOPS! HTTP ".length());
            return "the OOPS! service had a problem (" + (end > 0 ? message.substring(6, end) : "HTTP error") + ")";
        }
        if (cause instanceof IllegalArgumentException || cause instanceof org.xml.sax.SAXException) {
            return "OOPS! gave an answer the plugin can't read";
        }
        return "the check stopped (" + cause.getClass().getSimpleName() + ")";
    }

    private void log() {
        int[] n = counts();
        context.log("oops", "state", state.name(), "seconds", seconds(),
                "axioms", payload == null ? -1 : payload.axioms(),
                "kilobytes", payload == null ? -1 : payload.bytes() / 1000,
                "critical", n[0], "important", n[1], "minor", n[2],
                "loops", payload == null ? 0 : payload.loops().size(),
                "elsewhere", hiddenElsewhere, "cached", fromCache, "reason", failure);
    }

    private void fire() {
        changed.run();
    }

    // ------------------------------------------------------------------ what the review shows

    State state() { return state; }

    ChangeProposal proposal() { return proposal; }

    /** Not waiting for OOPS! any more: done, failed, skipped, off, or nothing to check. */
    boolean settled() {
        return state != State.WAITING && state != State.RUNNING;
    }

    boolean running() {
        return state == State.WAITING || state == State.RUNNING;
    }

    /** The pitfalls about the draft, critical first. */
    List<OopsPitfall> pitfalls() { return pitfalls; }

    /** Sub-property loops the plugin left out of what it sent (and reports itself). */
    List<String> loops() {
        return payload == null ? Collections.emptyList() : payload.loops();
    }

    /** Pitfalls OOPS! found only in the rest of the ontology (not shown). */
    int elsewhere() { return hiddenElsewhere; }

    String failure() { return failure; }

    boolean large() { return payload != null && payload.large(); }

    /** Seconds since the request started (while running) or how long it took. */
    long seconds() {
        if (startedAt == 0) return 0;
        long end = running() ? System.currentTimeMillis() : finishedAt;
        return Math.max(0, (end - startedAt) / 1000);
    }

    /** Critical, important and minor pitfalls about the draft. */
    int[] counts() {
        int[] n = new int[3];
        for (OopsPitfall p : pitfalls) n[p.importance().ordinal()]++;
        return n;
    }

    /** Since 0.9.29: changing words while the OOPS! service checks. */
    static final String[] RUNNING_WORDS = {
        "Checking for common modeling mistakes (OOPS!)…",
        "Waiting for the OOPS! service…",
        "Still waiting for OOPS!; you can Skip it…"
    };

    /** The line under Apply while OOPS! runs. */
    String runningLine() {
        long s = state == State.RUNNING ? seconds() : 0;
        return Working.textAt(RUNNING_WORDS, s) + (large() ? " Your ontology is large, so this can take a few minutes." : "");
    }

    /** What Apply lists: loops, critical and important pitfalls, and a check that could not run. */
    List<String> applyLines() {
        List<String> out = new ArrayList<>();
        if (state == State.DONE) {
            for (String loop : loops()) out.add("Sub-property loop: " + loop);
            for (OopsPitfall p : pitfalls) {
                if (p.importance() == OopsPitfall.Importance.MINOR) continue;
                int times = Math.max(1, p.groups().size());
                out.add("OOPS!: " + p.title() + " (" + p.importance().label().toLowerCase(java.util.Locale.ROOT)
                        + (times > 1 ? ", " + times + " times" : "") + ")");
            }
        } else if (state == State.FAILED) {
            out.add("OOPS!: " + failure + " (skipped)");
        } else if (state == State.TOO_LARGE) {
            out.add("OOPS!: the ontology is too large to send (skipped)");
        }
        return out;
    }

    /** One line for the Pitfalls tab's top. */
    String summary() {
        switch (state) {
            case OFF:
                return "The modeling mistakes check (OOPS!) is off. \"Check now\" sends this draft to the OOPS! "
                        + "service once; Model & Settings ▸ Ontology draft quality check turns it on for every draft.";
            case WAITING:
            case RUNNING:
                return runningLine();
            case FAILED:
                return "OOPS! couldn't check this draft: " + failure + ". You can still apply it.";
            case SKIPPED:
                return "Skipped. \"Check now\" checks this draft.";
            case TOO_LARGE:
                return "Your ontology is too large for OOPS! (over 3 MB), so it was not sent.";
            case DONE: {
                int[] n = counts();
                int loops = loops().size();
                if (pitfalls.isEmpty() && loops == 0) {
                    return "OOPS! found no common modeling mistakes in this draft (" + seconds() + " s).";
                }
                List<String> parts = new ArrayList<>();
                if (n[0] > 0) parts.add(n[0] + " critical");
                if (n[1] + loops > 0) parts.add((n[1] + loops) + " important");
                if (n[2] > 0) parts.add(n[2] + " minor");
                return "OOPS! found " + join(parts) + " pitfall" + (pitfalls.size() + loops == 1 ? "" : "s")
                        + " in this draft. A pitfall is a hint to look at, not always a mistake.";
            }
            default:
                return "";
        }
    }

    private static String join(List<String> parts) {
        if (parts.size() <= 1) return parts.isEmpty() ? "" : parts.get(0);
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }

    /** An OOPS! answer for one exact copy of a draft. */
    private static final class Answer {
        final OopsDraftScan.Payload payload;
        final List<OopsPitfall> all;
        final boolean fromCache;

        Answer(OopsDraftScan.Payload payload, List<OopsPitfall> all) {
            this(payload, all, false);
        }

        private Answer(OopsDraftScan.Payload payload, List<OopsPitfall> all, boolean fromCache) {
            this.payload = payload;
            this.all = all;
            this.fromCache = fromCache;
        }

        /** The same answer for an identical copy of the draft (its key is the same). */
        Answer cachedFor(OopsDraftScan.Payload same) {
            return new Answer(same, all, true);
        }
    }
}
