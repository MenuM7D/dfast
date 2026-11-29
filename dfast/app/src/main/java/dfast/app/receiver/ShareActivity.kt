package dfast.app.receiver

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.fragment.findNavController
import androidx.preference.PreferenceManager
import dfast.app.MainActivity
import dfast.app.R
import dfast.app.database.enums.DownloadType
import dfast.app.database.models.ResultItem
import dfast.app.database.viewmodel.CookieViewModel
import dfast.app.database.viewmodel.DownloadCardViewModel
import dfast.app.database.viewmodel.DownloadViewModel
import dfast.app.database.viewmodel.HistoryViewModel
import dfast.app.database.viewmodel.ResultViewModel
import dfast.app.ui.BaseActivity
import dfast.app.util.Extensions.extractURL
import dfast.app.util.ThemeUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.properties.Delegates


class ShareActivity : BaseActivity() {

    lateinit var context: Context
    private lateinit var resultViewModel: ResultViewModel
    private lateinit var historyViewModel: HistoryViewModel
    private lateinit var downloadViewModel: DownloadViewModel
    private lateinit var cookieViewModel: CookieViewModel
    private lateinit var downloadCardViewModel: DownloadCardViewModel
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var navController: NavController
    private var quickDownload by Delegates.notNull<Boolean>()

    private lateinit var wm: WindowManager
    private lateinit var myView: View


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("inapp", false)) dfast.app.util.InAppSheet.begin()
        ThemeUtil.updateTheme(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { v, insets ->
            v.setPadding(0, 0, 0, 0)
            insets
        }

        if (Settings.canDrawOverlays(this)){
            val params = WindowManager.LayoutParams(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
                },
                PixelFormat.TRANSLUCENT
            )
            wm = getSystemService(WINDOW_SERVICE) as WindowManager

            val inflater = getSystemService(LAYOUT_INFLATER_SERVICE) as LayoutInflater
            myView = inflater.inflate(R.layout.activity_share, null)
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            wm.addView(myView, params)

            // window.addFlags(
            //     WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            //             or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            //             or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            // )
            //
            // val params = window.attributes
            // params.alpha = 0f
            // window.attributes = params
            setContentView(R.layout.activity_share)

        }else{
            window.run {
                setBackgroundDrawable(ColorDrawable(0))
                setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                } else {
                    setType(WindowManager.LayoutParams.TYPE_SYSTEM_ALERT)
                }
            }

            setContentView(R.layout.activity_share)
        }

        context = baseContext
        resultViewModel = ViewModelProvider(this)[ResultViewModel::class.java]
        historyViewModel = ViewModelProvider(this)[HistoryViewModel::class.java]
        downloadViewModel = ViewModelProvider(this)[DownloadViewModel::class.java]
        cookieViewModel = ViewModelProvider(this)[CookieViewModel::class.java]
        downloadCardViewModel = ViewModelProvider(this)[DownloadCardViewModel::class.java]
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this)

        cookieViewModel.updateCookiesFile()
        val intent = intent
        handleIntents(intent)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntents(intent)
    }

    private fun handleIntents(intent: Intent) {
        askPermissions()

        val navHostFragment = supportFragmentManager.findFragmentById(R.id.frame_layout) as NavHostFragment
        navController = navHostFragment.findNavController()
        navController.addOnDestinationChangedListener(object: NavController.OnDestinationChangedListener{
            @SuppressLint("RestrictedApi")
            override fun onDestinationChanged(
                controller: NavController,
                destination: NavDestination,
                arguments: Bundle?
            ) {
                navController.removeOnDestinationChangedListener(this)
                CoroutineScope(SupervisorJob()).launch {
                    navController.currentBackStack.collectLatest {
                        if (it.isEmpty()){
                            this@ShareActivity.finish()
                        }
                    }
                }
            }
        })

        val action = intent.action
        if (Intent.ACTION_SEND == action || Intent.ACTION_VIEW == action) {
            if (intent.getStringExtra(Intent.EXTRA_TEXT) == null && Intent.ACTION_SEND == action){
                intent.setClass(this, MainActivity::class.java)
                startActivity(intent)
                finishAffinity()
                return
            }

            runCatching { supportFragmentManager.popBackStack() }

            quickDownload = intent.getBooleanExtra("quick_download", sharedPreferences.getBoolean("quick_download", false) || sharedPreferences.getString("preferred_download_type", "video") == "command")
            val data = when(action){
                Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
                else -> intent.dataString
            } ?: run { finish(); return }

            val inputQuery = data.extractURL()
            val ai = packageManager.getActivityInfo(componentName, PackageManager.GET_META_DATA)

            val type = intent.getStringExtra("TYPE")
            val background = intent.getBooleanExtra("BACKGROUND", ai.metaData?.getBoolean("quick_run_background", false) == true)

            // a list the in-app page already holds (Download all / Download selected): no second fetch of the playlist, so the picker or the sheet
            // opens at once and holds exactly the songs the page shows
            val plUrls = intent.getStringArrayExtra("PL_URLS")
            if (plUrls != null && plUrls.size > 1 && sharedPreferences.getBoolean("download_card", true) && !background) {
                val plTitles = intent.getStringArrayExtra("PL_TITLES") ?: emptyArray()
                val plAuthors = intent.getStringArrayExtra("PL_AUTHORS") ?: emptyArray()
                val plThumbs = intent.getStringArrayExtra("PL_THUMBS") ?: emptyArray()
                val plDurs = intent.getStringArrayExtra("PL_DURS") ?: emptyArray()
                val direct = intent.getBooleanExtra("PL_DIRECT", false)
                val tabType = intent.getStringExtra("PL_TYPE")?.let { runCatching { DownloadType.valueOf(it) }.getOrNull() }
                lifecycleScope.launch {
                    createdResult = true
                    dfast.app.util.InAppSheet.rowCreated(dfast.app.util.DbInAppRowStore(this@ShareActivity))
                    val ids = withContext(Dispatchers.IO) {
                        val dao = dfast.app.database.DBManager.getInstance(this@ShareActivity).resultDao
                        dao.deleteAll()
                        dao.insertMultiple(plUrls.mapIndexed { i, u ->
                            ResultItem(0, u, plTitles.getOrElse(i) { "" }, plAuthors.getOrElse(i) { "" }, plDurs.getOrElse(i) { "" }, plThumbs.getOrElse(i) { "" }, "youtube", "", emptyList(), "", arrayListOf())
                        })
                    }
                    val g = navController.navInflater.inflate(R.navigation.share_nav_graph)
                    val args = Bundle()
                    if (direct) {
                        withContext(Dispatchers.IO) {
                            val made = ids.mapIndexedNotNull { i, id ->
                                val r = resultViewModel.getByID(id) ?: return@mapIndexedNotNull null
                                downloadViewModel.createDownloadItemFromResult(result = r, givenType = DownloadType.valueOf(downloadViewModel.getDownloadType(tabType, url = r.url).toString())).also { it.rowNumber = i + 1 }
                            }
                            downloadViewModel.insertToProcessing(made).join()
                        }
                        g.setStartDestination(R.id.playlistDownloadSheet)
                    } else {
                        args.putLongArray("resultIDs", ids.toLongArray())
                        g.setStartDestination(R.id.selectPlaylistItemsDialog)
                    }
                    navController.setGraph(g, args)
                }
                return
            }

            lifecycleScope.launch {
                val result: ResultItem
                val existingResults = withContext(Dispatchers.IO){
                    resultViewModel.getAllByURL(inputQuery)
                }

                if (existingResults.isEmpty() || existingResults.size > 1) {
                    resultViewModel.deleteAll()
                    createdResult = true
                    if (intent.getBooleanExtra("inapp", false)) dfast.app.util.InAppSheet.rowCreated(dfast.app.util.DbInAppRowStore(this@ShareActivity))
                    val empty = downloadViewModel.createEmptyResultItem(inputQuery)
                    // details already known from the list the link came from, so the sheet is not blank while it loads
                    val pt = intent.getStringExtra("pre_title").orEmpty()
                    result = if (pt.isBlank()) empty else empty.copy(
                        title = pt,
                        author = intent.getStringExtra("pre_author").orEmpty(),
                        thumb = intent.getStringExtra("pre_thumb").orEmpty(),
                        duration = intent.getStringExtra("pre_duration").orEmpty())
                }else{
                    result = existingResults.first()
                }

                val downloadType = DownloadType.valueOf(type ?: downloadViewModel.getDownloadType(url = result.url).toString())
                if (sharedPreferences.getBoolean("download_card", true) && !background){

                    downloadCardViewModel.setResultItem(result)
                    downloadCardViewModel.setDownloadItem(null)
                    val bundle = Bundle()
                    bundle.putSerializable("type", downloadType)
                    navController.setGraph(R.navigation.share_nav_graph, bundle)
                }else{
                    Toast.makeText(this@ShareActivity, "${getString(R.string.downloading)} $inputQuery", Toast.LENGTH_SHORT).show()

                    lifecycleScope.launch(Dispatchers.IO){
                        val downloadItem = downloadViewModel.createDownloadItemFromResult(
                            result = result,
                            givenType = downloadType)

                        downloadViewModel.queueDownloads(listOf(downloadItem))
                    }
                    this@ShareActivity.finish()
                }
            }
        }
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        // opened from our own player/search screens: a rotation or size change must not pop the old Home screen up behind it
        if (!intent.getBooleanExtra("inapp", false)) startActivity(Intent(this, MainActivity::class.java))
        super.onConfigurationChanged(newConfig)
    }

    /** this sheet made its own result row (not one the Home search already had) */
    private var createdResult = false

    override fun onDestroy() {
        // opened from our own screens and closed: drop the row it made, so it can never show up later as a stray card on Home.
        // Runs on its own scope (not the ViewModel scope, which is already cancelled once the activity is finishing).
        if (intent.getBooleanExtra("inapp", false) && (isFinishing || !isChangingConfigurations)) {
            val store = dfast.app.util.DbInAppRowStore(applicationContext)
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
                runCatching { dfast.app.util.InAppSheet.end(store) }
                    .onSuccess { android.util.Log.d("DFastInApp", "sheet closed, row removed, pending=" + store.pendingMarker) }
                    .onFailure { android.util.Log.d("DFastInApp", "sheet closed, cleanup failed: " + it) }
            }
        }
        super.onDestroy()
        if (::wm.isInitialized && ::myView.isInitialized) {
            try {
                wm.removeView(myView)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        )
    }
}
