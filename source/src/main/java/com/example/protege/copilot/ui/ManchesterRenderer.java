package com.example.protege.copilot.ui;

import java.lang.reflect.Method;

/**
 * Best-effort bridge to the Manchester renderer already shipped with OWLAPI.
 *
 * <p>Using reflection keeps this plugin tolerant of small OWLAPI packaging
 * differences across Protégé 5.6.x. When the renderer is available (as it is in
 * normal Protégé distributions), it is used. Otherwise the OWL object's normal
 * string form is still shown rather than failing the whole review UI.</p>
 */
public final class ManchesterRenderer {

    private static final String RENDERER =
            "org.semanticweb.owlapi.manchestersyntax.renderer.ManchesterOWLSyntaxOWLObjectRendererImpl";

    private ManchesterRenderer() {
    }

    public static String render(Object owlObject) {
        if (owlObject == null) {
            return "";
        }
        try {
            Class<?> type = Class.forName(RENDERER);
            Object renderer = type.getDeclaredConstructor().newInstance();
            for (Method method : type.getMethods()) {
                if (!"render".equals(method.getName()) || method.getParameterCount() != 1) {
                    continue;
                }
                Class<?> parameter = method.getParameterTypes()[0];
                if (parameter.isInstance(owlObject)) {
                    Object value = method.invoke(renderer, owlObject);
                    return value == null ? "" : value.toString();
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Fall back below; a rendering failure must never block review/apply.
        }
        return String.valueOf(owlObject);
    }
}
