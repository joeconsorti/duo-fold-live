package org.duofold.live;

import java.util.ArrayList;
import java.util.List;

public final class FoldDiagnostics {
    static final List<String> events = new ArrayList<>();

    public static void event(String kind, String detail) {
        events.add(kind + " " + detail);
    }
}
