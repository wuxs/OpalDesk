package io.github.lengsukq.opaldesk.daemon.platform;

import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.view.WindowInsets;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Task-scoped compatibility inset for devices that reject a shell-owned
 * status-bar window. No ViewRoot, global display override or task reparenting.
 * The binder owner and explicit removal bound the source to the managed task.
 */
final class TaskLocalStatusInset {
    private final TaskApiAdapter taskApi;
    private final Map<Integer, Entry> entries = new HashMap<>();
    private boolean unsupported;

    private static final class Entry {
        final int taskId;
        final Object token;
        final IBinder owner = new Binder();
        int width;

        Entry(int taskId, Object token) {
            this.taskId = taskId;
            this.token = token;
        }
    }

    TaskLocalStatusInset(TaskApiAdapter taskApi) {
        this.taskApi = taskApi;
    }

    synchronized void reconcile(int displayId, int taskId, int width) {
        if (unsupported || displayId <= 0 || taskId <= 0 || width <= 0) return;
        Entry old = entries.get(displayId);
        if (old != null && old.taskId == taskId && old.width == width) return;
        // Resolve the exact live task on the owned display, never a recent task
        // or a task belonging to the physical desktop.
        Object token = findToken(displayId, taskId);
        if (token == null) {
            if (old != null) detach(displayId);
            return;
        }
        if (old != null && (old.taskId != taskId || !old.token.equals(token))) {
            detach(displayId);
            old = null;
        }
        Entry entry = old != null ? old : new Entry(taskId, token);
        try {
            Class<?> transaction = Class.forName("android.window.WindowContainerTransaction");
            Class<?> containerToken = Class.forName("android.window.WindowContainerToken");
            Object wct = transaction.getConstructor().newInstance();
            Rect frame = new Rect(0, 0, width, 1);
            try {
                Method add = transaction.getMethod("addInsetsSource", containerToken, IBinder.class,
                        int.class, int.class, Rect.class, Rect[].class, int.class);
                add.invoke(wct, token, entry.owner, 0, WindowInsets.Type.statusBars(), frame, null, 0);
            } catch (NoSuchMethodException older) {
                Method add = transaction.getMethod("addInsetsSource", containerToken, IBinder.class,
                        int.class, int.class, Rect.class);
                add.invoke(wct, token, entry.owner, 0, WindowInsets.Type.statusBars(), frame);
            }
            apply(transaction, wct);
            entry.width = width;
            entries.put(displayId, entry);
            System.out.println("OPALDESK_TASK_INSET_SUBMITTED displayId=" + displayId
                    + " taskId=" + taskId + " width=" + width);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            unsupported = true;
            System.err.println("OPALDESK_TASK_INSET_UNAVAILABLE " + failure);
        }
    }

    synchronized void resize(int displayId, int width) {
        Entry entry = entries.get(displayId);
        if (entry != null) reconcile(displayId, entry.taskId, width);
    }

    synchronized void detach(int displayId) {
        Entry entry = entries.remove(displayId);
        if (entry == null) return;
        try {
            Class<?> transaction = Class.forName("android.window.WindowContainerTransaction");
            Class<?> containerToken = Class.forName("android.window.WindowContainerToken");
            Object wct = transaction.getConstructor().newInstance();
            transaction.getMethod("removeInsetsSource", containerToken, IBinder.class, int.class, int.class)
                    .invoke(wct, entry.token, entry.owner, 0, WindowInsets.Type.statusBars());
            apply(transaction, wct);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            System.err.println("OPALDESK_TASK_INSET_REMOVE_WARN displayId=" + displayId + " " + failure);
        }
    }

    synchronized void detachAll() {
        for (Integer id : new java.util.ArrayList<>(entries.keySet())) detach(id);
    }

    private Object findToken(int displayId, int taskId) {
        List<?> tasks = taskApi.getTasks();
        if (tasks == null) return null;
        for (Object task : tasks) {
            if (TaskApiAdapter.extractTaskId(task) == taskId
                    && TaskApiAdapter.readIntField(task, "displayId", -1) == displayId) {
                return TaskApiAdapter.readObjField(task, "token");
            }
        }
        return null;
    }

    private static void apply(Class<?> transaction, Object wct) throws ReflectiveOperationException {
        Class<?> organizer = Class.forName("android.window.WindowOrganizer");
        organizer.getMethod("applyTransaction", transaction)
                .invoke(organizer.getConstructor().newInstance(), wct);
    }
}
