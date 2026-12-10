package com.archiveanimation

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.Jsoup
import java.net.URLEncoder

/**
 * Provider pour les dessins animés hébergés sur Internet Archive.
 *
 * Internet Archive expose une API JSON publique et documentée :
 *  - advancedsearch.php  -> recherche / listes (search + page d'accueil)
 *  - /metadata/{id}      -> détails d'un élément et liste de ses fichiers (load)
 *  - /download/{id}/{f}  -> URL directe du fichier vidéo (loadLinks)
 */
class ArchiveAnimationProvider : MainAPI() {
    override var mainUrl = "https://archive.org"
    override var name = "Archive Animation"
    override var lang = "fr"
    override val hasMainPage = true
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.Cartoon, TvType.Movie, TvType.TvSeries)

    // Filtre de base : uniquement des vidéos, dans les collections d'animation
    private val baseFilter =
        "mediatype:movies AND (collection:classic_cartoons OR collection:animationandcartoons)"

    // Sections de la page d'accueil : "clé de données" to "titre affiché"
    override val mainPage = mainPageOf(
        "collection:classic_cartoons|downloads desc" to "Dessins animés classiques",
        "collection:animationandcartoons|downloads desc" to "Animation – les plus vus",
        "collection:animationandcartoons|addeddate desc" to "Animation – ajouts récents",
    )

    // ---------- Page d'accueil ----------
    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val (query, sort) = request.data.split("|", limit = 2)
        val results = advancedSearch("$query AND mediatype:movies", sort, page)
        return newHomePageResponse(request, results)
    }

    // ---------- Recherche ----------
    override suspend fun search(query: String): List<SearchResponse> {
        // On retire les caractères de syntaxe Lucene pour éviter une requête invalide
        val clean = query.replace(Regex("[():\"\\[\\]{}^~*?\\\\]"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        val q = "($clean) AND $baseFilter"
        return advancedSearch(q, "downloads desc", 1)
    }

    private suspend fun advancedSearch(q: String, sort: String, page: Int): List<SearchResponse> {
        val url = "$mainUrl/advancedsearch.php" +
                "?q=${enc(q)}" +
                "&fl[]=identifier&fl[]=title&fl[]=year" +
                "&sort[]=${enc(sort)}" +
                "&rows=40&page=$page&output=json"

        val docs = app.get(url).parsedSafe<SearchResult>()?.response?.docs ?: return emptyList()

        return docs.mapNotNull { doc ->
            val id = doc.identifier ?: return@mapNotNull null
            val title = asText(doc.title) ?: id
            newMovieSearchResponse(title, "$mainUrl/details/$id", TvType.Cartoon) {
                posterUrl = thumb(id)
                year = asText(doc.year)?.take(4)?.toIntOrNull()
            }
        }
    }

    // ---------- Fiche détaillée ----------
    override suspend fun load(url: String): LoadResponse? {
        val id = url.substringAfter("/details/").substringBefore("/").substringBefore("?")
        val meta = app.get("$mainUrl/metadata/$id").parsedSafe<MetadataResult>() ?: return null
        val info = meta.metadata ?: return null

        val title = asText(info.title) ?: id
        val plot = asText(info.description)?.let { Jsoup.parse(it).text() }
        val year = (asText(info.year) ?: asText(info.date))?.take(4)?.toIntOrNull()
        val tags = asList(info.subject)
        val poster = thumb(id)

        val videos = pickVideoFiles(meta.files.orEmpty())
        if (videos.isEmpty()) return null

        fun fileUrl(f: ArchiveFile) =
            "$mainUrl/download/$id/" + f.name!!.split("/").joinToString("/") { enc(it).replace("+", "%20") }

        // Un seul fichier vidéo -> film. Plusieurs -> série (un épisode par fichier).
        return if (videos.size == 1) {
            newMovieLoadResponse(title, url, TvType.Cartoon, fileUrl(videos.first())) {
                posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
            }
        } else {
            val episodes = videos.mapIndexed { i, f ->
                newEpisode(fileUrl(f)) {
                    name = f.title ?: f.name!!.substringAfterLast("/").substringBeforeLast(".")
                    episode = i + 1
                    season = 1
                }
            }
            newTvSeriesLoadResponse(title, url, TvType.Cartoon, episodes) {
                posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
            }
        }
    }

    // ---------- Liens de lecture ----------
    // `data` est directement l'URL du fichier vidéo construite dans load()
    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        callback(
            newExtractorLink(name, name, data, ExtractorLinkType.VIDEO) {
                referer = "$mainUrl/"
                quality = Qualities.Unknown.value
            }
        )
        return true
    }

    // ---------- Utilitaires ----------

    /**
     * Un même épisode existe souvent en plusieurs formats (original + dérivés .mp4/.ogv).
     * On regroupe par nom de base et on garde le meilleur format lisible par ExoPlayer.
     */
    private fun pickVideoFiles(files: List<ArchiveFile>): List<ArchiveFile> {
        val preference = listOf("mp4", "m4v", "webm", "mkv", "ogv")
        return files
            .filter { f ->
                val ext = f.name?.substringAfterLast(".", "")?.lowercase()
                ext in preference
            }
            .groupBy { f ->
                f.name!!.substringBeforeLast(".")
                    .removeSuffix(".ia").removeSuffix("_512kb").lowercase()
            }
            .map { (_, group) ->
                group.minByOrNull { preference.indexOf(it.name!!.substringAfterLast(".").lowercase()) }!!
            }
            .sortedWith(compareBy(naturalOrder()) { it.name!!.lowercase() })
    }

    private fun thumb(id: String) = "$mainUrl/services/img/$id"

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // Les champs d'archive.org peuvent être une chaîne OU une liste de chaînes
    private fun asText(v: Any?): String? = when (v) {
        null -> null
        is List<*> -> v.firstOrNull()?.toString()
        else -> v.toString()
    }?.takeIf { it.isNotBlank() }

    private fun asList(v: Any?): List<String>? = when (v) {
        null -> null
        is List<*> -> v.mapNotNull { it?.toString() }
        else -> v.toString().split(";").map { it.trim() }.filter { it.isNotEmpty() }
    }

    // ---------- Modèles JSON ----------
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SearchResult(@JsonProperty("response") val response: SearchResponseBody? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SearchResponseBody(@JsonProperty("docs") val docs: List<SearchDoc>? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SearchDoc(
        @JsonProperty("identifier") val identifier: String? = null,
        @JsonProperty("title") val title: Any? = null,
        @JsonProperty("year") val year: Any? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class MetadataResult(
        @JsonProperty("metadata") val metadata: ItemMetadata? = null,
        @JsonProperty("files") val files: List<ArchiveFile>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ItemMetadata(
        @JsonProperty("title") val title: Any? = null,
        @JsonProperty("description") val description: Any? = null,
        @JsonProperty("year") val year: Any? = null,
        @JsonProperty("date") val date: Any? = null,
        @JsonProperty("subject") val subject: Any? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ArchiveFile(
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("format") val format: String? = null,
        @JsonProperty("title") val title: String? = null,
    )
}
