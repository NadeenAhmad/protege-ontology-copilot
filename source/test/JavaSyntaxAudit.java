import com.sun.source.util.JavacTask;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

public final class JavaSyntaxAudit {
  public static void main(String[] args) throws Exception {
    Path root = Path.of(args[0]);
    List<File> files = new ArrayList<>();
    try (Stream<Path> paths = Files.walk(root)) {
      paths.filter(p -> p.toString().endsWith(".java")).sorted()
           .forEach(p -> files.add(p.toFile()));
    }
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    try (StandardJavaFileManager manager = compiler.getStandardFileManager(diagnostics, null, null)) {
      Iterable<? extends JavaFileObject> units = manager.getJavaFileObjectsFromFiles(files);
      JavacTask task = (JavacTask) compiler.getTask(null, manager, diagnostics,
                             List.of("--release", "11", "-proc:none"), null, units);
      task.parse();
      long errs = diagnostics.getDiagnostics().stream()
          .filter(d -> d.getKind() == Diagnostic.Kind.ERROR).count();
      for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
        if (d.getKind() == Diagnostic.Kind.ERROR) {
          System.out.println(d.getSource().getName() + ":" + d.getLineNumber() + " " + d.getMessage(null));
        }
      }
      System.out.printf("JAVA SYNTAX AUDIT: %d source files, %d parsing errors%n", files.size(), errs);
      if (errs > 0) System.exit(1);
    }
  }
}
