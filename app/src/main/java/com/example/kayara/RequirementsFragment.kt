package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment

/**
 * Documents, top level (redesigned 2026-11-20, see [DocumentBrowser]): system folders, created folders and loose
 * files, with "Add" offering Upload a file and New folder like every folder does. Opens as a full page: its own back
 * arrow at the top left and no dock while it shows (FullScreenPage; the student shell decides centrally).
 *
 * President: viewOnly = false (adds, renames, deletes). Coordinator: viewOnly = true, canDelete = true (browses; files
 * open in the document page). Student: viewOnly = true, canDelete = false (browses; files open directly).
 * Deleting stays with the President: only the organization's manager may change its documents on the server.
 */
class RequirementsFragment : Fragment() {

    companion object {
        private const val ARG_ORGANIZATION_ID = "organizationId"
        private const val ARG_VIEW_ONLY = "viewOnly"
        private const val ARG_CAN_DELETE = "canDelete"

        fun newInstance(organizationId: String, viewOnly: Boolean = false, canDelete: Boolean = !viewOnly) = RequirementsFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_ORGANIZATION_ID, organizationId)
                putBoolean(ARG_VIEW_ONLY, viewOnly)
                putBoolean(ARG_CAN_DELETE, canDelete)
            }
        }
    }

    private val organizationId get() = arguments?.getString(ARG_ORGANIZATION_ID).orEmpty()
    private val viewOnly get() = arguments?.getBoolean(ARG_VIEW_ONLY, false) ?: false
    /** Staff (President or Coordinator) open files in the document page; students open the file itself. */
    private val staff get() = !viewOnly || (arguments?.getBoolean(ARG_CAN_DELETE, false) ?: false)

    private var browser: DocumentBrowser? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) browser?.upload(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FullScreenPage.attach(this) // no dock while Documents shows (user request 2026-11-20)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val host = requireActivity()
        return DocumentBrowser(host, organizationId, "", "", "", "Documents",
            canAdd = !viewOnly, canDelete = !viewOnly, staff = staff,
            back = { host.onBackPressedDispatcher.onBackPressed() },
            openFolder = ::openFolder,
            pickFile = { picker.launch(DocumentBrowser.TYPES) }
        ).also { browser = it }.view
    }

    override fun onResume() {
        super.onResume()
        browser?.refresh()
    }

    override fun onDestroyView() {
        browser?.close()
        browser = null
        super.onDestroyView()
    }

    private fun openFolder(folder: LibraryFolder) {
        startActivity(Intent(requireContext(), FolderDocumentsActivity::class.java)
            .putExtra("folderName", folder.name)
            .putExtra("folderId", folder.id)
            .putExtra("folderPath", "Documents › ${folder.name}")
            .putExtra("organizationId", organizationId)
            .putExtra("viewOnly", viewOnly)
            .putExtra("canDelete", !viewOnly)
            .putExtra(FolderDocumentsActivity.STAFF, staff))
    }
}
