package studio.topt.agentdroid;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class DiagnosticLog {
    private static final int LIMIT = 60;
    private final List<String> entries = Collections.synchronizedList(new ArrayList<String>());

    public void add(String level, String message) {
        if (message == null || message.trim().isEmpty()) return;
        String safe = message.trim().replace('\n', ' ');
        if (safe.length() > 360) safe = safe.substring(0, 357) + "...";
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        synchronized (entries) {
            entries.add(0, stamp + "  " + level.toUpperCase(Locale.US) + "  " + safe);
            while (entries.size() > LIMIT) entries.remove(entries.size() - 1);
        }
    }

    public List<String> snapshot() {
        synchronized (entries) {
            return new ArrayList<String>(entries);
        }
    }

    public void clear() {
        entries.clear();
    }
}
