package com.example.kayara

import android.os.Bundle
import android.content.Intent
import android.app.Activity
import androidx.activity.result.contract.ActivityResultContracts
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.fragment.app.Fragment
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.ListenerRegistration
import android.view.WindowManager
import androidx.core.view.WindowInsetsControllerCompat

class StudentDashboardActivity :
    AppCompatActivity(), PageSkeletons.Source {

    /** The access cover draws the open tab's outline (Profile, Messages, Explore…) or the organization page. */
    override fun loadingSkeleton() = PageSkeletons.student(currentTab, supportFragmentManager.backStackEntryCount > 0)


    var studentDisplayName: String = "Student"
        private set

    private lateinit var auth:
            SupabaseAuth

    private lateinit var db:
            SupabaseDatabase

    private var userListener:
            ListenerRegistration? =
        null

    private var currentTab =
        ""
    private var tabChangeGeneration = 0
    private var notificationListener: ListenerRegistration? = null
    private var dismissalListener: ListenerRegistration? = null
    private var unreadNotifications = emptySet<String>()
    private var dismissedNotifications = emptySet<String>()
    private val studentMatchLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getStringExtra(SmartMatchActivity.RESULT_ORGANIZATION_ID).orEmpty()
        if (result.resultCode == Activity.RESULT_OK && id.isNotBlank()) {
            openStudentOrganization(id)
        }
    }
    private val homeBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if ((currentStudentFragment() as? StudentExploreFragment)?.closeSearch() == true) return
            if (supportFragmentManager.backStackEntryCount > 0) supportFragmentManager.popBackStack()
            else openTab("home")
        }
    }


    override fun onCreate(
        saved:
        Bundle?
    ) {

        // After the app is closed or the phone restarts, reopen the tab and page the student left.
        val savedInstanceState = SessionRestore.state(this, saved)
        super.onCreate(
            savedInstanceState
        )

        // =====================================================
        // FIX PURPLE STATUS BAR
        // =====================================================

        window.statusBarColor =
            getColor(
                R.color.teal_deep_text
            )

        window.navigationBarColor =
            getColor(
                R.color.bg_light
            )

        WindowCompat
            .getInsetsController(
                window,
                window.decorView
            ).apply {

                isAppearanceLightStatusBars =
                    false

                isAppearanceLightNavigationBars =
                    true
            }

        setupSystemBars(
            getColor(R.color.teal_deep_text),
            getColor(R.color.bg_light)
        )

        setContentView(
            R.layout.activity_student_dashboard
        )
        StudentPremiumUi.install(findViewById(R.id.rootDashboard))
        UniviaInsets.apply(this)
        StudentFloatingNavigation.install(findViewById(R.id.rootDashboard))
        AccountAccessGuard.attach(this, displayCachedContent = true) { it.hasProfile }

        // =====================================================
        // FIREBASE
        // =====================================================

        auth =
            SupabaseAuth
                .getInstance()

        db =
            SupabaseDatabase
                .getInstance()

        // =====================================================
        // HEADER
        // =====================================================

        // =====================================================
        // NAV
        // =====================================================

        // =====================================================
        // DATA
        // =====================================================

        onBackPressedDispatcher.addCallback(this, homeBack)
        supportFragmentManager.addOnBackStackChangedListener { syncStudentChrome() }
        supportFragmentManager.setFragmentResultListener(StudentAssistantSheet.RESULT, this) { _, result ->
            when (result.getString("action")) {
                StudentAssistantAction.MATCH.name -> studentMatchLauncher.launch(Intent(this, SmartMatchActivity::class.java))
                StudentAssistantAction.ORGANIZATIONS.name -> navigateToOrgsTab()
                StudentAssistantAction.MEMBERSHIP.name -> navigateToProfileTab()
                StudentAssistantAction.UPDATES.name -> navigateToFeedTab()
            }
        }
        loadStudentInformation()

        // =====================================================
        // NOTIFICATIONS SHORTCUT
        // =====================================================

        findViewById<FrameLayout>(
            R.id.studentNotificationsButton
        ).setOnClickListener {
            openTab("notifications")
        }
        findViewById<View>(R.id.studentSearchButton).setOnClickListener {
            (currentStudentFragment() as? StudentExploreFragment)?.toggleSearch()
        }
        // "Student" under the brand becomes a role chip for students who are also a President or an officer.
        WorkspaceRoleSwitcher.install(findViewById(R.id.studentHeaderRole), this, AccountScreens.Workspace.STUDENT)

        // =====================================================
        // INITIAL TAB
        // =====================================================

        if (
            savedInstanceState ==
            null
        ) {

            openDockDestination(intent.getStringExtra(StudentStandaloneNavigation.DESTINATION))

        } else {
            restoreActiveTab(savedInstanceState.getString("student.selectedTab"))
        }

        // =====================================================
        // NAV CLICKS
        // =====================================================

        StudentTabs.ids.zip(StudentTabs.routes).forEach { (id, route) ->
            findViewById<View>(id).setOnClickListener { openTab(route) }
        }
    }

    // =========================================================
    // STUDENT DATA
    // =========================================================

    private fun loadStudentInformation() {
        val user = auth.currentUser
        if (user == null) { finish(); return }
        userListener?.remove()
        userListener = db.collection("users").document(user.uid).addSnapshotListener(useCache = true) { document, error ->
            if (error != null || isDestroyed) return@addSnapshotListener
            val name = document?.getString("fullName")?.takeIf { it.isNotBlank() } ?: "Student"
            studentDisplayName = name
            (currentStudentFragment() as? StudentDashboardFragment)?.setStudentName(name)
        }
    }

    override fun onStart() {
        super.onStart()
        val uid = auth.currentUser?.uid ?: return
        unreadNotifications = emptySet(); dismissedNotifications = emptySet()
        updateNotificationBadge()
        notificationListener = db.collection("notifications").whereEqualTo("userId", uid).addSnapshotListener(useCache = true) { snapshot, _ ->
            if (snapshot != null && auth.currentUser?.uid == uid) {
                unreadNotifications = snapshot.documents.filter { it.getBoolean("read") != true }.map { it.id }.toSet()
                updateNotificationBadge()
            }
        }
        dismissalListener = db.collection("notificationDismissals").document(uid).collection("items").addSnapshotListener(useCache = true) { snapshot, _ ->
            if (snapshot != null && auth.currentUser?.uid == uid) {
                dismissedNotifications = snapshot.documents.map { it.id }.toSet()
                updateNotificationBadge()
            }
        }
    }

    private fun updateNotificationBadge() {
        val count = (unreadNotifications - dismissedNotifications).size
        findViewById<android.widget.TextView>(R.id.studentNotificationsBadge).apply {
            text = if (count > 99) "99+" else count.toString()
            visibility = if (count > 0) View.VISIBLE else View.GONE
            UniviaGlass.badge(this)
        }
        findViewById<View>(R.id.studentNotificationsButton).contentDescription = if (count > 0)
            resources.getQuantityString(R.plurals.alerts_unread_count, count, count) else getString(R.string.student_home_notifications)
    }

    override fun onStop() {
        notificationListener?.remove(); notificationListener = null
        dismissalListener?.remove(); dismissalListener = null
        super.onStop()
    }

    private fun getFirstName(
        fullName:
        String
    ): String {

        val parts =
            fullName
                .trim()
                .split(
                    "\\s+".toRegex()
                )
                .filter {
                    it.isNotEmpty()
                }

        return if (
            parts.isNotEmpty()
        ) {

            parts[0]

        } else {

            "Student"
        }
    }

    private fun getInitials(
        fullName:
        String
    ): String {

        val parts =
            fullName
                .trim()
                .split(
                    "\\s+".toRegex()
                )
                .filter {
                    it.isNotEmpty()
                }

        return when {

            parts.size >= 2 ->

                "${parts[0].first()}${parts[1].first()}"

            parts.size == 1 ->

                parts[0]
                    .take(2)

            else ->

                "ST"

        }.uppercase()
    }

    private fun setupSystemBars(
        statusBarColor: Int,
        navigationBarColor: Int
    ) {

        WindowCompat.setDecorFitsSystemWindows(
            window,
            true
        )

        window.clearFlags(
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
        )

        window.addFlags(
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
        )

        window.statusBarColor =
            statusBarColor

        window.navigationBarColor =
            navigationBarColor

        WindowInsetsControllerCompat(
            window,
            window.decorView
        ).apply {

            isAppearanceLightStatusBars =
                false

            isAppearanceLightNavigationBars =
                true
        }
    }

    // =========================================================
    // OPEN ORGS FROM HOME
    // =========================================================

    fun navigateToOrgsTab() { openTab("orgs") }
    fun navigateToProfileTab() { openTab("profile") }
    fun navigateToApplicationsTab() { openTab("applications") }
    fun navigateToNotificationsTab() { openTab("notifications") }
    fun navigateToSavedPosts() { openTab("feed", savedOnly = true) }
    fun navigateToExploreTab() { openTab("orgs") }
    fun navigateToFeedTab() { openTab("feed") }
    fun navigateToFeedPost(postId: String) {
        openTab("feed")
        (currentStudentFragment() as? StudentExploreFragment)?.focusPost(postId)
    }
    fun navigateToChatsTab() { openTab("messages") }

    fun openStudentOrganization(id: String, name: String = "") {
        if (id.isBlank() || supportFragmentManager.isStateSaved) return
        val transaction = supportFragmentManager.beginTransaction().setReorderingAllowed(true)
        currentStudentFragment()?.let { transaction.hide(it).setMaxLifecycle(it, androidx.lifecycle.Lifecycle.State.STARTED) }
        transaction.add(R.id.fragmentContainer, StudentOrganizationDetailsFragment.newInstance(id, name))
            .addToBackStack("student.organization:$id").commit()
    }

    private fun openDockDestination(destination: String?) {
        when (destination) {
            "orgs", "applications", "profile", "home", "notifications", "messages", "feed" -> openTab(destination)
            "organizations" -> openTab("orgs")
            "saved" -> openTab("feed", savedOnly = true)
            "organization" -> {
                openTab("orgs")
                val id = intent.getStringExtra("organizationId").orEmpty()
                if (id.isNotBlank()) openStudentOrganization(id, intent.getStringExtra("organizationName").orEmpty())
            }
            "match" -> { openTab("home"); studentMatchLauncher.launch(Intent(this, SmartMatchActivity::class.java)) }
            else -> openTab("home")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openDockDestination(intent.getStringExtra(StudentStandaloneNavigation.DESTINATION))
    }

    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        StudentStandaloneNavigation.mark(intent, currentTab)
        super.startActivityForResult(intent, requestCode, options)
    }

    // =========================================================
    // TAB
    // =========================================================

    private fun openTab(tab: String, savedOnly: Boolean = false) {
        val currentSaved = (currentStudentFragment() as? StudentExploreFragment)?.arguments?.getBoolean("explore.savedOnly") == true
        if (tab == currentTab && savedOnly == currentSaved && supportFragmentManager.backStackEntryCount == 0) return
        val generation = ++tabChangeGeneration
        val from = StudentTabs.routes.indexOf(currentTab)
        val to = StudentTabs.routes.indexOf(tab)
        val outgoing = currentStudentFragment()
        // Acknowledge the tap before the next screen starts inflating or reading cached data.
        setActiveTab(tab)
        val change = Runnable {
            if (generation != tabChangeGeneration || isFinishing || isDestroyed || supportFragmentManager.isStateSaved) return@Runnable
            supportFragmentManager.popBackStackImmediate(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
            val tag = "student.tab:$tab" + if (savedOnly) ".saved" else ""
            val cached = supportFragmentManager.findFragmentByTag(tag)
            val expected = when (tab) {
                "orgs" -> BrowseOrgsFragment::class.java
                "applications" -> StudentApplicationsFragment::class.java
                "feed" -> StudentExploreFragment::class.java
                "notifications" -> StudentNotificationsFragment::class.java
                "messages" -> StudentChatsFragment::class.java
                "profile" -> StudentProfileFragment::class.java
                else -> StudentDashboardFragment::class.java
            }
            val fragment: Fragment = cached?.takeIf { expected.isInstance(it) } ?: when (tab) {
                "orgs" -> BrowseOrgsFragment()
                "applications" -> StudentApplicationsFragment()
                "feed" -> StudentExploreFragment().apply {
                    arguments = android.os.Bundle().apply { putBoolean("explore.savedOnly", savedOnly) }
                }
                "notifications" -> StudentNotificationsFragment()
                "messages" -> StudentChatsFragment()
                "profile" -> StudentProfileFragment()
                else -> StudentDashboardFragment()
            }
            val transaction = supportFragmentManager.beginTransaction().setReorderingAllowed(true)
            if (outgoing is DockPageFragment) TabMotion.configure(transaction, outgoing.view, from, to)
            supportFragmentManager.fragments.filter { it.id == R.id.fragmentContainer && it.isAdded }.forEach { other ->
                if (other !== fragment) {
                    if (other === cached) transaction.remove(other)
                    else transaction.hide(other).setMaxLifecycle(other, androidx.lifecycle.Lifecycle.State.STARTED)
                }
            }
            if (fragment.isAdded) transaction.show(fragment)
            else transaction.add(R.id.fragmentContainer, fragment, tag)
            transaction.setMaxLifecycle(fragment, androidx.lifecycle.Lifecycle.State.RESUMED).commitNow()
            refreshStudentChrome()
            if (outgoing != null && (from < 0 || to < 0)) TabMotion.enterDetail(fragment.view)
        }
        // Keep each tab's content and scroll position; routine navigation needs no page replay.
        change.run()
    }

    private fun restoreActiveTab(savedTab: String?) {
        val fragment = currentStudentFragment()
        val tab = when (fragment) {
            is BrowseOrgsFragment -> "orgs"
            is StudentApplicationsFragment -> "applications"
            is StudentExploreFragment -> "feed"
            is StudentNotificationsFragment -> "notifications"
            is StudentChatsFragment -> "messages"
            is StudentProfileFragment -> "profile"
            is StudentDashboardFragment -> "home"
            else -> savedTab?.takeIf { it in StudentTabs.routes || it in setOf("feed", "notifications") } ?: "home"
        }
        if (fragment == null) openTab(tab) else setActiveTab(tab)
    }

    private fun currentStudentFragment(): Fragment? = supportFragmentManager.fragments
        .lastOrNull { it.id == R.id.fragmentContainer && it.isAdded && !it.isHidden }

    // =========================================================
    // ACTIVE TAB
    // =========================================================

    private fun setActiveTab(
        tab:
        String
    ) {

        currentTab =
            tab

        syncStudentChrome()
        updateBottomNav()
    }

    // =========================================================
    // SMOOTH NAV
    // =========================================================

    private fun syncStudentChrome() {
        val detailOpen = supportFragmentManager.backStackEntryCount > 0
        StudentPremiumUi.setHomeScene(findViewById(R.id.rootDashboard), true)
        findViewById<View>(R.id.headerLayout).visibility = if (currentTab == "home" && !detailOpen) View.VISIBLE else View.GONE
        findViewById<View>(R.id.studentSearchButton).visibility = View.GONE
        homeBack.isEnabled = currentTab != "home" || detailOpen
        // Profile and Notifications open full screen (user request 2026-11-18); detail pages above them manage their own bar.
        FullScreenPage.dock(this, currentTab in setOf("profile", "notifications") && !detailOpen || documentsOpen())
    }

    /** Documents (forms and requirements) is a full page with its own back arrow: no dock while it shows (2026-11-20). */
    private fun documentsOpen() = supportFragmentManager.fragments.any { it is RequirementsFragment && it.isAdded && !it.isHidden && !it.isRemoving }

    fun refreshStudentChrome() { syncStudentChrome(); StudentPremiumUi.apply(findViewById(R.id.rootDashboard)) }

    private fun updateBottomNav() {
        findViewById<View>(R.id.studentNotificationsButton).isSelected = currentTab == "notifications"
        StudentTabs.update(findViewById(R.id.rootDashboard), currentTab)
        StudentPremiumUi.apply(findViewById(R.id.rootDashboard))
        FullScreenPage.dock(this, currentTab in setOf("profile", "notifications") && supportFragmentManager.backStackEntryCount == 0 || documentsOpen())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("student.selectedTab", currentTab)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {

        userListener
            ?.remove()

        userListener =
            null

        super.onDestroy()
    }
}
