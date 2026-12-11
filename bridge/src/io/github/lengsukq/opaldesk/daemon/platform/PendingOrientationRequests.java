package io.github.lengsukq.opaldesk.daemon.platform;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, latest-per-task callback queue. Delivery owns a detached snapshot. */
final class PendingOrientationRequests {
    private final Map<Integer, Integer> requests = new LinkedHashMap<>();

    synchronized void record(int taskId, int direction) {
        if (taskId <= 0 || (requests.size() >= 64 && !requests.containsKey(taskId))) return;
        requests.put(taskId, direction);
    }

    synchronized Map<Integer, Integer> drain() {
        Map<Integer, Integer> result = new LinkedHashMap<>(requests);
        requests.clear();
        return result;
    }

    synchronized void clear() {
        requests.clear();
    }
}
