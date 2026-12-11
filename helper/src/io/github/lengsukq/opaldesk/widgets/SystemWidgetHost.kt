package io.github.lengsukq.opaldesk.widgets

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.ComponentName
import android.content.BroadcastReceiver
import android.content.IntentFilter
import androidx.compose.runtime.key
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.ceil
import android.os.Build
import android.util.SizeF
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.ui.OpalPalette
import kotlinx.coroutines.delay
import org.json.JSONObject

internal data class NativeWidgetEntry(val component: ComponentName, val label: String, val appLabel: String, val widthDp: Int, val heightDp: Int)

internal object NativeWidgetSizePolicy {
    /** Provider resize flags describe its preferred content layout, not the maximum
     * host surface. Always allow extra host cells (without scaling RemoteViews). */
    fun hostSpans(minDp: Int, preferredDp: Int, cellDp: Float, limit: Int, resizable: Boolean, gapDp: Float = 10f): Triple<Int, Int, Int> {
        val cell = cellDp.coerceAtLeast(1f)
        val minimum = if (resizable) minDp else preferredDp.coerceAtLeast(minDp)
        val min = ceil((minimum.coerceAtLeast(1) + gapDp.coerceAtLeast(0f)) / cell).toInt().coerceIn(1, limit)
        val preferred = ceil((preferredDp.coerceAtLeast(minimum).coerceAtLeast(1) + gapDp.coerceAtLeast(0f)) / cell).toInt().coerceIn(min, limit)
        return Triple(min, preferred, limit)
    }
}

/** System widget IDs belong to this installation, not portable layout metadata. */
internal object SystemWidgetHost {
    private const val HOST_ID = 134735
    private var host: AppWidgetHost? = null
    private var listeners = 0
    private var listening = false
    private var receiverRegistered = false
    private val desktopGridMetrics = mutableMapOf<Int, Pair<Float, Float>>()
    private fun displayKey(ctx: Context): Int = runCatching { ctx.display.displayId }.getOrDefault(0)
    @Synchronized fun recordGridMetrics(ctx: Context, cellWidthDp: Float, cellHeightDp: Float, cols: Int) {
        if (cellWidthDp > 0 && cellHeightDp > 0 && cols > 0) {
            desktopGridMetrics[displayKey(ctx)] = (cellWidthDp * cols / 12f) to cellHeightDp
        }
    }
    @Synchronized fun gridMetrics(ctx: Context): Pair<Float, Float>? = desktopGridMetrics[displayKey(ctx)]
    private val providerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { revision.value++ }
    }
    private val owners = MutableStateFlow<Map<Int, Any>>(emptyMap())
    @Synchronized fun claim(id: Int, token: Any) {
        if (owners.value[id] == null) owners.value = owners.value + (id to token)
    }
    @Synchronized fun releaseOwner(id: Int, token: Any) {
        if (owners.value[id] === token) owners.value = owners.value - id
    }
    @Composable fun owns(id: Int, token: Any): Boolean {
        val active by owners.collectAsState()
        return active[id] === token
    }
    val revision = MutableStateFlow(0L)
    val added = MutableStateFlow<String?>(null)
    private fun pending(ctx: Context) = ctx.applicationContext.getSharedPreferences("native_widget_pending", Context.MODE_PRIVATE)
    fun markPending(ctx: Context, id: Int): Boolean = pending(ctx).edit().putLong(id.toString(), System.currentTimeMillis()).commit()
    fun finishPending(ctx: Context, id: Int) {
        val journal = pending(ctx)
        if (journal.contains(id.toString())) journal.edit().remove(id.toString()).commit()
    }
    fun reconcile(ctx: Context, referenced: Set<Int>) {
        val journal = pending(ctx)
        val now = System.currentTimeMillis()
        runCatching {
            get(ctx).appWidgetIds.forEach { id ->
                val since = journal.getLong(id.toString(), 0L)
                if (id in referenced) finishPending(ctx, id)
                else if (since == 0L || now - since > 60 * 60 * 1000L) {
                    get(ctx).deleteAppWidgetId(id)
                    finishPending(ctx, id)
                }
            }
        }
    }
    fun preview(ctx: Context, component: ComponentName): Bitmap? = runCatching {
        val info = AppWidgetManager.getInstance(ctx).installedProviders.firstOrNull { it.provider == component } ?: return null
        val drawable = info.loadPreviewImage(ctx, ctx.resources.displayMetrics.densityDpi) ?: info.loadIcon(ctx, ctx.resources.displayMetrics.densityDpi) ?: return null
        val originalW = drawable.intrinsicWidth.coerceAtLeast(1)
        val originalH = drawable.intrinsicHeight.coerceAtLeast(1)
        val scale = minOf(1f, 512f / originalW, 320f / originalH)
        val width = (originalW * scale).toInt().coerceAtLeast(1)
        val height = (originalH * scale).toInt().coerceAtLeast(1)
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            drawable.setBounds(0, 0, width, height); drawable.draw(Canvas(bitmap))
        }
    }.getOrNull()
    fun sizeConfig(ctx: Context, info: AppWidgetProviderInfo, grid: Pair<Float, Float>? = gridMetrics(ctx)): JSONObject {
        val metrics = ctx.resources.displayMetrics
        val cellW = (grid?.first ?: (metrics.widthPixels / metrics.density / DesktopWidgetGridMath.DEFAULT_GRID_COLS)).coerceAtLeast(1f)
        val cellH = (grid?.second ?: (metrics.heightPixels / metrics.density / DesktopWidgetGridMath.DEFAULT_GRID_ROWS)).coerceAtLeast(1f)
        fun dp(px: Int) = if (px <= 0) 0 else ceil(px / metrics.density).toInt()
        val minW = dp(info.minResizeWidth.takeIf { it > 0 } ?: info.minWidth)
        val minH = dp(info.minResizeHeight.takeIf { it > 0 } ?: info.minHeight)
        val w = NativeWidgetSizePolicy.hostSpans(minW, dp(info.minWidth), cellW, 12, info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0)
        val h = NativeWidgetSizePolicy.hostSpans(minH, dp(info.minHeight), cellH, 7, info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0)
        return JSONObject().put("nativeMinCols", w.first).put("nativeDefaultCols", w.second).put("nativeMaxCols", w.third)
            .put("nativeMinRows", h.first).put("nativeDefaultRows", h.second).put("nativeMaxRows", h.third)
    }
    fun catalog(ctx: Context): List<NativeWidgetEntry> = runCatching {
        val pm = ctx.packageManager
        AppWidgetManager.getInstance(ctx).installedProviders.mapNotNull { info ->
            runCatching {
                val app = pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString()
                NativeWidgetEntry(info.provider, info.loadLabel(pm).ifBlank { app }, app,
                    ceil(info.minWidth / ctx.resources.displayMetrics.density).toInt(),
                    ceil(info.minHeight / ctx.resources.displayMetrics.density).toInt())
            }.getOrNull()
        }.distinctBy { it.component }.sortedWith(compareBy({ it.appLabel.lowercase() }, { it.label.lowercase() }))
    }.getOrDefault(emptyList())
    @Synchronized fun get(ctx: Context): AppWidgetHost =
        host ?: object : AppWidgetHost(ctx.applicationContext, HOST_ID) {
            override fun onProvidersChanged() { super.onProvidersChanged(); revision.value++ }
            override fun onProviderChanged(appWidgetId: Int, appWidget: AppWidgetProviderInfo) {
                super.onProviderChanged(appWidgetId, appWidget); revision.value++
            }
        }.also { host = it }
    @Synchronized fun acquire(ctx: Context) {
        listeners++
        if (!receiverRegistered) receiverRegistered = runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            if (Build.VERSION.SDK_INT >= 33) ctx.applicationContext.registerReceiver(providerReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else ctx.applicationContext.registerReceiver(providerReceiver, filter)
            true
        }.getOrDefault(false)
        ensureListening(ctx)
    }
    @Synchronized fun ensureListening(ctx: Context) {
        if (listeners > 0 && !listening) listening = runCatching { get(ctx).startListening(); true }.getOrDefault(false)
    }
    @Synchronized fun release(ctx: Context) {
        if (listeners > 0 && --listeners == 0) {
            if (listening) runCatching { get(ctx).stopListening() }
            listening = false
            if (receiverRegistered) runCatching { ctx.applicationContext.unregisterReceiver(providerReceiver) }
            receiverRegistered = false
        }
    }
    fun id(instance: DesktopWidgetInstance): Int? =
        if (instance.type == DesktopWidgetType.SYSTEM_APP_WIDGET)
            runCatching { JSONObject(instance.configJson).optInt("appWidgetId", -1) }.getOrNull()?.takeIf { it > 0 }
        else null
    fun remove(ctx: Context, id: Int) {
        runCatching { get(ctx).deleteAppWidgetId(id) }
    }
}

@Composable
internal fun SystemWidgetContent(instance: DesktopWidgetInstance, isEditMode: Boolean, isZh: Boolean) {
    val ctx = LocalContext.current
    val id = SystemWidgetHost.id(instance)
    val manager = remember(ctx) { AppWidgetManager.getInstance(ctx) }
    val revision by SystemWidgetHost.revision.collectAsState()
    DisposableEffect(ctx, id) {
        SystemWidgetHost.acquire(ctx)
        onDispose { SystemWidgetHost.release(ctx) }
    }
    LaunchedEffect(ctx, id) {
        while (true) {
            SystemWidgetHost.ensureListening(ctx)
            delay(5_000)
        }
    }
    val info = remember(ctx, id, revision) { id?.let { runCatching { manager.getAppWidgetInfo(it) }.getOrNull() } }
    val label = remember(info) { runCatching { info?.loadLabel(ctx.packageManager) }.getOrNull().orEmpty() }
    if (id == null || info == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            OpalText(if (info == null) (if (isZh) "组件不可用 · 可移除后重新添加" else "Widget unavailable · remove and add again")
                else label.ifBlank { if (isZh) "系统小组件" else "System widget" },
                color = OpalPalette.TextSecondary, fontSize = 12.sp)
        }
        return
    }
    // A host ID may have only one active view. Other desktops wait for ownership.
    val owner = remember(id) { Any() }
    val ownsView = SystemWidgetHost.owns(id, owner)
    DisposableEffect(id, owner) {
        SystemWidgetHost.claim(id, owner)
        onDispose { SystemWidgetHost.releaseOwner(id, owner) }
    }
    LaunchedEffect(id, owner, ownsView) {
        if (!ownsView) {
            while (true) {
                SystemWidgetHost.claim(id, owner)
                delay(500)
            }
        }
    }
    if (!ownsView) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            OpalText(if (isZh) "组件在其他桌面使用中" else "Widget is active on another desktop", fontSize = 12.sp, color = OpalPalette.TextSecondary)
        }
        return
    }
    val router = remember(ctx, id, info) { WidgetActionRouter(ctx, info.provider.packageName, info.profile) }
    DisposableEffect(router) { onDispose { router.dispose() } }
    androidx.compose.runtime.SideEffect { router.editing = isEditMode }
    val view = remember(router, id, info) {
        runCatching { SystemWidgetHost.get(ctx).createView(router, id, info) }.getOrNull()
    }
    if (view == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            OpalText(if (isZh) "组件暂不可用" else "Widget unavailable", fontSize = 12.sp)
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value.toInt().coerceAtLeast(1)
        val height = maxHeight.value.toInt().coerceAtLeast(1)
        LaunchedEffect(id, width, height) {
            delay(180)
            runCatching {
                if (Build.VERSION.SDK_INT >= 31) view.updateAppWidgetSize(Bundle(), listOf(SizeF(width.toFloat(), height.toFloat())))
                else view.updateAppWidgetSize(null, width, height, width, height)
            }
        }
        key(view) { AndroidView(factory = { view }, modifier = Modifier.fillMaxSize(), update = {
            it.descendantFocusability = if (isEditMode) android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS else android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            if (isEditMode) it.clearFocus()
        }) }
    }
}

class SystemWidgetPickerActivity : Activity() {
    private var pendingId = -1
    private var slot = -1
    private var reconfiguring = false
    private var previewing = false
    private var previewDialog: AlertDialog? = null
    private var previewAcquired = false
    private val host get() = SystemWidgetHost.get(this)
    private val manager get() = AppWidgetManager.getInstance(this)
    private val zh get() = resources.configuration.locales[0].language == "zh"
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DesktopWidgetStore.hydrate(this)
        pendingId = savedInstanceState?.getInt("pending", -1) ?: -1
        slot = savedInstanceState?.getInt("slot", -1) ?: DesktopWidgetStore.activeSlotId()
        reconfiguring = savedInstanceState?.getBoolean("reconfiguring") ?: false
        previewing = savedInstanceState?.getBoolean("previewing") ?: false
        if (pendingId > 0) {
            if (previewing) showPreview()
            return
        }
        DesktopWidgetStore.reconcileNativeIds(this)
        val existing = intent.getIntExtra("reconfigure", -1)
        if (existing > 0) {
            if (existing !in DesktopWidgetStore.referencedNativeIds(this)) { finish(); return }
            reconfiguring = true
            pendingId = existing
            configure()
            return
        }
        val providers = runCatching { manager.installedProviders.sortedBy { it.loadLabel(packageManager).lowercase() } }.getOrDefault(emptyList())
        if (providers.isEmpty()) {
            Toast.makeText(this, if (zh) "没有可用的系统小组件" else "No system widgets available", Toast.LENGTH_SHORT).show()
            finish(); return
        }
        val requested = intent.getStringExtra("provider")
        if (requested != null) {
            val selected = providers.firstOrNull { it.provider.flattenToString() == requested }
            if (selected == null) fail() else select(selected)
            return
        }
        val names = providers.map { it.loadLabel(packageManager) + " · " + it.provider.packageName }.toTypedArray()
        AlertDialog.Builder(this).setTitle(if (zh) "添加系统小组件" else "Add system widget")
            .setItems(names) { _, index -> select(providers[index]) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }.show()
    }
    private fun select(info: AppWidgetProviderInfo) {
        runCatching {
            pendingId = host.allocateAppWidgetId()
            check(SystemWidgetHost.markPending(this, pendingId))
            if (manager.bindAppWidgetIdIfAllowed(pendingId, info.provider)) configure()
            else startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider), BIND)
        }.onFailure { fail() }
    }
    private fun configure() {
        val info = manager.getAppWidgetInfo(pendingId) ?: return fail()
        if (info.configure == null) return showPreview()
        runCatching { host.startAppWidgetConfigureActivityForResult(this, pendingId, 0, CONFIGURE, null) }
            .onFailure { fail() }
    }
    private fun commit() {
        val info = manager.getAppWidgetInfo(pendingId) ?: return fail()
        if (reconfiguring) { pendingId = -1; SystemWidgetHost.revision.value++; finish(); return }
        if (DesktopWidgetStore.activeSlotId() != slot) return fail()
        val gridW = intent.getFloatExtra("gridWidth", 0f)
        val gridH = intent.getFloatExtra("gridHeight", 0f)
        val grid = (gridW to gridH).takeIf { gridW > 0 && gridH > 0 }
        val config = SystemWidgetHost.sizeConfig(this, info, grid).put("appWidgetId", pendingId)
            .put("provider", info.provider.flattenToString())
            .put("providerLabel", info.loadLabel(packageManager)).toString()
        val added = DesktopWidgetStore.addWidget(this, DesktopWidgetType.SYSTEM_APP_WIDGET, config, slot)
        if (added == null) return fail()
        SystemWidgetHost.finishPending(this, pendingId)
        SystemWidgetHost.added.value = added.id
        Toast.makeText(this, if (zh) "已添加 · 长按小组件可调整位置和大小" else "Added · hold widget to move or resize", Toast.LENGTH_SHORT).show()
        pendingId = -1
        finish()
    }

    /** Bound provider content, not an app icon or a dummy card. The pending ID is
     * retained only while the user confirms; cancelling follows the normal cleanup. */
    private fun showPreview() {
        if (reconfiguring) return commit()
        val info = manager.getAppWidgetInfo(pendingId) ?: return fail()
        previewing = true
        val density = resources.displayMetrics.density
        val availableW = (resources.displayMetrics.widthPixels - (64 * density).toInt()).coerceAtLeast(1)
        val availableH = (resources.displayMetrics.heightPixels * .4f).toInt().coerceAtLeast(1)
        val width = info.minWidth.coerceAtLeast((120 * density).toInt()).coerceAtMost(availableW)
        val height = info.minHeight.coerceAtLeast((90 * density).toInt()).coerceAtMost(availableH)
        val frame = object : android.widget.FrameLayout(this) {
            override fun onInterceptTouchEvent(event: android.view.MotionEvent): Boolean = true
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean = true
        }
        val view = runCatching {
            SystemWidgetHost.acquire(this)
            previewAcquired = true
            host.createView(this, pendingId, info)
        }.getOrNull()
        if (view != null) {
            frame.addView(view, android.widget.FrameLayout.LayoutParams(width, height, android.view.Gravity.CENTER))
            view.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
            runCatching {
                val w = (width / density).toInt().coerceAtLeast(1)
                val h = (height / density).toInt().coerceAtLeast(1)
                if (Build.VERSION.SDK_INT >= 31) view.updateAppWidgetSize(Bundle(), listOf(SizeF(w.toFloat(), h.toFloat())))
                else view.updateAppWidgetSize(null, w, h, w, h)
            }
        } else {
            val message = android.widget.TextView(this).apply {
                text = if (zh) "此组件暂未提供可用的实时预览" else "Live preview is not available for this widget"
                gravity = android.view.Gravity.CENTER
            }
            frame.addView(message, android.widget.FrameLayout.LayoutParams(width, height, android.view.Gravity.CENTER))
        }
        previewDialog = AlertDialog.Builder(this)
            .setTitle(info.loadLabel(packageManager))
            .setView(frame)
            .setPositiveButton(if (zh) "添加到桌面" else "Add to desktop") { _, _ ->
                previewing = false
                releasePreview()
                commit()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> fail() }
            .setOnCancelListener { fail() }
            .create().also { dialog ->
                dialog.setOnDismissListener { frame.removeAllViews(); releasePreview() }
                dialog.show()
            }
    }

    private fun releasePreview() {
        if (previewAcquired) {
            previewAcquired = false
            SystemWidgetHost.release(this)
        }
    }
    private fun fail() {
        if (pendingId > 0 && !reconfiguring) {
            SystemWidgetHost.remove(this, pendingId)
            SystemWidgetHost.finishPending(this, pendingId)
        }
        pendingId = -1
        Toast.makeText(this, if (zh) "未添加小组件" else "Widget not added", Toast.LENGTH_SHORT).show()
        finish()
    }
    @Deprecated("Platform activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode !in listOf(BIND, CONFIGURE)) return
        if (resultCode != RESULT_OK || pendingId <= 0 ||
            (data?.hasExtra(AppWidgetManager.EXTRA_APPWIDGET_ID) == true &&
                data.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) != pendingId)) return fail()
        if (requestCode == BIND) configure() else showPreview()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("pending", pendingId)
        outState.putInt("slot", slot)
        outState.putBoolean("reconfiguring", reconfiguring)
        outState.putBoolean("previewing", previewing)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        previewDialog?.dismiss()
        releasePreview()
        if (isFinishing && pendingId > 0 && !reconfiguring) {
            SystemWidgetHost.remove(this, pendingId)
            SystemWidgetHost.finishPending(this, pendingId)
        }
        super.onDestroy()
    }
    companion object {
        private const val BIND = 21
        private const val CONFIGURE = 22
        internal fun reconfigure(ctx: Context, id: Int) = runCatching {
            ctx.startActivity(Intent(ctx, SystemWidgetPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("reconfigure", id))
        }.isSuccess
        internal fun open(ctx: Context, provider: ComponentName? = null) = runCatching {
            val grid = SystemWidgetHost.gridMetrics(ctx)
            ctx.startActivity(Intent(ctx, SystemWidgetPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("provider", provider?.flattenToString())
                .putExtra("gridWidth", grid?.first ?: 0f)
                .putExtra("gridHeight", grid?.second ?: 0f))
        }.isSuccess
    }
}
