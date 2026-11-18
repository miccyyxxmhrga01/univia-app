package com.example.kayara

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

enum class StudentHomeTool(val viewId: Int, val label: Int, val icon: Int, val color: Int) {
    EVENTS(R.id.studentToolEvents, R.string.home_events, R.drawable.home_calendar, R.color.home_blue),
    FORMS(R.id.studentToolForms, R.string.home_forms, R.drawable.home_forms, R.color.home_violet),
    ANNOUNCEMENTS(R.id.studentToolAnnouncements, R.string.home_announcements, R.drawable.home_megaphone, R.color.home_orange),
    /** Approved redesign: students request new organizations (Membership is the Orgs tab). */
    ORGANIZATION_REQUEST(R.id.studentToolOrganizationRequest, R.string.organization_request_tool, R.drawable.home_plus, R.color.home_blue)
}

class StudentHomeUpdatesAdapter(private val onOpen: (String) -> Unit) : RecyclerView.Adapter<StudentHomeUpdatesAdapter.Holder>() {
    private var posts = emptyList<FeedPostModel>()
    class Holder(view: View) : RecyclerView.ViewHolder(view)
    fun submit(items: List<FeedPostModel>) { posts = items; notifyDataSetChanged() }
    override fun getItemCount() = posts.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_student_home_update, parent, false))
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val post = posts[position]
        val root = holder.itemView
        val copy = post.textContent.ifBlank { post.caption }.trim()
        root.findViewById<TextView>(R.id.homeUpdateTitle).text = copy
        root.findViewById<TextView>(R.id.homeUpdateDate).text = post.timeAgo
        val image = root.findViewById<ImageView>(R.id.homeUpdatePhoto)
        Glide.with(image).clear(image)
        image.setImageBitmap(CampusArt.bitmap(root.context, R.drawable.campus_entrance_sideview))
        post.imageUrls.firstOrNull()?.let { url -> Glide.with(image).load(url).centerCrop()
            .placeholder(android.graphics.drawable.BitmapDrawable(root.resources, CampusArt.bitmap(root.context, R.drawable.campus_entrance_sideview))).into(image) }
        root.contentDescription = root.context.getString(R.string.home_update_open, copy)
        root.setOnClickListener { onOpen(post.postId) }
    }
    // Recycling also runs while the dashboard is being destroyed (StudentHomeContent.dispose), when Glide.with(view)
    // throws "cannot start a load for a destroyed activity". Clearing through the app-wide manager never throws.
    override fun onViewRecycled(holder: Holder) { Glide.with(holder.itemView.context.applicationContext).clear(holder.itemView.findViewById<ImageView>(R.id.homeUpdatePhoto)); super.onViewRecycled(holder) }
}
