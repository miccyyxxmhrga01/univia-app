package com.example.kayara

import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.example.kayara.data.SupabaseDatabase

/** App-only shared links reopen the existing campus feed, under normal account access checks. */
class SharedPostActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("postId").orEmpty()
        if (!PostShareContent.validId(id)) { finish(); return }
        val root = FrameLayout(this).apply { this.id = R.id.fragmentContainer; background = StudentBackdropDrawable(resources, true) }
        setContentView(root); UniviaInsets.apply(this)
        var loaded = supportFragmentManager.findFragmentById(root.id) != null
        AccountAccessGuard.attach(this) { access ->
            if (!loaded && (access.hasProfile || access.coordinator)) {
                loaded = true
                SupabaseDatabase.getInstance().collection("posts").document(id).get().addOnSuccessListener(this) { post ->
                    if (post.exists()) supportFragmentManager.beginTransaction()
                        .replace(root.id, StudentExploreFragment().apply { focusPost(id) }).commit()
                    else unavailable(root, "This post has been removed or is no longer available.")
                }.addOnFailureListener(this) { unavailable(root, "Couldn’t load this post. Go back and try again.") }
            }
            access.hasProfile || access.coordinator
        }
    }

    private fun unavailable(root: FrameLayout, message: String) {
        val padding = CoordinatorKit.dp(this, 24)
        val content = CoordinatorKit.column(this).apply { setPadding(padding, padding, padding, padding) }
        CoordinatorKit.header(content, "Shared post", back = { finish() })
        CoordinatorKit.add(content, CoordinatorKit.secondary(this, message))
        root.addView(content)
    }
}
