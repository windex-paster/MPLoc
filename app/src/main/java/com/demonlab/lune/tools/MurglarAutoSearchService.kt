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
import android.widget.Toast
import com.demonlab.lune.R
import java.util.Locale

/**
 * Target music service inside Murglar (`com.badmanners.murglar2`).
 * Aliases cover Russian, English, and Ukrainian Murglar UI labels so node matching
 * works regardless of the user's app language.
 */
enum class MurglarTargetService(
    val id: String,
    val labelRes: Int,
    val aliases: List<String>
) {
    ALL(
        id = "all",
        labelRes = R.string.search_source_murglar_all,
        aliases = listOf(
            "все сервисы",
            "all services",
            "усі сервіси",
            "всі сервіси",
            "global search",
            "глобальный поиск",
            "global",
            "глобальный"
        )
    ),
    YANDEX(
        id = "yandex",
        labelRes = R.string.search_source_yandex,
        aliases = listOf(
            "яндекс музыка",
            "яндекс.музыка",
            "яндекс",
            "yandex music",
            "yandex.music",
            "yandex"
        )
    ),
    VK(
        id = "vk",
        labelRes = R.string.search_source_vk,
        aliases = listOf(
            "вконтакте",
            "вконтакті",
            "vkontakte",
            "vk music",
            "вк музыка",
            "vk",
            "вк"
        )
    ),
    DEEZER(
        id = "deezer",
        labelRes = R.string.search_source_deezer,
        aliases = listOf("deezer", "дизер")
    ),
    ZVUK(
        id = "zvuk",
        labelRes = R.string.search_source_zvuk,
        aliases = listOf("звук", "сберзвук", "zvuk", "sberzvuk")
    ),
    SOUNDCLOUD(
        id = "soundcloud",
        labelRes = R.string.search_source_soundcloud,
        aliases = listOf("soundcloud", "sound cloud")
    ),
    YOUTUBE_MUSIC(
        id = "youtube_music",
        labelRes = R.string.search_source_youtube,
        aliases = listOf("youtube music", "yt music", "youtube", "ютуб музыка")
    ),
    TIDAL(
        id = "tidal",
        labelRes = R.string.search_source_tidal,
        aliases = listOf("tidal")
    ),
    QOBUZ(
        id = "qobuz",
        labelRes = R.string.search_source_qobuz,
        aliases = listOf("qobuz")
    );

    companion object {
        private val whitespaceRegex = Regex("\\s+")

        fun fromId(id: String?): MurglarTargetService =
            entries.firstOrNull { it.id == id } ?: ALL

        fun normalizeLabel(raw: String): String {
            return raw
                .lowercase(Locale.ROOT)
                .replace('.', ' ')
                .replace('-', ' ')
                .replace('_', ' ')
                .replace('ё', 'е')
                .replace(whitespaceRegex, " ")
                .trim()
        }

        private val normalizedAliasPairs: List<Pair<String, MurglarTargetService>> by lazy {
            entries.flatMap { service ->
                service.aliases.map { alias -> normalizeLabel(alias) to service }
            }
                .filter { it.first.isNotEmpty() }
                .distinctBy { it.first }
                .sortedByDescending { it.first.length }
        }

        val allKnownServiceAliases: Set<String> by lazy {
            normalizedAliasPairs.map { it.first }.toSet()
        }

        fun matchService(raw: String): MurglarTargetService? {
            val normalized = normalizeLabel(raw)
            if (normalized.isEmpty()) return null
            for ((alias, service) in normalizedAliasPairs) {
                if (normalized == alias || normalized.startsWith("$alias ") || normalized.endsWith(" $alias")) {
                    return service
                }
            }
            return null
        }
    }
}

/**
 * Shared transient state between MPLoc UI and [MurglarAutoSearchService].
 * Tasks automatically expire after [TASK_TIMEOUT_MS] so the service stays completely idle
 * unless the user explicitly tapped "Search in Murglar" inside MPLoc.
 */
object MurglarAutoSearchCoordinator {
    const val TASK_TIMEOUT_MS = 18_000L

    data class PendingTask(
        val targetService: MurglarTargetService,
        val query: String,
        val createdAtMs: Long = System.currentTimeMillis(),
        @Volatile var lastActionAtMs: Long = 0L,
        @Volatile var sourceVerified: Boolean = false,
        @Volatile var sourceClicked: Boolean = false,
        @Volatile var sourceClickRetries: Int = 0,
        @Volatile var drawerOpened: Boolean = false,
        @Volatile var scrollBackwardCount: Int = 0,
        @Volatile var scrollForwardCount: Int = 0,
        @Volatile var backNavigationCount: Int = 0,
        @Volatile var clearClickedBeforePaste: Boolean = false,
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
 * inside MPLoc. It always returns to Murglar's SearchOptionsRoot first to verify and switch the
 * requested source service before entering and submitting the query.
 */
class MurglarAutoSearchService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val retryRunnable = Runnable { processIfPending() }

    private val searchNavLabels = setOf("поиск", "search", "пошук")
    private val searchTrackLabels = setOf("поиск треков", "search tracks", "пошук треків")
    private val excludedSearchOptionLabels = setOf(
        "искать в других сервисах",
        "search in other services",
        "пошук в інших сервісах"
    )
    private val openMenuLabels = setOf("открыть меню", "open menu", "відкрити меню")
    private val closeMenuLabels = setOf("закрыть меню", "close menu", "закрити меню")
    private val backLabels = setOf("назад", "back", "navigate up", "перейти вверх")
    private val clearLabels = setOf("отмена", "cancel", "очистить", "clear", "clear query")
    private val submitLabels = setOf("поиск", "search", "найти", "пошук", "go", "submit")

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        MurglarAutoSearchCoordinator.getActiveTask() ?: return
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

    private fun abortServiceNotFound(targetService: MurglarTargetService) {
        MurglarAutoSearchCoordinator.clear()
        handler.post {
            try {
                Toast.makeText(
                    applicationContext,
                    getString(R.string.murglar_service_not_found_toast, getString(targetService.labelRes)),
                    Toast.LENGTH_LONG
                ).show()
            } catch (_: Throwable) {}
        }
    }

    private fun processIfPending() {
        val task = MurglarAutoSearchCoordinator.getActiveTask() ?: return
        val now = System.currentTimeMillis()
        if (now - task.lastActionAtMs < 240L) {
            scheduleRetry(260L)
            return
        }
        if (task.attempts >= 45) {
            if (!task.sourceVerified) {
                abortServiceNotFound(task.targetService)
            } else {
                MurglarAutoSearchCoordinator.clear()
            }
            return
        }
        task.attempts++

        val roots = collectMurglarRoots()
        if (roots.isEmpty()) {
            scheduleRetry(350L)
            return
        }

        val screenWidth = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val screenHeight = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        roots.forEach { collectAllNodes(it, allNodes) }

        val editableNode = findEditableSearchNode(allNodes, screenWidth, screenHeight)

        // Phase 1: If text was already filled, submit the search and finish
        if (task.textFilled) {
            if (editableNode != null) {
                submitSearch(editableNode, allNodes, screenWidth, screenHeight)
            }
            task.submitted = true
            MurglarAutoSearchCoordinator.clear()
            Log.d(TAG, "Auto-search submitted for ${task.targetService.id}: ${task.query}")
            return
        }

        // Phase 2: Strictly verify and switch the active service on SearchOptionsRoot
        if (!task.sourceVerified) {
            // 2a. Never type into a stale/unverified SearchScreen (it has no service switcher)
            if (editableNode != null) {
                if (task.backNavigationCount < 6) {
                    val backBtn = findTopLeftButton(allNodes, backLabels, screenWidth, screenHeight)
                    if (backBtn != null) {
                        clickNodeOrAncestor(backBtn, screenWidth, screenHeight)
                    } else {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }
                    task.backNavigationCount++
                    task.lastActionAtMs = now
                    scheduleRetry(420L)
                    return
                }
                abortServiceNotFound(task.targetService)
                return
            }

            // 2b. Ensure bottom navigation "Search" tab is active (unless a full-height service drawer overlays it)
            val bottomSearchTab = findBottomSearchTab(allNodes, screenWidth, screenHeight)
            if (bottomSearchTab != null && !isNodeOrAncestorSelected(bottomSearchTab)) {
                if (clickNodeOrAncestor(bottomSearchTab, screenWidth, screenHeight)) {
                    task.lastActionAtMs = now
                    scheduleRetry(420L)
                    return
                }
            }
            if (bottomSearchTab == null) {
                val anyServiceVisible = findAnyClickableServiceNode(allNodes, screenWidth, screenHeight) != null
                if (!anyServiceVisible && task.backNavigationCount < 6) {
                    val backBtn = findTopLeftButton(allNodes, backLabels, screenWidth, screenHeight)
                    if (backBtn != null) {
                        clickNodeOrAncestor(backBtn, screenWidth, screenHeight)
                    } else {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }
                    task.backNavigationCount++
                    task.lastActionAtMs = now
                    scheduleRetry(420L)
                    return
                }
            }

            // 2c. Unwind nested child screens inside Search tab (e.g. Artist/Album page) back to SearchOptionsRoot
            val targetNode = findClickableServiceNode(allNodes, task.targetService, screenWidth, screenHeight)
            val openMenuBtn = findTopLeftButton(allNodes, openMenuLabels, screenWidth, screenHeight)
            val topBackBtn = findTopLeftButton(allNodes, backLabels, screenWidth, screenHeight)
            if (topBackBtn != null && targetNode == null && openMenuBtn == null && task.backNavigationCount < 6) {
                clickNodeOrAncestor(topBackBtn, screenWidth, screenHeight)
                task.backNavigationCount++
                task.lastActionAtMs = now
                scheduleRetry(420L)
                return
            }

            // 2d. Inspect active service header/indicator and verify or switch on SearchOptionsRoot
            val activeHeaderService = findActiveHeaderService(allNodes, screenWidth, screenHeight)
            if (task.sourceClicked) {
                if (activeHeaderService != null && activeHeaderService != task.targetService) {
                    if (targetNode != null && task.sourceClickRetries < 2) {
                        if (clickNodeOrAncestor(targetNode, screenWidth, screenHeight)) {
                            task.sourceClickRetries++
                            task.lastActionAtMs = now
                            scheduleRetry(460L)
                            return
                        }
                    }
                    if (targetNode == null && openMenuBtn != null && !task.drawerOpened) {
                        if (clickNodeOrAncestor(openMenuBtn, screenWidth, screenHeight)) {
                            task.drawerOpened = true
                            task.lastActionAtMs = now
                            scheduleRetry(420L)
                            return
                        }
                    }
                    if (task.sourceClickRetries >= 2 || (targetNode == null && task.attempts >= 12)) {
                        abortServiceNotFound(task.targetService)
                        return
                    }
                    scheduleRetry(380L)
                    return
                } else {
                    val closeMenuBtn = findTopLeftButton(allNodes, closeMenuLabels, screenWidth, screenHeight)
                    val searchOptionNode = findSearchOptionNode(allNodes, screenWidth, screenHeight)
                    if (closeMenuBtn != null && searchOptionNode == null) {
                        if (clickNodeOrAncestor(closeMenuBtn, screenWidth, screenHeight)) {
                            task.lastActionAtMs = now
                            scheduleRetry(360L)
                            return
                        }
                    }
                    task.sourceVerified = true
                }
            } else {
                if (targetNode != null) {
                    // Murglar ServiceItem uses Modifier.clickable (not selectable), so always click it
                    if (clickNodeOrAncestor(targetNode, screenWidth, screenHeight)) {
                        task.sourceClicked = true
                        task.lastActionAtMs = now
                        scheduleRetry(440L)
                        return
                    }
                } else if (activeHeaderService == task.targetService) {
                    task.sourceVerified = true
                } else {
                    if (openMenuBtn != null && !task.drawerOpened) {
                        if (clickNodeOrAncestor(openMenuBtn, screenWidth, screenHeight)) {
                            task.drawerOpened = true
                            task.lastActionAtMs = now
                            scheduleRetry(440L)
                            return
                        }
                    }

                    val scrollContainer = findServiceScrollContainer(allNodes, screenWidth, screenHeight)
                    if (scrollContainer != null) {
                        val scrolled = if (task.targetService == MurglarTargetService.ALL) {
                            when {
                                task.scrollBackwardCount < 2 &&
                                    scrollContainer.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) -> {
                                    task.scrollBackwardCount++
                                    true
                                }
                                task.scrollForwardCount < 3 &&
                                    scrollContainer.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) -> {
                                    task.scrollForwardCount++
                                    true
                                }
                                else -> false
                            }
                        } else {
                            when {
                                task.scrollForwardCount < 3 &&
                                    scrollContainer.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) -> {
                                    task.scrollForwardCount++
                                    true
                                }
                                task.scrollBackwardCount < 2 &&
                                    scrollContainer.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) -> {
                                    task.scrollBackwardCount++
                                    true
                                }
                                else -> false
                            }
                        }
                        if (scrolled) {
                            task.lastActionAtMs = now
                            scheduleRetry(380L)
                            return
                        }
                    }

                    val drawerDone = openMenuBtn == null || task.drawerOpened
                    if (drawerDone && task.attempts >= 12) {
                        abortServiceNotFound(task.targetService)
                        return
                    }
                }
            }
        }

        // Phase 3: Once the target service is verified, open Search input and enter query
        if (task.sourceVerified) {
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
                    if (editableNode.text?.toString()?.isNotBlank() == true && !task.clearClickedBeforePaste) {
                        val clearBtn = findClearButton(allNodes, screenWidth, screenHeight)
                        if (clearBtn != null && clickNodeOrAncestor(clearBtn, screenWidth, screenHeight)) {
                            task.clearClickedBeforePaste = true
                            task.lastActionAtMs = now
                            scheduleRetry(260L)
                            return
                        }
                    }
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
                val searchOption = findSearchOptionNode(allNodes, screenWidth, screenHeight)
                if (searchOption != null && clickNodeOrAncestor(searchOption, screenWidth, screenHeight)) {
                    task.lastActionAtMs = now
                    scheduleRetry(420L)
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
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val editables = nodes.filter { n ->
            if (!n.isVisibleToUser) return@filter false
            val rect = nodeBounds(n)
            if (!isOnScreen(rect, screenWidth, screenHeight)) return@filter false
            n.isEditable || n.className?.toString()?.contains("EditText", ignoreCase = true) == true
        }
        if (editables.isEmpty()) return null
        return editables.minByOrNull { nodeBounds(it).top }
            ?.takeIf { nodeBounds(it).top < screenHeight * 0.75f }
    }

    private fun findBottomSearchTab(
        nodes: List<AccessibilityNodeInfo>,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val candidates = nodes.filter { n ->
            if (!n.isVisibleToUser || n.isEditable) return@filter false
            val rect = nodeBounds(n)
            isOnScreen(rect, screenWidth, screenHeight) &&
                rect.bottom > screenHeight * 0.76f &&
                matchesExactLabel(n, searchNavLabels)
        }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { isNodeOrAncestorSelected(it) }
            ?: candidates.firstOrNull { hasClickableAncestor(it, screenWidth, screenHeight) }
            ?: candidates.first()
    }

    private fun findTopLeftButton(
        nodes: List<AccessibilityNodeInfo>,
        labels: Set<String>,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val candidates = nodes.filter { n ->
            if (!n.isVisibleToUser || n.isEditable) return@filter false
            val rect = nodeBounds(n)
            isOnScreen(rect, screenWidth, screenHeight) &&
                rect.top < screenHeight * 0.24f &&
                rect.left < screenWidth * 0.45f &&
                matchesExactLabel(n, labels) &&
                hasClickableAncestor(n, screenWidth, screenHeight)
        }
        return candidates.minByOrNull { nodeBounds(it).left + nodeBounds(it).top }
    }

    private fun findClearButton(
        nodes: List<AccessibilityNodeInfo>,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        return nodes.firstOrNull { n ->
            if (!n.isVisibleToUser || n.isEditable) return@firstOrNull false
            val rect = nodeBounds(n)
            isOnScreen(rect, screenWidth, screenHeight) &&
                rect.top < screenHeight * 0.24f &&
                matchesExactLabel(n, clearLabels) &&
                hasClickableAncestor(n, screenWidth, screenHeight)
        }
    }

    private fun findClickableServiceNode(
        nodes: List<AccessibilityNodeInfo>,
        target: MurglarTargetService,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val candidates = nodes.filter { n ->
            if (!n.isVisibleToUser || n.isEditable) return@filter false
            val rect = nodeBounds(n)
            if (!isOnScreen(rect, screenWidth, screenHeight)) return@filter false
            if (rect.top > screenHeight * 0.85f) return@filter false
            if (!hasClickableAncestor(n, screenWidth, screenHeight)) return@filter false
            nodeLabels(n).any { MurglarTargetService.matchService(it) == target }
        }
        return candidates.minByOrNull { nodeBounds(it).top }
    }

    private fun findAnyClickableServiceNode(
        nodes: List<AccessibilityNodeInfo>,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        return nodes.firstOrNull { n ->
            if (!n.isVisibleToUser || n.isEditable) return@firstOrNull false
            val rect = nodeBounds(n)
            if (!isOnScreen(rect, screenWidth, screenHeight)) return@firstOrNull false
            if (rect.top > screenHeight * 0.85f) return@firstOrNull false
            if (!hasClickableAncestor(n, screenWidth, screenHeight)) return@firstOrNull false
            nodeLabels(n).any { MurglarTargetService.matchService(it) != null }
        }
    }

    private fun findActiveHeaderService(
        nodes: List<AccessibilityNodeInfo>,
        screenWidth: Int,
        screenHeight: Int
    ): MurglarTargetService? {
        // 1. Check any explicitly selected/checked service node (if exposed)
        for (n in nodes) {
            if (!n.isVisibleToUser || n.isEditable) continue
            val rect = nodeBounds(n)
            if (!isOnScreen(rect, screenWidth, screenHeight) || rect.bottom > screenHeight * 0.85f) continue
            if (n.isSelected || n.isChecked) {
                for (lbl in nodeLabels(n)) {
                    val match = MurglarTargetService.matchService(lbl)
                    if (match != null) return match
                }
            }
        }
        // 2. Check non-clickable header title near the top of SearchOptionsRoot
        val headerMatches = nodes.filter { n ->
            if (!n.isVisibleToUser || n.isEditable) return@filter false
            val rect = nodeBounds(n)
            isOnScreen(rect, screenWidth, screenHeight) &&
                rect.top < screenHeight * 0.28f &&
                rect.bottom <= screenHeight * 0.35f &&
                !hasClickableAncestor(n, screenWidth, screenHeight)
        }.sortedBy { nodeBounds(it).top }

        for (n in headerMatches) {
            for (lbl in nodeLabels(n)) {
                val match = MurglarTargetService.matchService(lbl)
                if (match != null) return match
            }
        }
        return null
    }

    private fun findServiceScrollContainer(
        nodes: List<AccessibilityNodeInfo>,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val candidates = nodes.filter { n ->
            if (!n.isVisibleToUser || !n.isScrollable) return@filter false
            val rect = nodeBounds(n)
            isOnScreen(rect, screenWidth, screenHeight) && rect.top < screenHeight * 0.80f
        }
        if (candidates.isEmpty()) return null
        // Prefer side rail / drawer list containers narrower than the full screen
        return candidates.firstOrNull { nodeBounds(it).width() < screenWidth * 0.85f }
            ?: candidates.maxByOrNull { nodeBounds(it).height() }
    }

    private fun findSearchOptionNode(
        nodes: List<AccessibilityNodeInfo>,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val validNodes = nodes.filter { n ->
            if (!n.isVisibleToUser || n.isEditable) return@filter false
            val rect = nodeBounds(n)
            if (!isOnScreen(rect, screenWidth, screenHeight)) return@filter false
            if (rect.bottom > screenHeight * 0.80f) return@filter false
            if (!hasClickableAncestor(n, screenWidth, screenHeight)) return@filter false
            val labels = nodeLabels(n)
            labels.isNotEmpty() && labels.none { it in excludedSearchOptionLabels }
        }

        // Priority 1: exact "Поиск" / "Search" option in content body (below top bar)
        validNodes.firstOrNull { n ->
            val rect = nodeBounds(n)
            rect.top >= screenHeight * 0.08f &&
                nodeLabels(n).any { it in searchNavLabels }
        }?.let { return it }

        // Priority 2: exact "Поиск треков" / "Search tracks"
        validNodes.firstOrNull { n ->
            nodeLabels(n).any { it in searchTrackLabels }
        }?.let { return it }

        // Priority 3: clickable option in body starting with "поиск " / "search " / "пошук "
        validNodes.firstOrNull { n ->
            val rect = nodeBounds(n)
            rect.top >= screenHeight * 0.08f &&
                nodeLabels(n).any { lbl ->
                    lbl.startsWith("поиск ") || lbl.startsWith("search ") || lbl.startsWith("пошук ")
                }
        }?.let { return it }

        // Priority 4: clickable top-bar search icon/button
        return validNodes.firstOrNull { n ->
            val rect = nodeBounds(n)
            rect.top < screenHeight * 0.22f &&
                nodeLabels(n).any { it in searchNavLabels }
        }
    }

    private fun submitSearch(
        editableNode: AccessibilityNodeInfo,
        allNodes: List<AccessibilityNodeInfo>,
        screenWidth: Int,
        screenHeight: Int
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imeOk = editableNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            if (imeOk) return
        }
        val submitBtn = allNodes.firstOrNull { n ->
            if (!n.isVisibleToUser || n.isEditable || n == editableNode) return@firstOrNull false
            val rect = nodeBounds(n)
            isOnScreen(rect, screenWidth, screenHeight) &&
                rect.top < screenHeight * 0.28f &&
                matchesExactLabel(n, submitLabels) &&
                hasClickableAncestor(n, screenWidth, screenHeight)
        }
        if (submitBtn != null) {
            clickNodeOrAncestor(submitBtn, screenWidth, screenHeight)
        }
    }

    private fun isOnScreen(rect: Rect, screenWidth: Int, screenHeight: Int): Boolean {
        return rect.width() > 0 &&
            rect.height() > 0 &&
            rect.right > 0 &&
            rect.left < screenWidth &&
            rect.bottom > 0 &&
            rect.top < screenHeight
    }

    private fun isReasonableClickTarget(
        node: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        val rect = nodeBounds(node)
        return rect.width() < screenWidth * 0.94f || rect.height() < screenHeight * 0.50f
    }

    private fun isNodeOrAncestorSelected(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 4) {
            if (cur.isSelected || cur.isChecked) return true
            cur = cur.parent
            depth++
        }
        return false
    }

    private fun matchesExactLabel(node: AccessibilityNodeInfo, labels: Set<String>): Boolean {
        return nodeLabels(node).any { it in labels }
    }

    private fun nodeLabels(node: AccessibilityNodeInfo): List<String> {
        val result = mutableListOf<String>()
        val text = node.text?.toString()?.let { MurglarTargetService.normalizeLabel(it) }
        if (!text.isNullOrEmpty()) {
            result.add(text)
        }
        val desc = node.contentDescription?.toString()?.let { MurglarTargetService.normalizeLabel(it) }
        if (!desc.isNullOrEmpty() && desc != text) {
            result.add(desc)
        }
        return result
    }

    private fun nodeBounds(node: AccessibilityNodeInfo): Rect {
        val r = Rect()
        node.getBoundsInScreen(r)
        return r
    }

    private fun hasClickableAncestor(
        node: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isClickable && isReasonableClickTarget(cur, screenWidth, screenHeight)) return true
            cur = cur.parent
            depth++
        }
        return false
    }

    private fun clickNodeOrAncestor(
        node: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isClickable && isReasonableClickTarget(cur, screenWidth, screenHeight)) {
                if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
            cur = cur.parent
            depth++
        }
        return isReasonableClickTarget(node, screenWidth, screenHeight) &&
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    companion object {
        private const val TAG = "MurglarAutoSearch"
    }
}
