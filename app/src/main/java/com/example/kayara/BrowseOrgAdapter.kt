package com.example.kayara

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

class BrowseOrgAdapter(
    private var fullList: List<OrganizationModel>,
    private val onJoinClick: (OrganizationModel) -> Unit,
    private val onOrgClick: ((OrganizationModel) -> Unit)? = null
) : RecyclerView.Adapter<BrowseOrgAdapter.BrowseViewHolder>() {

    private var displayedList: List<OrganizationModel> =
        fullList

    // FIX: combine category filter + search
    private var currentCategory =
        "all"

    private var currentQuery =
        ""
    private var organizationCategory = ""
    fun organizationCategory(value: String) { organizationCategory = value; applyFilters() }

    // =========================================================
    // VIEW HOLDER
    // =========================================================

    inner class BrowseViewHolder(
        itemView: View
    ) : RecyclerView.ViewHolder(itemView) {

        val tvAvatar: TextView =
            itemView.findViewById(
                R.id.tvBrowseAvatar
            )

        val imgAvatar: ImageView =
            itemView.findViewById(
                R.id.imgBrowseAvatar
            )

        val tvName: TextView =
            itemView.findViewById(
                R.id.tvBrowseOrgName
            )

        val tvMeta: TextView =
            itemView.findViewById(
                R.id.tvBrowseOrgMeta
            )

        val tvStatus: TextView =
            itemView.findViewById(
                R.id.tvBrowseStatus
            )
    }

    // =========================================================
    // CREATE VIEW HOLDER
    // =========================================================

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): BrowseViewHolder {

        val view =
            LayoutInflater
                .from(
                    parent.context
                )
                .inflate(
                    R.layout.item_browse_org,
                    parent,
                    false
                )

        // Approved redesign: a compact glass row (avatar, name, category · members, status pill).
        view.background = CoordinatorKit.surface(parent.context, CoordinatorSurface.GLASS, 20f)
        view.minimumHeight = (72 * parent.resources.displayMetrics.density).toInt()
        CoordinatorUi.interactive(view, 20)
        return BrowseViewHolder(
            view
        )
    }
    /** Counts per chip (All, Open to join, My organizations, Applied) over the current list. */
    fun counts(): List<Int> = listOf(fullList.size,
        fullList.count { it.category !in setOf("joined", "pending") && it.recruitmentStatus !in setOf("closed", "full") },
        fullList.count { it.category == "joined" }, fullList.count { it.category == "pending" })

    // =========================================================
    // BIND
    // =========================================================

    override fun onBindViewHolder(
        holder: BrowseViewHolder,
        position: Int
    ) {

        val org =
            displayedList[position]

        // =====================================================
        // ORGANIZATION AVATAR
        // =====================================================

        holder.tvAvatar.text =
            org.shortCode
                .ifBlank {
                    getInitials(
                        org.orgName
                    )
                }
                .take(4)
                .uppercase()
        // Four-letter codes (e.g. DEMO) need a smaller size to stay inside the circle.
        holder.tvAvatar.textSize = if (holder.tvAvatar.text.length >= 4) 10f else 13f

        holder.tvAvatar.background
            ?.mutate()
            ?.setTint(
                try {

                    Color.parseColor(
                        org.colorStart
                    )

                } catch (_: Exception) {

                    Color.parseColor(
                        "#7C3AED"
                    )
                }
            )

        val avatarUrl =
            org.avatarUrl.trim()

        if (
            avatarUrl.isNotBlank()
        ) {

            holder.imgAvatar.visibility =
                View.VISIBLE

            holder.tvAvatar.visibility =
                View.GONE

            Glide.with(
                holder.itemView.context
            )
                .load(
                    avatarUrl
                )
                .circleCrop()
                .into(
                    holder.imgAvatar
                )

        } else {

            Glide.with(
                holder.itemView.context
            )
                .clear(
                    holder.imgAvatar
                )

            holder.imgAvatar
                .setImageDrawable(
                    null
                )

            holder.imgAvatar.visibility =
                View.GONE

            holder.tvAvatar.visibility =
                View.VISIBLE
        }

        // =====================================================
        // ORGANIZATION INFO
        // =====================================================

        holder.tvName.text =
            org.orgName

        // Approved redesign: "Category · N members"; the description lives on the details page.
        val category = org.organizationCategory.takeUnless { it.isBlank() || it.lowercase(java.util.Locale.ROOT) in setOf("normal", "available", "joined", "pending") }.orEmpty()
        holder.tvMeta.text = listOf(category, if (org.memberCount == 1) "1 member" else "${org.memberCount} members").filter { it.isNotBlank() }.joinToString(" · ")
        holder.itemView.findViewById<TextView>(R.id.showcaseOrganizationDescription).visibility = View.GONE
        holder.itemView.findViewById<TextView>(R.id.showcaseOrganizationCategory).visibility = View.GONE

        // =====================================================
        // CARD CLICK -> ORGANIZATION PROFILE
        // =====================================================

        holder.itemView
            .setOnClickListener {

                openProfile(
                    holder.itemView.context,
                    org
                )
            }

        // =====================================================
        // STATUS
        // =====================================================

        // Approved redesign: status pills (Member, Under review, Not recruiting/Full); open organizations need no
        // pill — the row opens the details page, whose fixed bar holds Apply to join.
        val context = holder.itemView.context
        val dp = context.resources.displayMetrics.density
        fun pill(label: String, tone: CoordinatorKit.Pill) {
            holder.tvStatus.visibility = View.VISIBLE
            holder.tvStatus.text = label
            holder.tvStatus.setTextColor(tone.fg)
            holder.tvStatus.background = android.graphics.drawable.GradientDrawable().apply { setColor(tone.bg); cornerRadius = 999 * dp }
            holder.tvStatus.minHeight = 0; holder.tvStatus.minimumHeight = 0
            holder.tvStatus.setPadding((10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt())
            holder.tvStatus.isClickable = false; holder.tvStatus.isFocusable = false
            holder.tvStatus.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        when {
            org.category == "joined" -> pill(StudentStatusLabels.MEMBER, CoordinatorKit.Pill.OK)
            org.category == "pending" -> pill(StudentStatusLabels.UNDER_REVIEW, CoordinatorKit.Pill.WARN)
            org.recruitmentStatus == "full" -> pill(StudentStatusLabels.FULL, CoordinatorKit.Pill.MUTED)
            org.recruitmentStatus == "closed" -> pill(StudentStatusLabels.CLOSED, CoordinatorKit.Pill.MUTED)
            else -> holder.tvStatus.visibility = View.GONE
        }
        // The row is the single control; its spoken name carries the status.
        holder.itemView.contentDescription = listOf(org.orgName, holder.tvMeta.text.toString(),
            if (holder.tvStatus.visibility == View.VISIBLE) holder.tvStatus.text.toString() else "").filter { it.isNotBlank() }.joinToString(", ")
    }

    // =========================================================
    // OPEN PROFILE
    // =========================================================

    private fun openProfile(
        context: Context,
        org: OrganizationModel
    ) {

        if (
            onOrgClick != null
        ) {

            onOrgClick.invoke(
                org
            )

            return
        }

        val intent =
            Intent(
                context,
                OrganizationProfileActivity::class.java
            )

        intent.putExtra(
            "organizationId",
            org.organizationId
        )

        intent.putExtra(
            "organizationName",
            org.orgName
        )

        intent.putExtra(
            "shortCode",
            org.shortCode
        )

        context.startActivity(
            intent
        )
    }

    // =========================================================
    // COUNT
    // =========================================================

    override fun getItemCount(): Int {

        return displayedList.size
    }

    // =========================================================
    // FILTERS
    // =========================================================

    private fun applyFilters() {

        displayedList =
            fullList
                .filter { organizationCategory.isBlank() || it.organizationCategory == organizationCategory }
                .filter { org ->
                    when (currentCategory) {
                        "all" -> true
                        // Open to join: not a member, not applied, and recruitment open.
                        "open" -> org.category !in setOf("joined", "pending") && org.recruitmentStatus !in setOf("closed", "full")
                        else -> org.category == currentCategory
                    }
                }
                .filter { org ->
                    // Search covers name, code, category and description (approved redesign).
                    currentQuery.isBlank() || currentQuery.trim().split(Regex("\\s+")).all { word ->
                        listOf(org.orgName, org.shortCode, org.organizationCategory, org.description).any { it.contains(word, ignoreCase = true) }
                    }
                }
                .sortedBy { it.orgName.lowercase() }

        notifyDataSetChanged()
    }

    fun updateList(
        newList: List<OrganizationModel>
    ) {

        fullList =
            newList

        applyFilters()
    }

    fun filter(
        category: String
    ) {

        currentCategory =
            category

        applyFilters()
    }

    fun search(
        query: String
    ) {

        currentQuery =
            query

        applyFilters()
    }

    // =========================================================
    // INITIALS
    // =========================================================

    private fun getInitials(
        name: String
    ): String {

        val words =
            name.trim()
                .split(
                    Regex("\\s+")
                )
                .filter {
                    it.isNotBlank()
                }

        return when {

            words.isEmpty() ->
                "ORG"

            words.size == 1 ->
                words[0]
                    .take(3)
                    .uppercase()

            else ->
                words
                    .take(3)
                    .map {
                        it.first()
                    }
                    .joinToString("")
                    .uppercase()
        }
    }
}
