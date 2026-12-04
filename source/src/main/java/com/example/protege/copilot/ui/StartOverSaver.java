package com.example.protege.copilot.ui;

import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLDocumentFormat;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyID;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Since 0.9.31: Start over saves the ontology first, then opens a new, empty one in the same
 * window, so the old one is no longer on screen, and says where the old one is.
 *
 * <ul>
 *   <li>An ontology that already has a file is saved there, as File ▸ Save does.</li>
 *   <li>One that was never saved is written to {@code Documents/OntologyCopilot/ontologies/<name>-<date-time>.<ext>},
 *       in its own format.</li>
 *   <li>An empty ontology (no axioms) is not saved.</li>
 * </ul>
 * The old ontology is unloaded only after it was saved; if saving fails, nothing else happens.
 */
final class StartOverSaver {
    /** What happened to the previous ontology. */
    static final class Result {
        /** Where it is now, or null when it was empty and not saved. */
        final Path savedTo;
        /** True when it was saved to the file it already had. */
        final boolean ownFile;

        Result(Path savedTo, boolean ownFile) {
            this.savedTo = savedTo;
            this.ownFile = ownFile;
        }
    }

    private StartOverSaver() {
    }

    /** The folder for ontologies that never had a file. */
    static Path folder() {
        return Paths.get(System.getProperty("user.home", "."), "Documents", "OntologyCopilot", "ontologies");
    }

    /**
     * Saves the active ontology (see the class comment), opens a new, empty one and unloads the old one.
     *
     * @throws Exception when saving or creating fails; nothing has changed then
     */
    static Result saveAndOpenNew(OWLModelManager modelManager) throws Exception {
        OWLOntology old = modelManager.getActiveOntology();
        Result result = save(modelManager, old);
        OWLOntology fresh = modelManager.createNewOntology(new OWLOntologyID(
                com.google.common.base.Optional.of(nextUntitledIri(modelManager.getOWLOntologyManager())),
                com.google.common.base.Optional.<IRI>absent()), null);
        if (old != null && fresh != old) {
            modelManager.setActiveOntology(fresh);
            modelManager.removeOntology(old);
        }
        return result;
    }

    /** Saves {@code ontology}; null result path when it is empty. */
    static Result save(OWLModelManager modelManager, OWLOntology ontology) throws Exception {
        if (ontology == null || ontology.getAxiomCount() == 0) {
            return new Result(null, false);
        }
        OWLOntologyManager manager = modelManager.getOWLOntologyManager();
        IRI document = manager.getOntologyDocumentIRI(ontology);
        if (document != null && "file".equalsIgnoreCase(document.getScheme())) {
            modelManager.save(ontology);
            return new Result(Paths.get(document.toURI()), true);
        }
        Path copy = saveCopy(manager, ontology, folder(), LocalDateTime.now());
        return new Result(copy, false);
    }

    /** Writes the ontology to {@code folder/<name>-<date-time>.<ext>} in its own format (RDF/XML if it has none). */
    static Path saveCopy(OWLOntologyManager manager, OWLOntology ontology, Path folder, LocalDateTime when)
            throws Exception {
        Files.createDirectories(folder);
        OWLDocumentFormat format = manager.getOntologyFormat(ontology);
        if (format == null) format = new org.semanticweb.owlapi.formats.RDFXMLDocumentFormat();
        String name = shortName(ontology) + "-" + when.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path file = folder.resolve(name + "." + extensionFor(format));
        for (int n = 2; Files.exists(file); n++) file = folder.resolve(name + "-" + n + "." + extensionFor(format));
        manager.saveOntology(ontology, format, IRI.create(file.toUri()));
        return file;
    }

    /** "bike-rental" for http://example.org/bike-rental; "ontology" when it has no IRI. */
    static String shortName(OWLOntology ontology) {
        String iri = ontology.getOntologyID().getOntologyIRI().isPresent()
                ? ontology.getOntologyID().getOntologyIRI().get().toString() : "";
        String last = iri.replaceAll("[#/]+$", "");
        last = last.substring(Math.max(last.lastIndexOf('/'), last.lastIndexOf('#')) + 1);
        last = last.replaceAll("\\.(owl|ttl|rdf|owx|omn|ofn)$", "").replaceAll("[^A-Za-z0-9._-]+", "-");
        return last.isEmpty() ? "ontology" : last;
    }

    static String extensionFor(OWLDocumentFormat format) {
        String key = format.getKey().toLowerCase(Locale.ROOT);
        if (key.contains("turtle")) return "ttl";
        if (key.contains("owl/xml") || key.contains("owlxml")) return "owx";
        if (key.contains("manchester")) return "omn";
        if (key.contains("functional")) return "ofn";
        return "owl";
    }

    /** As Protégé names a new ontology: http://www.semanticweb.org/<user>/ontologies/<year>/<month>/untitled-ontology-N. */
    static IRI nextUntitledIri(OWLOntologyManager manager) {
        LocalDateTime now = LocalDateTime.now();
        String base = "http://www.semanticweb.org/" + System.getProperty("user.name", "user").replaceAll("[^A-Za-z0-9._-]", "")
                + "/ontologies/" + now.getYear() + "/" + now.getMonthValue() + "/untitled-ontology-";
        for (int n = 1; ; n++) {
            IRI candidate = IRI.create(base + n);
            if (!manager.contains(candidate)) return candidate;
        }
    }

    /** Opens Finder (or the file manager) at the file. */
    static void showInFolder(Path file) {
        try {
            java.awt.Desktop desktop = java.awt.Desktop.getDesktop();
            if (desktop.isSupported(java.awt.Desktop.Action.BROWSE_FILE_DIR)) {
                desktop.browseFileDirectory(file.toFile());
            } else {
                File parent = file.toFile().getParentFile();
                if (parent != null) desktop.open(parent);
            }
        } catch (Exception ignored) {
            // The message already says where the file is.
        }
    }
}
