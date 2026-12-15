package bikerental.controller;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

// Per-instance fixed windows. Keep memory bounded even for unknown accounts.
public final class AuthLimits {
    private record Window(long start, int count) {}
    private final LinkedHashMap<String,Window> windows = new LinkedHashMap<>();
    private final LongSupplier clock;
    private static final long MINUTE = TimeUnit.MINUTES.toNanos(1);

    public AuthLimits() { this(System::nanoTime); }
    public AuthLimits(LongSupplier clock) { this.clock = clock; }

    public synchronized void check(String action, String identity, int limit) {
        if (identity == null || identity.isBlank() || identity.length() > 254)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid account identifier");
        long now = clock.getAsLong();
        var it = windows.values().iterator();
        while (it.hasNext() && now - it.next().start() >= MINUTE) it.remove();
        String key = action + ":" + identity.strip().toLowerCase(Locale.ROOT);
        Window current = windows.get(key);
        if (current == null && windows.size() >= 10000 || current != null && current.count() >= limit)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Please retry in one minute");
        windows.put(key, current == null ? new Window(now, 1) : new Window(current.start(), current.count()+1));
    }
}
