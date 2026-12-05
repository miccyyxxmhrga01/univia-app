package com.example.kayara

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentActivity
import com.cloudinary.android.MediaManager
import com.cloudinary.android.callback.ErrorInfo
import com.cloudinary.android.callback.UploadCallback
import com.example.kayara.CoordinatorKit.Style
import com.example.kayara.CoordinatorKit.Tone
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.firebase.Timestamp
import java.text.DateFormat
import java.util.Date
import com.example.kayara.CoordinatorKit as K

/**
 * The Documents file browser (user request 2026-11-20), one design for the top level and every folder:
 * a back arrow at the top left and no dock (FullScreenPage), "Add" offering Upload a file and New folder at every
 * level, folders and files in grouped rows with type badges and signing states, and ⋮ or long-press for Rename and
 * Delete. The last loaded tree shows at once (DocumentLibraryStore) and refreshes quietly in the background.
 *
 * Roles (unchanged): the President adds, renames and deletes ([canAdd]); the Coordinator browses and may delete files
 * ([canDelete]); students browse. Staff open files in the document page (preview, signatures); students open the file.
 */
internal class DocumentBrowser(
    private val activity: FragmentActivity,
    private val organizationId: String,
    private val organizationName: String,
    private val folderId: String,
    private val folderName: String,
    private val path: String,
    private val canAdd: Boolean,
    private val canDelete: Boolean,
    private val staff: Boolean,
    private val back: () -> Unit,
    private val openFolder: (LibraryFolder) -> Unit,
    private val pickFile: () -> Unit
) {
    companion object {
        /** What the Upload a file picker offers (the same types as before). */
        val TYPES = arrayOf("application/pdf", "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation", "image/*", "text/plain")
        private const val MAX_BYTES = 25L * 1024 * 1024
    }

    private class Upload(val name: String) { var percent = 0; var bar: ProgressBar? = null; var label: TextView? = null }

    private val c = activity
    private val main = Handler(Looper.getMainLooper())
    /** Where this screen is in the tree: the top level, a system folder ("sys:<name>") or a created folder's id. */
    private val key = if (folderId.isBlank() && folderName.isBlank()) DocumentLibrary.ROOT else DocumentLibrary.key(folderId, folderName)
    private val top = key == DocumentLibrary.ROOT
    private val body = K.column(c).apply { setPadding(dp(16), dp(8), dp(16), dp(if (canAdd) 120 else 40)) }
    private var library = DocumentLibraryStore.peek(organizationId)
    private var error: String? = null
    private var busy: String? = null
    private var searchQuery = ""
    private val uploads = mutableListOf<Upload>()
    private var alive = true
    val view: View

    init {
        val scroll = NestedScrollView(c).apply { isFillViewport = true; clipToPadding = false }
        val frame = FrameLayout(c)
        frame.addView(body, FrameLayout.LayoutParams(minOf(c.resources.displayMetrics.widthPixels, dp(840)), -2, Gravity.CENTER_HORIZONTAL))
        scroll.addView(frame)
        view = FrameLayout(c).apply {
            background = UniviaGlass.AuraDrawable(c.resources)
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            if (canAdd) addView(K.button(c, "Add", Style.PRIMARY, R.drawable.co_ic_plus) { addSheet() }.apply {
                contentDescription = "Add a file or folder"; minHeight = dp(52); minimumHeight = dp(52); setPadding(dp(22), dp(6), dp(26), dp(8))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(dp(20), dp(20), dp(20), dp(20)) })
        }
        render()
    }

    /** Reload from the server; saved content stays on screen meanwhile. [after] runs once the answer arrives. */
    fun refresh(after: (() -> Unit)? = null) {
        if (!alive) return
        if (organizationId.isBlank()) { error = "Organization information is missing."; render(); return }
        DocumentLibraryStore.load(c, organizationId,
            cached = { saved -> if (alive && library == null) { library = saved; render() } },
            fresh = { loaded, failure ->
                if (alive) {
                    if (loaded != null) { library = loaded; error = null } else error = failure?.message?.takeIf { it.isNotBlank() } ?: "Couldn't load documents."
                    after?.invoke(); render()
                }
            })
    }

    fun close() { alive = false }

    // ---------- Page ----------
    private fun render() {
        if (!alive) return
        K.cancelSkeleton(body)
        body.removeAllViews()
        val lib = library
        K.header(body, if (top) "Documents" else folderName, if (top) lib?.organizationName.orEmpty().ifBlank { organizationName } else path, back = back)
        busy?.let { working(it) }
        uploads.forEach { uploadCard(it) }
        if (lib == null) {
            val problem = error
            if (problem == null) K.loading(body, "Loading documents…", 5, PageSkeletons.Kind.DOCUMENTS)
            else {
                K.revealIfWasLoading(body)
                K.state(body, R.drawable.co_ic_wifi_off, "Couldn't load documents", problem, "Try again" to { error = null; render(); refresh() })
            }
            return
        }
        error?.let { problem ->
            K.note(body, "Couldn't refresh ($problem). Showing the last saved list.", warn = true, gap = 4)
            K.add(body, K.link(c, "Try again") { error = null; render(); refresh() }, 8, -2)
        }
        val folders = lib.folders(key)
        val files = lib.files(key)
        if (folders.isEmpty() && files.isEmpty()) {
            K.revealIfWasLoading(body)
            K.state(body, R.drawable.co_ic_folder, if (top) "No documents yet" else "This folder is empty",
                if (canAdd) "Upload a file or create a folder to get started." else "Nothing has been added here yet.",
                if (canAdd) "Add a file or folder" to { addSheet() } else null)
            return
        }
        val searchInput = android.widget.EditText(c).apply {
            hint = "Search folders or files"
            setSingleLine()
            minimumHeight = dp(48)
            setText(searchQuery)
            setSelection(searchQuery.length)
            setTextColor(c.getColor(R.color.co_ink))
            setHintTextColor(0xFF6B5B7D.toInt())
            typeface = androidx.core.content.res.ResourcesCompat.getFont(c, R.font.poppins_regular)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    val next = s?.toString().orEmpty()
                    if (next != searchQuery) {
                        searchQuery = next
                        renderResults(folders, files)
                    }
                }
            })
        }
        K.add(body, CoordinatorUi.searchBox(searchInput).apply {
            background = K.surface(c, CoordinatorSurface.RECESSED, 24f)
            setPadding(dp(16), 0, 0, 0)
        }, 12)
        val resultsHost = K.column(c).apply { tag = "doc_results" }
        body.addView(resultsHost)
        populateResults(resultsHost, folders, files)
        K.revealIfWasLoading(body)
    }

    private fun renderResults(folders: List<LibraryFolder>, files: List<LibraryFile>) {
        val host = body.findViewWithTag<LinearLayout>("doc_results") ?: return
        populateResults(host, folders, files)
    }

    private fun populateResults(host: LinearLayout, folders: List<LibraryFolder>, files: List<LibraryFile>) {
        host.removeAllViews()
        val words = searchQuery.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val visibleFolders = if (words.isEmpty()) folders else folders.filter { f -> words.all { it in f.name.lowercase() } }
        val visibleFiles = if (words.isEmpty()) files else files.filter { f ->
            val hay = "${f.name} ${f.detail} ${f.size}".lowercase()
            words.all { it in hay }
        }
        if (visibleFolders.isEmpty() && visibleFiles.isEmpty()) {
            K.state(host, R.drawable.co_ic_search, "No matching files or folders",
                "Nothing matches “${searchQuery.trim()}”.",
                "Clear search" to { searchQuery = ""; render() })
            return
        }
        K.add(host, K.secondary(c, K.joinMeta(count(visibleFolders.size, "folder").takeIf { visibleFolders.isNotEmpty() }, count(visibleFiles.size, "file").takeIf { visibleFiles.isNotEmpty() }), 12f), 12)
        if (visibleFolders.isNotEmpty()) {
            K.section(host, "Folders")
            val group = K.group(host, 18)
            visibleFolders.forEach { folderRow(group, it) }
        }
        if (visibleFiles.isNotEmpty()) {
            K.section(host, "Files")
            val group = K.group(host, 18)
            visibleFiles.forEach { fileRow(group, it) }
        }
        if (top && canAdd) K.fine(host, "The Coordinator sees these files in their Documents too.", 0)
    }

    private fun working(label: String) = K.add(body, K.hRow(c).apply {
        addView(UniviaLoaderView(c), LinearLayout.LayoutParams(dp(18), dp(18)))
        addView(K.secondary(c, label, 12f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
    }, 12)

    private fun uploadCard(job: Upload) {
        val card = K.card(body, 12)
        val line = K.hRow(c)
        line.addView(UniviaLoaderView(c), LinearLayout.LayoutParams(dp(18), dp(18)))
        val label = K.text(c, uploadText(job), 13f, 1).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        line.addView(label, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
        card.addView(line)
        val bar = ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = job.percent; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            progressTintList = ColorStateList.valueOf(c.getColor(R.color.co_violet)); progressBackgroundTintList = ColorStateList.valueOf(0x33A78BFA)
        }
        card.addView(bar, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(10) })
        job.bar = bar; job.label = label
    }

    private fun uploadText(job: Upload) = "Uploading ${job.name}" + if (job.percent in 1..99) " · ${job.percent}%" else "…"

    // ---------- Rows ----------
    private fun folderRow(group: LinearLayout, folder: LibraryFolder) {
        val system = folder.id.isBlank()
        row(group, K.tile(c, R.drawable.co_ic_folder, if (system) Tone.BLUE else Tone.VIOLET), folder.name, count(folder.items, "item"), null,
            if (canAdd && !system) ({ folderOptions(folder) }) else null) { openFolder(folder) }
    }

    private fun fileRow(group: LinearLayout, file: LibraryFile) {
        val state = file.entry?.let { DocumentSigning.label(it, uid(), coordinator = staff && !canAdd) }?.let { if (it == "For Your Signature") "Your signature" else it }
        val deletable = canDelete && file.source == "organizationDocuments" && file.id.isNotBlank() && file.entry?.values?.get("signing") == null
        row(group, badge(file), file.name,
            K.joinMeta(date(file.date), file.size.takeIf { it.isNotBlank() && it != "Unknown size" }, file.detail.takeIf { it.isNotBlank() }),
            state?.takeIf { it != "Uploaded" }?.let { K.statusPill(c, it) },
            if (deletable) ({ fileOptions(file) }) else null) { open(file) }
    }

    /** A grouped list row; with [options] the trailing ⋮ (and a long-press) opens them, otherwise a chevron shows. */
    private fun row(group: LinearLayout, lead: View, title: String, meta: CharSequence, pill: TextView?, options: (() -> Unit)?, open: () -> Unit) {
        if (group.childCount > 0) group.addView(View(c).apply { setBackgroundColor(c.getColor(R.color.co_line)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LinearLayout.LayoutParams(-1, maxOf(1, dp(1))).apply { marginStart = dp(66); marginEnd = dp(14) })
        val row = K.hRow(c).apply { minimumHeight = dp(64); setPadding(dp(12), dp(10), dp(if (options != null) 2 else 12), dp(10)) }
        row.addView(lead)
        val text = K.column(c)
        text.addView(K.text(c, title, 14f, 1).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (meta.isNotBlank()) text.addView(K.metaText(c, meta).apply { maxLines = 2 }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        pill?.let { text.addView(it, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) }) }
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        if (options != null) row.addView(K.iconButton(c, R.drawable.co_ic_more, "More options for $title", raised = false) { options() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        else row.addView(K.icon(c, R.drawable.co_ic_chevron, c.getColor(R.color.co_chevron), 18), LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(6) })
        row.contentDescription = listOf(title, meta.toString(), pill?.text?.toString().orEmpty()).filter { it.isNotBlank() }.joinToString(", ")
        row.isClickable = true; row.isFocusable = true; row.setOnClickListener { open() }
        if (options != null) row.setOnLongClickListener { options(); true }
        CoordinatorUi.interactive(row, 16)
        group.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    /** PDF, DOC, XLS, PPT, IMG or TXT on a tinted square, so a long list scans by type. */
    private fun badge(file: LibraryFile): View {
        fun extension(s: String) = s.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase()
            .takeIf { it.matches(Regex("[a-z0-9]{1,5}")) }
        val (label, tone) = when (extension(file.name) ?: extension(file.detail) ?: extension(file.url)) {
            "pdf" -> "PDF" to Tone.ROSE
            "doc", "docx" -> "DOC" to Tone.BLUE
            "xls", "xlsx", "csv" -> "XLS" to Tone.GREEN
            "ppt", "pptx" -> "PPT" to Tone.ORANGE
            "jpg", "jpeg", "png", "gif", "webp", "heic" -> "IMG" to Tone.VIOLET
            "txt" -> "TXT" to Tone.SLATE
            else -> return K.tile(c, R.drawable.co_ic_file, Tone.SLATE)
        }
        return FrameLayout(c).apply {
            background = GradientDrawable().apply { setColor(tone.bg); cornerRadius = dp(12).toFloat() }
            addView(K.text(c, label, 10f, 2, tone.fg), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        }
    }

    private fun open(file: LibraryFile) {
        if (staff && file.id.isNotBlank() && file.source != LibraryFile.APPLICATION) {
            activity.startActivity(CoordinatorDocumentActivity.intent(c, file.source, file.id).putExtra(FullScreenPage.EXTRA, true))
            return
        }
        if (file.url.isBlank()) { toast("This document doesn't have a file link."); return }
        PrivateFiles.open(c, file.url)
    }

    // ---------- Sheets ----------
    private fun sheet(title: String, text: String, shown: (() -> Unit)? = null, build: (LinearLayout, BottomSheetDialog) -> Unit) {
        val dialog = BottomSheetDialog(c)
        val content = K.column(c).apply {
            setPadding(dp(20), dp(10), dp(20), dp(24))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.WHITE, 0xFFF7F2FC.toInt())).apply {
                val r = dp(28).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            addView(View(c).apply { background = GradientDrawable().apply { setColor(0xFFCFC2DF.toInt()); cornerRadius = dp(2).toFloat() } },
                LinearLayout.LayoutParams(dp(40), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(16) })
        }
        K.add(content, K.text(c, title, 17f, 1, c.getColor(R.color.co_deep)).apply {
            ViewCompat.setAccessibilityHeading(this, true); maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE
        }, if (text.isBlank()) 14 else 6)
        if (text.isNotBlank()) K.add(content, K.text(c, text, 13f).apply { setLineSpacing(dp(3).toFloat(), 1f) }, 16)
        build(content, dialog)
        dialog.setContentView(content)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED; dialog.behavior.skipCollapsed = true
            shown?.invoke()
        }
        dialog.show()
    }

    private fun choice(list: LinearLayout, dialog: BottomSheetDialog, res: Int, tone: Tone, title: String, detail: String, danger: Boolean = false, click: () -> Unit) {
        list.addView(K.hRow(c).apply {
            minimumHeight = dp(64); setPadding(dp(6), dp(8), dp(6), dp(8))
            addView(K.tile(c, res, tone, 44))
            addView(K.column(c).apply {
                addView(K.text(c, title, 15f, 1, c.getColor(if (danger) R.color.co_bad else R.color.co_ink)))
                if (detail.isNotBlank()) addView(K.secondary(c, detail, 12f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
            contentDescription = if (detail.isBlank()) title else "$title. $detail"
            isClickable = true; isFocusable = true; setOnClickListener { dialog.dismiss(); click() }
            CoordinatorUi.interactive(this, 16)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
    }

    private fun closeButton(content: LinearLayout, dialog: BottomSheetDialog, label: String = "Cancel") =
        K.add(content, K.button(c, label, Style.SECONDARY) { dialog.dismiss() }, 0)

    /** "+ Add": the same two choices at the top level and inside every folder. */
    private fun addSheet() {
        if (organizationId.isBlank()) { toast("Organization information is missing."); return }
        sheet(if (top) "Add to Documents" else "Add to $folderName", "") { content, dialog ->
            val list = K.column(c)
            choice(list, dialog, R.drawable.co_ic_upload, Tone.BLUE, "Upload a file", "PDF, Word, Excel, PowerPoint, image or text, up to 25 MB") { pickFile() }
            choice(list, dialog, R.drawable.co_ic_folder, Tone.VIOLET, "New folder", "Keep related files together") {
                nameSheet("New folder", "", "Create", "") { createFolder(it) }
            }
            K.add(content, list, 12)
            closeButton(content, dialog)
        }
    }

    private fun folderOptions(folder: LibraryFolder) = sheet(folder.name, count(folder.items, "item")) { content, dialog ->
        val list = K.column(c)
        choice(list, dialog, R.drawable.co_ic_folder, Tone.VIOLET, "Open", "") { openFolder(folder) }
        choice(list, dialog, R.drawable.co_ic_pen, Tone.BLUE, "Rename", "") {
            nameSheet("Rename folder", folder.name, "Save", folder.id) { name -> if (name != folder.name) renameFolder(folder, name) }
        }
        choice(list, dialog, R.drawable.co_ic_trash, Tone.ROSE, "Delete", "Removes the folder and everything in it", danger = true) {
            confirm("Delete “${folder.name}”?", "Everything inside it (${count(folder.items, "item")}, including files in its folders) will be deleted. This can't be undone.", "Delete folder") { deleteFolder(folder) }
        }
        K.add(content, list, 12)
        closeButton(content, dialog, "Close")
    }

    private fun fileOptions(file: LibraryFile) = sheet(file.name, K.joinMeta(date(file.date), file.size.takeIf { it.isNotBlank() && it != "Unknown size" }).toString()) { content, dialog ->
        val list = K.column(c)
        choice(list, dialog, R.drawable.co_ic_external, Tone.VIOLET, "Open", if (staff) "Preview, signatures and details" else "") { open(file) }
        choice(list, dialog, R.drawable.co_ic_trash, Tone.ROSE, "Delete", "Removes the file from this folder", danger = true) {
            confirm("Delete “${file.name}”?", "The file will be removed from your organization's documents. This can't be undone.", "Delete file") { deleteFile(file) }
        }
        K.add(content, list, 12)
        closeButton(content, dialog, "Close")
    }

    private fun confirm(title: String, text: String, action: String, run: () -> Unit) = sheet(title, text) { content, dialog ->
        val actions = K.hRow(c)
        actions.addView(K.button(c, "Cancel", Style.SECONDARY) { dialog.dismiss() }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(K.button(c, action, Style.DANGER_SOLID) { dialog.dismiss(); run() }, LinearLayout.LayoutParams(0, -2, 1.3f).apply { marginStart = dp(10) })
        K.add(content, actions, 0)
    }

    /** A folder name: required, at most 60 characters, not already used by another folder here. */
    private fun nameSheet(title: String, initial: String, action: String, except: String, done: (String) -> Unit) {
        var input: EditText? = null
        sheet(title, "", shown = {
            input?.let { field ->
                field.requestFocus(); field.setSelection(field.text.length)
                c.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
            }
        }) { content, dialog ->
            val field = K.inputField(content, View.generateViewId(), "Folder name", initial, "For example, Meeting minutes", max = 60)
            field.imeOptions = EditorInfo.IME_ACTION_DONE
            input = field
            val error = K.text(c, "", 12f, 0, c.getColor(R.color.co_bad)).apply { visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
            K.add(content, error, 14)
            fun submit() {
                val name = field.text.toString().trim().replace(Regex("\\s+"), " ")
                val taken = library?.folders(key)?.any { it.id != except && it.name.equals(name, ignoreCase = true) } == true
                val problem = when {
                    name.isBlank() -> "Enter a folder name."
                    taken -> "A folder named “$name” is already here."
                    else -> null
                }
                if (problem != null) {
                    error.text = K.withIcon(c, R.drawable.co_ic_alert, c.getColor(R.color.co_bad), problem, 12f); error.visibility = View.VISIBLE
                    field.requestFocus(); return
                }
                c.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
                dialog.dismiss(); done(name)
            }
            // Done on the keyboard, or Enter on a hardware keyboard, creates; typing clears an earlier error.
            field.setOnEditorActionListener { _, id, event ->
                val enter = event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER
                if (id == EditorInfo.IME_ACTION_DONE || enter) { if (!enter || event?.action == android.view.KeyEvent.ACTION_DOWN) submit(); true } else false
            }
            field.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) { error.visibility = View.GONE }
            })
            val actions = K.hRow(c)
            actions.addView(K.button(c, "Cancel", Style.SECONDARY) { dialog.dismiss() }, LinearLayout.LayoutParams(0, -2, 1f))
            actions.addView(K.button(c, action) { submit() }, LinearLayout.LayoutParams(0, -2, 1.3f).apply { marginStart = dp(10) })
            K.add(content, actions, 0)
        }
    }

    // ---------- Changes (each one is checked by the server, then the list reloads) ----------
    private fun begin(label: String) { busy = label; render() }
    private fun finish(message: String) { toast(message); refresh { busy = null } }
    private fun fail(message: String) { busy = null; toast(message); render() }

    private fun createFolder(name: String) {
        begin("Creating “$name”…")
        FolderOps.createFolder(SupabaseDatabase.getInstance(), organizationId, name, key, uid(),
            onSuccess = { finish("Folder created.") }, onError = { fail("Couldn't create the folder: $it") })
    }

    private fun renameFolder(folder: LibraryFolder, name: String) {
        begin("Renaming “${folder.name}”…")
        FolderOps.renameFolder(SupabaseDatabase.getInstance(), folder.id, name,
            onSuccess = { finish("Folder renamed.") }, onError = { fail("Couldn't rename the folder: $it") })
    }

    private fun deleteFolder(folder: LibraryFolder) {
        begin("Deleting “${folder.name}”…")
        FolderOps.deleteFolderTree(SupabaseDatabase.getInstance(), organizationId, folder.id,
            onSuccess = { finish("Folder deleted.") }, onError = { fail("Couldn't delete the folder: $it") })
    }

    private fun deleteFile(file: LibraryFile) {
        begin("Deleting “${file.name}”…")
        SupabaseDatabase.getInstance().collection("organizationDocuments").document(file.id).delete()
            .addOnSuccessListener { finish("File deleted.") }
            .addOnFailureListener { fail("Couldn't delete the file: ${it.message}") }
    }

    /** Uploads a picked file here (top level, system folder or created folder) and records it for the organization. */
    fun upload(uri: Uri) {
        if (!canAdd) return
        val uid = uid()
        if (uid.isBlank()) { toast("Please sign in again."); return }
        runCatching { c.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val (name, size) = fileInfo(uri)
        if (name.isBlank()) { toast("This file couldn't be read. Choose another file."); return }
        if (size > MAX_BYTES) { toast("$name is larger than 25 MB. Choose a smaller file."); return }
        val job = Upload(name)
        uploads += job; render()
        val record = hashMapOf<String, Any>(
            "organizationId" to organizationId,
            "organizationName" to library?.organizationName.orEmpty().ifBlank { organizationName },
            // A created folder is found by its id; a system folder by its name; the top level has neither.
            "folderId" to folderId,
            "folderName" to if (key.startsWith("sys:")) folderName else "",
            "fileName" to name, "fileSize" to formatSize(size), "uploadedBy" to uid, "status" to "approved"
        )
        MediaManager.get().upload(uri).unsigned("kayara_upload").option("resource_type", "raw")
            .option("folder", "kayara/organization_documents/$organizationId")
            .callback(object : UploadCallback {
                override fun onStart(requestId: String?) = Unit
                override fun onProgress(requestId: String?, bytes: Long, totalBytes: Long) {
                    if (totalBytes <= 0) return
                    main.post {
                        job.percent = (bytes * 100 / totalBytes).toInt().coerceIn(0, 100)
                        job.bar?.progress = job.percent; job.label?.text = uploadText(job)
                    }
                }
                override fun onSuccess(requestId: String?, resultData: MutableMap<Any?, Any?>?) {
                    val url = resultData?.get("secure_url")?.toString().orEmpty()
                    val publicId = resultData?.get("public_id")?.toString().orEmpty()
                    main.post {
                        if (url.isBlank()) { uploaded(job, "The upload finished without a file link. Try again."); return@post }
                        record["fileUrl"] = url; record["publicId"] = publicId; record["createdAt"] = Timestamp.now()
                        SupabaseDatabase.getInstance().collection("organizationDocuments").add(record)
                            .addOnSuccessListener { uploaded(job, null, "$name added.") }
                            .addOnFailureListener { uploaded(job, "$name uploaded, but saving it failed: ${it.message}") }
                    }
                }
                override fun onError(requestId: String?, error: ErrorInfo?) {
                    main.post { uploaded(job, "Upload failed: ${error?.description ?: "unknown error"}") }
                }
                override fun onReschedule(requestId: String?, error: ErrorInfo?) = Unit
            }).dispatch()
    }

    private fun uploaded(job: Upload, problem: String?, success: String? = null) {
        uploads -= job
        toast(problem ?: success.orEmpty())
        if (!alive) return
        if (problem == null) { render(); refresh() } else render()
    }

    // ---------- Helpers ----------
    private fun fileInfo(uri: Uri): Pair<String, Long> = runCatching {
        c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use "" to 0L
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            (if (nameIndex >= 0) cursor.getString(nameIndex).orEmpty() else "") to (if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else 0L)
        }
    }.getOrNull() ?: ("" to 0L)

    private fun formatSize(bytes: Long) = when {
        bytes <= 0 -> "Unknown size"
        bytes < 1024 * 1024 -> "%.0f KB".format(maxOf(1.0, bytes / 1024.0))
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }

    private fun date(millis: Long) = if (millis <= 0) null else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))
    private fun count(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"
    private fun uid() = SupabaseAuth.getInstance().currentUser?.uid.orEmpty()
    private fun dp(n: Number) = K.dp(c, n)
    private fun toast(message: String) { if (message.isNotBlank()) Toast.makeText(c.applicationContext, message, Toast.LENGTH_LONG).show() }
}
