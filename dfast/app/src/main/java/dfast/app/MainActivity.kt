package dfast.app

import dfast.app.util.OrbitColors

import android.app.ActionBar.LayoutParams
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.forEach
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.documentfile.provider.DocumentFile
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.fragment.findNavController
import androidx.navigation.ui.setupWithNavController
import androidx.navigation.NavOptions
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.preference.PreferenceManager
import com.anggrayudi.storage.file.getAbsolutePath
import dfast.app.core.RuntimeManager
import dfast.app.database.DBManager
import dfast.app.database.enums.DownloadType
import dfast.app.database.repository.DownloadRepository
import dfast.app.database.viewmodel.CookieViewModel
import dfast.app.database.viewmodel.DownloadCardViewModel
import dfast.app.database.viewmodel.DownloadViewModel
import dfast.app.database.viewmodel.ResultViewModel
import dfast.app.database.viewmodel.SettingsViewModel
import dfast.app.ui.BaseActivity
import dfast.app.ui.home.HomeFragment
import dfast.app.ui.downloads.DownloadQueueMainFragment
import dfast.app.ui.downloads.HistoryFragment
import dfast.app.ui.more.settings.SettingsActivity
import dfast.app.ui.welcome.WelcomeActivity
import dfast.app.util.ApkInstallUtil
import dfast.app.util.BgUtilsPoTokenGeneratorUtil
import dfast.app.util.CrashListener
import dfast.app.util.NavbarUtil
import dfast.app.util.NavbarUtil.applyNavBarStyle
import dfast.app.util.ThemeUtil
import dfast.app.util.CrashRecorder
import dfast.app.util.UpdateUtil
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.elevation.SurfaceColors
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.navigation.NavigationView
import com.google.android.material.navigationrail.NavigationRailView
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.Reader
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import kotlin.system.exitProcess


class MainActivity : BaseActivity() {

    lateinit var context: Context
    private lateinit var preferences: SharedPreferences
    private lateinit var resultViewModel: ResultViewModel
    private lateinit var cookieViewModel: CookieViewModel
    private lateinit var downloadViewModel: DownloadViewModel
    private lateinit var settingsViewModel: SettingsViewModel
    private lateinit var downloadCardViewModel: DownloadCardViewModel
    private var navigationView: NavigationView? = null
    private var drawer: androidx.drawerlayout.widget.DrawerLayout? = null

    /**
     * The Navigation library changes pages from a menu with its own crossfade: the old and the new page are on screen together
     * (a ghost of both, and the screen dips dark in the middle) while the drawer is still closing. This keeps the library's
     * navigation exactly (same options, same drawer closing, same selected-item sync) and only swaps its animation
     * for a fade-through: the old page fades out, then the new one fades in.
     */
    private fun fadeThroughNav(nv: NavigationView) {
        nv.setNavigationItemSelectedListener { item ->
            val b = NavOptions.Builder().setLaunchSingleTop(true).setRestoreState(true)
                .setEnterAnim(R.anim.dfast_nav_in).setExitAnim(R.anim.dfast_nav_out)
                .setPopEnterAnim(R.anim.dfast_nav_in).setPopExitAnim(R.anim.dfast_nav_out)
            if (item.order and android.view.Menu.CATEGORY_SECONDARY == 0) b.setPopUpTo(navController.graph.findStartDestination().id, false, true)
            val handled = try {
                navController.navigate(item.itemId, null, b.build())
                navController.currentDestination?.hierarchy?.any { it.id == item.itemId } == true
            } catch (e: IllegalArgumentException) { false }
            if (handled) (nv.parent as? androidx.drawerlayout.widget.DrawerLayout)?.closeDrawers()
            handled
        }
    }

    fun openDrawer() { drawer?.openDrawer(androidx.core.view.GravityCompat.START) }
    private var navigationBarView: NavigationBarView? = null
    // the floating card that carries the bottom navigation in portrait layouts;
    // it is the only sibling of frame_layout that the page container can attach to
    private var dockView: View? = null
    private lateinit var navHostFragment : NavHostFragment
    private lateinit var navController : NavController
    private var loadingRuntimeDialog: androidx.appcompat.app.AlertDialog? = null

    lateinit var installLauncher: ActivityResultLauncher<Intent>
        private set

    private var miniPlayer: dfast.app.util.MiniPlayer? = null

    override fun onDestroy() {
        miniPlayer?.release()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // first run: the welcome flow asks for permissions and update preferences, then reopens this
        if (WelcomeActivity.isNeeded(PreferenceManager.getDefaultSharedPreferences(this))) {
            startActivity(Intent(this, WelcomeActivity::class.java).putExtra(WelcomeActivity.EXTRA_NEXT_INTENT, intent))
            finish()
            return
        }
        dfast.app.util.StartupTrace.mark("main-create")
        window.decorView.post { dfast.app.util.StartupTrace.end("first-frame") }
        CrashListener(this).registerExceptionHandler()
        window.decorView.post { CrashRecorder.offerIfAny(this) }
        ThemeUtil.updateTheme(this)
        window.navigationBarColor = SurfaceColors.SURFACE_2.getColor(this)
        setContentView(R.layout.activity_main)
        context = baseContext

        resultViewModel = ViewModelProvider(this)[ResultViewModel::class.java]
        cookieViewModel = ViewModelProvider(this)[CookieViewModel::class.java]
        downloadViewModel = ViewModelProvider(this)[DownloadViewModel::class.java]
        settingsViewModel = ViewModelProvider(this)[SettingsViewModel::class.java]
        downloadCardViewModel = ViewModelProvider(this)[DownloadCardViewModel::class.java]
        preferences = PreferenceManager.getDefaultSharedPreferences(context)

        // open clean on Home: no restored search or results after the app was closed
        if (savedInstanceState == null) {
            lifecycleScope.launch(Dispatchers.IO) { resultViewModel.deleteAll() }
        }
        if (preferences.getBoolean("incognito", false)) {
            lifecycleScope.launch(Dispatchers.IO){
                resultViewModel.deleteAll()
            }
        }

        // new users already went through the permissions page, so only the required ones are re-checked
        askPermissions(includeOptional = !preferences.getBoolean(WelcomeActivity.PREF_COMPLETED, false))

        navHostFragment = supportFragmentManager.findFragmentById(R.id.frame_layout) as NavHostFragment
        navController = navHostFragment.findNavController()
        kotlin.runCatching {
            dockView = findViewById(R.id.dock_card)
        }
        miniPlayer = dfast.app.util.MiniPlayer(this)

        NavbarUtil.init(this)

        drawer = findViewById<NavigationView>(R.id.orbit_drawer_nav)?.parent as? androidx.drawerlayout.widget.DrawerLayout
        findViewById<NavigationView>(R.id.orbit_drawer_nav)?.apply {
            setupWithNavController(navController)
            fadeThroughNav(this)
            // Library group: closed on a fresh launch, kept open while the app lives (rotation, Home button).
            if (savedInstanceState == null) libGroupOpen = false
            val libIds = intArrayOf(R.id.libraryHubActivity, R.id.offlineActivity, R.id.favoritesActivity, R.id.playlistsActivity, R.id.recentsActivity)
            // NavigationView freezes its list while an item click is being handled, so a menu change made
            // inside the click listener flips the arrow but never rebuilds the rows. The change is
            // therefore posted to run after the click has finished (LIB_GROUP_POST).
            fun applyLibGroup(open: Boolean) {
                libGroupOpen = open
                post { // LIB_GROUP_POST
                    if (libGroupOpen != open) return@post
                    menu.findItem(R.id.libToggle)?.setIcon(if (open) R.drawable.ti_chevron_up else R.drawable.ti_chevron_down)
                    libIds.forEach { menu.findItem(it)?.isVisible = open }
                }
            }
            applyLibGroup(libGroupOpen)
            menu.findItem(R.id.libToggle)?.setOnMenuItemClickListener { applyLibGroup(!libGroupOpen); true }
            // Opens by itself when the user lands on a page inside the group.
            navController.addOnDestinationChangedListener { _, destination, _ ->
                if (destination.id in libIds && !libGroupOpen) applyLibGroup(true)
            }
            // storage meter: how much of the phone's storage is used
            val header = getHeaderView(0)
            // disk stats are read off the main thread
            lifecycleScope.launch(Dispatchers.IO) {
                // A fresh install can draw this screen before external storage is mounted, and StatFs then throws
                // "Invalid path: /storage/emulated/0" - uncaught, that throw kills the app. A meter that does not
                // draw is better than a crash: the block simply returns.
                val st = runCatching { android.os.StatFs(android.os.Environment.getExternalStorageDirectory().path) }.getOrNull() ?: return@launch
                val total = st.totalBytes; val free = st.availableBytes
                runOnUiThread {
                    header?.findViewById<android.widget.ProgressBar>(R.id.storage_bar)?.progress = (((total - free) * 100) / total.coerceAtLeast(1)).toInt()
                    header?.findViewById<TextView>(R.id.storage_text)?.text = getString(R.string.o_storage, android.text.format.Formatter.formatShortFileSize(this@MainActivity, free), android.text.format.Formatter.formatShortFileSize(this@MainActivity, total))
                }
            }
        }

        if (savedInstanceState == null) {
            val graph = navController.navInflater.inflate(R.navigation.nav_graph)
            graph.setStartDestination(NavbarUtil.getStartFragmentId(this@MainActivity))
            navController.graph = graph
        }

        navigationView?.apply {
            setupWithNavController(navController)
            fadeThroughNav(this)
            //terminate button
            menu.getItem(8).setOnMenuItemClickListener {
                fun terminateApp() {
                    BgUtilsPoTokenGeneratorUtil.releaseServer(context, 0)
                    finishAndRemoveTask()
                    finishAffinity()
                    exitProcess(0)
                }

                if (preferences.getBoolean("ask_terminate_app", true)){
                    var doNotShowAgain = false
                    val terminateDialog = MaterialAlertDialogBuilder(this@MainActivity)
                    terminateDialog.setTitle(getString(R.string.confirm_delete_history))
                    val dialogView = layoutInflater.inflate(R.layout.dialog_terminate_app, null)
                    val checkbox = dialogView.findViewById<CheckBox>(R.id.doNotShowAgain)
                    terminateDialog.setView(dialogView)
                    checkbox.setOnCheckedChangeListener { compoundButton, _ ->
                        doNotShowAgain = compoundButton.isChecked
                    }

                    terminateDialog.setNegativeButton(getString(R.string.cancel)) { dialogInterface: DialogInterface, _: Int -> dialogInterface.cancel() }
                    terminateDialog.setPositiveButton(getString(R.string.ok)) { _: DialogInterface?, _: Int ->
                        runBlocking {
                            val job : Job = lifecycleScope.launch(Dispatchers.IO) {
                                val activeDownloads = downloadViewModel.getActiveDownloads().toMutableList()
                                activeDownloads.map { it.status = DownloadRepository.Status.Queued.toString() }
                                activeDownloads.forEach {
                                    downloadViewModel.updateDownload(it)
                                }
                            }
                            runBlocking {
                                job.join()
                                if (doNotShowAgain){
                                    preferences.edit().putBoolean("ask_terminate_app", false).apply()
                                }
                                terminateApp()
                            }
                        }
                    }
                    terminateDialog.show()
                }else{
                    terminateApp()
                }
                true
            }
            //settings button
            menu.getItem(9).setOnMenuItemClickListener {
                val intent = Intent(context, SettingsActivity::class.java)
                startActivity(intent)
                true
            }

        }

        cookieViewModel.updateCookiesFile()
        installLauncher = ApkInstallUtil.registerInstallLauncher(this)

        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                val useBgUtilPoTokenServer = preferences.getBoolean("use_bgutils_potoken_generator", false)
                val bgUtilsMethod = preferences.getString("bgutils_potoken_method", "server")
                val requiresServer = useBgUtilPoTokenServer && bgUtilsMethod == "server"
                if (requiresServer) {
                    BgUtilsPoTokenGeneratorUtil.acquireServer(this@MainActivity)
                }
            }
        }

        val intent = intent
        handleIntents(intent)

        callAutoUpdates(firstRun = intent.getBooleanExtra(WelcomeActivity.EXTRA_FROM_WELCOME, false))
    }
    override fun onSaveInstanceState(savedInstanceState: Bundle) {
        super.onSaveInstanceState(savedInstanceState)
        savedInstanceState.putBundle("nav_state", navController.saveState())
    }
    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        navController.restoreState(savedInstanceState.getBundle("nav_state"))
    }

    private fun View.visibilityChanged(action: (View) -> Unit) {
        this.viewTreeObserver.addOnGlobalLayoutListener {
            val newVis: Int = this.visibility
            if (this.tag as Int? != newVis) {
                this.tag = this.visibility
                // visibility has changed
                action(this)
            }
        }
    }


    fun hideBottomNavigation(){}

    fun showBottomNavigation(){}

    fun disableBottomNavigation(){
        navigationBarView?.menu?.forEach { it.isEnabled = false }
        navigationView?.menu?.forEach { it.isEnabled = false }
    }

    fun enableBottomNavigation(){
        navigationBarView?.menu?.forEach { it.isEnabled = true }
        navigationView?.menu?.forEach { it.isEnabled = true }
    }

    override fun onStart() {
        super.onStart()
        dfast.app.util.OverlayBubble.hide(this)
    }

    override fun onStop() {
        super.onStop()
        dfast.app.util.OverlayBubble.show(this)
    }

    override fun onResume() {
        super.onResume()
        bindAccountCard()
        //incognito header
        val incognitoHeader = findViewById<TextView>(R.id.incognito_header)
        if (preferences.getBoolean("incognito", false)){
            incognitoHeader.visibility = View.VISIBLE
            window.statusBarColor = (incognitoHeader.background as ColorDrawable).color
        }else{
            window.statusBarColor = getColor(android.R.color.transparent)
            incognitoHeader.visibility = View.GONE
        }
    }

    private fun bindAccountCard() {
        val header = findViewById<NavigationView>(R.id.orbit_drawer_nav)?.getHeaderView(0) ?: return
        val card = header.findViewById<android.view.View>(R.id.acct_card) ?: return
        val title = header.findViewById<TextView>(R.id.acct_title)
        val sub = header.findViewById<TextView>(R.id.acct_sub)
        val av = header.findViewById<android.widget.ImageView>(R.id.acct_avatar)
        val d = resources.displayMetrics.density
        card.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 18 * d; setColor(dfast.app.util.OrbitColors.glass2(this@MainActivity)) }
        av.background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(dfast.app.util.OrbitColors.glass2(this@MainActivity)) }
        av.clipToOutline = true
        av.outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: android.view.View, o: android.graphics.Outline) { o.setOval(0, 0, v.width, v.height) } }
        if (dfast.app.util.GoogleAccount.isSignedIn(this)) {
            val n = dfast.app.util.GoogleAccount.accountName(this)
            if (n.isBlank()) lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                if (dfast.app.util.GoogleAccount.ensureAccount(this@MainActivity)) runOnUiThread { bindAccountCard() }
            }
            title.text = if (n.isNotBlank()) n else getString(R.string.o_signed_in)
            sub.text = getString(R.string.o_drawer_connected)
            val ph = dfast.app.util.GoogleAccount.accountPhoto(this)
            if (ph.isNotBlank()) runCatching { com.squareup.picasso.Picasso.get().load(ph).into(av) } else av.setImageResource(R.drawable.ic_account)
        } else {
            title.text = getString(R.string.o_drawer_sign_in)
            sub.text = getString(R.string.o_optional)
            av.setImageResource(R.drawable.ic_account)
        }
        card.setOnClickListener {
            drawer?.closeDrawers()
            startActivity(Intent(this, dfast.app.ui.account.GoogleAccountActivity::class.java))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("dfast_update", false)) setIntent(intent)
        handleIntents(intent)
    }

    private fun handleIntents(intent: Intent) {
        val action = intent.action
        val type = intent.type
        if (Intent.ACTION_SEND == action && type != null) {
            Log.e(TAG, action)
            try {
                val uri = if (Build.VERSION.SDK_INT >= 33){
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                }else{
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }

                var downloadType = DownloadType.valueOf(preferences.getString("preferred_download_type", "video")!!)
                if (preferences.getBoolean("quick_download", false) || downloadType == DownloadType.command) {
                    val docFile = DocumentFile.fromSingleUri(this, uri!!)
                    if (docFile?.exists() == true){
                        val bundle = Bundle()
                        val path = docFile.getAbsolutePath(this)
                        if (downloadType == DownloadType.auto) {
                            downloadType = downloadViewModel.getDownloadType(null, path)
                        }

                        downloadCardViewModel.setResultItem(downloadViewModel.createEmptyResultItem(path))
                        downloadCardViewModel.setDownloadItem(null)
                        bundle.putSerializable("type", downloadType)
                        navController.navigate(R.id.downloadBottomSheetDialog, bundle)
                        return
                    }
                }

                val `is` = contentResolver.openInputStream(uri!!)
                val textBuilder = StringBuilder()
                val reader: Reader = BufferedReader(
                    InputStreamReader(
                        `is`, Charset.forName(
                            StandardCharsets.UTF_8.name()
                        )
                    )
                )
                var c: Int
                while (reader.read().also { c = it } != -1) {
                    textBuilder.append(c.toChar())
                }
                val bundle = Bundle()
                bundle.putString("url", textBuilder.toString())
                navController.popBackStack(R.id.homeFragment, true)
                navController.navigate(
                    R.id.homeFragment,
                    bundle
                )
            } catch (e: Exception) {
                Toast.makeText(context, "Couldn't read file", Toast.LENGTH_LONG).show()
                e.printStackTrace()
            }
        }else if (action == Intent.ACTION_VIEW){

            val navbarItems = NavbarUtil.getNavBarItems(this)
            when(intent.getStringExtra("destination")){
                "Downloads" -> {
                    if (navbarItems.any { n -> n.itemId == R.id.historyFragment && n.isVisible }) {
                        navController.popBackStack(navController.graph.startDestinationId, true)
                    }
                    navController.navigate(R.id.historyFragment)
                }
                "Queue" -> {
                    if (navbarItems.any { n -> n.itemId == R.id.downloadQueueMainFragment && n.isVisible }) {
                        navController.popBackStack(navController.graph.startDestinationId, true)
                    }

                    val bundle = Bundle()
                    intent.getStringExtra("tab")?.apply {
                        bundle.putString("tab", this)
                    }
                    intent.getLongExtra("reconfigure", 0L).apply {
                        if (this != 0L){
                            bundle.putLong("reconfigure", this)
                        }
                    }
                    navController.navigate(R.id.downloadQueueMainFragment, bundle)
                }
                "Music" -> {
                    dfast.app.ui.home.HomeTabs.select("music")
                    navController.popBackStack(R.id.homeFragment, true)
                    navController.navigate(R.id.homeFragment, Bundle())
                }
                "Offline" -> startActivity(Intent(this, dfast.app.ui.play.OfflineActivity::class.java))
                "Search" -> {
                    dfast.app.ui.home.HomeTabs.select("search")
                    val bundle = Bundle()
                    bundle.putBoolean("search", true)
                    navController.popBackStack(R.id.homeFragment, true)
                    navController.navigate(
                        R.id.homeFragment,
                        bundle
                    )
                }
            }
        }
    }

    private fun callAutoUpdates(firstRun : Boolean = false) {
        resultViewModel.checkForUpdates { //on app update found
            if (preferences.getBoolean("automatic_backup", false)) {
                settingsViewModel.backup()
            }
        }
        // background check for a new official release (every 6 hours, when online); needs no yt-dlp setting
        runCatching { dfast.app.work.background.UpdateCheckWorker.schedule(applicationContext, 6 * 60L) }
        if (preferences.getBoolean("auto_update_ytdlp", true)){
            CoroutineScope(SupervisorJob()).launch {
                try {
                    val hasActiveQueuedDownloads = DBManager.getInstance(this@MainActivity).downloadDao.getDownloadsCountByStatus(listOf("Active", "Queued")) > 0
                    if (hasActiveQueuedDownloads) return@launch

                    val updateRes = withContext(Dispatchers.IO) {
                        UpdateUtil(this@MainActivity).updateYTDL()
                    }

                    // silent: no message on success or failure, the background worker retries later
                } catch (err: Exception) {}
            }
        }
    }


    companion object {
        // In memory only: a fresh launch always starts with the Library group closed.
        private var libGroupOpen = false
        private const val TAG = "MainActivity"
    }
}