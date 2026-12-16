package dfast.app.database.repository

import android.content.Context
import android.util.Patterns
import androidx.preference.PreferenceManager
import dfast.app.database.DBManager.SORTING
import dfast.app.database.dao.CommandTemplateDao
import dfast.app.database.dao.ResultDao
import dfast.app.database.models.ChapterItem
import dfast.app.database.models.DownloadItem
import dfast.app.database.models.Format
import dfast.app.database.models.ResultItem
import dfast.app.database.repository.HistoryRepository.HistorySortType
import dfast.app.database.viewmodel.HistoryViewModel
import dfast.app.database.viewmodel.ResultViewModel
import dfast.app.util.Extensions.getIDFromYoutubeURL
import dfast.app.util.Extensions.isYoutubeChannelURL
import dfast.app.util.Extensions.isYoutubeURL
import dfast.app.util.Extensions.isYoutubeWatchVideosURL
import dfast.app.util.Extensions.needsDataUpdating
import dfast.app.util.FileUtil
import dfast.app.util.extractors.GoogleApiUtil
import dfast.app.util.extractors.YoutubeApiUtil
import dfast.app.util.extractors.newpipe.NewPipeUtil
import dfast.app.util.extractors.ytdlp.YTDLPUtil
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

class ResultRepository(private val resultDao: ResultDao, commandTemplateDao: CommandTemplateDao, private val context: Context) {
    val DFAST_SEARCH = "DFAST_SEARCH"
    var itemCount = MutableStateFlow(-1)

    private val youtubeApiUtil = YoutubeApiUtil(context)
    private val ytdlpUtil = YTDLPUtil(context, commandTemplateDao)
    private var newPipeUtil = NewPipeUtil(context)
    private val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)

    enum class SourceType {
        YOUTUBE_VIDEO,
        YOUTUBE_WATCHVIDEOS,
        YOUTUBE_PLAYLIST,
        YOUTUBE_CHANNEL,
        SEARCH_QUERY,
        YT_DLP
    }

    private fun isUsingNewPipeExtractorDataFetching() = sharedPreferences.getString("youtube_data_fetching_extractor", "YT_DLP") == "NEWPIPE"

    suspend fun insert(it: ResultItem){
        resultDao.insert(it)
    }

    fun getFirstResult() : ResultItem? {
        return resultDao.getFirstResult()
    }

    fun getFilteredIDs (playlistTitle: String) : List<Long> {
        return resultDao.getFilteredListIds(playlistTitle)
    }

    fun getURLs() : List<String> {
        return resultDao.getURLs()
    }

    suspend fun getHomeRecommendations(){
        deleteAll()
        val category = sharedPreferences.getString("recommendations_home", "")
        val items = when(category) {
            "newpipe" -> newPipeUtil.getTrending()
            "yt_api" -> youtubeApiUtil.getTrending()
            "yt_dlp_watch_later" -> ytdlpUtil.getYoutubeWatchLater()
            "yt_dlp_recommendations" -> ytdlpUtil.getYoutubeRecommendations()
            "yt_dlp_liked" -> ytdlpUtil.getYoutubeLikedVideos()
            "yt_dlp_watch_history" -> ytdlpUtil.getYoutubeWatchHistory()
            "custom" -> {
                val customURL = sharedPreferences.getString("custom_home_recommendation_url", "")
                if (customURL.isNullOrBlank()) arrayListOf()
                else ytdlpUtil.getFromYTDL(customURL, resultsGenerated = {})
            }
            else -> arrayListOf()
        }

        itemCount.value = items.size
        currentCoroutineContext().ensureActive()
        resultDao.insertMultiple(items)
    }

    fun getSearchSuggestions(searchQuery: String) : ArrayList<String> {
        return GoogleApiUtil.getSearchSuggestions(searchQuery)
    }

    suspend fun getStreamingUrlAndChapters(url: String) : Pair<List<String>, List<ChapterItem>?> {
        if (url.isYoutubeURL()) {
            val newPipeTrial = runCatching { newPipeUtil.getStreamingUrlAndChapters(url) }.getOrNull()
            newPipeTrial?.getOrNull()?.let { return it }
        }

        return ytdlpUtil.getStreamingUrlAndChapters(url)
            .getOrDefault(Pair(listOf(""), null))
    }

    suspend fun search(inputQuery: String, resetResults: Boolean, addToResults: Boolean) : List<ResultItem>{
        if (resetResults) deleteAll()
        val res = when(sharedPreferences.getString("search_engine", "ytsearch")) {
            "ytsearch" -> newPipeUtil.search(inputQuery)
            "ytsearchmusic" -> {
                // The Music engine answers from our own InnerTube parse, the same one the Music tab draws. A body that
                // carries rows but parses to none is a parser failure: it is thrown so the caller shows the failure,
                // never filled with yt-dlp rows under a YouTube Music label. yt-dlp is only for a failed request.
                val body = dfast.app.util.MusicSearch.search(inputQuery, dfast.app.util.LocaleUtil.currentLocale().language, visitor = dfast.app.util.MusicSearch.visitor())
                if (body == null) Result.failure(Throwable("music search: the request failed"))
                else {
                    val rows = dfast.app.util.MusicSearch.parse(body)
                    val carried = dfast.app.util.MusicSearch.itemCount(body)
                    if (rows.isEmpty() && carried > 0) throw IllegalStateException("music search: parser failure, items=$carried parsed=0")
                    Result.success(ArrayList(rows.map { r ->
                        ResultItem(0, "https://www.youtube.com/watch?v=" + r.videoId, r.title, r.artist, r.duration, r.thumb, "youtube", "", emptyList(), "", null)
                    }))
                }
            }
            else -> Result.failure(Throwable())
        }

        val items = if (res.isSuccess) {
            res.getOrNull()!!
        }else{
            //fallback to yt-dlp
            ytdlpUtil.getFromYTDL(inputQuery, resultsGenerated = {})
        }

        currentCoroutineContext().ensureActive()
        itemCount.value = items.size
        if (addToResults){
            val ids = resultDao.insertMultiple(items)
            ids.forEachIndexed { index, id ->
                items[index].id = id
            }
        }
        return items
    }

    private suspend fun getYoutubeWatchVideos(inputQuery: String, resetResults: Boolean, addToResults: Boolean) : List<ResultItem> {
        if (resetResults) deleteAll()

        //throw ExecuteException("Youtube Watch Videos is not yet supported in data fetching. You can download it directly by clicking Continue Anyway or by Quick Downloading it!")
        val items = mutableListOf<ResultItem>()
        val newpipeExtractorResult = if (isUsingNewPipeExtractorDataFetching()) {
            newPipeUtil.getPlaylistData(inputQuery) { chunk ->
                currentCoroutineContext().ensureActive()
                if (addToResults){
                    val ids = resultDao.insertMultiple(chunk)
                    ids.forEachIndexed { index, id ->
                        chunk[index].id = id
                    }
                }
                items.addAll(chunk)
            }
        }else {
            Result.failure(Throwable())
        }

        val response = if (newpipeExtractorResult.isSuccess){
            newpipeExtractorResult.getOrElse { items }
        }else{
            val res = ytdlpUtil.getFromYTDL(inputQuery, resultsGenerated = {})
            currentCoroutineContext().ensureActive()
            if (addToResults) {
                val ids = resultDao.insertMultiple(res)
                ids.forEachIndexed { index, id ->
                    res[index].id = id
                }
            }
            res
        }

        itemCount.value = response.size
        return response
    }

    private suspend fun getYoutubeVideo(inputQuery: String, resetResults: Boolean, addToResults: Boolean) : List<ResultItem>{
        val theURL = dfast.app.util.PastedLink.withoutPlaylist(inputQuery)
        // NewPipe first: it is quick and is what search and playback already use. yt-dlp stays as the fallback (and as the choice in settings).
        val newpipeExtractorResult = newPipeUtil.getVideoData(theURL, true)

        val res = if (newpipeExtractorResult.isSuccess) {
            newpipeExtractorResult.getOrNull()!!
        }else{
            ytdlpUtil.getFromYTDL( theURL, resultsGenerated = {})
        }
        currentCoroutineContext().ensureActive()

        if (resetResults) {
            deleteAll()
            itemCount.value = res.size
        }else{
            res.filter { it.playlistTitle.isBlank() }.forEach { it.playlistTitle = DFAST_SEARCH }
        }
        if (addToResults){
            val ids = resultDao.insertMultiple(res)
            ids.forEachIndexed { index, id ->
                res[index].id = id
            }
        }
        return res
    }

    private suspend fun getYoutubePlaylist(inputQuery: String, resetResults: Boolean, addToResults: Boolean) : List<ResultItem>{
        val id = inputQuery.split("list=".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()[1].split("&").first()
        val playlistURL = "https://youtube.com/playlist?list=${id}"
        if (resetResults) deleteAll()
        val items = mutableListOf<ResultItem>()
        val ytExtractorResult = if (isUsingNewPipeExtractorDataFetching()){
            newPipeUtil.getPlaylistData(playlistURL) { chunk ->
                currentCoroutineContext().ensureActive()
                if (addToResults){
                    val ids = resultDao.insertMultiple(chunk)
                    ids.forEachIndexed { index, id ->
                        chunk[index].id = id
                    }
                }
                items.addAll(chunk)
            }
        }else {
            Result.failure(Throwable())
        }

        val finalResults = mutableListOf<ResultItem>()
        if (ytExtractorResult.isSuccess) {
            ytExtractorResult.getOrElse { items }.apply {
                finalResults.addAll(this)
                itemCount.value = this.size
            }
        }else {
            var itemCounts = 0
            ytdlpUtil.getFromYTDL(inputQuery) {
                currentCoroutineContext().ensureActive()
                if (addToResults) {
                    val ids = resultDao.insertMultiple(it)
                    ids.forEachIndexed { index, id ->
                        it[index].id = id
                    }
                }
                finalResults.addAll(it)
                itemCounts+=it.size
                itemCount.value = itemCounts
            }
        }

        return finalResults
    }

    private suspend fun getYoutubeChannel(url: String, resetResults: Boolean, addToResults: Boolean) : List<ResultItem>{
        if (resetResults) deleteAll()
        val items = mutableListOf<ResultItem>()
        val ytExtractorResult = if (isUsingNewPipeExtractorDataFetching()) {
            newPipeUtil.getChannelData(url) {
                currentCoroutineContext().ensureActive()
                if (addToResults){
                    val ids = resultDao.insertMultiple(it)
                    ids.forEachIndexed { index, id ->
                        it[index].id = id
                    }
                }
                items.addAll(it)
            }
        }else {
            Result.failure(Throwable())
        }

        val finalResults = mutableListOf<ResultItem>()
        if (ytExtractorResult.isSuccess) {
            ytExtractorResult.getOrElse { items }.apply {
                finalResults.addAll(this)
                itemCount.value = this.size
            }
        }else {
            var itemCounts = 0
            ytdlpUtil.getFromYTDL(url) {
                currentCoroutineContext().ensureActive()
                if (addToResults) {
                    val ids = resultDao.insertMultiple(it)
                    ids.forEachIndexed { index, id ->
                        it[index].id = id
                    }
                }
                finalResults.addAll(it)
                itemCounts+=it.size
                itemCount.value = itemCounts
            }
        }

        return finalResults
    }

    private suspend fun getFromYTDLP(inputQuery: String, resetResults: Boolean, addToResults: Boolean, singleItem: Boolean = false) : List<ResultItem> {
        if (resetResults) {
            deleteAll()
        }

        var itemsCount = 0
        val itemsToReturn = mutableListOf<ResultItem>()

        ytdlpUtil.getFromYTDL(inputQuery, singleItem) { results ->
            currentCoroutineContext().ensureActive()
            if (resetResults) {
                itemsCount += results.size
                itemCount.value = itemsCount
            }
            results.filter { it.playlistTitle.isBlank() }.forEach { it.playlistTitle = DFAST_SEARCH }
            if (addToResults) {
                val ids = resultDao.insertMultiple(results)
                ids.forEachIndexed { index, id ->
                    results[index].id = id
                }
            }
            itemsToReturn.addAll(results)
        }

        return itemsToReturn
    }

    suspend fun getFormats(url: String, source : String? = null, ignoreInfoJson: Boolean = false) : List<Format> {
        // The sheet's first open used to pay for a full formats extraction: 5.3s measured for a YouTube Music item,
        // against 0.7s once the same item's formats were already known. Keep the answer for a few minutes so a second
        // open, or a prefetch from the list, makes the sheet fill at once.
        formatsCache[url]?.let { if (System.currentTimeMillis() - it.second < FORMATS_TTL_MS) return it.first }
        val formatSource = source ?: sharedPreferences.getString("formats_source", "yt-dlp")
        val res = if (url.isYoutubeURL()) {
            when(formatSource) {
                "newpipe" -> {
                    val tmpRes = NewPipeUtil(context).getFormats(url)
                    if (tmpRes.isFailure && source != null) {
                        Result.success(listOf())
                    }else{
                        tmpRes
                    }
                }
                else -> Result.failure(Throwable())
            }
        }else{
            Result.failure(Throwable())
        }

        val out = if (res.isSuccess){
            res.getOrNull()!!
        }else{
            ytdlpUtil.getFormats(url, ignoreInfoJson)
        }
        if (out.isNotEmpty()) synchronized(formatsCache) { formatsCache[url] = out to System.currentTimeMillis() }
        return out
    }

    companion object {
        private const val FORMATS_TTL_MS = 10 * 60_000L
        /** url -> formats and when they were fetched; small, in memory, and never written anywhere */
        private val formatsCache = java.util.concurrent.ConcurrentHashMap<String, Pair<List<Format>, Long>>()

        /** Warms the cache for a row the person is likely to download, best effort, never blocking. */
        fun prefetchFormats(repo: ResultRepository, urls: List<String>) {
            urls.take(3).forEach { u ->
                if (!u.isYoutubeURL()) return@forEach
                if (formatsCache.containsKey(u)) return@forEach
                Thread {
                    runCatching { kotlinx.coroutines.runBlocking { repo.getFormats(u, "newpipe") } }
                }.start()
            }
        }
    }

    suspend fun getFormatsMultiple(urls: List<String>, source: String? = null, progress: (progress: ResultViewModel.MultipleFormatProgress) -> Unit) : MutableList<MutableList<Format>> {
        val formatSource = source ?: sharedPreferences.getString("formats_source", "yt-dlp")
        val allYoutubeLinks = urls.all { it.isYoutubeURL() }

        val res = when(formatSource) {
            "newpipe" -> {
                if (!allYoutubeLinks) {
                    Result.failure(Throwable())
                }else{
                    val res = NewPipeUtil(context).getFormatsForAll(urls) {
                        progress(it)
                    }
                    res
                }

            }
            else -> {
                Result.failure(Throwable())
            }
        }

        if (res.isSuccess) {
            return res.getOrElse { mutableListOf() }
        }

        //last fallback
        val ytdlpRes = ytdlpUtil.getFormatsForAll(urls) {
            progress(it)
        }

        return ytdlpRes.getOrElse { mutableListOf() }
    }

    suspend fun delete(itemId: Long){
        resultDao.delete(itemId)
    }

    suspend fun deleteByUrl(url: String) {
        resultDao.deleteByUrl(url)
    }

    suspend fun deleteAll(){
        itemCount.value = 0
        resultDao.deleteAll()
    }

    suspend fun update(item: ResultItem){
        resultDao.update(item)
    }

    fun getItemByID(id: Long) : ResultItem? {
        return resultDao.getResultByID(id)
    }

    fun getItemByURL(url: String): ResultItem? {
        return resultDao.getResultByURL(url)
    }

    fun getAllByURL(url: String) : List<ResultItem> {
        return resultDao.getAllByURL(url)
    }

    fun getAll() : List<ResultItem> {
        return resultDao.getAll()
    }

    fun getAllByIDs(ids: List<Long>) : List<ResultItem> {
        return resultDao.getAllByIDs(ids)
    }

    fun reorder(ids: List<Long>) {
        resultDao.reorder(ids)
    }

    suspend fun getResultsFromSource(inputQuery: String, resetResults: Boolean, addToResults: Boolean = true, singleItem: Boolean = false) : List<ResultItem> {
        return when(getQueryType(inputQuery)){
            SourceType.YOUTUBE_VIDEO -> {
                getYoutubeVideo(inputQuery, resetResults, addToResults)
            }
            SourceType.YOUTUBE_WATCHVIDEOS -> {
                getYoutubeWatchVideos(inputQuery, resetResults, addToResults)
            }
            SourceType.YOUTUBE_PLAYLIST -> {
                if (singleItem){
                    getFromYTDLP(inputQuery, resetResults, addToResults, true)
                }else{
                    getYoutubePlaylist(inputQuery, resetResults, addToResults)
                }
            }
            SourceType.YOUTUBE_CHANNEL -> {
                if (singleItem) {
                    getFromYTDLP(inputQuery, resetResults, addToResults, true)
                }else{
                    getYoutubeChannel(inputQuery, resetResults, addToResults)
                }
            }
            SourceType.SEARCH_QUERY -> {
                search(inputQuery, resetResults, addToResults)
            }
            SourceType.YT_DLP -> {
                getFromYTDLP(inputQuery, resetResults, addToResults, singleItem)
            }
        }

    }

    private fun getQueryType(inputQuery: String) : SourceType {
        var type = SourceType.SEARCH_QUERY
        if (inputQuery.isYoutubeURL()) {
            type = SourceType.YOUTUBE_VIDEO
            if (inputQuery.contains("playlist?list=")) {
                type = SourceType.YOUTUBE_PLAYLIST
            }else if (inputQuery.isYoutubeChannelURL()) {
                type = SourceType.YOUTUBE_CHANNEL
            }else if (inputQuery.isYoutubeWatchVideosURL()) {
                type = SourceType.YOUTUBE_WATCHVIDEOS
            }
        } else if (Patterns.WEB_URL.matcher(inputQuery).matches()) {
            type = SourceType.YT_DLP
        }
        return type
    }

    suspend fun updateDownloadItem(
        downloadItem: DownloadItem
    ) : DownloadItem? {
        if (downloadItem.needsDataUpdating()){
            runCatching {
                val info = getResultsFromSource(downloadItem.url, resetResults = false, addToResults = false, singleItem = true).first()
                if (downloadItem.title.isEmpty()) downloadItem.title = info.title
                if (downloadItem.author.isEmpty()) downloadItem.author = info.author
                if (downloadItem.playlistTitle.isEmpty() || (downloadItem.playlistTitle.isNotBlank() && downloadItem.playlistTitle != DFAST_SEARCH)   ) downloadItem.playlistTitle = info.playlistTitle
                downloadItem.duration = info.duration
                downloadItem.website = info.website
                if (downloadItem.thumb.isEmpty()) downloadItem.thumb = info.thumb
                return downloadItem
            }
        }
        return null
    }

}