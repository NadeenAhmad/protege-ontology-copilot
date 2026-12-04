package com.example.protege.copilot.verification;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Since 0.9.27: installs RDFLib for the plugin from inside Protégé, as install.sh does, so the easy install
 * (Protégé's plugin installer, which runs no script) can have the file check too.
 *
 * <p>It makes a private Python environment in {@code ~/.ontology-copilot/python} and installs RDFLib into it;
 * the RDFLib check uses that environment first. It never touches a folder there that is not a Python
 * environment, and on macOS it never calls Apple's {@code /usr/bin/python3} without the command line tools
 * (that opens an installer). Failing is normal (no Python, no internet, a blocked download): NeOn-GPT then
 * runs without the check. Blocking: call it off the Swing thread.</p>
 */
public final class RdflibInstaller {
    private RdflibInstaller() { }

    /** What happened, in one short sentence for the user. */
    public static final class Outcome {
        private final boolean installed;
        private final String message;

        Outcome(boolean installed, String message) {
            this.installed = installed;
            this.message = message;
        }

        public boolean installed() { return installed; }
        public String message() { return message; }
    }

    static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    static boolean mac() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
    }

    /** The plugin's private environment folder. */
    public static File environment() {
        return new File(System.getProperty("user.home", "."), ".ontology-copilot" + File.separator + "python");
    }

    /** Installs RDFLib into the private environment. Takes from seconds to a few minutes. */
    public static Outcome install() {
        File env = environment();
        File envPython = new File(RdflibSyntaxValidator.privatePython());
        if (envPython.canExecute() && run(Arrays.asList(envPython.getPath(), "-I", "-c", "import rdflib"), 30).ok) {
            RdflibSyntaxValidator.forgetAvailability();
            return new Outcome(true, "RDFLib is already installed for the plugin.");
        }
        if (env.exists() && !new File(env, "pyvenv.cfg").isFile()) {
            return new Outcome(false, env + " exists and is not a Python environment, so it was left alone.");
        }
        String base = basePython();
        if (base == null) {
            return new Outcome(false, "No Python 3 (3.8 or newer) was found on this computer.");
        }
        File parent = env.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return new Outcome(false, "Could not create the folder " + parent + ".");
        }
        Run venv = run(Arrays.asList(base, "-m", "venv", "--clear", env.getPath()), 180);
        if (!venv.ok || !envPython.canExecute()) {
            return new Outcome(false, "Python could not create the plugin's environment"
                    + (windows() || mac() ? "." : " (on Ubuntu or Debian, install the python3-venv package first)."));
        }
        Run pip = run(Arrays.asList(envPython.getPath(), "-m", "pip", "install", "--disable-pip-version-check",
                "-q", "rdflib"), 600);
        if (!pip.ok) {
            return new Outcome(false, "RDFLib could not be downloaded (no internet, or the download was blocked).");
        }
        if (!run(Arrays.asList(envPython.getPath(), "-I", "-c", "import rdflib"), 60).ok) {
            return new Outcome(false, "RDFLib was installed but does not load.");
        }
        RdflibSyntaxValidator.forgetAvailability();
        return new Outcome(true, "RDFLib is installed for the plugin.");
    }

    /** A Python 3.8+ with the venv module to make the environment from, or null. */
    static String basePython() {
        for (String candidate : candidates()) {
            if (candidate == null || candidate.isEmpty()) continue;
            if (mac() && "/usr/bin/python3".equals(candidate)
                    && !run(Arrays.asList("xcode-select", "-p"), 10).ok) {
                continue;   // Apple's stub would open the command line tools installer.
            }
            if (run(Arrays.asList(candidate, "-c",
                    "import sys, venv; sys.exit(0 if sys.version_info >= (3, 8) else 1)"), 20).ok) {
                return candidate;
            }
        }
        return null;
    }

    private static List<String> candidates() {
        List<String> out = new ArrayList<>();
        if (windows()) {
            String local = System.getenv("LOCALAPPDATA");
            if (local != null) {
                File programs = new File(local, "Programs" + File.separator + "Python");
                File[] versions = programs.listFiles(File::isDirectory);
                if (versions != null) {
                    Arrays.sort(versions, (a, b) -> b.getName().compareTo(a.getName()));
                    for (File v : versions) out.add(new File(v, "python.exe").getPath());
                }
            }
            out.addAll(onPath("python.exe"));
            out.addAll(onPath("python3.exe"));
        } else {
            out.addAll(Arrays.asList("/opt/homebrew/bin/python3", "/usr/local/bin/python3",
                    "/Library/Frameworks/Python.framework/Versions/Current/bin/python3"));
            out.addAll(onPath("python3"));
            out.add("/usr/bin/python3");
        }
        return out;
    }

    /** Every {@code name} on PATH, except Windows' Store shortcut (it opens the Store instead of running). */
    private static List<String> onPath(String name) {
        List<String> out = new ArrayList<>();
        String path = System.getenv("PATH");
        if (path == null) return out;
        for (String dir : path.split(File.pathSeparator)) {
            if (dir.isEmpty() || dir.toLowerCase(java.util.Locale.ROOT).contains("windowsapps")) continue;
            File f = new File(dir, name);
            if (f.canExecute()) out.add(f.getPath());
        }
        return out;
    }

    private static final class Run {
        final boolean ok;
        Run(boolean ok) { this.ok = ok; }
    }

    /** Runs a command, reading (and discarding) its output so it cannot block; false on error or timeout. */
    private static Run run(List<String> command, long timeoutSeconds) {
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();
            final InputStream in = process.getInputStream();
            Thread drain = new Thread(() -> {
                byte[] buffer = new byte[4096];
                ByteArrayOutputStream sink = new ByteArrayOutputStream();
                try {
                    int n;
                    while ((n = in.read(buffer)) >= 0) if (sink.size() < 65536) sink.write(buffer, 0, n);
                } catch (java.io.IOException ignored) {
                    // The process ended or was stopped.
                }
            }, "ontology-copilot-rdflib-install-output");
            drain.setDaemon(true);
            drain.start();
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new Run(false);
            }
            return new Run(process.exitValue() == 0);
        } catch (java.io.IOException e) {
            return new Run(false);
        } catch (InterruptedException e) {
            if (process != null) process.destroyForcibly();
            Thread.currentThread().interrupt();
            return new Run(false);
        }
    }
}
