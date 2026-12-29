package com.demonlab.lune.tools

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/**
 * Target music service inside Murglar (`com.badmanners.murglar2`).
 * Aliases cover Russian, English, and Ukrainian Murglar UI labels so node matching
 * works regardless of the user's app language.
 */
enum class MurglarTargetService(
    val id: String,
    val aliases: List<String>
) {
    ALL(
        id = "all",
        aliases = listOf("все сервисы", "all services", "усі сервіси", "всі сервіси", "global", "глобальный")
    ),
    YANDEX(
        id = "yandex",
        aliases = listOf("яндекс музыка", "яндекс", "yandex music", "yandex")
    ),
    VK(
        id = "vk",
        aliases = listOf("вконтакте", "вконтакті", "vkontakte", "vk music", "vk")
    ),
    DEEZER(
        id = "deezer",
        aliases = listOf("deezer")
    ),
    ZVUK(
        id = "zvuk",
        aliases = listOf("звук", "сберзвук", "zvuk", "sberzvuk")
    ),
    SOUNDCLOUD(
        id = "soundcloud",
        aliases = listOf("soundcloud")
    ),
    YOUTUBE_MUSIC(
        id = "youtube_music",
        aliases = listOf("youtube music", "yt music", "youtube")
    ),
    TIDAL(
        id = "tidal",
        aliases = listOf("tidal")
    ),
    QOBUZ(
        id = "qobuz",
        aliases = listOf("qobuz")
    );

    companion object {
        fun fromId(id: String?): MurglarTargetService =
            entries.firstOrNull { it.id == id } ?: ALL

        val allKnownServiceAliases: Set<String> by lazy {
            entries.flatMap { it.aliases }.map { it.lowercase(Locale.ROOT) }.toSet()
        }
    }
}

/**
 * Shared transient state between MPLoc UI and [MurglarAutoSearchService].
 * Tasks automatically expire after [TASK_TIMEOUT_MS] so the service stays completely idle
 * unless the user explicitly tapped "Search in Murglar" inside MPLoc.
 */
object MurglarAutoSearchCoordinator {
    const val TASK_TIMEOUT_MS = 14_000L

    data class PendingTask(
        val targetService: MurglarTargetService,
        val query: String,
        val createdAtMs: Long = System.currentTimeMillis(),
        @Volatile var lastActionAtMs: Long = 0L,
        @Volatile var searchTabClicked: Boolean = false,
        @Volatile var sourceSelected: Boolean = false,
        @Volatile var sourcePickerOpened: Boolean = false,
        @Volatile var scrolledChipsOnce: Boolean = false,
        @Volatile var backPressedOnce: Boolean = false,
        @Volatile var textFilled: Boolean = false,
        @Volatile var submitted: Boolean = false,
        @Volatile var attempts: Int = 0
    )

    @Volatile
    var pendingTask: PendingTask? = null
        private set

    fun enqueue(targetService: MurglarTargetService, query: String) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        pendingTask = PendingTask(targetService = targetService, query = cleaned)
    }

    fun getActiveTask(): PendingTask? {
        val task = pendingTask ?: return null
        if (System.currentTimeMillis() - task.createdAtMs > TASK_TIMEOUT_MS || task.submitted) {
            pendingTask = null
            return null
        }
        return task
    }

    fun clear() {
        pendingTask = null
    }

    fun isServiceEnabled(context: Context): Boolean {
        return try {
            val expected = ComponentName(context, MurglarAutoSearchService::class.java)
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val colonSplitter = enabledServices.split(":")
            colonSplitter.any { entry ->
                val cn = ComponentName.unflattenFromString(entry)
                cn != null && cn.packageName == expected.packageName && cn.className == expected.className
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun openAccessibilitySettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Throwable) {}
    }

    fun openAppDetailsSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Throwable) {}
    }
}

/**
 * Lightweight, strictly-scoped Android AccessibilityService that only reacts to Murglar
 * (`com.badmanners.murglar2`) windows for a few seconds after the user presses "Search in Murglar"
 * inside MPLoc. It navigates to Murglar's Search screen, selects the requested source service,
 * inserts the query into the search field, and submits it.
 */
class MurglarAutoSearchService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val retryRunnable = Runnable { processIfPending() }

    private val searchNavLabels = setOf("поиск", "search", "пошук")
    private val submitLabels = setOf("поиск", "search", "найти", "пошук", "go", "submit")

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val task = MurglarAutoSearchCoordinator.getActiveTask() ?: return
        val pkg = event?.packageName?.toString()
        if (pkg != null && pkg != MurglarBridge.MURGLAR_PACKAGE) {
            return
        }
        processIfPending()
    }

    override fun onInterrupt() {
        handler.removeCallbacks(retryRunnable)
    }

    override fun onDestroy() {
        handler.removeCallbacks(retryRunnable)
        super.onDestroy()
    }

    private fun scheduleRetry(delayMs: Long = 340L) {
        handler.removeCallbacks(retryRunnable)
        if (MurglarAutoSearchCoordinator.getActiveTask() != null) {
            handler.postDelayed(retryRunnable, delayMs)
        }
    }

    private fun processIfPending() {
        val task = MurglarAutoSearchCoordinator.getActiveTask() ?: return
        val now = System.currentTimeMillis()
        if (now - task.lastActionAtMs < 240L) {
            scheduleRetry(260L)
            return
        }
        if (task.attempts >= 32) {
            MurglarAutoSearchCoordinator.clear()
            return
        }
        task.attempts++

        val roots = collectMurglarRoots()
        if (roots.isEmpty()) {
            scheduleRetry(350L)
            return
        }

        val screenHeight = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        roots.forEach { collectAllNodes(it, allNodes) }

        val editableNode = findEditableSearchNode(allNodes, screenHeight)

        // Step 1: If text was already filled, submit the search and finish
        if (task.textFilled) {
            if (editableNode != null) {
                submitSearch(editableNode, allNodes, screenHeight)
            }
            task.submitted = true
            MurglarAutoSearchCoordinator.clear()
            Log.d(TAG, "Auto-search submitted for ${task.targetService.id}: ${task.query}")
            return
        }

        // Step 2: Try to select the requested source if not yet selected
        if (!task.sourceSelected) {
            val targetNode = findServiceNode(allNodes, task.targetService.aliases, screenHeight)
            if (targetNode != null) {
                val alreadySelected = targetNode.isSelected || targetNode.isChecked
                if (alreadySelected) {
                    task.sourceSelected = true
                } else if (clickNodeOrAncestor(targetNode)) {
                    task.sourceSelected = true
                    task.lastActionAtMs = now
                    scheduleRetry(380L)
                    return
                }
            } else {
                // Check if we are NOT yet on the Search screen (no editable field and no service chips visible)
                val anyOtherServiceNode = findAnyOtherServiceNode(allNodes, task.targetService, screenHeight)
                if (editableNode == null && anyOtherServiceNode == null) {
                    val navSearchNode = findBottomSearchTab(allNodes, screenHeight)
                    if (navSearchNode != null && clickNodeOrAncestor(navSearchNode)) {
                        task.searchTabClicked = true
                        task.lastActionAtMs = now
                        scheduleRetry(420L)
                        return
                    }
                    // If Murglar was left on a nested page (album/player/settings) without bottom bar, press Back once
                    if (!task.backPressedOnce && task.attempts >= 3) {
                        task.backPressedOnce = true
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        task.lastActionAtMs = now
                        scheduleRetry(450L)
                        return
                    }
                } else if (anyOtherServiceNode != null) {
                    // We are on the Search screen, and a different service chip/dropdown is visible.
                    // Try scrolling horizontal service chip bar once, or tapping the service dropdown.
                    if (!task.scrolledChipsOnce) {
                        val scrollableRow = findTopHorizontalScrollable(allNodes, screenHeight)
                        if (scrollableRow != null && scrollableRow.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                            task.scrolledChipsOnce = true
                            task.lastActionAtMs = now
                            scheduleRetry(350L)
                            return
                        }
                    }
                    if (!task.sourcePickerOpened && clickNodeOrAncestor(anyOtherServiceNode)) {
                        task.sourcePickerOpened = true
                        task.lastActionAtMs = now
                        scheduleRetry(380L)
                        return
                    }
                    // If dropdown/scroll didn't reveal the requested service (e.g. user not logged into it),
                    // proceed with filling text rather than getting stuck.
                    if (task.attempts >= 8) {
                        task.sourceSelected = true
                    }
                } else if (editableNode != null && task.attempts >= 6) {
                    // Already have editable search field and no service switcher found on screen
                    task.sourceSelected = true
                }
            }
        }

        // Step 3: Fill the search query into the editable search box
        if (task.sourceSelected) {
            if (editableNode != null) {
                editableNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                editableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)

                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        task.query
                    )
                }
                val setOk = editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                val pastedOk = if (!setOk) {
                    editableNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                } else {
                    true
                }

                if (setOk || pastedOk) {
                    task.textFilled = true
                    task.lastActionAtMs = now
                    scheduleRetry(280L)
                    return
                }
            } else {
                // Maybe the top search bar needs a tap to expand into an editable field
                val topSearchBar = findTopSearchTrigger(allNodes, screenHeight)
                if (topSearchBar != null && clickNodeOrAncestor(topSearchBar)) {
                    task.lastActionAtMs = now
                    scheduleRetry(360L)
                    return
                }
                val navSearchNode = findBottomSearchTab(allNodes, screenHeight)
                if (navSearchNode != null && clickNodeOrAncestor(navSearchNode)) {
                    task.lastActionAtMs = now
                    scheduleRetry(400L)
                    return
                }
            }
        }

        scheduleRetry(350L)
    }

    private fun collectMurglarRoots(): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        try {
            windows?.forEach { win ->
                val root = win.root
                if (root != null && root.packageName?.toString() == MurglarBridge.MURGLAR_PACKAGE) {
                    result.add(root)
                }
            }
        } catch (_: Throwable) {}
        if (result.isEmpty()) {
            val active = rootInActiveWindow
            if (active != null && active.packageName?.toString() == MurglarBridge.MURGLAR_PACKAGE) {
                result.add(active)
            }
        }
        return result
    }

    private fun collectAllNodes(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (out.size >= 450) return
        out.add(node)
        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            collectAllNodes(child, out)
        }
    }

    private fun findEditableSearchNode(
        nodes: List<AccessibilityNodeInfo>,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val editables = nodes.filter { n ->
            n.isVisibleToUser && (n.isEditable || n.className?.toString()?.contains("EditText", ignoreCase = true) == true)
        }
        if (editables.isEmpty()) return null
        // Prefer the topmost editable field on screen (the search input bar)
        return editables.minByOrNull { nodeBounds(it).top }
            ?.takeIf { nodeBounds(it).top < screenHeight * 0.75f }
    }

    private fun findBottomSearchTab(
        nodes: List<AccessibilityNodeInfo>,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        // First look in bottom navigation bar (bottom 22% of screen)
        val bottomMatch = nodes.firstOrNull { n ->
            if (!n.isVisibleToUser || n.isEditable) return@firstOrNull false
            val rect = nodeBounds(n)
            rect.bottom > screenHeight * 0.76f && matchesExactLabel(n, searchNavLabels)
        }
        if (bottomMatch != null) return bottomMatch

        // Fallback: any clickable tab/button labeled "Поиск" / "Search"
        return nodes.firstOrNull { n ->
            n.isVisibleToUser && !n.isEditable && matchesExactLabel(n, searchNavLabels)
        }
    }

    private fun findTopSearchTrigger(
        nodes: List<AccessibilityNodeInfo>,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        return nodes.firstOrNull { n ->
            if (!n.isVisibleToUser || n.isEditable) return@firstOrNull false
            val rect = nodeBounds(n)
            rect.top < screenHeight * 0.28f && matchesExactLabel(n, searchNavLabels)
        }
    }

    private fun findServiceNode(
        nodes: List<AccessibilityNodeInfo>,
        aliases: List<String>,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val loweredAliases = aliases.map { it.lowercase(Locale.ROOT) }
        val candidates = nodes.filter { n ->
            if (!n.isVisibleToUser || n.isEditable) return@filter false
            val rect = nodeBounds(n)
            if (rect.width() <= 0 || rect.height() <= 0) return@filter false
            // Exclude bottom navigation bar
            if (rect.top > screenHeight * 0.85f) return@filter false
            val label = nodeLabel(n) ?: return@filter false
            loweredAliases.any { alias -> label == alias || label.startsWith("$alias ") || label.endsWith(" $alias") }
        }
        // Prefer nodes closer to the top (chips / dropdown menu items) and clickable
        return candidates.minByOrNull { n ->
            val r = nodeBounds(n)
            r.top + if (hasClickableAncestor(n)) 0 else 500
        }
    }

    private fun findAnyOtherServiceNode(
        nodes: List<AccessibilityNodeInfo>,
        target: MurglarTargetService,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val targetSet = target.aliases.map { it.lowercase(Locale.ROOT) }.toSet()
        val otherAliases = MurglarTargetService.allKnownServiceAliases - targetSet
        return nodes.firstOrNull { n ->
            if (!n.isVisibleToUser || n.isEditable) return@firstOrNull false
            val rect = nodeBounds(n)
            if (rect.top > screenHeight * 0.45f || rect.width() <= 0) return@firstOrNull false
            val label = nodeLabel(n) ?: return@firstOrNull false
            otherAliases.any { alias -> label == alias }
        }
    }

    private fun findTopHorizontalScrollable(
        nodes: List<AccessibilityNodeInfo>,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        return nodes.firstOrNull { n ->
            if (!n.isVisibleToUser || !n.isScrollable) return@firstOrNull false
            val rect = nodeBounds(n)
            rect.top < screenHeight * 0.45f && rect.height() < screenHeight * 0.20f && rect.width() > rect.height() * 2
        }
    }

    private fun submitSearch(
        editableNode: AccessibilityNodeInfo,
        allNodes: List<AccessibilityNodeInfo>,
        screenHeight: Int
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imeOk = editableNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            if (imeOk) return
        }
        // Fallback: click a submit/search icon button in the top bar (not the bottom nav tab)
        val submitBtn = allNodes.firstOrNull { n ->
            if (!n.isVisibleToUser || n.isEditable || n == editableNode) return@firstOrNull false
            val rect = nodeBounds(n)
            rect.top < screenHeight * 0.28f && matchesExactLabel(n, submitLabels) && hasClickableAncestor(n)
        }
        if (submitBtn != null) {
            clickNodeOrAncestor(submitBtn)
        }
    }

    private fun matchesExactLabel(node: AccessibilityNodeInfo, labels: Set<String>): Boolean {
        val text = node.text?.toString()?.trim()?.lowercase(Locale.ROOT)
        val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT)
        return (text != null && text in labels) || (desc != null && desc in labels)
    }

    private fun nodeLabel(node: AccessibilityNodeInfo): String? {
        val text = node.text?.toString()?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        if (text != null) return text
        return node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
    }

    private fun nodeBounds(node: AccessibilityNodeInfo): Rect {
        val r = Rect()
        node.getBoundsInScreen(r)
        return r
    }

    private fun hasClickableAncestor(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isClickable) return true
            cur = cur.parent
            depth++
        }
        return false
    }

    private fun clickNodeOrAncestor(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isClickable) {
                if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
            cur = cur.parent
            depth++
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    companion object {
        private const val TAG = "MurglarAutoSearch"
    }
}
