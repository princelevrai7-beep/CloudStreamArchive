// Incrémente ce nombre à chaque modification pour que l'appli propose la mise à jour
version = 1

cloudstream {
    description = "Dessins animés du domaine public via Internet Archive (archive.org)"
    authors = listOf("toi")

    /**
     * 0: Down, 1: Ok, 2: Slow, 3: Beta-only
     */
    status = 1

    tvTypes = listOf("Cartoon", "Movie", "TvSeries")
    language = "fr"

    iconUrl = "https://archive.org/images/glogo.png"
}
