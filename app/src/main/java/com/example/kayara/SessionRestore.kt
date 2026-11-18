package com.example.kayara

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import android.util.SparseArray
import android.widget.Toast
import com.example.kayara.auth.SupabaseAuth
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persistent session restoration: reopen the screen an account was on — its workspace tab, the form it
 * was filling in, the conversation it had open — after the app is swiped away, killed or the phone
 * restarts.
 *
 * Every screen already saves what it needs in onSaveInstanceState so Android can recreate it after
 * process death (tabs, filters, form answers, chosen files, review remarks). This keeps that same state
 * after the task is gone too: each save is written, encrypted per account, and replayed on the next cold
 * launch, so a restored screen behaves exactly like one Android recreated. Screens opt in to their own
 * state with [state]; every other restorable screen still reopens with its intent and typed text.
 *
 * Security: state is AES-GCM encrypted with a non-exportable Android Keystore key, bound to a hash of the
 * account id, stored in no-backup storage, read only for the signed-in account, discarded after
 * [SessionSnapshot.MAX_AGE_MILLIS], when the app or OS build changes, and on sign-out. Restoring never
 * grants access: every reopened screen still runs [AccountAccessGuard] and reloads from the server.
 */
internal object SessionRestore {
    /** Marks an intent as a cold restore of the screen with this token. */
    const val EXTRA_TOKEN = "univia.session.restore"
    private const val STATE_TOKEN = "univia.session.token"
    private const val VIEW_STATE = "android:viewHierarchyState"
    private const val MAX_STATE_BYTES = 512 * 1024
    private const val HEALTHY_AFTER = 1500L

    private val homes = setOf(StudentDashboardActivity::class.java.name, SuperAdminDashboardActivity::class.java.name,
        AdminDashboardActivity::class.java.name, OfficerWorkspaceActivity::class.java.name)
    /** Entry, sign-in, registration and credential screens are never restored. */
    private val never = setOf("WelcomeActivity", "OnboardingActivity", "StudentLoginActivity", "AdminLoginActivity",
        "SuperAdminLoginActivity", "StudentSignUpActivity", "AdminSignUpActivity", "VerifyEmailActivity",
        "PasswordRecoveryActivity", "ResetPasswordActivity", "AuthCallbackActivity", "EmailSenderActivity")
        .map { "com.example.kayara.$it" }.toSet()

    private lateinit var app: Application
    private lateinit var vault: SessionVault
    private lateinit var build: String
    private val io = Executors.newSingleThreadExecutor { Thread(it, "univia-session").apply { isDaemon = true } }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    // Main thread only.
    private val tokens = WeakHashMap<Activity, String>()
    private val consumed = WeakHashMap<Activity, Bundle>()
    private val restoredViews = WeakHashMap<Activity, Bundle>()
    @Volatile private var restoringTop: String? = null
    /** Saved state waiting for its restored screen to be created. */
    private val pending = ConcurrentHashMap<String, Bundle>()
    // Session executor only.
    private var snapshot: SessionSnapshot? = null

    /** Debug builds only: event names, screen classes and sizes; never field values. */
    private fun trace(message: String) { if (BuildConfig.DEBUG) android.util.Log.d("SessionRestore", message) }
    private fun fragmentsIn(bundle: Bundle?) = bundle?.getBundle("androidx.lifecycle.BundlableSavedStateRegistry.key")
        ?.getBundle("android:support:fragments")?.keySet()?.count { it.startsWith("fragment_") } ?: -1

    fun install(application: Application) {
        app = application
        vault = SessionVault(application)
        build = buildStamp(application)
        application.registerActivityLifecycleCallbacks(callbacks)
        SupabaseAuth.getInstance().addSignOutListener { uid -> forget(uid) }
        io.execute { runCatching { vault.purge(SessionSnapshot.MAX_AGE_MILLIS) } }
    }

    /**
     * Call first in onCreate and pass the result to super.onCreate. Returns Android's own saved state when
     * there is one, otherwise the state this screen had when the app last closed (cold restore only).
     */
    fun state(activity: Activity, saved: Bundle?): Bundle? {
        if (saved != null) return saved
        val token = activity.intent?.getStringExtra(EXTRA_TOKEN) ?: return null
        val restored = pending.remove(token) ?: return null.also { trace("state ${activity.javaClass.simpleName}: nothing pending") }
        trace("state ${activity.javaClass.simpleName}: restoring fragments=${fragmentsIn(restored)}")
        restored.classLoader = activity.classLoader
        consumed[activity] = restored
        return restored
    }

    /**
     * Cold start for a returning, fully registered account: reopen its last workspace and the screens
     * above it. [landing] is the server-confirmed home used when only a screen above it was saved.
     * Returns false (and starts nothing) when there is nothing safe to restore.
     */
    fun resume(activity: Activity, landing: Intent): Boolean {
        val uid = currentUid() ?: return false
        val screens: List<Triple<SessionScreen, Bundle, Bundle?>> = try {
            io.submit<List<Triple<SessionScreen, Bundle, Bundle?>>> {
                val current = load(uid)
                val now = System.currentTimeMillis()
                val list = current.restorable(uid, build, now)
                if (list.isEmpty()) {
                    if (current.attempts >= SessionSnapshot.MAX_ATTEMPTS) { snapshot = null; runCatching { vault.delete(uid) } }
                    return@submit emptyList()
                }
                // Decode off the main thread. A screen whose intent cannot be rebuilt is skipped;
                // a screen whose state cannot be read reopens fresh.
                val decoded = list.mapNotNull { screen ->
                    val extras = if (screen.extras.isBlank()) Bundle() else decode(screen.extras) ?: return@mapNotNull null
                    Triple(screen, extras, decode(screen.state))
                }
                if (decoded.isNotEmpty()) persist(current.attempting(now))
                decoded.forEach { (screen, _, state) -> trace("restore ${screen.className.substringAfterLast('.')} state=${screen.state.length} fragments=${fragmentsIn(state)}") }
                decoded
            }.get(1500, TimeUnit.MILLISECONDS)
        } catch (_: Exception) { return false }
        val intents = screens.mapNotNull { (screen, extras, state) ->
            val intent = Intent().setClassName(activity, screen.className).putExtras(extras).putExtra(EXTRA_TOKEN, screen.token)
            if (intent.resolveActivity(activity.packageManager)?.packageName != activity.packageName) return@mapNotNull null
            state?.let { pending[screen.token] = it }
            intent
        }.toMutableList()
        if (intents.isEmpty()) return false
        if (intents.first().component?.className !in homes) intents.add(0, landing)
        restoringTop = intents.last().getStringExtra(EXTRA_TOKEN)
        activity.startActivities(intents.toTypedArray())
        if (intents.size > 1) Toast.makeText(app, R.string.session_restored, Toast.LENGTH_SHORT).show()
        return true
    }

    /** Tests: forget everything held in memory so the next read comes from the encrypted file, as after a cold start. */
    @androidx.annotation.VisibleForTesting
    fun dropMemoryForTest() {
        pending.clear(); restoringTop = null
        io.submit { snapshot = null }.get(2, TimeUnit.SECONDS)
    }

    /** Sign-out ends the session on this device: nothing of it is restored for the next sign-in. */
    fun forget(uid: String) {
        pending.clear(); restoringTop = null
        io.execute { if (snapshot?.uid == uid) snapshot = null; runCatching { vault.delete(uid) } }
    }

    private val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (!restorable(activity)) return
            val fromIntent = activity.intent?.getStringExtra(EXTRA_TOKEN)
            tokens[activity] = savedInstanceState?.getString(STATE_TOKEN) ?: fromIntent ?: UUID.randomUUID().toString()
            if (fromIntent != null) {
                // Screens that forward their extras must not pass this screen's identity along.
                activity.intent?.removeExtra(EXTRA_TOKEN)
                // Android does not replay view state for a bundle we supplied; do it on first start. Screens
                // that don't read saved state still get typed text and scroll positions back.
                val restored = consumed.remove(activity) ?: if (savedInstanceState == null) pending.remove(fromIntent) else null
                restored?.let { restoredViews[activity] = it }
            }
        }

        override fun onActivityStarted(activity: Activity) {
            val restored = restoredViews.remove(activity) ?: return
            restored.getBundle(VIEW_STATE)?.let { views -> runCatching { activity.window.restoreHierarchyState(views) } }
        }

        override fun onActivityResumed(activity: Activity) {
            val token = tokens[activity] ?: return
            val uid = currentUid() ?: return
            val extras = activity.intent?.extras?.apply { remove(EXTRA_TOKEN) }
            val screen = SessionScreen(token, activity.javaClass.name, encode(extras) ?: "")
            val home = activity.javaClass.name in homes
            mutate(uid) { it.resumed(screen, home, System.currentTimeMillis()) }
            if (token == restoringTop) main.postDelayed({
                if (!activity.isDestroyed && currentUid() == uid) { restoringTop = null; mutate(uid) { it.healthy() } }
            }, HEALTHY_AFTER)
        }

        /** Leaving a screen on purpose (Back, Submit, Cancel) forgets it. Swiping the app away never pause-finishes. */
        override fun onActivityPaused(activity: Activity) {
            if (!activity.isFinishing) return
            val token = tokens[activity] ?: return
            val uid = currentUid() ?: return
            mutate(uid) { it.closed(token, System.currentTimeMillis()) }
        }

        /**
         * Android calls this from inside Activity.onSaveInstanceState, before AndroidX adds its saved-state
         * registry (fragments, view models, result keys) to the bundle. Only tag the bundle here; capture it
         * once it is complete: right after on Android 10+, or after the save finishes on older versions.
         */
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {
            val token = tokens[activity] ?: return
            outState.putString(STATE_TOKEN, token)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) main.post { capture(activity, token, outState) }
        }

        override fun onActivityPostSaveInstanceState(activity: Activity, outState: Bundle) {
            val token = tokens[activity] ?: return
            capture(activity, token, outState)
        }

        override fun onActivityDestroyed(activity: Activity) {
            tokens.remove(activity); consumed.remove(activity); restoredViews.remove(activity)
        }
        override fun onActivityStopped(activity: Activity) = Unit
    }

    private fun capture(activity: Activity, token: String, outState: Bundle) {
        val uid = currentUid() ?: return
        // Too large or not parcelable: keep the route and reopen the screen fresh.
        val encoded = encode(outState) ?: ""
        trace("save ${activity.javaClass.simpleName} bytes=${encoded.length} fragments=${fragmentsIn(outState)}")
        mutate(uid) { it.saved(token, encoded, System.currentTimeMillis()) }
    }

    private fun restorable(activity: Activity): Boolean {
        val name = activity.javaClass.name
        if (!name.startsWith("com.example.kayara.") || name in never) return false
        val values = activity.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsFloating))
        val floating = values.getBoolean(0, false)
        values.recycle()
        return !floating
    }

    private fun currentUid() = SupabaseAuth.getInstance().currentUser?.uid?.takeIf(String::isNotBlank)

    private fun mutate(uid: String, change: (SessionSnapshot) -> SessionSnapshot) = io.execute {
        if (currentUid() != uid) return@execute
        val current = load(uid)
        val next = change(current)
        if (next != current) persist(next)
    }

    /** Session executor only. Another account's, an expired or another build's snapshot starts empty. */
    private fun load(uid: String): SessionSnapshot {
        snapshot?.takeIf { it.uid == uid }?.let { return it }
        val stored = runCatching { SessionSnapshot.fromJson(vault.read(uid)) }.getOrNull()
            ?.takeIf { it.uid == uid && it.build == build && System.currentTimeMillis() - it.updatedAt < SessionSnapshot.MAX_AGE_MILLIS }
        return (stored ?: SessionSnapshot.empty(uid, build)).also { snapshot = it }
    }

    private fun persist(next: SessionSnapshot) {
        snapshot = next
        runCatching { if (next.isEmpty) vault.delete(next.uid) else vault.write(next.uid, next.toJson()) }
    }

    private fun encode(bundle: Bundle?): String? {
        if (bundle == null || bundle.isEmpty) return ""
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(bundle)
            val bytes = parcel.marshall()
            if (bytes.size > MAX_STATE_BYTES) null else Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: Exception) { null } finally { parcel.recycle() }
    }

    /** Fully unparcels, so a bad value fails here rather than inside a screen's onCreate. */
    private fun decode(data: String): Bundle? {
        if (data.isBlank()) return null
        val parcel = Parcel.obtain()
        return try {
            val bytes = Base64.decode(data, Base64.NO_WRAP)
            parcel.unmarshall(bytes, 0, bytes.size)
            parcel.setDataPosition(0)
            parcel.readBundle(app.classLoader)?.also { verify(it, 0) }
        } catch (_: Throwable) { null } finally { parcel.recycle() }
    }

    private fun verify(bundle: Bundle, depth: Int) {
        bundle.classLoader = app.classLoader
        if (depth > 16) return
        for (key in bundle.keySet()) {
            @Suppress("DEPRECATION") when (val value = bundle.get(key)) {
                is Bundle -> verify(value, depth + 1)
                is SparseArray<*> -> for (i in 0 until value.size()) (value.valueAt(i) as? Bundle)?.let { verify(it, depth + 1) }
                is Array<*> -> value.forEach { (it as? Bundle)?.let { nested -> verify(nested, depth + 1) } }
                is List<*> -> value.forEach { (it as? Bundle)?.let { nested -> verify(nested, depth + 1) } }
            }
        }
    }

    /** Parcel data is only readable by the app and OS build that wrote it. */
    @Suppress("DEPRECATION")
    private fun buildStamp(context: Context): String {
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        return "${BuildConfig.VERSION_CODE}:$installed:${Build.FINGERPRINT}"
    }
}

/** One encrypted file per account in no-backup storage. The key never leaves the Android Keystore. */
internal class SessionVault(context: Context) {
    private val directory = File(context.noBackupFilesDir, "session-restore-v1")
    private val alias = "univia.session.v1"

    @Synchronized fun read(uid: String): JSONObject? {
        val file = file(uid)
        if (!file.baseFile.exists()) return null
        return try {
            val buffer = ByteBuffer.wrap(file.readFully())
            val size = buffer.int
            require(size == 12 && buffer.remaining() > size)
            val iv = ByteArray(size).also(buffer::get)
            val encrypted = ByteArray(buffer.remaining()).also(buffer::get)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            cipher.updateAAD(id(uid).toByteArray(Charsets.UTF_8))
            JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        } catch (_: Exception) {
            // Corrupt, tampered, another account's or written with an invalidated key: unusable.
            file.delete(); null
        }
    }

    @Synchronized fun write(uid: String, value: JSONObject) {
        directory.mkdirs()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(id(uid).toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(value.toString().toByteArray(Charsets.UTF_8))
        val bytes = ByteBuffer.allocate(4 + cipher.iv.size + encrypted.size).putInt(cipher.iv.size).put(cipher.iv).put(encrypted).array()
        val target = file(uid)
        val output = target.startWrite()
        try { output.write(bytes); target.finishWrite(output) } catch (error: Exception) { target.failWrite(output); throw error }
    }

    @Synchronized fun delete(uid: String) { file(uid).delete() }

    /** Removes sessions of accounts that have not been used on this device recently. */
    @Synchronized fun purge(maxAgeMillis: Long) {
        val cutoff = System.currentTimeMillis() - maxAgeMillis
        directory.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
    }

    private fun file(uid: String) = AtomicFile(File(directory, id(uid) + ".bin"))
    private fun id(uid: String) = MessageDigest.getInstance("SHA-256").digest("univia-session\u0000$uid".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
}
