package io.github.lengsukq.opaldesk.widgets

import android.content.Context
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persistent reactive store for desktop widget instances backed by [android.content.SharedPreferences].
 * Isolates widget layout & configuration per workspace profile slot (`0..4`).
 */
object DesktopWidgetStore {
    private const val PREFS_NAME = "opaldesk_desktop_widgets"
    private const val SLOT_KEY_PREFIX = "widgets_slot_"

    private val lock = Any()
    private val idSeq = AtomicInteger(1)

    @Volatile
    private var hydrated = false

    @Volatile
    private var currentSlotId = 0

    private val _activeSlotIdFlow = MutableStateFlow(0)
    val activeSlotIdFlow: StateFlow<Int> = _activeSlotIdFlow.asStateFlow()

    private val _instancesFlow = MutableStateFlow<List<DesktopWidgetInstance>>(emptyList())
    val instancesFlow: StateFlow<List<DesktopWidgetInstance>> = _instancesFlow.asStateFlow()

    fun activeSlotId(): Int = currentSlotId

    fun defaultInstances(): List<DesktopWidgetInstance> = emptyList()

    fun hydrate(context: Context, slotId: Int? = null) {
        val targetSlot = clampSlotId(slotId ?: ProfileConfigStore.stateFlow.value.activeSlotId)
        if (hydrated && currentSlotId == targetSlot) return
        synchronized(lock) {
            if (hydrated && currentSlotId == targetSlot) return
            loadSlotLocked(context, targetSlot)
            hydrated = true
        }
    }

    /**
     * Switches the active widget layout to [slotId] (`0..4`), loading that slot's persisted widgets.
     */
    fun switchSlot(context: Context, slotId: Int) {
        val targetSlot = clampSlotId(slotId)
        synchronized(lock) {
            if (hydrated && currentSlotId == targetSlot) return
            loadSlotLocked(context, targetSlot)
            hydrated = true
        }
    }

    /**
     * Saves the current live desktop widget layout into [targetSlotId] (`0..4`) and binds to that slot.
     */
    fun saveToSlot(context: Context, targetSlotId: Int) {
        hydrate(context)
        val targetSlot = clampSlotId(targetSlotId)
        synchronized(lock) {
            if (persistLocked(context, _instancesFlow.value, targetSlot)) {
                currentSlotId = targetSlot
                _activeSlotIdFlow.value = targetSlot
            }
        }
    }

    fun loadFromSlot(context: Context, slotId: Int) {
        val targetSlot = clampSlotId(slotId)
        synchronized(lock) {
            loadSlotLocked(context, targetSlot)
            hydrated = true
        }
    }

    fun addWidget(context: Context, type: DesktopWidgetType, configJson: String = "{}", expectedSlot: Int? = null): DesktopWidgetInstance? {
        hydrate(context)
        synchronized(lock) {
            if (expectedSlot != null && expectedSlot != currentSlotId) return null
            val current = _instancesFlow.value
            val spec = DesktopWidgetCatalog.specOf(type, configJson)
            if (!spec.allowMultiple && current.any { it.type == type }) {
                return null
            }
            val gridRows = maxOf(DesktopWidgetGridMath.DEFAULT_GRID_ROWS, current.maxOfOrNull { it.row + it.rowSpan } ?: 0)
            val (col, row) = DesktopWidgetGridMath.findNextAvailableSlot(
                existing = current,
                colSpan = spec.defaultColSpan,
                rowSpan = spec.defaultRowSpan,
                gridRows = gridRows,
            )
            val id = "w_${type.name.lowercase(Locale.ROOT)}_${System.currentTimeMillis()}_${idSeq.getAndIncrement()}"
            val created = DesktopWidgetGridMath.clampInstance(
                DesktopWidgetInstance(
                    id = id,
                    type = type,
                    col = col,
                    row = row,
                    colSpan = spec.defaultColSpan,
                    rowSpan = spec.defaultRowSpan,
                    configJson = configJson,
                ),
                gridRows = maxOf(gridRows, row + spec.defaultRowSpan),
            )
            if (!DesktopWidgetGridMath.canPlace(created, current)) return null
            if (!persistLocked(context, current + created)) return null
            return created
        }
    }

    fun removeWidget(context: Context, id: String) {
        hydrate(context)
        synchronized(lock) {
            val next = _instancesFlow.value.filterNot { it.id == id }
            if (next.size != _instancesFlow.value.size) {
                persistLocked(context, next)
            }
        }
    }

    fun moveWidget(context: Context, id: String, col: Int, row: Int) {
        hydrate(context)
        synchronized(lock) {
            val current = _instancesFlow.value
            val item = current.firstOrNull { it.id == id } ?: return
            val candidate = DesktopWidgetGridMath.clampInstance(item.copy(col = col, row = row),
                gridRows = maxOf(DesktopWidgetGridMath.DEFAULT_GRID_ROWS, row + item.rowSpan))
            val next = DesktopWidgetGridMath.avoidWidgetCollisions(candidate, current)
            persistLocked(context, next)
        }
    }

    fun resizeWidget(context: Context, id: String, colSpan: Int, rowSpan: Int) {
        hydrate(context)
        synchronized(lock) {
            val current = _instancesFlow.value
            val item = current.firstOrNull { it.id == id } ?: return
            val candidate = DesktopWidgetGridMath.clampInstance(item.copy(colSpan = colSpan, rowSpan = rowSpan),
                gridRows = maxOf(DesktopWidgetGridMath.DEFAULT_GRID_ROWS, item.row + rowSpan))
            val next = DesktopWidgetGridMath.avoidWidgetCollisions(candidate, current)
            persistLocked(context, next)
        }
    }

    fun resizeAdaptiveWidget(context: Context, id: String, cols: Int, rows: Int, gridCols: Int) {
        hydrate(context)
        synchronized(lock) {
            val next = _instancesFlow.value.map { item ->
                if (item.id == id) DesktopWidgetGridMath.withAdaptiveSize(item, cols, rows, gridCols) else item
            }
            persistLocked(context, next)
        }
    }

    fun updateWidgetConfig(context: Context, id: String, configJson: String) {
        hydrate(context)
        synchronized(lock) {
            val safeJson = configJson.ifBlank { "{}" }
            val next = _instancesFlow.value.map { item ->
                if (item.id == id) {
                    // Notes and todo renderers write only their content fields. Preserve editor settings.
                    val merged = if (item.type == DesktopWidgetType.QUICK_NOTES || item.type == DesktopWidgetType.TODO_CHECKLIST) runCatching {
                        val existing = org.json.JSONObject(item.configJson)
                        val incoming = org.json.JSONObject(safeJson)
                        incoming.keys().forEach { key -> existing.put(key, incoming.get(key)) }
                        existing.toString()
                    }.getOrDefault(safeJson) else if (item.type == DesktopWidgetType.SYSTEM_APP_WIDGET) runCatching {
                        val existing = org.json.JSONObject(item.configJson)
                        val incoming = org.json.JSONObject(safeJson)
                        listOf("cardOpacity", "compactStyle").forEach { key -> if (incoming.has(key)) existing.put(key, incoming.get(key)) }
                        existing.toString()
                    }.getOrDefault(item.configJson) else safeJson
                    item.copy(configJson = merged)
                } else item
            }
            persistLocked(context, next)
        }
    }

    fun resetToDefaults(context: Context) {
        synchronized(lock) {
            hydrated = true
            persistLocked(context, defaultInstances())
        }
    }

    private fun loadSlotLocked(context: Context, slotId: Int) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        normalizeSlotZeroStorage(prefs)
        val initKey = initKeyForSlot(slotId)
        val jsonKey = jsonKeyForSlot(slotId)
        val alreadyInit = prefs.getBoolean(initKey, false)
        val loaded = if (!alreadyInit) {
            val defaults = defaultInstances()
            prefs.edit()
                .putBoolean(initKey, true)
                .putString(jsonKey, DesktopWidgetGridMath.serializeInstances(defaults))
                .apply()
            defaults
        } else {
            val raw = prefs.getString(jsonKey, "[]").orEmpty()
            DesktopWidgetGridMath.deserializeInstances(raw)
        }
        currentSlotId = slotId
        _activeSlotIdFlow.value = slotId
        _instancesFlow.value = loaded
    }

    fun referencedNativeIds(context: Context): Set<Int> = synchronized(lock) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        normalizeSlotZeroStorage(prefs)
        (0 until ProfileConfigStore.SLOT_COUNT).flatMap { slot ->
            DesktopWidgetGridMath.deserializeInstances(prefs.getString(jsonKeyForSlot(slot), "[]").orEmpty())
                .mapNotNull(SystemWidgetHost::id)
        }.toSet()
    }

    fun reconcileNativeIds(context: Context) = synchronized(lock) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!normalizeSlotZeroStorage(prefs)) return@synchronized
        val valid = (0 until ProfileConfigStore.SLOT_COUNT).all { slot ->
            runCatching { org.json.JSONArray(prefs.getString(jsonKeyForSlot(slot), "[]").orEmpty()); true }.getOrDefault(false)
        }
        if (valid) SystemWidgetHost.reconcile(context, referencedNativeIds(context))
    }

    private fun persistLocked(
        context: Context,
        instances: List<DesktopWidgetInstance>,
        slotId: Int = currentSlotId,
    ): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!normalizeSlotZeroStorage(prefs)) return false
        val previous = DesktopWidgetGridMath.deserializeInstances(prefs.getString(jsonKeyForSlot(slotId), "[]").orEmpty())
        val editor = prefs.edit()
            .putBoolean(initKeyForSlot(slotId), true)
            .putString(jsonKeyForSlot(slotId), DesktopWidgetGridMath.serializeInstances(instances))
        val previousIds = previous.mapNotNull(SystemWidgetHost::id).toSet()
        val nextIds = instances.mapNotNull(SystemWidgetHost::id).toSet()
        if (previousIds != nextIds) {
            if (!editor.commit()) {
                // A failed commit also updates the preferences' in-memory map.
                prefs.edit().putString(jsonKeyForSlot(slotId), DesktopWidgetGridMath.serializeInstances(previous)).commit()
                return false
            }
        } else editor.apply()
        _instancesFlow.value = instances
        val removed = previous.mapNotNull(SystemWidgetHost::id).toSet() - instances.mapNotNull(SystemWidgetHost::id).toSet()
        if (removed.isNotEmpty()) {
            val referenced = (0 until ProfileConfigStore.SLOT_COUNT).flatMap { slot ->
                DesktopWidgetGridMath.deserializeInstances(prefs.getString(jsonKeyForSlot(slot), "[]").orEmpty())
                    .mapNotNull(SystemWidgetHost::id)
            }.toSet()
            (removed - referenced).forEach { SystemWidgetHost.remove(context, it) }
        }
        return true
    }

    private fun clampSlotId(slotId: Int): Int = slotId.coerceIn(0, ProfileConfigStore.SLOT_COUNT - 1)

    // Slot zero's previous keys are still used by the current release. Move their
    // contents once before any native widget ID reconciliation; do not retain a read fallback.
    private fun normalizeSlotZeroStorage(prefs: android.content.SharedPreferences): Boolean {
        val oldJson = "widget_instances_json_v1"
        val oldInit = "widgets_initialized_v1"
        if (!prefs.contains(oldJson) && !prefs.contains(oldInit)) return true
        val json = jsonKeyForSlot(0)
        val init = initKeyForSlot(0)
        val editor = prefs.edit()
        if (!prefs.contains(json) && prefs.contains(oldJson)) {
            editor.putString(json, prefs.getString(oldJson, "[]"))
        }
        if (!prefs.contains(init)) {
            editor.putBoolean(init, prefs.contains(oldJson) || prefs.getBoolean(oldInit, false))
        }
        return editor.remove(oldJson).remove(oldInit).commit()
    }

    private fun jsonKeyForSlot(slotId: Int): String =
        "$SLOT_KEY_PREFIX$slotId"

    private fun initKeyForSlot(slotId: Int): String =
        "${SLOT_KEY_PREFIX}${slotId}_init"
}
