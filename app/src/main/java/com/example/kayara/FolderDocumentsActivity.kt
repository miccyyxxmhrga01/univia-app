package com.example.kayara

import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts

/**
 * One folder in Documents (redesigned 2026-11-20, see [DocumentBrowser]): subfolders and files, "Add" for Upload a
 * file or New folder, and a back arrow at the top left. Full screen in every role: no dock (it is no longer a dock
 * page in OrganizationWorkspaceNavigation, CoordinatorNavigation or StudentStandaloneNavigation).
 *
 * Extras: organizationId, folderName, folderId (a created folder; blank for a system folder), folderPath,
 * organizationName, viewOnly, canDelete and [STAFF] (open files in the document page).
 */
class FolderDocumentsActivity : StudentNavigationActivity() {

    companion object { const val STAFF = "documents.staff" }

    private lateinit var browser: DocumentBrowser
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) browser.upload(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra("folderName")?.trim().orEmpty().ifBlank { "Documents" }
        val viewOnly = intent.getBooleanExtra("viewOnly", false)
        browser = DocumentBrowser(this,
            organizationId = intent.getStringExtra("organizationId").orEmpty(),
            organizationName = intent.getStringExtra("organizationName").orEmpty(),
            folderId = intent.getStringExtra("folderId").orEmpty(),
            folderName = name,
            path = intent.getStringExtra("folderPath") ?: "Documents › $name",
            canAdd = !viewOnly,
            canDelete = intent.getBooleanExtra("canDelete", !viewOnly),
            staff = intent.getBooleanExtra(STAFF, !viewOnly),
            back = { finish() },
            openFolder = ::openFolder,
            pickFile = { picker.launch(DocumentBrowser.TYPES) })
        setContentView(browser.view)
        UniviaInsets.apply(this)
    }

    override fun onResume() {
        super.onResume()
        browser.refresh()
    }

    override fun onDestroy() {
        if (::browser.isInitialized) browser.close()
        super.onDestroy()
    }

    private fun openFolder(folder: LibraryFolder) {
        startActivity(Intent(this, FolderDocumentsActivity::class.java)
            .putExtra("folderName", folder.name)
            .putExtra("folderId", folder.id)
            .putExtra("folderPath", "${intent.getStringExtra("folderPath") ?: "Documents"} › ${folder.name}")
            .putExtra("organizationId", intent.getStringExtra("organizationId").orEmpty())
            .putExtra("organizationName", intent.getStringExtra("organizationName").orEmpty())
            .putExtra("viewOnly", intent.getBooleanExtra("viewOnly", false))
            .putExtra("canDelete", intent.getBooleanExtra("canDelete", false))
            .putExtra(STAFF, intent.getBooleanExtra(STAFF, !intent.getBooleanExtra("viewOnly", false))))
    }
}
