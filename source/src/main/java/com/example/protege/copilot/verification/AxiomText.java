package com.example.protege.copilot.verification;

import java.lang.reflect.Method;

/**
 * Renders OWL objects in Manchester syntax with short names, for messages and repair
 * prompts. Reflection keeps this usable where only OWLAPI test doubles exist; when the
 * renderer is missing, the object's own string form is used.
 */
public final class AxiomText {

    private static final String RENDERER =
            "org.semanticweb.owlapi.manchestersyntax.renderer.ManchesterOWLSyntaxOWLObjectRendererImpl";

    private AxiomText() { }

    public static String render(Object owlObject) {
        if (owlObject == null) return "";
        try {
            Class<?> type = Class.forName(RENDERER, true, owlObject.getClass().getClassLoader());
            Object renderer = type.getDeclaredConstructor().newInstance();
            for (Method method : type.getMethods()) {
                if (!"render".equals(method.getName()) || method.getParameterCount() != 1) continue;
                if (method.getParameterTypes()[0].isInstance(owlObject)) {
                    Object value = method.invoke(renderer, owlObject);
                    if (value != null && !value.toString().trim().isEmpty()) {
                        return value.toString().replaceAll("\\s+", " ").trim();
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Fall back to the plain form below.
        }
        return String.valueOf(owlObject);
    }
}
